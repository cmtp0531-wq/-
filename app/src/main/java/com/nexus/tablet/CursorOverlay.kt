package com.nexus.tablet

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import kotlin.math.hypot

/**
 * v0.2.4: AI가 조작하는 지점을 화면 위에 직접 보여 주는 커서.
 *
 * 네온 원·십자틱 대신 귀엽고 둥글둥글한 검은색 마우스 화살표를 그린다.
 * 핫스팟(화살표 끝)이 정확히 조작 좌표에 오고, 누를 때 그 끝을 축으로 살짝 톡 눌린다.
 *
 * 접근성 서비스가 이미 켜져 있으므로 별도 오버레이 권한 없이
 * WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY 로 띄운다.
 * 창은 FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE 이라 터치와 포커스를 절대 가로채지 않는다.
 */
internal class CursorOverlay(private val service: AccessibilityService) {

    private val density = service.resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val windowSize = dp(120f).toInt().coerceAtLeast(1)
    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    private val view = CursorView()
    private val handler = Handler(Looper.getMainLooper())

    private var attached = false
    private var moveAnim: ValueAnimator? = null
    private var hideTask: Runnable? = null
    private var curX = Float.NaN
    private var curY = Float.NaN

    /** 마지막으로 커서를 둔 좌표(화면 픽셀). read_screen 표시에 재사용한다. */
    var lastX = -1
        private set
    var lastY = -1
        private set

    private val params = WindowManager.LayoutParams(
        windowSize,
        windowSize,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    /**
     * 좌표에 곧바로 커서를 띄우고 클릭 톡(눌림 + 링)을 한 번 그린다.
     * 애니메이션을 기다리지 않으므로 호출한 쪽은 바로 dispatchGesture를 이어 가면 된다.
     */
    fun show(x: Int, y: Int) {
        lastX = x
        lastY = y
        curX = x.toFloat()
        curY = y.toFloat()
        attachIfNeeded()
        place(x, y)
        view.click()
        scheduleHide(1150L)
    }

    /** 이전 위치에서 대상 좌표로 부드럽게 이동한 뒤 클릭 톡을 그린다. */
    fun moveTo(x: Int, y: Int) {
        lastX = x
        lastY = y
        if (curX.isNaN()) {
            show(x, y)
            return
        }
        moveAnim?.cancel()
        attachIfNeeded()
        val sx = curX
        val sy = curY
        moveAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 150L
            interpolator = DecelerateInterpolator()
            addUpdateListener { animator ->
                val t = animator.animatedValue as Float
                curX = sx + (x - sx) * t
                curY = sy + (y - sy) * t
                place(curX.toInt(), curY.toInt())
            }
            start()
        }
        handler.postDelayed({ view.click() }, 160L)
        scheduleHide(1500L)
    }

    /** 현재 대상 위치에 짧게 다시 표시한다(화면을 읽는 중임을 알린다). */
    fun blink() {
        if (lastX < 0 || lastY < 0) return
        curX = lastX.toFloat()
        curY = lastY.toFloat()
        attachIfNeeded()
        place(lastX, lastY)
        view.ping()
        scheduleHide(900L)
    }

    fun hide() {
        hideTask?.let { handler.removeCallbacks(it) }
        hideTask = null
        moveAnim?.cancel()
        moveAnim = null
        if (attached) {
            runCatching { wm?.removeView(view) }
            attached = false
        }
        curX = Float.NaN
        curY = Float.NaN
    }

    fun destroy() {
        hide()
        view.stop()
    }

    private fun scheduleHide(delayMs: Long) {
        hideTask?.let { handler.removeCallbacks(it) }
        val task = Runnable { hide() }
        hideTask = task
        handler.postDelayed(task, delayMs)
    }

    private fun attachIfNeeded() {
        val manager = wm ?: return
        if (attached) return
        attached = try {
            manager.addView(view, params)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun place(x: Int, y: Int) {
        params.x = x - windowSize / 2
        params.y = y - windowSize / 2
        if (!attached) return
        try {
            wm?.updateViewLayout(view, params)
        } catch (e: Exception) {
            attached = false
        }
    }

    // ------------------------------------------------------------------ 그리기

    private inner class CursorView : View(service) {

        /** 딥 블랙 몸통. #111318~#000000 사이. */
        private val ink = 0xFF0E1015.toInt()

        /** 화이트/연회색 테두리. */
        private val paper = 0xFFF3F4F6.toInt()

        /** 클릭 링 — 은은한 회색/흰색. */
        private val ringTone = 0xFFE5E7EB.toInt()

        private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = ink
            setShadowLayer(dp(2.4f), dp(0.6f), dp(1.6f), 0x6E000000)
        }
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2.0f)
            color = paper
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = ringTone
            strokeCap = Paint.Cap.ROUND
        }

        private val arrow = Path()

        /** 화살표 높이(핫스팟 기준). */
        private val arrowSize = dp(26f)
        private var tipX = 0f
        private var tipY = 0f

        private var t = 1f
        private var rippleAnim: ValueAnimator? = null
        private var pressAnim: ValueAnimator? = null
        private var press = 1f
        private var inR = dp(9f)
        private var outR = dp(46f)

        init {
            isClickable = false
            isFocusable = false
            setWillNotDraw(false)
            // 그림자(shadowLayer)는 모양에는 소프트웨어 레이어에서만 먹는다.
            setLayerType(LAYER_TYPE_SOFTWARE, null)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            tipX = w / 2f
            tipY = h / 2f
            buildArrow()
        }

        /** 누르는 순간: 끝을 축으로 0.85 → 1.0 톡 튕기고 링이 퍼진다. */
        fun click() {
            ripple(dp(9f), dp(46f))
            pressAnim?.cancel()
            press = 0.85f
            pressAnim = ValueAnimator.ofFloat(0.85f, 1f).apply {
                duration = 190L
                interpolator = DecelerateInterpolator(1.4f)
                addUpdateListener { animator ->
                    press = animator.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        /** 화면을 읽는 중에는 링만 짧게 톡. */
        fun ping() {
            ripple(dp(8f), dp(34f))
        }

        private fun ripple(from: Float, to: Float) {
            inR = from
            outR = to
            rippleAnim?.cancel()
            rippleAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 760L
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener { animator ->
                    t = animator.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun stop() {
            rippleAnim?.cancel()
            rippleAnim = null
            pressAnim?.cancel()
            pressAnim = null
            press = 1f
            t = 0f
        }

        override fun onDraw(canvas: Canvas) {
            val fade = when {
                t < 0.07f -> t / 0.07f
                t > 0.88f -> ((1f - t) / 0.12f)
                else -> 1f
            }.coerceIn(0f, 1f)
            val a = (255 * fade).toInt()

            drawRing(canvas, t, a)
            drawRing(canvas, t - 0.2f, a)

            if (press != 1f) {
                // 핫스팟(화살표 끝)을 축으로 눌린다.
                canvas.save()
                canvas.scale(press, press, tipX, tipY)
                drawPointer(canvas, a)
                canvas.restore()
            } else {
                drawPointer(canvas, a)
            }
        }

        private fun drawPointer(canvas: Canvas, alpha: Int) {
            body.alpha = alpha
            edge.alpha = alpha
            canvas.drawPath(arrow, body)
            canvas.drawPath(arrow, edge)
        }

        /** 화살표 끝 좌표를 중심으로 퍼지는 링. */
        private fun drawRing(canvas: Canvas, phase: Float, alpha: Int) {
            if (phase <= 0f || phase >= 1f) return
            val radius = inR + (outR - inR) * phase
            ripplePaint.alpha = (alpha * (1f - phase) * 0.9f).toInt().coerceIn(0, 255)
            ripplePaint.strokeWidth = dp(2.4f) * (1f - phase * 0.5f)
            canvas.drawCircle(tipX, tipY, radius, ripplePaint)
        }

        // 귀엽게 둥근 마우스 화살표: 정규화 좌표(끝 0,0 / 높이 1)를 곡선으로 감아 그린다.
        private val shape = floatArrayOf(
            0.000f, 0.000f,
            0.000f, 0.912f,
            0.292f, 0.688f,
            0.456f, 1.000f,
            0.622f, 0.936f,
            0.456f, 0.632f,
            0.790f, 0.632f
        )

        /** 꼭짓점별 모서리 반경(화살표 높이 대비). 통통하고 둥글둥글하게 크게 잡는다. */
        private val corners = floatArrayOf(0.070f, 0.220f, 0.200f, 0.190f, 0.170f, 0.200f, 0.230f)

        private fun buildArrow() {
            arrow.reset()
            val n = shape.size / 2
            if (n < 3 || arrowSize <= 0f) return
            val pts = FloatArray(n * 2)
            for (i in 0 until n) {
                pts[i * 2] = tipX + shape[i * 2] * arrowSize
                pts[i * 2 + 1] = tipY + shape[i * 2 + 1] * arrowSize
            }
            var first = true
            for (i in 0 until n) {
                val prev = (i + n - 1) % n
                val next = (i + 1) % n
                val lp = hypot(pts[i * 2] - pts[prev * 2], pts[i * 2 + 1] - pts[prev * 2 + 1])
                    .coerceAtLeast(0.0001f)
                val ln = hypot(pts[next * 2] - pts[i * 2], pts[next * 2 + 1] - pts[i * 2 + 1])
                    .coerceAtLeast(0.0001f)
                val r = minOf(corners[i] * arrowSize, lp * 0.45f, ln * 0.45f)
                val ax = pts[i * 2] + (pts[prev * 2] - pts[i * 2]) / lp * r
                val ay = pts[i * 2 + 1] + (pts[prev * 2 + 1] - pts[i * 2 + 1]) / lp * r
                val bx = pts[i * 2] + (pts[next * 2] - pts[i * 2]) / ln * r
                val by = pts[i * 2 + 1] + (pts[next * 2 + 1] - pts[i * 2 + 1]) / ln * r
                if (first) {
                    arrow.moveTo(ax, ay)
                    first = false
                } else {
                    arrow.lineTo(ax, ay)
                }
                arrow.quadTo(pts[i * 2], pts[i * 2 + 1], bx, by)
            }
            arrow.close()
        }
    }
}
