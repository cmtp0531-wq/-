package com.nexus.tablet

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

/**
 * v0.2.0: Termux + ADB 브리지 대신 앱 자체 접근성 서비스로 화면을 읽고 조작한다.
 * v0.2.2: 조작 지점을 화면에 커서로 보여 주고, 행동 결과에 최신 화면을 함께 실어 보낸다.
 *         앱 이름 찾기를 런처 목록 + 별칭 + 초성으로 넓히고, 유튜브 검색을 인텐트로 바로 연다.
 * 사용자가 Android 설정에서 직접 켠 경우에만 동작하며, 모든 동작은 사용자가 요청한 작업의
 * 도구 호출(functionCall)로만 일어난다.
 */
class NexusAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: NexusAccessibilityService? = null
            private set

        /**
         * v0.2.8: NEXUS AI 앱 자체가 화면에 떠 있는지. 앱이 앞에 있을 때는 HUD 오버레이를 숨겨
         * ChatScreen의 상태 알약(StatusPill)과 이중으로 겹치지 않게 한다.
         * HUD는 다른 앱 위로 넘어졌을 때만 표시한다.
         */
        @Volatile
        var appInForeground: Boolean = false

        // v0.2.8: 화면 JSON 다이어트 — 라벨 80자 → 48자, 깊이 60
        // v0.2.9: 2패스 수집 — 조작 노드 45개를 먼저, 남는 자리에 일반 텍스트 15개 (총 60개)
        private const val MAX_ACTION_ITEMS = 45
        private const val MAX_TEXT_ITEMS = 15
        private const val MAX_ITEMS = MAX_ACTION_ITEMS + MAX_TEXT_ITEMS
        private const val MAX_DEPTH = 60
        private const val MAX_LABEL = 48

        // v0.2.9: steps 배치 최대 개수·간격, 화면 캡처 긴 변·JPEG 품질
        private const val MAX_STEPS = 5
        private const val STEP_GAP = 220L
        private const val MAX_SHOT_SIDE = 960
        private const val JPEG_QUALITY = 65
        private const val QUERY_ALL = "android.permission.QUERY_ALL_PACKAGES"

        /** 행동 뒤 UI가 바뀔 시간. 이만큼 기다린 다음 최신 화면을 결과에 붙인다. (v0.2.4: 절반 이상 단축) */
        private val ACTION_WAIT = mapOf(
            "open_app" to 550L,
            "open_url" to 1000L,
            "tap" to 220L,
            "tap_id" to 220L,
            "tap_text" to 220L,
            "swipe" to 260L,
            "scroll" to 260L,
            "key" to 220L,
            "type" to 180L,
            "play_youtube" to 850L
        )

        private val CHOSUNG = arrayOf(
            "ㄱ", "ㄲ", "ㄴ", "ㄷ", "ㄸ", "ㄹ", "ㅁ", "ㅂ", "ㅃ", "ㅅ",
            "ㅆ", "ㅇ", "ㅈ", "ㅉ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ"
        )

        /** 줄임말·별칭 → 앱 라벨/패키지 후보. 띄어쓰기는 모두 제거한 소문자로 적는다. */
        private val APP_ALIASES: Map<String, List<String>> = mapOf(
            "카톡" to listOf("카카오톡", "kakaotalk", "com.kakao.talk"),
            "카카오톡" to listOf("카카오톡", "kakaotalk", "com.kakao.talk"),
            "인스타" to listOf("인스타그램", "instagram", "com.instagram.android"),
            "인스타그램" to listOf("instagram", "인스타그램", "com.instagram.android"),
            "페북" to listOf("페이스북", "facebook", "com.facebook.katana"),
            "페메" to listOf("messenger", "메신저"),
            "멜론" to listOf("melon", "멜론"),
            "윱" to listOf("유튜브", "youtube", "com.google.android.youtube"),
            "유튭" to listOf("유튜브", "youtube", "com.google.android.youtube"),
            "유튜브" to listOf("유튜브", "youtube", "com.google.android.youtube"),
            "유튜브뮤직" to listOf("youtubemusic", "유튜브뮤직", "com.google.android.apps.youtube.music"),
            "크롬" to listOf("chrome", "크롬", "com.android.chrome"),
            "설정" to listOf("설정", "settings", "com.android.settings"),
            "넷플" to listOf("netflix", "넷플릭스"),
            "넷플릭스" to listOf("netflix", "넷플릭스"),
            "스포티" to listOf("spotify", "스포티파이"),
            "스포티파이" to listOf("spotify", "스포티파이"),
            "티빙" to listOf("tving", "티빙"),
            "웨이브" to listOf("wavve", "웨이브"),
            "쿠팡" to listOf("쿠팡", "coupang"),
            "배민" to listOf("배달의민족", "배민", "baemin"),
            "배달" to listOf("배달의민족", "배민", "baemin"),
            "지도" to listOf("지도", "maps", "com.google.android.apps.maps"),
            "네이버지도" to listOf("네이버지도", "navermap"),
            "지메일" to listOf("gmail", "지메일", "com.google.android.gm"),
            "메일" to listOf("gmail", "지메일"),
            "플스" to listOf("play스토어", "플레이스토어", "vending"),
            "플레이스토어" to listOf("play스토어", "플레이스토어", "vending"),
            "계산기" to listOf("계산기", "calculator"),
            "시계" to listOf("시계", "clock", "deskclock"),
            "알람" to listOf("시계", "clock", "deskclock"),
            "전화" to listOf("전화", "phone", "dialer"),
            "메시지" to listOf("메시지", "messages"),
            "문자" to listOf("메시지", "messages"),
            "카메라" to listOf("카메라", "camera"),
            "갤러리" to listOf("갤러리", "photos", "gallery"),
            "사진" to listOf("갤러리", "photos", "gallery"),
            "디스코드" to listOf("discord", "디스코드"),
            "텔레그램" to listOf("telegram", "텔레그램"),
            "당근" to listOf("당근마켓", "karrot"),
            "토스" to listOf("toss", "토스"),
            "챗지피티" to listOf("chatgpt", "챗지피티"),
            "지피티" to listOf("chatgpt"),
            "제미나이" to listOf("gemini", "제미나이"),
            "클로드" to listOf("claude", "클로드"),
            "줌" to listOf("zoom", "줌"),
        )
    }

    private var cursor: CursorOverlay? = null
    private var hud: HudOverlay? = null

    /** v0.2.12: tap_id가 쓰는 화면 항목 캐시(1번부터 순서대로). 화면을 읽을 때마다 통째로 새로 채운다. */
    class ScreenTarget(val rect: Rect, val label: String)

    @Volatile
    private var tapTargets: Map<Int, ScreenTarget> = emptyMap()

    /** v0.2.8: 에이전트가 지금 작업 중인지. 앱이 앞에 있으면 HUD 대신 ChatScreen 알약만 보인다. */
    private var agentBusy = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        cursor = CursorOverlay(this)
        // v0.2.8: NEXUS 앱이 화면에 보이는 동안에는 HUD를 띄우지 않는다.
        hud = HudOverlay(this) { !appInForeground }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        releaseOverlays()
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        releaseOverlays()
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun releaseOverlays() {
        runCatching { cursor?.destroy() }
        runCatching { hud?.destroy() }
        cursor = null
        hud = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    // ---------------------------------------------------------------- 읽기

    /**
     * v0.2.12: 현재 화면의 조작 가능/글자 있는 노드를 {id, t, click, edit, scroll} 목록(최대 60개)으로 돌려준다.
     * 좌표(x,y)는 싣지 않고 id만 준다. 누를 때는 tapById(id)가 이때 캐시해 둔 Rect로 정확히 누른다.
     */
    fun readScreenJson(): JSONObject {
        val root = rootInActiveWindow
            ?: return JSONObject().put("error", "화면을 읽지 못했어. 지금 앱이 화면 읽기를 막고 있을 수 있어.")
        val items = collectScreen(root)
        val dm = resources.displayMetrics
        cursor?.blink()
        return JSONObject()
            .put("ok", true)
            .put("screen", JSONObject().put("w", dm.widthPixels).put("h", dm.heightPixels))
            .put("items", items)
    }

    /** device_action 결과에 실어 보낼 최신 화면 요약(크기 + 항목 + 지금 앱). */
    fun snapshot(): JSONObject {
        val full = readScreenJson()
        if (full.has("error")) return JSONObject().put("error", full.optString("error"))
        val out = JSONObject()
        out.put("size", full.optJSONObject("screen"))
        full.optJSONArray("items")?.let { out.put("items", it) }
        return out
    }

    // ---------------------------------------------------------------- 화면 캡처 (v0.2.9)

    /**
     * 하이브리드 look_screen: 아이콘·썸네일처럼 글자만으로 알 수 없을 때만 AI가 부른다.
     * 서비스 설정의 canTakeScreenshot 덕분에 API 30+에서는 추가 팝업 없이 찍는다.
     * 반환은 긴 변 960px · JPEG quality 65의 Base64. 미지원·실패면 null(글자 모드로 계속).
     */
    suspend fun captureScreenJpegBase64(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            val shot = withContext(Dispatchers.Main) { takeScreenshotOrNull() } ?: return null
            withContext(Dispatchers.Default) { screenshotToJpegBase64(shot) }
        } catch (e: Exception) {
            null
        }
    }

    // API 30 미만은 captureScreenJpegBase64에서 먼저 걸러낸다(런타임 가드).
    private suspend fun takeScreenshotOrNull(): AccessibilityService.ScreenshotResult? =
        suspendCancellableCoroutine { cont ->
            try {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                            if (cont.isActive) cont.resume(screenshot)
                        }

                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            } catch (e: Exception) {
                if (cont.isActive) cont.resume(null)
            }
        }

    /** HardwareBuffer → 소프트웨어 비트맵 → 긴 변 960px 축소 → JPEG 65 → Base64. 리소스는 항상 해제한다. */
    private fun screenshotToJpegBase64(shot: AccessibilityService.ScreenshotResult): String? {
        val buffer: HardwareBuffer = shot.hardwareBuffer
        var wrapped: Bitmap? = null
        var soft: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            wrapped = Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace)
            soft = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
            var target: Bitmap = soft ?: return null
            val longSide = maxOf(target.width, target.height)
            if (longSide > MAX_SHOT_SIDE) {
                val scale = MAX_SHOT_SIDE.toFloat() / longSide.toFloat()
                val w = (target.width * scale).toInt().coerceAtLeast(1)
                val h = (target.height * scale).toInt().coerceAtLeast(1)
                val small = Bitmap.createScaledBitmap(target, w, h, true)
                scaled = small
                target = small
            }
            val bytes = ByteArrayOutputStream()
            target.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, bytes)
            Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { scaled?.recycle() }
            runCatching { soft?.recycle() }
            runCatching { wrapped?.recycle() }
            runCatching { buffer.close() }
        }
    }

    /**
     * v0.2.5 화면 덤프 경량화:
     *  - 텍스트/설명도 없고 클릭도 안 되는 빈 컨테이너는 싣지 않는다.
     *  - 화면 밖 좌표(bottom <= 0 또는 top >= screenH, 좌우도 밖)와 안 보이는 노드는 버린다.
     *  - 긴 텍스트는 자르고 줄바꿈·연속 공백을 한 칸으로 접는다.
     *  - 같은 글자·좌표의 중복 노드는 한 번만 싣는다.
     * v0.2.8 컨텍스트 다이어트:
     *  - 최대 항목 80 → 35개, 라벨 80 → 48자.
     * v0.2.9 2패스 수집 (상단바·탭이 35개를 다 먹어 본문 버튼이 잘리던 문제):
     *  1차 — isClickable/isEditable/isScrollable 인 조작 노드를 먼저 최대 45개 (라벨이 없으면 자식 글자로 대신)
     *  2차 — 남은 여유로 일반 텍스트 노드를 최대 15개 추가해 총 60개
     */
    private fun collectScreen(root: AccessibilityNodeInfo): JSONArray {
        val out = JSONArray()
        val seen = HashSet<String>()
        val targets = LinkedHashMap<Int, ScreenTarget>()
        collectNodes(root, out, seen, targets, 0, MAX_ACTION_ITEMS, true)
        if (out.length() < MAX_ITEMS) {
            collectNodes(root, out, seen, targets, 0, MAX_ITEMS, false)
        }
        // 이번에 읽은 화면의 id→Rect 캐시로 통째로 교체한다(다른 스레드에서 읽어도 안전).
        tapTargets = targets
        return out
    }

    private fun collectNodes(
        node: AccessibilityNodeInfo?,
        out: JSONArray,
        seen: MutableSet<String>,
        targets: MutableMap<Int, ScreenTarget>,
        depth: Int,
        limit: Int,
        actionablePass: Boolean
    ) {
        if (node == null || out.length() >= limit || depth > MAX_DEPTH) return
        val actionable = node.isClickable || node.isEditable || node.isScrollable
        // 1패스는 조작 노드만, 2패스는 조작이 아닌 글자 노드만 맡는다(중복 방지는 seen이 한다).
        if (actionable == actionablePass) {
            val label = labelOf(node, deep = actionable)
            if (label != null) putItem(node, label, out, seen, targets)
        }
        for (i in 0 until node.childCount) {
            if (out.length() >= limit) return
            collectNodes(node.getChild(i), out, seen, targets, depth + 1, limit, actionablePass)
        }
    }

    /** 노드의 글자. 조작 노드는 자기 글자가 없으면 자식 글자를 모아 라벨로 쓴다(아이콘 버튼). */
    private fun labelOf(node: AccessibilityNodeInfo, deep: Boolean): String? {
        val direct = node.text?.toString()?.takeIf { it.isNotBlank() }
            ?: node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
        val raw = direct ?: if (deep) firstChildText(node, 0) else null
        return raw?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun firstChildText(node: AccessibilityNodeInfo, depth: Int): String? {
        if (depth > 6) return null
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val t = child.text?.toString()?.takeIf { it.isNotBlank() }
                ?: child.contentDescription?.toString()?.takeIf { it.isNotBlank() }
            if (t != null) return t
            firstChildText(child, depth + 1)?.let { return it }
        }
        return null
    }

    /**
     * 화면 안에 보이는 노드만 v0.2.12 다이어트 형식 {id, t, click, edit, scroll}으로 넣는다.
     * id는 1부터 순서대로 매기고, 그 id의 화면 좌표(Rect)는 tapTargets에 차례로 캐시한다.
     * 같은 글자·좌표는 한 번만. 좌표 x/y는 AI에 보내지 않는다(좌표 계산 금지).
     */
    private fun putItem(
        node: AccessibilityNodeInfo,
        label: String,
        out: JSONArray,
        seen: MutableSet<String>,
        targets: MutableMap<Int, ScreenTarget>
    ) {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val dm = resources.displayMetrics
        val onScreen = rect.bottom > 0 && rect.top < dm.heightPixels &&
            rect.right > 0 && rect.left < dm.widthPixels
        if (!onScreen || rect.width() <= 0 || rect.height() <= 0 || !node.isVisibleToUser) return
        val text = label.take(MAX_LABEL)
        val cx = rect.centerX()
        val cy = rect.centerY()
        if (!seen.add("$text|$cx|$cy")) return
        val id = out.length() + 1
        val item = JSONObject().put("id", id).put("t", text)
        if (node.isClickable || node.isEditable) item.put("click", true)
        if (node.isEditable) item.put("edit", true)
        if (node.isScrollable) item.put("scroll", true)
        out.put(item)
        targets[id] = ScreenTarget(Rect(rect), text)
    }

    // ---------------------------------------------------------------- 화면 오버레이

    /**
     * 에이전트가 화면을 조작하는 동안 가장자리 글로우 + 블래키 배지를 띄운다.
     * v0.2.8: NEXUS 앱이 화면에 보일 때는 띄우지 않는다(ChatScreen StatusPill과의 이중 겹침 방지).
     */
    fun setAgentBusy(busy: Boolean) {
        agentBusy = busy
        syncHud()
    }

    /** v0.2.8: 앱 포그라운드·작업 상태가 바뀔 때 HUD 표시를 한 곳에서 결정한다. */
    fun syncHud() {
        if (agentBusy && !appInForeground) hud?.show() else hud?.hide()
    }

    /** HUD 배지 아래 칩에 지금 단계를 적는다(다른 앱 위에서도 보임). */
    fun setHudStatus(text: String) {
        hud?.setStatus(text)
    }

    // ---------------------------------------------------------------- 동작

    /**
     * 좌표 탭. 0길이 패스는 제스처가 취소되므로 lineTo(x+1, y+1)로 길이를 준다.
     * v0.2.4: 커서 애니메이션을 기다리지 않고 곧바로 dispatchGesture — 스트로크 35ms.
     * v0.2.9: 좌표에 있는 가장 안쪽 클릭 가능 노드를 먼저 찾아 ACTION_CLICK으로 누르고,
     *         없거나 거부되면 55ms 탭 제스처로 떨어진다(좌표가 몇 px 틀려도 정확히 눌린다).
     */
    fun tap(x: Int, y: Int): Boolean {
        val (cx, cy) = clamp(x, y)
        cursor?.show(cx, cy)
        val hit = findClickableAt(rootInActiveWindow, cx, cy, 0)
        if (hit != null && hit.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val path = Path().apply {
            moveTo(cx.toFloat(), cy.toFloat())
            lineTo((cx + 1).toFloat(), (cy + 1).toFloat())
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 55L)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    /** (x, y)를 품고 있는 클릭 가능 노드 중 가장 안쪽(깊은) 것. */
    private fun findClickableAt(
        node: AccessibilityNodeInfo?,
        x: Int,
        y: Int,
        depth: Int
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 40) return null
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (!rect.contains(x, y)) return null
        var best: AccessibilityNodeInfo? = null
        for (i in 0 until node.childCount) {
            findClickableAt(node.getChild(i), x, y, depth + 1)?.let { best = it }
        }
        if (best == null && node.isClickable && node.isVisibleToUser) best = node
        return best
    }

    /**
     * v0.2.12 tap_id: AI가 고른 screen.items의 id 번호를 누른다.
     * collectScreen()이 readScreenJson()/snapshot()마다 새로 채워 둔 id→Rect 캐시에서 찾아
     * 그 중심점의 가장 안쪽 클릭 가능 노드에 ACTION_CLICK을 보내고, 실패하면 제스처 탭으로 떨어진다.
     * 커서를 그 자리에 보여 주고, includeScreen이면 UI가 바뀔 시간만큼 기다린 뒤 최신 screen을 붙여 돌려준다.
     */
    suspend fun tapById(id: Int, includeScreen: Boolean = true): JSONObject {
        val started = SystemClock.elapsedRealtime()
        val target = tapTargets[id]
            ?: return err("화면 항목 id=$id 를 찾지 못했어. 최신 screen.items의 id를 다시 확인해.")
        val cx = target.rect.centerX()
        val cy = target.rect.centerY()
        cursor?.show(cx, cy)
        val hit = findClickableAt(rootInActiveWindow, cx, cy, 0)
        val nodeClicked = hit != null && hit.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val tapped = if (!nodeClicked) tap(cx, cy) else false
        val clicked = nodeClicked || tapped
        val out = JSONObject()
            .put("ok", clicked)
            .put("id", id)
            .put("matched", target.label)
            .put("by", if (nodeClicked) "node_click" else if (tapped) "gesture" else "none")
        if (!clicked) {
            out.put("error", "id=$id '${target.label}'를 눌렀지만 반응이 없어. 최신 screen.items에서 다른 id를 골라 봐.")
        }
        if (!includeScreen) return out
        val wait = ACTION_WAIT["tap_id"] ?: 220L
        val spent = SystemClock.elapsedRealtime() - started
        if (spent < wait) delay(wait - spent)
        out.put("screen", snapshot())
        out.put("waited_ms", wait)
        return out
    }

    /**
     * v0.2.9 tap_text: 화면에서 text 또는 contentDescription이 [target]을 포함(대소문자 무시)하는
     * 노드를 찾아 ACTION_CLICK으로 누르고, 클릭이 거부되면 그 노드 중심을 탭한다.
     * AI가 픽셀 좌표를 잘못 계산해 헛손질하는 경우를 크게 줄인다.
     */
    fun tapText(target: String): JSONObject {
        val needle = target.trim()
        if (needle.isBlank()) return err("tap_text에는 text가 필요해.")
        val root = rootInActiveWindow ?: return err("화면을 읽지 못했어.")
        val lowered = needle.lowercase()
        val exact = ArrayList<Pair<AccessibilityNodeInfo, String>>()
        val partial = ArrayList<Pair<AccessibilityNodeInfo, String>>()
        scanByText(root, lowered, exact, partial, 0)
        val picked = exact.firstOrNull() ?: partial.firstOrNull()
            ?: return err("화면에 '$needle' 글자가 있는 노드가 없어. screen.items에서 다른 글자를 골라 봐.")

        val (node, label) = picked
        var clickable: AccessibilityNodeInfo? = node
        while (clickable != null && !clickable.isClickable) clickable = clickable.parent

        val rect = Rect()
        node.getBoundsInScreen(rect)
        val hasPoint = rect.width() > 0 && rect.height() > 0
        if (hasPoint) cursor?.show(rect.centerX(), rect.centerY())

        val nodeClicked = clickable != null &&
            clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        // 노드 클릭이 거부되거나 클릭 가능한 부모가 없을 때만 중심 좌표로 한 번 더 시도한다.
        val tapped = if (!nodeClicked && hasPoint) tap(rect.centerX(), rect.centerY()) else false

        val out = JSONObject()
            .put("ok", nodeClicked || tapped)
            .put("matched", label)
            .put("by", if (nodeClicked) "node_click" else "gesture")
        if (!nodeClicked && !tapped) {
            out.put("error", "'$label'를 눌렀지만 반응이 없어. 다른 항목을 골라 봐.")
        }
        return out
    }

    /** 글자·설명에 [needle]이 들어 있는 노드를 모은다. 글자가 정확히 같은 노드를 먼저 쓴다. */
    private fun scanByText(
        node: AccessibilityNodeInfo?,
        needle: String,
        exact: MutableList<Pair<AccessibilityNodeInfo, String>>,
        partial: MutableList<Pair<AccessibilityNodeInfo, String>>,
        depth: Int
    ) {
        if (node == null || depth > 40) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val hit = when {
            text.lowercase() == needle || desc.lowercase() == needle -> text.ifBlank { desc }
            text.lowercase().contains(needle) || desc.lowercase().contains(needle) -> text.ifBlank { desc }
            else -> null
        }
        if (hit != null && node.isVisibleToUser) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() > 0 && rect.height() > 0) {
                val label = hit.replace(Regex("\\s+"), " ").take(MAX_LABEL)
                val pair = node to label
                val isExact = text.lowercase() == needle || desc.lowercase() == needle
                if (isExact) exact.add(pair) else partial.add(pair)
            }
        }
        for (i in 0 until node.childCount) {
            scanByText(node.getChild(i), needle, exact, partial, depth + 1)
        }
    }

    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, duration: Long = 300L): Boolean {
        val (sx, sy) = clamp(x1, y1)
        val (ex, ey) = clamp(x2, y2)
        cursor?.moveTo(sx, sy)
        val path = Path().apply {
            moveTo(sx.toFloat(), sy.toFloat())
            lineTo(ex.toFloat(), ey.toFloat())
        }
        if (sx == ex && sy == ey) return false
        val stroke = GestureDescription.StrokeDescription(path, 0L, duration.coerceIn(80L, 3000L))
        val fired = dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        cursor?.moveTo(ex, ey)
        return fired
    }

    /** 화면 크기 기준 스크롤. down/up은 세로, left/right는 가로. */
    fun scroll(direction: String): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels
        val h = dm.heightPixels
        val cx = w / 2
        val cy = h / 2
        return when (direction.lowercase()) {
            "down" -> swipe(cx, (h * 0.72).toInt(), cx, (h * 0.28).toInt(), 350L)
            "up" -> swipe(cx, (h * 0.28).toInt(), cx, (h * 0.72).toInt(), 350L)
            "right" -> swipe((w * 0.75).toInt(), cy, (w * 0.25).toInt(), cy, 350L)
            "left" -> swipe((w * 0.25).toInt(), cy, (w * 0.75).toInt(), cy, 350L)
            else -> false
        }
    }

    /**
     * 포커스된 입력창에 ACTION_SET_TEXT로 바로 넣는다. 실패하면 클립보드 붙여넣기로 재시도(한글 대응).
     * submit이 true면 입력 뒤에 검색/전송(엔터)까지 눌러 준다.
     */
    fun typeText(text: String, submit: Boolean = false): Boolean {
        if (text.isEmpty()) return false
        val target = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?.takeIf { it.isEditable }
            ?: findEditable(rootInActiveWindow)
            ?: return false

        // 어디에 입력하는지 커서로 보여 준다.
        runCatching {
            val rect = Rect()
            target.getBoundsInScreen(rect)
            if (rect.width() > 0 && rect.height() > 0) cursor?.moveTo(rect.centerX(), rect.centerY())
        }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val typed = if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            true
        } else {
            target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            if (clipboard == null) {
                false
            } else {
                clipboard.setPrimaryClip(ClipData.newPlainText("nexus", text))
                target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            }
        }
        if (typed && submit) pressEnter()
        return typed
    }

    private fun findEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) {
            findEditable(node.getChild(i))?.let { return it }
        }
        return null
    }

    fun performKey(name: String): Boolean {
        return when (name.lowercase()) {
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            "enter" -> pressEnter()
            else -> false
        }
    }

    /**
     * 엔터/검색. IME_ENTER → 검색 버튼 클릭 순으로 시도해 "입력만 하고 검색이 안 되는" 경우를 줄인다.
     */
    private fun pressEnter(): Boolean {
        val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findEditable(rootInActiveWindow)
        if (focused != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) {
                return true
            }
        }
        if (clickSearchButton()) return true
        if (focused != null) {
            return focused.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        return false
    }

    /** 화면에서 '검색/Search'라고 적힌 클릭 가능한 노드를 찾아 누른다. */
    private fun clickSearchButton(): Boolean {
        val root = rootInActiveWindow ?: return false
        val words = listOf("검색", "search", "찾기", "돋보기")
        val hit = findByLabel(root, words, 0) ?: return false
        var node: AccessibilityNodeInfo? = hit
        while (node != null) {
            if (node.isClickable) {
                return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            node = node.parent
        }
        return false
    }

    private fun findByLabel(
        node: AccessibilityNodeInfo?,
        words: List<String>,
        depth: Int
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 40) return null
        val label = (node.text?.toString() ?: "") + " " + (node.contentDescription?.toString() ?: "")
        val lowered = label.lowercase()
        if (words.any { lowered.contains(it) }) return node
        for (i in 0 until node.childCount) {
            findByLabel(node.getChild(i), words, depth + 1)?.let { return it }
        }
        return null
    }

    // ---------------------------------------------------------------- 앱 찾기

    private class AppEntry(val pkg: String, val label: String)

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("[\\s·._\\-()\\[\\]]"), "")

    private fun chosung(value: String): String {
        val out = StringBuilder()
        for (ch in value) {
            val code = ch.code
            if (code in 0xAC00..0xD7A3) {
                out.append(CHOSUNG[(code - 0xAC00) / 588])
            } else if (ch.isLetterOrDigit()) {
                out.append(ch.lowercaseChar())
            }
        }
        return out.toString()
    }

    /** 런처에 실제로 보이는 앱 목록(패키지 중복 제거). */
    private fun launcherApps(): List<AppEntry> {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            pm.queryIntentActivities(intent, 0)
        } catch (e: Exception) {
            emptyList()
        }
        val out = LinkedHashMap<String, AppEntry>()
        for (info in resolved) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (out.containsKey(pkg)) continue
            val label = runCatching { info.loadLabel(pm).toString().trim() }
                .getOrNull().orEmpty().ifBlank { pkg }
            out[pkg] = AppEntry(pkg, label)
        }
        return out.values.toList()
    }

    private fun aliasKeys(query: String): List<String> {
        val q = normalize(query)
        val base = APP_ALIASES[q] ?: emptyList()
        val contained = APP_ALIASES.entries
            .filter { q.length >= 2 && (q.contains(it.key) || it.key.contains(q)) }
            .flatMap { it.value }
        return (listOf(q) + base + contained).map { normalize(it) }.filter { it.isNotBlank() }.distinct()
    }

    private fun scoreApp(keys: List<String>, chos: String, app: AppEntry): Int {
        val label = normalize(app.label)
        val pkg = app.pkg.lowercase()
        var best = 0
        for (k in keys) {
            if (k == label) best = maxOf(best, 100)
            else if (k.isNotBlank() && label.startsWith(k) && k.length >= 2) best = maxOf(best, 84)
            else if (k.length >= 2 && label.contains(k)) best = maxOf(best, 70)
            else if (k.length >= 3 && pkg.contains(k)) best = maxOf(best, 52)
        }
        if (chos.length >= 2) {
            val lc = chosung(app.label)
            if (lc == chos) best = maxOf(best, 62)
            else if (lc.contains(chos)) best = maxOf(best, 44)
        }
        return best
    }

    /**
     * 앱 이름으로 실행. strict=true면 라벨/별칭이 정확히 맞을 때(score 100)만 연다.
     * 로컬 직통 경로에서 엉뚱한 앱이 열리지 않도록 쓴다.
     */
    fun openApp(query: String, strict: Boolean = false): JSONObject {
        val raw = query.trim()
        if (raw.isBlank()) return err("앱 이름이나 패키지명이 필요해.")

        // 1) 패키지명을 그대로 준 경우
        if (raw.contains(".")) launch(raw)?.let { if (it.optBoolean("ok")) return it }

        val apps = launcherApps()
        if (apps.isEmpty()) return err("설치된 앱 목록을 읽지 못했어. (권한: $QUERY_ALL)")

        val q = normalize(raw)
        val keys = aliasKeys(raw)
        val chos = chosung(raw)

        var bestScore = 0
        var bestApp: AppEntry? = null
        for (app in apps) {
            val s = scoreApp(keys, chos, app)
            if (s > bestScore) {
                bestScore = s
                bestApp = app
            }
        }
        val threshold = if (strict) 100 else 44
        if (bestApp != null && bestScore >= threshold) {
            val launched = launch(bestApp.pkg)
            if (launched != null && launched.optBoolean("ok")) {
                launched.put("matched", if (bestScore >= 100) "label" else "similar")
                return launched
            }
        }

        // 3) 못 찾았으면 비슷해 보이는 앱 5개를 후보로 같이 준다.
        val candidates = ArrayList<String>()
        for (app in apps) {
            val label = normalize(app.label)
            val similar = label.any { ch -> q.contains(ch) } || chos.any { ch -> chosung(app.label).contains(ch.toString()) }
            if (similar) candidates.add("${app.label} (${app.pkg})")
            if (candidates.size >= 5) break
        }
        if (candidates.isEmpty()) {
            for (app in apps) {
                candidates.add("${app.label} (${app.pkg})")
                if (candidates.size >= 5) break
            }
        }
        val out = err("앱을 찾지 못했어: $raw. 설치된 앱 ${apps.size}개 중 비슷한 후보를 candidates에 넣었어. 다른 이름으로 다시 불러 봐.")
        out.put("candidates", JSONArray(candidates))
        return out
    }

    private fun launch(pkg: String): JSONObject? {
        val pm = packageManager
        var intent = pm.getLaunchIntentForPackage(pkg)
        if (intent == null) {
            val probe = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setPackage(pkg)
            val resolved = runCatching { pm.queryIntentActivities(probe, 0) }.getOrNull().orEmpty()
            val component = resolved.firstOrNull()?.activityInfo?.let {
                ComponentName(it.packageName, it.name)
            }
            if (component != null) {
                intent = Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(component)
            }
        }
        if (intent == null) return null
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            startActivity(intent)
            val label = runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg)
            JSONObject().put("ok", true).put("app", label).put("package", pkg)
        } catch (e: Exception) {
            JSONObject().put("error", "앱 실행 실패: ${e.message ?: pkg}")
        }
    }

    // ---------------------------------------------------------------- 유튜브 첫 영상 찾기 (v0.2.5)

    class TapTarget(val x: Int, val y: Int, val label: String)

    private val VIDEO_AD_WORDS = listOf("광고", "sponsored", "스폰서")
    private val VIDEO_SHORTS_WORDS = listOf("shorts", "숏츠", "숏폼")
    private val VIDEO_DURATION = Regex("(\\d{1,2}:\\d{2})|(\\d+\\s*분\\s*\\d+\\s*초)")

    /**
     * 유튜브 검색 결과 화면에서 광고·Shorts가 아닌 첫 번째 실제 영상 카드의 중심 좌표를 찾는다.
     * 결과가 아직 안 떴으면 null을 돌려준다(호출한 쪽이 200ms 간격으로 다시 훑는다).
     */
    fun findFirstYouTubeVideo(): TapTarget? {
        val root = rootInActiveWindow ?: return null
        val dm = resources.displayMetrics
        val w = dm.widthPixels
        val h = dm.heightPixels
        if (w <= 0 || h <= 0) return null
        val strong = ArrayList<TapTarget>()
        val weak = ArrayList<TapTarget>()
        scanVideoCards(root, w, h, strong, weak, 0)
        return strong.minByOrNull { it.y } ?: weak.minByOrNull { it.y }
    }

    private fun scanVideoCards(
        node: AccessibilityNodeInfo?,
        w: Int,
        h: Int,
        strong: MutableList<TapTarget>,
        weak: MutableList<TapTarget>,
        depth: Int
    ) {
        if (node == null || depth > 40 || strong.size >= 4) return
        val dm = resources.displayMetrics
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.bottom <= 0 || rect.top >= h || rect.right <= 0 || rect.left >= w) return

        val minCardH = (64 * dm.density).toInt().coerceAtLeast(120)
        val cardWidthOk = rect.width() >= (w * 0.62f).toInt()
        val thumbWidthOk = rect.width() >= (w * 0.25f).toInt() && !cardWidthOk
        val heightOk = rect.height() >= minCardH && rect.height() <= (h * 0.45f).toInt()
        val posOk = rect.top >= (h * 0.08f).toInt()

        if (node.isClickable && posOk && heightOk && (cardWidthOk || thumbWidthOk) && node.isVisibleToUser) {
            val own = gatherNodeText(node, 0, StringBuilder())
            var texts = own
            if (!VIDEO_DURATION.containsMatchIn(own) && thumbWidthOk) {
                // 썸네일만 클릭 가능한 구조면 부모 카드의 자식들에서 길이 배지(10:24)를 찾는다.
                val parentText = gatherNodeText(node.parent, 0, StringBuilder())
                if (parentText.isNotBlank()) texts = parentText
            }
            val lowered = texts.lowercase()
            val isAd = VIDEO_AD_WORDS.any { lowered.contains(it) }
            val isShorts = VIDEO_SHORTS_WORDS.any { lowered.contains(it) }
            if (!isAd && !isShorts && texts.isNotBlank()) {
                val label = own.trim().replace(Regex("\\s+"), " ").take(60)
                val target = TapTarget(rect.centerX(), rect.centerY(), label)
                if (VIDEO_DURATION.containsMatchIn(texts)) strong.add(target)
                else if (cardWidthOk) weak.add(target)
            }
            if (cardWidthOk) return  // 카드 전체를 찾았으면 내부 클릭 요소는 건너뛴다.
        }
        for (i in 0 until node.childCount) {
            scanVideoCards(node.getChild(i), w, h, strong, weak, depth + 1)
            if (strong.size >= 4) return
        }
    }

    private fun gatherNodeText(node: AccessibilityNodeInfo?, depth: Int, sb: StringBuilder): String {
        if (node == null || depth > 12 || sb.length > 600) return sb.toString()
        val t = node.text?.toString()
        if (!t.isNullOrBlank()) sb.append(t).append(' ')
        val d = node.contentDescription?.toString()
        if (!d.isNullOrBlank()) sb.append(d).append(' ')
        for (i in 0 until node.childCount) gatherNodeText(node.getChild(i), depth + 1, sb)
        return sb.toString()
    }

    /**
     * 유튜브 앱을 검색 결과 화면으로 바로 연다.
     * 앱 검색 딥링크 → 웹 검색 주소 순으로 시도하고, 실패하면 브라우저로 연다.
     */
    fun openYouTubeSearch(query: String): JSONObject {
        val q = query.trim()
        if (q.isBlank()) return err("검색어가 필요해.")
        val encoded = Uri.encode(q)
        val attempts = ArrayList<Intent>()
        for (pkg in listOf("com.google.android.youtube", "com.google.android.apps.youtube.music")) {
            attempts.add(
                Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube://results?search_query=$encoded"))
                    .setPackage(pkg)
            )
            attempts.add(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.youtube.com/results?search_query=$encoded")
                ).setPackage(pkg)
            )
        }
        attempts.add(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded"))
        )
        for (intent in attempts) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            try {
                startActivity(intent)
                return JSONObject()
                    .put("ok", true)
                    .put("app", "YouTube")
                    .put("query", q)
                    .put("note", "유튜브 검색 결과 화면을 열었어. screen.items에서 첫 번째 영상(제목/썸네일) 항목의 id를 골라 tap_id(id)로 눌러 재생 화면까지 들어간 걸 확인해.")
            } catch (e: Exception) {
                // 다음 방법으로
            }
        }
        return err("유튜브를 열지 못했어. 설치 상태를 확인해.")
    }

    fun openUrl(url: String): JSONObject {
        val raw = url.trim()
        if (raw.isBlank()) return err("주소가 필요해.")
        val full = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
        return try {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(full)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            JSONObject().put("ok", true).put("url", full)
        } catch (e: Exception) {
            err("브라우저를 열지 못했어: ${e.message ?: full}")
        }
    }

    // ---------------------------------------------------------------- 도구 실행

    /**
     * Gemini functionCall(device_action) 한 건을 실행하고 결과 JSON을 돌려준다.
     * ok/실패와 상관없이 UI가 바뀔 시간만큼 기다린 뒤 최신 화면을 "screen"으로 함께 넣는다.
     */
    suspend fun deviceAction(args: JSONObject, includeScreen: Boolean = true): JSONObject {
        // v0.2.9 steps 배치: [{action:'tap_text', text:'검색'}, {action:'type', text:'이무진', submit:true}]처럼
        // 2~5개 동작을 한 번에 받아 순서대로 실행하고 마지막에만 화면을 붙인다.
        val steps = args.optJSONArray("steps")
        if (steps != null && steps.length() > 0) return runSteps(steps, includeScreen)

        val action = args.optString("action").lowercase()
        val started = SystemClock.elapsedRealtime()
        val result = try {
            when (action) {
                // v0.2.12: 화면 항목 id로 누르기 — 좌표 계산 없이 정확하다. 결과에 screen까지 붙여 바로 돌려준다.
                "tap_id" -> {
                    val id = when {
                        args.has("id") -> args.optInt("id", -1)
                        args.has("tap_id") -> args.optInt("tap_id", -1)
                        else -> -1
                    }
                    if (id < 0) return err("tap_id에는 id가 필요해. screen.items의 id를 넣어 줘.")
                    return tapById(id, includeScreen)
                }
                "tap" -> {
                    if (!args.has("x") || !args.has("y")) return err("tap에는 x, y가 필요해.")
                    ok(tap(args.optInt("x"), args.optInt("y")))
                }
                // v0.2.9: 글자로 찾아 누르기 — 좌표 계산보다 정확하다.
                "tap_text" -> tapText(args.optString("text", args.optString("query")))
                "swipe" -> {
                    if (!args.has("x") || !args.has("y") || !args.has("x2") || !args.has("y2")) {
                        return err("swipe에는 x, y, x2, y2가 필요해.")
                    }
                    ok(
                        swipe(
                            args.optInt("x"), args.optInt("y"),
                            args.optInt("x2"), args.optInt("y2"),
                            args.optLong("duration", 300L)
                        )
                    )
                }
                "scroll" -> ok(scroll(args.optString("direction", "down")))
                "type" -> {
                    val submit = args.optBoolean("submit", false)
                    val typed = typeText(args.optString("text"), submit)
                    ok(typed).put("submitted", submit && typed)
                }
                "key" -> ok(performKey(args.optString("name")))
                "open_app" -> openApp(args.optString("app", args.optString("text")))
                "open_url" -> openUrl(args.optString("text", args.optString("url")))
                "play_youtube" -> openYouTubeSearch(args.optString("query", args.optString("text")))
                else -> err("알 수 없는 action: $action")
            }
        } catch (e: Exception) {
            err(e.message ?: "실행 실패")
        }

        if (!includeScreen) return result
        val wait = args.optLong("wait", ACTION_WAIT[action] ?: 250L).coerceIn(0L, 5000L)
        val spent = SystemClock.elapsedRealtime() - started
        if (spent < wait) delay(wait - spent)
        result.put("screen", snapshot())
        result.put("waited_ms", wait)
        return result
    }

    /**
     * v0.2.9 steps 배치 실행. 최대 5개, 각 동작 사이 220ms 간격.
     * 중간 동작에는 화면을 붙이지 않고(includeScreen=false) 맨 마지막에 한 번만 붙인다.
     */
    private suspend fun runSteps(steps: JSONArray, includeScreen: Boolean): JSONObject {
        val started = SystemClock.elapsedRealtime()
        val details = JSONArray()
        val count = steps.length().coerceAtMost(MAX_STEPS)
        var done = 0
        var failed = 0
        for (i in 0 until count) {
            val step = steps.optJSONObject(i) ?: continue
            val stepArgs = JSONObject(step.toString())
            stepArgs.remove("steps")
            val stepAction = stepArgs.optString("action").lowercase()
            if (stepAction.isBlank()) {
                details.put(JSONObject().put("index", i).put("error", "action이 없어."))
                failed++
                continue
            }
            val res = deviceAction(stepArgs, includeScreen = false)
            details.put(
                JSONObject().put("index", i).put("action", stepAction).put("result", res)
            )
            done++
            val stepOk = res.optBoolean("ok") && !res.has("error")
            if (!stepOk) failed++
            if (i < count - 1) delay(STEP_GAP)
        }
        val out = JSONObject()
            .put("ok", failed == 0)
            .put("steps_done", done)
            .put("steps", details)
        if (failed > 0) out.put("failed", failed)
        if (!includeScreen) return out
        delay(ACTION_WAIT["tap"] ?: 220L)
        out.put("screen", snapshot())
        out.put("waited_ms", SystemClock.elapsedRealtime() - started)
        return out
    }

    private fun ok(success: Boolean): JSONObject =
        if (success) JSONObject().put("ok", true)
        else JSONObject().put("ok", false)
            .put("error", "동작이 거부됐어. 화면 상태나 입력창 포커스를 확인해.")

    private fun err(message: String): JSONObject = JSONObject().put("error", message)

    private fun clamp(x: Int, y: Int): Pair<Int, Int> {
        val dm = resources.displayMetrics
        val cx = x.coerceIn(0, (dm.widthPixels - 1).coerceAtLeast(0))
        val cy = y.coerceIn(0, (dm.heightPixels - 1).coerceAtLeast(0))
        return cx to cy
    }

}
