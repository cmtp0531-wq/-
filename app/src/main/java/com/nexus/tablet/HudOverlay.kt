package com.nexus.tablet

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.os.Handler
import android.os.Looper
import kotlin.math.sin

/**
 * v0.2.2: AI가 화면을 조작하는 동안 다른 앱 위에 뜨는 HUD.
 *
 *  - 화면 가장자리 글로우(실버 → 그레이)가 숨 쉬듯 명멸하고, 테두리를 따라 빛줄기가 돈다. (v0.2.4 회색 톤)
 *  - 상단 중앙에 작은 원형 배지 안의 블래키 얼굴이 눈을 깜박인다.
 *  - v0.2.4: 배지 아래 다크 알약 칩에 "생각 중…" 같은 현재 단계를 적어, 다른 앱 위에서도
 *    지금 AI가 무슨 일을 하는지 바로 보이게 한다.
 *
 * 터치를 가로채지 않도록 FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE 로만 띄운다.
 */
internal class HudOverlay(
    private val service: AccessibilityService,
    /** v0.2.8: 지금 HUD를 띄워도 되는지. NEXUS 앱이 화면에 보일 때는 false라 ChatScreen StatusPill과 겹치지 않는다. */
    private val canShow: () -> Boolean = { true }
) {

    private val density = service.resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    private val view = HudView()
    private val handler = Handler(Looper.getMainLooper())
    private var attached = false
    private var fade: ValueAnimator? = null
    private var wanted = false
    private var statusText = ""

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    fun show() {
        wanted = true
        statusText = ""
        view.setStatus("")
        if (!canShow()) {
            // v0.2.8: 앱이 앞에 떠 있으면 HUD를 띄우지 않는다(알약 이중 겹침 방지).
            hide()
            return
        }
        if (!attached) {
            val manager = wm ?: return
            view.alpha = 0f
            attached = try {
                manager.addView(view, params)
                true
            } catch (e: Exception) {
                false
            }
            if (!attached) return
        }
        view.start()
        fade?.cancel()
        fade = ValueAnimator.ofFloat(view.alpha, 1f).apply {
            duration = 220L
            addUpdateListener { view.alpha = it.animatedValue as Float }
            start()
        }
    }

    /** 배지 아래 칩에 지금 단계를 적는다. 어느 스레드에서 불러도 된다. */
    fun setStatus(text: String) {
        val clean = text.trim()
        if (clean == statusText) return
        statusText = clean
        handler.post { view.setStatus(clean) }
    }

    fun hide() {
        wanted = false
        if (!attached) return
        fade?.cancel()
        fade = ValueAnimator.ofFloat(view.alpha, 0f).apply {
            duration = 260L
            addUpdateListener { view.alpha = it.animatedValue as Float }
            start()
        }
        view.postDelayed({ if (!wanted) detach() }, 320L)
    }

    fun destroy() {
        wanted = false
        fade?.cancel()
        fade = null
        detach()
    }

    private fun detach() {
        view.stop()
        if (attached) {
            runCatching { wm?.removeView(view) }
            attached = false
        }
    }

    // ------------------------------------------------------------------ 뷰

    private inner class HudView : View(service) {

        // v0.2.4 — 시안/인디고/바이올렛 대신 세련된 회색·실버 톤.
        private val silver = 0xFFD1D5DB.toInt()
        private val ash = 0xFF9CA3AF.toInt()
        private val graphite = 0xFF6B7280.toInt()
        private val paper = 0xFFE5E7EB.toInt()

        private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val beamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.8f)
            strokeCap = Paint.Cap.ROUND
        }
        private val badgeGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val badgeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xF20A0C12.toInt()
        }
        private val badgeRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.4f)
            color = Color.argb(150, 0xD1, 0xD5, 0xDB)
        }
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2.0f)
            strokeCap = Paint.Cap.ROUND
            color = paper
        }
        private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            isFilterBitmap = true
            isAntiAlias = true
            isDither = true
        }

        // v0.2.4: 현재 단계를 적는 다크 반투명 알약 칩
        private val chipFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xE6111318.toInt()
        }
        private val chipBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.0f)
            color = 0x999CA3AF.toInt()
        }
        private val chipText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE5E7EB.toInt()
            textSize = 12f * service.resources.displayMetrics.scaledDensity
            isAntiAlias = true
        }
        private val chipRect = RectF()
        private var status = ""
        private val clipPath = Path()

        private val faceRect = RectF()
        private val eyeRect = RectF()
        private val ringRect = RectF()

        private var edgeTop: Shader? = null
        private var edgeBottom: Shader? = null
        private var edgeLeft: Shader? = null
        private var edgeRight: Shader? = null
        private var badgeGlowShader: Shader? = null
        private var sweep: SweepGradient? = null
        private val sweepMatrix = Matrix()

        private var startedAt = 0L
        private var running = false
        private var nextBlink = 0L
        private var blinkAt = 0L
        private var beamDeg = 0f

        // 자산 크기(512x490)에서 눈 위치 — 배지 크기에 맞춰 배율만 곱한다.
        private val eyeOffsets = arrayOf(37f to 244f, 306f to 239f)

        fun start() {
            if (running) return
            running = true
            startedAt = System.currentTimeMillis()
            nextBlink = startedAt + 1200L
            invalidate()
        }

        fun stop() {
            running = false
        }

        /** HUD 칩에 적을 현재 단계. 바뀔 때만 다시 그린다. */
        fun setStatus(text: String) {
            if (text == status) return
            status = text
            postInvalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w <= 0 || h <= 0) return
            val band = dp(58f)
            val wf = w.toFloat()
            val hf = h.toFloat()

            fun vertical(y0: Float, y1: Float, color: Int): Shader = LinearGradient(
                0f, y0, 0f, y1,
                intArrayOf(color, color and 0x00FFFFFF or 0x40000000, Color.TRANSPARENT),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
            )

            fun horizontal(x0: Float, x1: Float, color: Int): Shader = LinearGradient(
                x0, 0f, x1, 0f,
                intArrayOf(color, color and 0x00FFFFFF or 0x40000000, Color.TRANSPARENT),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
            )

            edgeTop = vertical(0f, band, silver)
            edgeBottom = vertical(hf, hf - band, graphite)
            edgeLeft = horizontal(0f, band, silver)
            edgeRight = horizontal(wf, wf - band, ash)

            sweep = SweepGradient(
                wf / 2f, hf / 2f,
                intArrayOf(0x00FFFFFF, 0x00D1D5DB, 0xFFE5E7EB.toInt(), 0xFF9CA3AF.toInt(), 0x006B7280, 0x00FFFFFF),
                floatArrayOf(0f, 0.04f, 0.10f, 0.16f, 0.22f, 1f)
            )
            beamPaint.shader = sweep

            val r = dp(27f)
            val cx = wf / 2f
            val cy = BlackyFace.statusBarHeight(service) + dp(8f) + r
            badgeGlowShader = RadialGradient(
                cx, cy, r * 2.1f,
                intArrayOf(0xFFD1D5DB.toInt(), Color.TRANSPARENT),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val now = System.currentTimeMillis()
            val t = (now - startedAt) / 1000f
            val pulse = 0.55f + 0.45f * sin(t * 1.7f)

            drawEdgeGlow(canvas, w, h, t, pulse)
            drawBadge(canvas, w, now, t, pulse)
            drawStatusChip(canvas, w)

            if (running) postInvalidateOnAnimation()
        }

        // 가장자리 글로우 + 도는 빛줄기
        private fun drawEdgeGlow(canvas: Canvas, w: Float, h: Float, t: Float, pulse: Float) {
            val band = dp(58f)
            val a = (160 * pulse).toInt().coerceIn(24, 210)
            edgePaint.alpha = a

            edgeTop?.let { edgePaint.shader = it; canvas.drawRect(0f, 0f, w, band, edgePaint) }
            edgeBottom?.let { edgePaint.shader = it; canvas.drawRect(0f, h - band, w, h, edgePaint) }
            edgeLeft?.let { edgePaint.shader = it; canvas.drawRect(0f, 0f, band, h, edgePaint) }
            edgeRight?.let { edgePaint.shader = it; canvas.drawRect(w - band, 0f, w, h, edgePaint) }

            beamDeg = (beamDeg + 1.15f) % 360f
            sweep?.let { shader ->
                sweepMatrix.setRotate(beamDeg, w / 2f, h / 2f)
                shader.setLocalMatrix(sweepMatrix)
                beamPaint.alpha = (185 * (0.6f + 0.4f * pulse)).toInt().coerceIn(0, 255)
                val inset = dp(1.2f)
                canvas.drawRoundRect(inset, inset, w - inset, h - inset, dp(20f), dp(20f), beamPaint)
            }
        }

        // 상단 중앙 블래키 배지
        private fun drawBadge(canvas: Canvas, w: Float, now: Long, t: Float, pulse: Float) {
            val base = BlackyFace.base(service) ?: return
            val eyeBitmaps = arrayOf(BlackyFace.eye0(service), BlackyFace.eye1(service))

            val r = dp(27f)
            val cx = w / 2f
            val cy = BlackyFace.statusBarHeight(service) + dp(8f) + r

            badgeGlowShader?.let {
                badgeGlow.shader = it
                badgeGlow.alpha = (96 * pulse).toInt().coerceIn(16, 255)
                canvas.drawCircle(cx, cy, r * 2.1f, badgeGlow)
            }

            canvas.drawCircle(cx, cy, r, badgeFill)

            badgeRing.shader = null
            badgeRing.color = Color.argb((170 * pulse).toInt().coerceIn(70, 255), 0xD1, 0xD5, 0xDB)
            canvas.drawCircle(cx, cy, r, badgeRing)

            // 도는 진행 아크
            ringRect.set(cx - r - dp(3f), cy - r - dp(3f), cx + r + dp(3f), cy + r + dp(3f))
            arcPaint.alpha = (205 * (0.55f + 0.45f * sin(t * 2.4f))).toInt().coerceIn(30, 255)
            canvas.drawArc(ringRect, (t * 190f) % 360f, 96f, false, arcPaint)

            // 얼굴
            val inner = r * 0.86f
            val save = canvas.save()
            clipPath.reset()
            clipPath.addCircle(cx, cy, inner, Path.Direction.CW)
            canvas.clipPath(clipPath)

            val faceW = base.width.toFloat()
            val faceH = base.height.toFloat()
            val scale = (inner * 2.06f) / faceW
            val fw = faceW * scale
            val fh = faceH * scale
            val left = cx - fw / 2f
            val top = cy - fh / 2f + inner * 0.05f
            faceRect.set(left, top, left + fw, top + fh)
            canvas.drawBitmap(base, null, faceRect, facePaint)

            // 눈 깜박임
            var lid = 1f
            if (now >= nextBlink) {
                blinkAt = now
                nextBlink = now + 2200L + (Math.random() * 3600L).toLong()
            }
            val since = now - blinkAt
            if (since in 0..200L) {
                lid = 1f - 0.94f * sin(Math.PI * (since / 200f)).toFloat()
            }
            val lidSafe = lid.coerceIn(0.07f, 1f)

            for (i in 0..1) {
                val bmp = eyeBitmaps[i] ?: continue
                val off = eyeOffsets[i]
                val ex = left + off.first * scale
                val ey = top + off.second * scale
                val ew = bmp.width * scale
                val eh = bmp.height * scale
                val squashed = eh * lidSafe
                eyeRect.set(ex, ey + (eh - squashed), ex + ew, ey + eh)
                canvas.drawBitmap(bmp, null, eyeRect, facePaint)
            }
            canvas.restoreToCount(save)
        }

        // 배지 바로 아래 다크 알약 칩 — 다른 앱 위에서도 지금 단계가 보인다.
        private fun drawStatusChip(canvas: Canvas, w: Float) {
            val label = status
            if (label.isBlank()) return
            val r = dp(27f)
            val cy = BlackyFace.statusBarHeight(service) + dp(8f) + r
            val maxWidth = (w - dp(40f)).coerceAtLeast(dp(120f)).coerceAtMost(dp(360f))
            val h = dp(26f)
            val pad = dp(12f)
            val text = TextUtils.ellipsize(
                label,
                chipText,
                (maxWidth - pad * 2f).coerceAtLeast(dp(40f)),
                TextUtils.TruncateAt.END
            ).toString()
            val tw = chipText.measureText(text)
            val pw = (tw + pad * 2f).coerceAtMost(maxWidth)
            val left = w / 2f - pw / 2f
            val top = cy + r + dp(10f)
            chipRect.set(left, top, left + pw, top + h)
            val radius = h / 2f
            canvas.drawRoundRect(chipRect, radius, radius, chipFill)
            canvas.drawRoundRect(chipRect, radius, radius, chipBorder)
            val fm = chipText.fontMetrics
            val baseline = chipRect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(text, left + pad, baseline, chipText)
        }
    }
}

/** 오버레이용 블래키 얼굴 파츠. 자산에서 한 번만 읽는다. */
internal object BlackyFace {
    private var baseBmp: Bitmap? = null
    private var eye0Bmp: Bitmap? = null
    private var eye1Bmp: Bitmap? = null
    private var loaded = false

    private fun load(service: AccessibilityService) {
        if (loaded) return
        loaded = true
        baseBmp = decode(service, "blacky/badge_base.png")
        eye0Bmp = decode(service, "blacky/badge_eye0.png")
        eye1Bmp = decode(service, "blacky/badge_eye1.png")
    }

    private fun decode(service: AccessibilityService, path: String): Bitmap? = try {
        service.assets.open(path).use { BitmapFactory.decodeStream(it) }
    } catch (e: Exception) {
        null
    }

    fun base(service: AccessibilityService): Bitmap? {
        load(service)
        return baseBmp
    }

    fun eye0(service: AccessibilityService): Bitmap? {
        load(service)
        return eye0Bmp
    }

    fun eye1(service: AccessibilityService): Bitmap? {
        load(service)
        return eye1Bmp
    }

    fun statusBarHeight(service: AccessibilityService): Float {
        val id = service.resources.getIdentifier("status_bar_height", "dimen", "android")
        val px = if (id > 0) {
            runCatching { service.resources.getDimensionPixelSize(id) }.getOrDefault(0)
        } else 0
        val density = service.resources.displayMetrics.density
        return if (px > 0) px.toFloat() else 24f * density
    }
}
