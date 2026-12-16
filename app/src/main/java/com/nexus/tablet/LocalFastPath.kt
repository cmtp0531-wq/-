package com.nexus.tablet

import kotlinx.coroutines.delay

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
