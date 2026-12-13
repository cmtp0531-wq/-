package com.example.handtouch

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.util.Log
import android.view.*
import android.view.accessibility.AccessibilityEvent
import android.webkit.WebView

class TouchService : AccessibilityService() {
    companion object {
        private const val TAG = "TouchService"
        @Volatile var instance: TouchService? = null
    }
    private val wm by lazy { getSystemService(Context.WINDOW_SERVICE) as WindowManager }
    private var dots: View? = null
    private var chara: WebView? = null
    private val target = arrayOfNulls<PointF>(2)
    private val shown = arrayOfNulls<PointF>(2)
    private val down = BooleanArray(2)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun params() = WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply {
        fitInsetsTypes = 0
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }

    fun screen(): Rect = wm.maximumWindowMetrics.bounds

    fun cursor(i: Int, p: PointF?, pinch: Boolean) {
        target[i] = p; down[i] = pinch
        if (p == null) shown[i] = null
        val v = dots ?: object : View(this) {
            override fun onDraw(c: Canvas) {
                var moving = false
                for (k in 0..1) {
                    val t = target[k] ?: continue
                    val s = shown[k] ?: PointF(t.x, t.y).also { shown[k] = it }
                    s.x += (t.x - s.x) * 0.45f; s.y += (t.y - s.y) * 0.45f   // 화면 주사율로 부드럽게
                    if (kotlin.math.abs(t.x - s.x) + kotlin.math.abs(t.y - s.y) > 1) moving = true
                    paint.color = if (down[k]) Color.argb(230, 255, 70, 70) else Color.argb(200, 230, 240, 10)
                    c.drawCircle(s.x, s.y, if (down[k]) 20f else 30f, paint)
                }
                if (moving) postInvalidateOnAnimation()
            }
        }.also { dots = it; try { wm.addView(it, params()) } catch (t: Throwable) { Log.w(TAG, "커서를 띄우지 못했습니다", t); dots = null; return } }
        v.invalidate()
    }

    fun hideDots() {
        dots?.let { view -> runCatching { wm.removeView(view) }.onFailure { Log.w(TAG, "커서를 지우지 못했습니다", it) } }
        dots = null; target.fill(null); shown.fill(null)
    }

    fun showChar(mode: String) {
        hideChar()
        val wv = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT); settings.javaScriptEnabled = true
            loadUrl("file:///android_asset/clock.html#$mode")
        }
        try {
            wm.addView(wv, params())
            chara = wv
        } catch (t: Throwable) {
            // 오버레이를 못 올리면 캐릭터만 포기하고 손 조종은 계속한다.
            Log.w(TAG, "캐릭터를 띄우지 못했습니다", t)
            runCatching { wv.destroy() }
            chara = null
        }
    }

    fun hideChar() {
        chara?.let { view ->
            runCatching { wm.removeView(view) }.onFailure { Log.w(TAG, "캐릭터를 지우지 못했습니다", it) }
            runCatching { view.destroy() }
        }
        chara = null
    }

    fun capture() {
        hideDots()
        android.os.Handler(mainLooper).postDelayed({ performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT) }, 200)
    }

    fun gesture(strokes: List<Pair<PointF, PointF>>, ms: Long) {
        val b = GestureDescription.Builder()
        for ((from, to) in strokes) {
            val path = Path().apply {
                moveTo(from.x.coerceAtLeast(1f), from.y.coerceAtLeast(1f))
                if (from != to) lineTo(to.x.coerceAtLeast(1f), to.y.coerceAtLeast(1f))
            }
            b.addStroke(GestureDescription.StrokeDescription(path, 0, ms))
        }
        runCatching { dispatchGesture(b.build(), null, null) }
            .onFailure { Log.w(TAG, "제스처를 보내지 못했습니다", it) }
    }

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(i: Intent?): Boolean { hideDots(); hideChar(); instance = null; return false }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
}
