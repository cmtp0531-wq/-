package com.example.handtouch

import android.accessibilityservice.AccessibilityService as A
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.provider.AlarmClock
import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject

/**
 * 태블릿을 대신 만지는 도구들. 자비스(라이브 음성)와 채팅창이 같은 목록을 함께 쓴다.
 *  - 선언(declarations)은 제미나이에 보내는 함수 목록
 *  - 실행(run)은 실제로 접근성 서비스(TouchService)를 움직인다
 * 결제·삭제·전송 같은 위험한 버튼은 TouchService.risky() 가 막는다.
 */
object Tools {
    private fun tool(name: String, desc: String, vararg args: String) =
        JSONObject().put("name", name).put("description", desc).apply {
            if (args.isNotEmpty()) put(
                "parameters",
                JSONObject().put("type", "OBJECT")
                    .put("properties", JSONObject().apply { args.forEach { put(it, JSONObject().put("type", "STRING")) } })
                    .put("required", JSONArray(args.toList()))
            )
        }

    /** 제미나이에게 알려 주는 도구 목록. 자비스와 채팅창이 똑같이 쓴다. */
    fun declarations(): JSONArray = JSONArray(
        listOf(
            tool("read_screen", "지금 화면의 글자·역할·좌표를 읽는다. 터치 전에 먼저 쓴다"),
            tool("tap", "좌표를 누른다. x,y 가 0~1 사이 값이면 화면 비율로 계산한다", "x", "y"),
            tool("tap_text", "화면에 보이는 글자로 버튼을 찾아 누른다", "text"),
            tool("scroll", "direction 은 up, down, left, right", "direction"),
            tool("press", "key: back, home, recents, notifications, quick_settings, lock, screenshot", "key"),
            tool("open_app", "앱 이름으로 실행", "name"),
            tool("type_text", "초점이 있는 입력칸에 글자를 넣는다. enter=true 면 입력 후 엔터", "text", "enter"),
            tool("search_web", "인터넷 검색 화면 열기", "query"),
            tool("set_timer", "타이머(초)", "seconds"),
            tool("set_alarm", "알람(24시간제)", "hour", "minute"),
            tool("volume", "direction 은 up, down, mute", "direction"),
            tool("media", "action 은 play_pause, next, previous", "action"),
            tool("flashlight", "state 는 on 또는 off", "state"),
            tool("character", "캐릭터 동작: happy, sulk, scared, study, reset", "mode")
        )
    )

    /**
     * 도구 하나를 실행하고 결과를 짧은 글로 돌려준다.
     * @param mood 캐릭터 표정을 바꾸는 콜백 ("" 면 원래 표정)
     */
    fun run(ctx: Context, name: String, a: JSONObject, mood: (String) -> Unit): String {
        val t = TouchService.instance ?: return "접근성이 꺼져 있음"
        fun open(i: Intent) = ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val audio = ctx.getSystemService(AudioManager::class.java)
        when (name) {
            "read_screen" -> return t.readScreen()

            "tap" -> {
                val rx = a.optString("x", "").toFloatOrNull() ?: return "x 값이 없음"
                val ry = a.optString("y", "").toFloatOrNull() ?: return "y 값이 없음"
                val s = t.screen()
                val x = if (rx in 0f..1f) rx * s.width() else rx
                val y = if (ry in 0f..1f) ry * s.height() else ry
                if (t.risky(x, y)) return "위험한 버튼이라 사용자가 직접 눌러야 함"
                t.click(x, y)
            }

            "tap_text" -> {
                val want = a.optString("text").trim()
                if (want.isEmpty()) return "text 값이 없음"
                return t.tapText(want)
            }

            "scroll" -> t.scrollDir(a.optString("direction", "down").lowercase())

            "press" -> t.performGlobalAction(
                mapOf(
                    "back" to A.GLOBAL_ACTION_BACK, "home" to A.GLOBAL_ACTION_HOME,
                    "recents" to A.GLOBAL_ACTION_RECENTS, "notifications" to A.GLOBAL_ACTION_NOTIFICATIONS,
                    "quick_settings" to A.GLOBAL_ACTION_QUICK_SETTINGS, "lock" to A.GLOBAL_ACTION_LOCK_SCREEN,
                    "screenshot" to A.GLOBAL_ACTION_TAKE_SCREENSHOT
                )[a.optString("key").lowercase()] ?: return "없는 키"
            )

            "open_app" -> {
                val pm = ctx.packageManager
                val want = a.optString("name").trim()
                val app = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .firstOrNull { it.loadLabel(pm).toString().contains(want, true) } ?: return "앱을 못 찾음"
                val launch = pm.getLaunchIntentForPackage(app.activityInfo.packageName) ?: return "앱을 못 찾음"
                open(launch)
            }

            "type_text" -> {
                if (!t.type(a.optString("text"))) return "입력칸 없음"
                if (a.optString("enter").equals("true", true)) t.enter()
                return "입력함"
            }

            "search_web" -> open(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, a.optString("query")))

            "set_timer" -> open(
                Intent(AlarmClock.ACTION_SET_TIMER)
                    .putExtra(AlarmClock.EXTRA_LENGTH, a.optString("seconds").toIntOrNull() ?: 60)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            )

            "set_alarm" -> open(
                Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, a.optString("hour").toIntOrNull() ?: 7)
                    .putExtra(AlarmClock.EXTRA_MINUTES, a.optString("minute").toIntOrNull() ?: 0)
            )

            "volume" -> audio.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                when (a.optString("direction")) {
                    "up" -> AudioManager.ADJUST_RAISE
                    "down" -> AudioManager.ADJUST_LOWER
                    else -> AudioManager.ADJUST_MUTE
                },
                AudioManager.FLAG_SHOW_UI
            )

            "media" -> {
                val k = when (a.optString("action")) {
                    "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                    "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                    else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                }
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k))
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k))
            }

            "flashlight" -> {
                val cm = ctx.getSystemService(CameraManager::class.java)
                val id = cm.cameraIdList.firstOrNull() ?: return "카메라가 없음"
                cm.setTorchMode(id, a.optString("state") == "on")
            }

            "character" -> {
                val want = a.optString("mode").lowercase()
                if (want == "reset" || want.isEmpty()) {
                    mood("")
                } else {
                    if (want !in listOf("happy", "sulk", "scared", "study")) return "없는 동작"
                    mood(want)
                }
            }

            else -> return "없는 기능"
        }
        return "완료"
    }
}
