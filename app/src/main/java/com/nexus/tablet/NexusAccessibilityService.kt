package com.nexus.tablet

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject

/**
 * v0.2.0: Termux + ADB 브리지 대신 앱 자체 접근성 서비스로 화면을 읽고 조작한다.
 * 사용자가 Android 설정에서 직접 켠 경우에만 동작하며, 모든 동작은 사용자가 요청한 작업의
 * 도구 호출(functionCall)로만 일어난다.
 */
class NexusAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: NexusAccessibilityService? = null
            private set

        private const val MAX_ITEMS = 80
        private const val MAX_DEPTH = 60

        // 블래키 브리지의 앱 이름 표를 그대로 옮겨 라벨 검색이 빗나갈 때 먼저 시도한다.
        private val APP_HINTS = linkedMapOf(
            "유튜브" to "com.google.android.youtube",
            "유튜브 뮤직" to "com.google.android.apps.youtube.music",
            "크롬" to "com.android.chrome",
            "카카오톡" to "com.kakao.talk",
            "설정" to "com.android.settings",
            "네이버" to "com.nhn.android.search",
            "지도" to "com.google.android.apps.maps",
            "지메일" to "com.google.android.gm",
            "플레이스토어" to "com.android.vending",
            "계산기" to "com.google.android.calculator",
            "시계" to "com.google.android.deskclock",
            "전화" to "com.google.android.dialer",
            "메시지" to "com.google.android.apps.messaging",
            "인스타그램" to "com.instagram.android"
        )
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    // ---------------------------------------------------------------- 읽기

    /** 현재 화면의 클릭 가능/글자 있는 노드를 {t, x, y, tap} 목록(최대 80개)으로 돌려준다. */
    fun readScreenJson(): JSONObject {
        val root = rootInActiveWindow
            ?: return JSONObject().put("error", "화면을 읽지 못했어. 지금 앱이 화면 읽기를 막고 있을 수 있어.")
        val items = JSONArray()
        collect(root, items, 0)
        val dm = resources.displayMetrics
        return JSONObject()
            .put("ok", true)
            .put("screen", JSONObject().put("w", dm.widthPixels).put("h", dm.heightPixels))
            .put("items", items)
    }

    private fun collect(node: AccessibilityNodeInfo?, out: JSONArray, depth: Int) {
        if (node == null || out.length() >= MAX_ITEMS || depth > MAX_DEPTH) return
        val text = node.text?.toString()?.trim()?.takeIf { it.isNotBlank() }
            ?: node.contentDescription?.toString()?.trim()?.takeIf { it.isNotBlank() }
        val tap = node.isClickable
        if (text != null || tap) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() > 0 && rect.height() > 0) {
                val label = text ?: node.viewIdResourceName?.substringAfterLast('/') ?: ""
                out.put(
                    JSONObject()
                        .put("t", label.take(80))
                        .put("x", rect.centerX())
                        .put("y", rect.centerY())
                        .put("tap", tap)
                )
            }
        }
        for (i in 0 until node.childCount) {
            if (out.length() >= MAX_ITEMS) return
            collect(node.getChild(i), out, depth + 1)
        }
    }

    // ---------------------------------------------------------------- 동작

    /** 좌표 탭. 0길이 패스는 제스처가 취소되므로 lineTo(x+1, y+1)로 길이를 준다. */
    fun tap(x: Int, y: Int): Boolean {
        val (cx, cy) = clamp(x, y)
        val path = Path().apply {
            moveTo(cx.toFloat(), cy.toFloat())
            lineTo((cx + 1).toFloat(), (cy + 1).toFloat())
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, duration: Long = 300L): Boolean {
        val (sx, sy) = clamp(x1, y1)
        val (ex, ey) = clamp(x2, y2)
        val path = Path().apply {
            moveTo(sx.toFloat(), sy.toFloat())
            lineTo(ex.toFloat(), ey.toFloat())
        }
        if (sx == ex && sy == ey) return false
        val stroke = GestureDescription.StrokeDescription(path, 0L, duration.coerceIn(80L, 3000L))
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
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

    /** 포커스된 입력창에 ACTION_SET_TEXT로 바로 넣는다. 실패하면 클립보드 붙여넣기로 재시도(한글 대응). */
    fun typeText(text: String): Boolean {
        if (text.isEmpty()) return false
        val target = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?.takeIf { it.isEditable }
            ?: findEditable(rootInActiveWindow)
            ?: return false

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true

        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("nexus", text))
        return target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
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

    private fun pressEnter(): Boolean {
        val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findEditable(rootInActiveWindow)
            ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun openApp(query: String): JSONObject {
        val q = query.trim()
        if (q.isBlank()) return JSONObject().put("error", "앱 이름이나 패키지명이 필요해.")

        val pm = packageManager

        val hinted = APP_HINTS[q]
            ?: APP_HINTS.entries.firstOrNull { q.contains(it.key) || it.key.contains(q) }?.value
        if (hinted != null) launch(hinted)?.let { return it }

        if (q.contains(".")) launch(q)?.let { return it }

        val apps = try {
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
        } catch (e: Exception) {
            emptyList()
        }
        val byLabel: (Boolean) -> String? = { exact ->
            apps.firstOrNull {
                val label = runCatching { pm.getApplicationLabel(it).toString() }.getOrDefault("")
                if (exact) label.equals(q, ignoreCase = true)
                else label.contains(q, ignoreCase = true)
            }?.packageName
        }
        val pkg = byLabel(true)
            ?: byLabel(false)
            ?: apps.firstOrNull { it.packageName.contains(q, ignoreCase = true) }?.packageName
            ?: return JSONObject().put("error", "앱을 찾지 못했어: $q")

        return launch(pkg) ?: JSONObject().put("error", "이 앱은 실행할 수 없어: $pkg")
    }

    private fun launch(pkg: String): JSONObject? {
        val pm = packageManager
        val intent = pm.getLaunchIntentForPackage(pkg) ?: return null
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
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

    fun openUrl(url: String): JSONObject {
        val raw = url.trim()
        if (raw.isBlank()) return JSONObject().put("error", "주소가 필요해.")
        val full = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
        return try {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(full)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            JSONObject().put("ok", true).put("url", full)
        } catch (e: Exception) {
            JSONObject().put("error", "브라우저를 열지 못했어: ${e.message ?: full}")
        }
    }

    /** Gemini functionCall(device_action) 한 건을 실행하고 결과 JSON을 돌려준다. */
    fun deviceAction(args: JSONObject): JSONObject {
        val action = args.optString("action").lowercase()
        return try {
            when (action) {
                "tap" -> {
                    if (!args.has("x") || !args.has("y")) return err("tap에는 x, y가 필요해.")
                    ok(tap(args.optInt("x"), args.optInt("y")))
                }
                "swipe" -> {
                    if (!args.has("x") || !args.has("y") || !args.has("x2") || !args.has("y2")) {
                        return err("swipe에는 x, y, x2, y2가 필요해.")
                    }
                    ok(swipe(args.optInt("x"), args.optInt("y"), args.optInt("x2"), args.optInt("y2")))
                }
                "scroll" -> ok(scroll(args.optString("direction", "down")))
                "type" -> ok(typeText(args.optString("text")))
                "key" -> ok(performKey(args.optString("name")))
                "open_app" -> openApp(args.optString("app"))
                "open_url" -> openUrl(args.optString("text"))
                else -> err("알 수 없는 action: $action")
            }
        } catch (e: Exception) {
            err(e.message ?: "실행 실패")
        }
    }

    private fun ok(success: Boolean): JSONObject =
        if (success) JSONObject().put("ok", true) else JSONObject().put("ok", false).put("error", "동작이 거부됐어. 화면 상태나 입력창 포커스를 확인해.")

    private fun err(message: String): JSONObject = JSONObject().put("error", message)

    private fun clamp(x: Int, y: Int): Pair<Int, Int> {
        val dm = resources.displayMetrics
        val cx = x.coerceIn(0, (dm.widthPixels - 1).coerceAtLeast(0))
        val cy = y.coerceIn(0, (dm.heightPixels - 1).coerceAtLeast(0))
        return cx to cy
    }
}
