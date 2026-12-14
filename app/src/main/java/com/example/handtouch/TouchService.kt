package com.example.handtouch

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.Rect
import android.os.Handler
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView

/**
 * 화면을 대신 만지는 접근성 서비스.
 *  - 기본 원형 도트 커서 오버레이 (평소 노란 원, 누를 때 빨간 원)
 *  - 탭·길게 누르기·스와이프·스크롤 (제스처가 안 되면 노드 클릭으로 한 번 더 시도)
 *  - 자비스가 쓰는 화면 읽기 / 글자 입력 / 노드 찾기
 */
class TouchService : AccessibilityService() {
    companion object {
        private const val TAG = "TouchService"
        @Volatile var instance: TouchService? = null
    }

    private val wm by lazy { getSystemService(Context.WINDOW_SERVICE) as WindowManager }
    private var chara: WebView? = null

    private fun params() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT
    ).apply {
        fitInsetsTypes = 0
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }

    fun screen(): Rect = wm.maximumWindowMetrics.bounds

    // ── 커서 (기본 원형 도트) ────────────────────────────────────────────────
    // v7 의 블래키 얼굴 비트맵 커서를 걷어내고, 화면을 가리지 않는 원래 도트로 돌린다.
    private var dots: View? = null
    private val dotTarget = arrayOfNulls<PointF>(2)
    private val dotShown = arrayOfNulls<PointF>(2)
    private val dotDown = BooleanArray(2)
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun cursor(i: Int, p: PointF?, pressed: Boolean) {
        if (i !in 0..1) return
        dotTarget[i] = p
        dotDown[i] = p != null && pressed
        if (p == null) {
            dotShown[i] = null
            dotDown[i] = false
        } else if (dotShown[i] == null) {
            dotShown[i] = PointF(p.x, p.y)
        }
        val v = dots ?: createDots() ?: return
        v.invalidate()
    }

    /** 원형 도트만 그리는 투명 오버레이. 손가락 두 개까지 따로 그린다. */
    private fun createDots(): View? {
        val v = object : View(this) {
            override fun onDraw(c: Canvas) {
                var moving = false
                for (k in 0..1) {
                    val t = dotTarget[k] ?: continue
                    val s = dotShown[k] ?: PointF(t.x, t.y).also { dotShown[k] = it }
                    // 화면 주사율에 맞춰 부드럽게 따라간다
                    s.x += (t.x - s.x) * 0.6f
                    s.y += (t.y - s.y) * 0.6f
                    if (kotlin.math.abs(t.x - s.x) + kotlin.math.abs(t.y - s.y) > 0.5f) moving = true
                    val down = dotDown[k]
                    dotPaint.color = if (down) Color.argb(230, 255, 70, 70) else Color.argb(200, 230, 240, 10)
                    // v9: 화면을 가리지 않게 조금 더 단정하게 (평소 20px, 누를 때 14px)
                    c.drawCircle(s.x, s.y, if (down) 14f else 20f, dotPaint)
                }
                if (moving) postInvalidateOnAnimation()
            }
        }
        return try {
            wm.addView(v, params())
            dots = v
            v
        } catch (t: Throwable) {
            Log.w(TAG, "커서를 띄우지 못했습니다", t)
            null
        }
    }

    fun hideDots() {
        dots?.let { view -> runCatching { wm.removeView(view) }.onFailure { Log.w(TAG, "커서를 지우지 못했습니다", it) } }
        dots = null
        dotTarget.fill(null)
        dotShown.fill(null)
        dotDown.fill(false)
    }

    // ── 캐릭터 오버레이 ─────────────────────────────────────────────────────
    // v9: 다른 앱 위에 떠 있는 캐릭터 창은 보통 띄우지 않는다(화면을 가리지 않게).
    // 지금은 앱 화면(MainActivity)의 clock.html 이 캐릭터를 맡고, 이 함수는 예비로 남겨 둔다.
    fun showChar(mode: String) {
        hideChar()
        val wv = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            loadUrl("file:///android_asset/clock.html#$mode")
        }
        try {
            wm.addView(wv, params())
            chara = wv
        } catch (t: Throwable) {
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

    /** 떠 있는 캐릭터 화면에 자바스크립트를 보낸다 (이름 표시 등). */
    fun charJs(js: String) {
        runCatching { chara?.evaluateJavascript(js, null) }
    }

    fun capture() {
        hideDots()
        Handler(mainLooper).postDelayed({ performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT) }, 200)
    }

    // ── 제스처 ──────────────────────────────────────────────────────────────
    private fun clamp(p: PointF): PointF {
        val s = screen()
        return PointF(p.x.coerceIn(2f, s.width() - 2f), p.y.coerceIn(2f, s.height() - 2f))
    }

    /** 여러 획을 한 번에. 좌표는 화면 안으로 잘라 넣는다. */
    fun gesture(strokes: List<Pair<PointF, PointF>>, ms: Long) {
        if (strokes.isEmpty()) return
        val b = GestureDescription.Builder()
        var any = false
        for ((from, to) in strokes) {
            val f = clamp(from)
            val t = clamp(to)
            if (!f.x.isFinite() || !f.y.isFinite() || !t.x.isFinite() || !t.y.isFinite()) continue
            val path = Path().apply {
                moveTo(f.x, f.y)
                if (f.x != t.x || f.y != t.y) lineTo(t.x, t.y)
            }
            b.addStroke(GestureDescription.StrokeDescription(path, 0, ms.coerceIn(1L, 2000L)))
            any = true
        }
        if (!any) return
        if (!runCatching { dispatchGesture(b.build(), null, null) }.getOrDefault(false)) {
            Log.w(TAG, "제스처를 보내지 못했습니다 (${strokes.size}획)")
        }
    }

    /**
     * 탭. 0 길이 패스는 안드로이드가 클릭으로 받아 주지 않으므로 반드시 아주 짧은 선을 하나 넣는다.
     * (예전에는 moveTo 만 넣어서 탭이 통째로 씹혔다 — 까딱 클릭이 안 되던 원인)
     * dispatchGesture 가 거부·취소되면 그 자리의 버튼 노드를 찾아 ACTION_CLICK 으로 한 번 더 시도한다.
     */
    fun click(x: Float, y: Float) {
        val p = clamp(PointF(x, y))
        val path = Path().apply {
            moveTo(p.x, p.y)
            lineTo(p.x + 0.5f, p.y + 0.5f)
        }
        var sent = false
        try {
            sent = dispatchGesture(
                GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path, 0, 55)).build(),
                object : GestureResultCallback() {
                    override fun onCancelled(gestureDescription: GestureDescription) {
                        Log.w(TAG, "탭이 취소되어 노드 클릭으로 다시 시도합니다")
                        nodeClick(p.x, p.y)
                    }
                },
                null
            )
        } catch (t: Throwable) {
            Log.w(TAG, "탭을 보내지 못했습니다", t)
        }
        if (!sent) nodeClick(p.x, p.y)
    }

    fun longPress(x: Float, y: Float) {
        val p = clamp(PointF(x, y))
        val path = Path().apply {
            moveTo(p.x, p.y)
            lineTo(p.x + 0.5f, p.y + 0.5f)
        }
        val sent = runCatching {
            dispatchGesture(
                GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path, 0, 650)).build(),
                object : GestureResultCallback() {
                    override fun onCancelled(gestureDescription: GestureDescription) {
                        Log.w(TAG, "길게 누르기가 취소되어 노드 클릭으로 다시 시도합니다")
                        nodeClick(p.x, p.y)
                    }
                },
                null
            )
        }.onFailure { Log.w(TAG, "길게 누르기를 보내지 못했습니다", it) }.isSuccess
        if (!sent) nodeClick(p.x, p.y)
    }

    /** 그 좌표에 있는 가장 안쪽의 누를 수 있는 노드를 찾아 대신 눌러 준다. */
    private fun nodeClick(x: Float, y: Float): Boolean {
        val n = nodeAt(x, y) ?: return false
        return runCatching { n.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
    }

    fun nodeAt(x: Float, y: Float): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        var best: AccessibilityNodeInfo? = null
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null) return
            val r = Rect()
            n.getBoundsInScreen(r)
            if (n.isVisibleToUser && r.contains(x.toInt(), y.toInt())) {
                if (n.isClickable) best = n
                for (k in 0 until n.childCount) walk(n.getChild(k))
            }
        }
        walk(root)
        return best
    }

    /**
     * 방향 스크롤. 먼저 스크롤되는 화면(노드)에 직접 스크롤 명령을 보내고,
     * 안 되면 손가락 밀기 제스처로 대신한다.
     */
    fun scrollDir(dir: String) {
        val s = screen()
        if (dir == "up" || dir == "down") {
            val n = scrollable()
            if (n != null) {
                val action = if (dir == "up") AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                if (runCatching { n.performAction(action) }.getOrDefault(false)) return
            }
            val from = PointF(s.width() / 2f, s.height() * if (dir == "up") 0.72f else 0.34f)
            val to = PointF(s.width() / 2f, s.height() * if (dir == "up") 0.44f else 0.64f)
            gesture(listOf(from to to), 220)
        } else {
            val from = PointF(s.width() * if (dir == "left") 0.82f else 0.22f, s.height() * 0.5f)
            val to = PointF(s.width() * if (dir == "left") 0.24f else 0.80f, s.height() * 0.5f)
            gesture(listOf(from to to), 220)
        }
    }

    /** 예전 이름 유지용 */
    fun scroll(up: Boolean) = scrollDir(if (up) "up" else "down")

    private fun scrollable(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        var found: AccessibilityNodeInfo? = null
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || found != null) return
            if (n.isVisibleToUser && n.isScrollable) { found = n; return }
            for (k in 0 until n.childCount) walk(n.getChild(k))
        }
        walk(root)
        return found
    }

    // ── 자비스가 화면을 읽고 입력하는 데 쓰는 기능 ──────────────────────────
    private fun nodes(): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || out.size > 160) return
            if (n.isVisibleToUser && !n.isPassword && (n.text != null || n.contentDescription != null || n.isEditable)) out.add(n)
            for (k in 0 until n.childCount) walk(n.getChild(k))
        }
        walk(rootInActiveWindow)
        return out
    }

    private fun label(n: AccessibilityNodeInfo) =
        (n.text ?: n.contentDescription ?: "입력칸").toString().trim().replace("\n", " ").take(60)

    /** 지금 화면의 글자·역할·좌표를 "글자 [버튼] @x,y" 줄로 돌려준다. */
    fun readScreen(): String {
        val s = screen()
        val sb = StringBuilder("화면 ${s.width()}x${s.height()}\n")
        nodes().take(120).forEach { n ->
            val r = Rect()
            n.getBoundsInScreen(r)
            sb.append(label(n))
            when {
                n.isEditable -> sb.append(" [입력칸]")
                n.isClickable -> sb.append(" [버튼]")
                n.isScrollable -> sb.append(" [스크롤]")
            }
            sb.append(" @").append(r.centerX()).append(',').append(r.centerY()).append('\n')
        }
        return sb.toString().trim()
    }

    // 결제·삭제·전송 같은 버튼은 AI가 누르지 못하게 막는다
    fun risky(x: Float, y: Float): Boolean = nodes().any {
        val r = Rect()
        it.getBoundsInScreen(r)
        r.contains(x.toInt(), y.toInt()) &&
            Regex("결제|구매|송금|이체|삭제|초기화|전송|보내기|구독|해지|Pay|Buy|Delete|Send").containsMatchIn(label(it))
    }

    fun isRiskyText(text: String) =
        Regex("결제|구매|송금|이체|삭제|초기화|전송|보내기|구독|해지|Pay|Buy|Delete|Send").containsMatchIn(text)

    /** 글자로 버튼을 찾아 누른다. 위험한 버튼은 누르지 않는다. */
    fun tapText(text: String): String {
        val want = text.trim()
        if (want.isEmpty()) return "무엇을 누를지 알려 줘"
        val hit = nodes().firstOrNull { label(it).contains(want, true) } ?: return "'$want' 를 화면에서 못 찾음"
        if (isRiskyText(label(hit))) return "'$want' 는 위험한 버튼이라 사용자가 직접 눌러야 함"
        val r = Rect()
        hit.getBoundsInScreen(r)
        if (hit.isClickable && runCatching { hit.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false))
            return "$want 누름"
        click(r.exactCenterX(), r.exactCenterY())
        return "$want 누름"
    }

    /** 지금 초점이 있는 입력칸에 글자를 넣는다. 비밀번호칸은 거부한다. */
    fun type(text: String): Boolean {
        val n = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (n.isPassword) return false
        val b = android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return runCatching { n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b) }.getOrDefault(false)
    }

    /**
     * 입력 뒤 엔터 대신, 화면에 있는 '검색'·'확인'·'완료' 같은 버튼을 찾아 누른다.
     * (접근성 API 로는 키보드 엔터를 직접 보낼 수 없어서 이렇게 처리한다.)
     */
    fun enter(): Boolean {
        val want = Regex("검색|확인|완료|이동|Go|Search|Enter|Done", RegexOption.IGNORE_CASE)
        val hit = nodes().firstOrNull { it.isClickable && want.containsMatchIn(label(it)) } ?: return false
        return runCatching { hit.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
    }

    /** 접근성 서비스 자체를 끄는 화면(설정)을 연다 */
    fun openAccessibilitySettings(): Boolean = runCatching {
        startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    override fun onServiceConnected() { instance = this }

    override fun onUnbind(i: Intent?): Boolean {
        hideDots(); hideChar(); instance = null
        return false
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}

    override fun onInterrupt() {}
}
