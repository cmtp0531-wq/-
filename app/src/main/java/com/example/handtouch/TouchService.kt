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
                    s.x += (t.x - s.x) * 0.6f; s.y += (t.y - s.y) * 0.6f   // 화면 주사율로 부드럽게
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

    fun scroll(up: Boolean) {
        val s = screen()
        val a = PointF(s.width() / 2f, s.height() * 0.3f); val b = PointF(s.width() / 2f, s.height() * 0.7f)
        gesture(listOf(if (up) a to b else b to a), 250)
    }

    // ── 자비스가 화면을 읽고 입력하는 데 쓰는 기능 ──────────────────────────────
    private fun nodes(): List<android.view.accessibility.AccessibilityNodeInfo> {
        val out = ArrayList<android.view.accessibility.AccessibilityNodeInfo>()
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?) {
            if (n == null || out.size > 150) return
            if (n.isVisibleToUser && !n.isPassword && (n.text != null || n.contentDescription != null || n.isEditable)) out.add(n)
            for (k in 0 until n.childCount) walk(n.getChild(k))
        }
        walk(rootInActiveWindow)
        return out
    }

    private fun label(n: android.view.accessibility.AccessibilityNodeInfo) =
        (n.text ?: n.contentDescription ?: "입력칸").toString().take(60)

    /** 지금 화면의 글자와 좌표를 "글자 @x,y" 줄로 돌려준다. */
    fun readScreen() = nodes().joinToString("\n") { val r = Rect(); it.getBoundsInScreen(r); "${label(it)} @${r.centerX()},${r.centerY()}" }

    // 결제·삭제·전송 같은 버튼은 AI가 누르지 못하게 막는다
    fun risky(x: Float, y: Float) = nodes().any {
        val r = Rect(); it.getBoundsInScreen(r)
        r.contains(x.toInt(), y.toInt()) && Regex("결제|구매|송금|이체|삭제|초기화|전송|보내기|Pay|Buy|Delete|Send").containsMatchIn(label(it))
    }

    /** 지금 초점이 있는 입력칸에 글자를 넣는다. 비밀번호칸은 거부한다. */
    fun type(text: String): Boolean {
        val n = rootInActiveWindow?.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (n.isPassword) return false
        val b = android.os.Bundle().apply { putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    }

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(i: Intent?): Boolean { hideDots(); hideChar(); instance = null; return false }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
}
