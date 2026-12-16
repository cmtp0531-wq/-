package com.nexus.tablet

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * v0.2.5: Gemini/Groq 서버 왕복 0회로 바로 처리하는 로컬 직통 경로.
 *
 * - 뒤로/홈/최근 앱/알림/스크롤 같은 즉시 제어 (0.05~0.2초)
 * - "유튜브 열어줘", "카톡 켜" 같은 단일 앱 실행 (0.1~0.5초)
 * - "유튜브에서 OOO 틀어줘/재생해/검색해/봐" → 유튜브 검색 화면을 열고 첫 실제 영상 카드를 눌러 준다 (1~1.5초 컷)
 *
 * 처리하지 못하면 null을 돌려주고, 호출한 쪽(MainActivity)이 선택된 AI 엔진으로 넘긴다.
 */
object LocalFastPath {

    class Result(val reply: String, val note: String = "")

    private enum class Control(val reply: String, val status: String, val note: String) {
        BACK("뒤로 갔어.", "뒤로 가는 중…", "뒤로"),
        HOME("홈으로 갔어.", "홈으로 가는 중…", "홈"),
        RECENTS("최근 앱 열었어.", "최근 앱 여는 중…", "최근 앱"),
        NOTIF("알림 열었어.", "알림 내리는 중…", "알림"),
        SCROLL_DOWN("내렸어.", "스크롤하는 중…", "스크롤 다운"),
        SCROLL_UP("올렸어.", "스크롤하는 중…", "스크롤 업")
    }

    /** 공백·문장부호를 뗀 소문자 키. */
    private fun compact(text: String): String =
        text.trim().lowercase().replace(Regex("[\\s.!?,~]+"), "")

    private val CONTROLS: Map<String, Control> = mapOf(
        "뒤로" to Control.BACK,
        "뒤로가" to Control.BACK,
        "뒤로가기" to Control.BACK,
        "이전" to Control.BACK,
        "홈" to Control.HOME,
        "홈으로" to Control.HOME,
        "홈화면" to Control.HOME,
        "바탕화면" to Control.HOME,
        "최근앱" to Control.RECENTS,
        "앱목록" to Control.RECENTS,
        "알림" to Control.NOTIF,
        "알림창" to Control.NOTIF,
        "상단바" to Control.NOTIF,
        "내려" to Control.SCROLL_DOWN,
        "스크롤내려" to Control.SCROLL_DOWN,
        "아래로" to Control.SCROLL_DOWN,
        "밑으로" to Control.SCROLL_DOWN,
        "올려" to Control.SCROLL_UP,
        "스크롤올려" to Control.SCROLL_UP,
        "위로" to Control.SCROLL_UP
    )

    private fun controlOf(prompt: String): Control? {
        val c = compact(prompt)
        CONTROLS[c]?.let { return it }
        // "뒤로 가줘", "홈으로 해줘" 같은 끝맺음만 떼어 본다.
        for (suffix in listOf("해줘", "해주세요", "줘")) {
            if (c.endsWith(suffix) && c.length > suffix.length) {
                CONTROLS[c.removeSuffix(suffix)]?.let { return it }
            }
        }
        return null
    }

    // ---------------------------------------------------------------- 유튜브 검색·재생

    private const val YT_VERB =
        "(?:틀어\\s*줘|틀어|재생\\s*해\\s*줘|재생\\s*해|재생|검색\\s*해\\s*줘|검색\\s*해|검색|보여\\s*줘|보여줘|봐\\s*줘|봐)"

    /** "유튜브에서 OOO 틀어줘 / 재생해 / 검색해 / 틀어 / 봐" */
    private val YT_PATTERN = Regex(
        "^(?:유튜브|유튭|윱|youtube)\\s*(?:에서|으로|로|에|한테|부터)?\\s*(.+?)\\s*" +
            YT_VERB + "$",
        RegexOption.IGNORE_CASE
    )

    /** "유튜브에서 OOO 노래 틀어줘" 처럼 노래가 붙은 변형도 같은 쿼리로 받는다. */
    private fun matchYouTube(prompt: String): String? {
        val m = YT_PATTERN.find(prompt.trim()) ?: return null
        var query = m.groupValues[1].trim().trim('"', '\'', '“', '”', '‘', '’')
        query = query.replace(Regex("\\s+"), " ").trim()
        if (query.isBlank()) return null
        if (query in setOf("앱", "어플", "애플리케이션")) return null
        if (query.length > 80) return null
        return query
    }

    // ---------------------------------------------------------------- 단일 앱 실행

    private const val OPEN_VERB =
        "(?:열어\\s*줘|열어\\s*봐|열어|켜\\s*줘|켜\\s*봐|켜|실행\\s*해\\s*줘|실행\\s*해|실행|들어\\s*가\\s*줘|들어\\s*가|들어가|틀어\\s*줘|틀어)"

    private val OPEN_PATTERN = Regex("^(.+?)\\s*" + OPEN_VERB + "$")

    private val FILLERS = setOf("좀", "빨리", "지금", "어서", "바로", "제발", "한번", "잠깐")

    private val COMPLEX_MARKERS = listOf(
        "에서", "하고", "그리고", "검색", "재생", "보내", "전화", "문자",
        "다음", "그다음", "여러", "두개", "세개", "켜고", "열고", "틀고", "노래"
    )

    /** "유튜브 열어줘", "카톡 켜", "설정 들어가", "크롬 실행" → 앱 이름만 뽑는다. */
    private fun matchAppOpen(prompt: String): String? {
        val m = OPEN_PATTERN.find(prompt.trim()) ?: return null
        val candidate = m.groupValues[1].trim()
        if (candidate.isBlank() || candidate.length > 24) return null
        if (candidate.contains(",") || candidate.contains("·")) return null
        val tokens = candidate.split(Regex("\\s+")).filter { it.isNotBlank() && it !in FILLERS }
        // 단일 앱 이름만 남아야 한다(복합 지시는 AI 엔진으로).
        if (tokens.size != 1) return null
        val app = tokens[0]
        if (app.length < 1) return null
        if (COMPLEX_MARKERS.any { app.contains(it) }) return null
        return app
    }

    // ---------------------------------------------------------------- v0.2.7 즉시 설정·볼륨 (서버 왕복 0회)

    private enum class VolumeAction(val note: String) {
        UP("볼륨 올리기"),
        DOWN("볼륨 내리기"),
        MUTE("음소거")
    }

    private val VOLUME_WORDS: Map<String, VolumeAction> = buildMap {
        for (w in listOf("볼륨올려", "볼륨높여", "볼륨키워", "볼륨업", "소리올려", "소리키워", "음량올려", "음량높여")) put(w, VolumeAction.UP)
        for (w in listOf("볼륨내려", "볼륨줄여", "볼륨낮춰", "볼륨다운", "소리내려", "소리줄여", "음량내려", "음량줄여")) put(w, VolumeAction.DOWN)
        for (w in listOf("음소거", "무음", "무음모드", "볼륨음소거", "소리꺼", "소리음소거", "볼륨꺼")) put(w, VolumeAction.MUTE)
    }

    /** "볼륨 올려줘", "소리 키워", "음소거해줘" 같은 즉시 볼륨 명령. */
    private fun volumeOf(prompt: String): VolumeAction? {
        val c = compact(prompt)
        VOLUME_WORDS[c]?.let { return it }
        for (suffix in listOf("해줘", "해주세요", "해", "줘")) {
            if (c.endsWith(suffix) && c.length > suffix.length) {
                VOLUME_WORDS[c.removeSuffix(suffix)]?.let { return it }
            }
        }
        return null
    }

    /** "와이파이 설정", "블루투스 설정" 같은 즉시 설정 화면 이동. */
    private fun settingOf(prompt: String): Pair<String, Intent>? {
        var c = compact(prompt)
        for (suffix in listOf("열어줘", "열어주세요", "열어", "켜줘", "켜", "들어가줘", "들어가", "보여줘", "해줘")) {
            if (c.endsWith(suffix) && c.length > suffix.length) c = c.removeSuffix(suffix)
        }
        return when (c) {
            "와이파이설정", "와이파이", "wifi설정", "wifi", "wi-fi설정", "wi-fi", "무선네트워크설정" ->
                "와이파이 설정" to Intent(Settings.ACTION_WIFI_SETTINGS)
            "블루투스설정", "블루투스", "bluetooth설정", "bluetooth", "블투설정", "블투" ->
                "블루투스 설정" to Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            else -> null
        }
    }

    // ---------------------------------------------------------------- v0.2.8 배경화면 바꾸기

    private val WALLPAPER_TRIGGER = Regex("(?:배경|바탕)\\s*화면")
    private val WALLPAPER_VERB = Regex("(바꿔|바꾸어|바꾸|설정\\s*해|변경\\s*해|변경|해\\s*줘|해줘|해\\s*봐)")
    private val WALLPAPER_SETTING_END = Regex("설정\\s*$")

    /**
     * "배경화면 바꿔줘", "귀여운 고양이로 배경화면 바꿔줘", "배경화면을 바다로 설정해줘" 같은 요청에서
     * 검색 키워드만 뽑는다. 배경화면 얘기가 아니거나 바꾸라는 말이 없으면 null.
     */
    private fun matchWallpaper(prompt: String): String? {
        val raw = prompt.trim()
        if (!WALLPAPER_TRIGGER.containsMatchIn(raw)) return null
        // "배경화면 설정 열어" 같은 설정 화면 열기는 제외 — 바꾸라는 말이 있어야 한다.
        if (!WALLPAPER_VERB.containsMatchIn(raw) && !WALLPAPER_SETTING_END.containsMatchIn(raw)) return null

        var q = raw
        // 1) 앞에 붙은 "배경화면을/바탕화면 "
        q = q.replace(
            Regex("^(?:내\\s*)?(?:배경\\s*화면|바탕\\s*화면)\\s*(?:을|를|은|는|으로|로|에)?\\s*"),
            ""
        )
        // 2) 끝에 붙은 "(으)로 배경화면 (좀) 바꿔줘 / 설정해줘 / 해줘"
        q = q.replace(
            Regex(
                "\\s*(?:으로|로)?\\s*(?:배경\\s*화면|바탕\\s*화면)?\\s*(?:을|를)?\\s*(?:좀\\s*)?" +
                    "(?:바꿔\\s*줘|바꿔\\s*주세요|바꿔\\s*봐|바꿔|바꾸어\\s*줘|설정\\s*해\\s*줘|설정\\s*해\\s*주세요|설정해|설정" +
                    "|변경\\s*해\\s*줘|변경해|해\\s*줘|해줘|해\\s*봐)$"
            ),
            ""
        )
        // 3) 문장 중간에 남은 동사·"배경화면"·조사 제거
        q = q.replace(
            Regex("(바꿔\\s*줘|바꿔\\s*주세요|바꿔|바꾸어\\s*줘|설정\\s*해\\s*줘|설정\\s*해|설정해|설정|변경\\s*해\\s*줘|변경해|해\\s*줘|해줘)"),
            " "
        )
        q = q.replace(WALLPAPER_TRIGGER, " ")
        // 앞·뒤에 남은 조사만 떼낸다. ("고양이"의 "이"처럼 단어 일부를 떼지 않게 공백 뒤 조사만)
        q = q.replace(Regex("^(?:을|를|은|는|이|가|으로|로|에)\\s+"), "")
        q = q.replace(Regex("\\s*(?:으로|로)\\s*$"), "")
        q = q.replace(Regex("\\s+"), " ").trim()
        return q
    }

    // ---------------------------------------------------------------- 진입점

    /**
     * 로컬에서 처리했으면 Result, 아니면 null.
     * [onStatus]는 채팅 상태줄과 HUD 칩에 같이 보여 줄 진행 문구를 넘긴다.
     */
    suspend fun handle(
        prompt: String,
        service: NexusAccessibilityService,
        onStatus: (String) -> Unit
    ): Result? {
        val raw = prompt.trim()
        if (raw.isEmpty()) return null

        // 1) 즉시 제어 — 서버 0회
        controlOf(raw)?.let { c ->
            service.setAgentBusy(true)
            onStatus(c.status)
            try {
                val ok = when (c) {
                    Control.BACK -> service.performKey("back")
                    Control.HOME -> service.performKey("home")
                    Control.RECENTS -> service.performKey("recents")
                    Control.NOTIF -> service.performKey("notifications")
                    Control.SCROLL_DOWN -> service.scroll("down")
                    Control.SCROLL_UP -> service.scroll("up")
                }
                if (!ok) return null
                delay(50)
                return Result(c.reply, "로컬 직통 · ${c.note}")
            } finally {
                service.setAgentBusy(false)
            }
        }

        // 1-b) v0.2.7 즉시 설정 화면 이동 — 서버 0회
        settingOf(raw)?.let { (label, intent) ->
            return try {
                service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Result("$label 열었어.", "로컬 직통 · $label")
            } catch (e: Exception) {
                null
            }
        }

        // 1-c) v0.2.7 즉시 볼륨 제어 — AudioManager 직접 호출 (서버 0회)
        volumeOf(raw)?.let { action ->
            val audio = service.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audio != null) {
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val before = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                when (action) {
                    VolumeAction.UP -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    VolumeAction.DOWN -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    VolumeAction.MUTE -> audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
                }
                val now = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                val pct = now * 100 / max
                val reply = when (action) {
                    VolumeAction.UP -> if (now == before) "이미 최대 볼륨이야." else "볼륨 올렸어. (${pct}%)"
                    VolumeAction.DOWN -> if (now == before) "이미 최소 볼륨이야." else "볼륨 내렸어. (${pct}%)"
                    VolumeAction.MUTE -> "음소거했어."
                }
                return Result(reply, "로컬 직통 · ${action.note}")
            }
        }

        // 1-d) v0.2.8 배경화면 바꾸기 — AI 왕복 없이 무료 이미지 검색(Wikimedia Commons → LoremFlickr) → WallpaperManager
        //      네트워크 호출이라 IO 스레드에서 돌린다. (handle은 suspend fun)
        matchWallpaper(raw)?.let { query ->
            service.setAgentBusy(true)
            onStatus("배경화면 바꾸는 중…")
            try {
                val res = withContext(Dispatchers.IO) {
                    WallpaperHelper.setFromQuery(service, query)
                }
                val note = if (res.ok && res.source.isNotBlank()) {
                    "로컬 직통 · 배경화면 '${res.source}'"
                } else {
                    "로컬 직통 · 배경화면"
                }
                return Result(res.reply, note)
            } finally {
                service.setAgentBusy(false)
            }
        }

        // 2) 즉시 유튜브 검색 → 첫 실제 영상 탭
        matchYouTube(raw)?.let { query ->
            service.setAgentBusy(true)
            try {
                onStatus("유튜브 여는 중…")
                val opened = service.openYouTubeSearch(query)
                if (opened.has("error")) return null
                delay(450)
                var target: NexusAccessibilityService.TapTarget? = null
                for (i in 0 until 6) {
                    target = service.findFirstYouTubeVideo()
                    if (target != null) break
                    if (i < 5) delay(200)
                }
                if (target != null) {
                    onStatus("첫 영상 누르는 중…")
                    service.tap(target.x, target.y)
                    delay(40)
                    return Result(
                        "유튜브에서 '$query' 첫 영상 눌렀어.",
                        "로컬 직통 · 유튜브 '$query' → 첫 영상"
                    )
                }
                // 못 찾으면 검색 화면을 그대로 둔 채 마무리한다.
                return Result(
                    "유튜브에서 '$query' 검색 결과 열었어.",
                    "로컬 직통 · 유튜브 '$query' 검색"
                )
            } finally {
                service.setAgentBusy(false)
            }
        }

        // 3) 즉시 앱 열기 — 엄격 매칭(라벨·별칭 정확히 맞을 때만)으로 오탐을 막는다.
        matchAppOpen(raw)?.let { app ->
            service.setAgentBusy(true)
            onStatus("'$app' 여는 중…")
            try {
                val res = service.openApp(app, strict = true)
                if (!res.optBoolean("ok")) return null
                val label = res.optString("app").ifBlank { app }
                delay(60)
                return Result("$label 열었어.", "로컬 직통 · 앱 열기 '$label'")
            } finally {
                service.setAgentBusy(false)
            }
        }

        return null
    }
}
