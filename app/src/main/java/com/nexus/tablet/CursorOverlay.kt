package com.nexus.tablet

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator

/**
 * v0.2.2: AI가 조작하는 지점을 화면 위에 직접 보여 주는 네온 민트 커서.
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

    /** 좌표에 곧바로 커서를 띄우고 클릭 리플을 한 번 그린다. */
    fun show(x: Int, y: Int) {
        lastX = x
        lastY = y
        curX = x.toFloat()
        curY = y.toFloat()
        attachIfNeeded()
        place(x, y)
        view.ripple(dp(9f), dp(46f))
        scheduleHide(1150L)
    }

    /** 이전 위치에서 대상 좌표로 부드럽게 이동한 뒤 리플을 그린다. */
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
            duration = 240L
            interpolator = DecelerateInterpolator()
            addUpdateListener { animator ->
                val t = animator.animatedValue as Float
                curX = sx + (x - sx) * t
                curY = sy + (y - sy) * t
                place(curX.toInt(), curY.toInt())
            }
            start()
        }
        handler.postDelayed({ view.ripple(dp(9f), dp(46f)) }, 250L)
        scheduleHide(1500L)
    }

    /** 현재 대상 위치에 짧게 다시 표시한다(화면을 읽는 중임을 알린다). */
    fun blink() {
        if (lastX < 0 || lastY < 0) return
        curX = lastX.toFloat()
        curY = lastY.toFloat()
        attachIfNeeded()
        place(lastX, lastY)
        view.ripple(dp(8f), dp(34f))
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

        private val mint = 0xFF5CF2D0.toInt()
        private val cyan = 0xFF3FE0FF.toInt()

        private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xFFFFFFFF.toInt()
        }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2.6f)
            color = mint
        }
        private val ring2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.4f)
            color = cyan
        }
        private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = mint
            strokeCap = Paint.Cap.ROUND
        }
        private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2.0f)
            color = cyan
            strokeCap = Paint.Cap.ROUND
        }

        private var t = 1f
        private var anim: ValueAnimator? = null
        private var inR = dp(9f)
        private var outR = dp(46f)

        init {
            isClickable = false
            isFocusable = false
            setWillNotDraw(false)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            halo.shader = RadialGradient(
                w / 2f, h / 2f, dp(34f),
                intArrayOf(0x805CF2D0.toInt(), 0x335CF2D0, 0x005CF2D0),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        fun ripple(from: Float, to: Float) {
            inR = from
            outR = to
            anim?.cancel()
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 880L
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener { animator ->
                    t = animator.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun stop() {
            anim?.cancel()
            anim = null
            t = 0f
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val fade = when {
                t < 0.07f -> t / 0.07f
                t > 0.88f -> ((1f - t) / 0.12f)
                else -> 1f
            }.coerceIn(0f, 1f)
            val a = (255 * fade).toInt()

            halo.alpha = (150 * fade).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, dp(34f), halo)

            drawRipple(canvas, cx, cy, t, a)
            drawRipple(canvas, cx, cy, t - 0.2f, a)

            core.alpha = a
            canvas.drawCircle(cx, cy, dp(4.4f), core)

            ring.alpha = a
            canvas.drawCircle(cx, cy, inR, ring)

            ring2.alpha = (a * 0.8f).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, inR + dp(4.5f), ring2)

            tick.alpha = (a * 0.95f).toInt().coerceIn(0, 255)
            val len = dp(5.5f)
            val gap = inR + dp(7f)
            canvas.drawLine(cx - gap - len, cy, cx - gap, cy, tick)
            canvas.drawLine(cx + gap, cy, cx + gap + len, cy, tick)
            canvas.drawLine(cx, cy - gap - len, cx, cy - gap, tick)
            canvas.drawLine(cx, cy + gap, cx, cy + gap + len, tick)
        }

        private fun drawRipple(canvas: Canvas, cx: Float, cy: Float, phase: Float, alpha: Int) {
            if (phase <= 0f || phase >= 1f) return
            val radius = inR + (outR - inR) * phase
            ripplePaint.alpha = (alpha * (1f - phase) * 0.9f).toInt().coerceIn(0, 255)
            ripplePaint.strokeWidth = dp(2.4f) * (1f - phase * 0.5f)
            canvas.drawCircle(cx, cy, radius, ripplePaint)
        }
    }
}
