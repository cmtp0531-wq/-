package com.nexus.tablet

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.Executors
import kotlin.random.Random

/**
 * Gemini 클라이언트 (v0.2.2)
 * - 시작할 때 모델 목록을 동기로 받지 않는다. 기본 목록으로 바로 쏘고, 목록 갱신은
 *   백그라운드에서(또는 404가 났을 때만) 한다. 첫 요청 지연을 없애기 위해서다.
 * - 행동 결과(functionResponse)에 최신 화면을 함께 싣는 구조라 read_screen 왕복을 줄인다.
 * - 상태 콜백(onStatus)으로 "유튜브 여는 중…" 같은 진행 문구를 UI에 바로 보여 준다.
 * - blacky/app.js 와 같은 도구 선언 + functionCall 왕복 에이전트 루프(최대 10라운드).
 */
object GeminiClient {

    /** 키 조회에 실패했을 때 쓰는 기본 목록(순서대로 시도). */
    private val DEFAULT_MODELS = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3.5-flash",
        "gemini-3.6-flash",
        "gemini-3.8-flash"
    )
    private val RETRY_CODES = setOf(503, 429, 500, 404)
    // v0.2.8: 15초는 너무 짧아 flash-lite/flash 모델이 전부 timeout 났다 → 연결 10초 · 응답 25초로 조정.
    private const val CONNECT_TIMEOUT = 10000
    private const val READ_TIMEOUT = 25000
    private const val LIST_TIMEOUT = 12000
    private const val MAX_ROUNDS = 10
    // v0.2.8 컨텍스트 다이어트: 매 턴 보내는 대화 기록을 최근 10개 항목으로 줄여 첫 응답을 빠르게.
    private const val MAX_HISTORY = 10
    private const val MAX_MODELS = 3
    private const val MAX_LAPS = 1
    private const val BACKOFF_MIN = 700L
    private const val BACKOFF_EXTRA = 400L
    private const val CACHE_MS = 30 * 60 * 1000L

    /** /v1beta/models 응답을 이 시간 동안 재사용한다. */
    @Volatile private var liveModels: List<String>? = null
    @Volatile private var liveModelsAt = 0L
    @Volatile private var lastRefreshAt = 0L

    /**
     * v0.2.5: 사고(thinking)를 꺼서 첫 토큰까지의 시간을 줄인다.
     * 어떤 모델이 thinkingConfig를 HTTP 400으로 거부하면 이 값을 false로 내리고
     * 이후 요청부터는 thinkingConfig 없이 보낸다.
     */
    @Volatile private var thinkingAllowed = true

    /** 목록 조회는 첫 요청을 막지 않도록 백그라운드 스레드에서만 돌린다. */
    private val modelRefresher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nexus-model-refresh").apply { isDaemon = true }
    }

    class AgentResult(
        val text: String,
        val tools: List<String>,
        val ok: Boolean,
        val model: String
    )

    private class Attempt(
        val ok: Boolean,
        val content: JSONObject?,
        val model: String,
        val code: Int,
        val reason: String,
        val retryable: Boolean
    )

    // ------------------------------------------------------------------ 도구 선언

    private fun props(vararg pairs: Pair<String, JSONObject>) = JSONObject().apply {
        for ((k, v) in pairs) put(k, v)
    }

    private fun obj(type: String) = JSONObject().put("type", type)

    private fun schema(properties: JSONObject, required: List<String>): JSONObject {
        val o = JSONObject().put("type", "OBJECT").put("properties", properties)
        if (required.isNotEmpty()) {
            val arr = JSONArray()
            for (r in required) arr.put(r)
            o.put("required", arr)
        }
        return o
    }

    /** v0.2.9 device_action.steps 항목 스키마 — 동작 하나를 담는 객체. */
    private val STEP_ITEM_SCHEMA: JSONObject = JSONObject()
        .put("type", "OBJECT")
        .put(
            "properties",
            props(
                "action" to obj("STRING"),
                "id" to obj("NUMBER"),
                "x" to obj("NUMBER"),
                "y" to obj("NUMBER"),
                "x2" to obj("NUMBER"),
                "y2" to obj("NUMBER"),
                "direction" to obj("STRING"),
                "text" to obj("STRING"),
                "name" to obj("STRING"),
                "app" to obj("STRING"),
                "query" to obj("STRING"),
                "submit" to obj("BOOLEAN")
            )
        )

    /** v0.2.12: 순수 텍스트 트리 기본 도구. 화면은 items의 id 번호로 tap_id(또는 device_action action='tap_id')를 써서 누른다. */
    private val BASE_DECLARATIONS: JSONArray = JSONArray()
        .put(
            JSONObject()
                .put("name", "read_screen")
                .put(
                    "description",
                    "지금 화면을 다시 읽는다. device_action 결과에 이미 최신 화면(screen)이 들어 있으므로, 화면이 바뀌었는지 더 볼 때만 쓴다."
                )
                .put("parameters", schema(props(), emptyList()))
        )
        .put(
            JSONObject()
                .put("name", "tap_id")
                .put(
                    "description",
                    "screen.items 목록의 id 번호 항목을 누른다. 화면을 누를 때는 좌표 대신 항상 이 도구를 쓴다. 결과에 최신 screen(items)이 함께 들어 있다."
                )
                .put("parameters", schema(props("id" to obj("NUMBER")), listOf("id")))
        )
        .put(
            JSONObject()
                .put("name", "device_action")
                .put(
                    "description",
                    "태블릿 조작. action: tap_id(id: screen.items의 id 번호로 누르기 — 기본, 좌표 계산 없음) " +
                        "tap_text(text: 화면에 보이는 글자로 찾아 누르기) " +
                        "swipe(x,y,x2,y2) scroll(direction: up/down/left/right) " +
                        "type(text, submit=true면 입력 뒤 검색·전송까지) key(name: back/home/recents/enter) " +
                        "open_app(app: 앱 이름·줄임말·패키지명) open_url(text: 주소) play_youtube(query: 유튜브 검색 결과 열기). " +
                        "이어서 할 동작이 2~5개로 정해져 있으면 steps=[{action, id, text, ...}]에 넣어 한 번에 보내라(순서대로 실행 뒤 마지막에 화면 한 번). " +
                        "실행 결과에는 곧바로 최신 화면(screen.items)이 함께 들어 있다. 화면이 늦게 바뀌어 보일 때만 wait(ms)를 줘서 더 기다린다."
                )
                .put(
                    "parameters",
                    schema(
                        props(
                            "action" to obj("STRING"),
                            "id" to obj("NUMBER"),
                            "x" to obj("NUMBER"),
                            "y" to obj("NUMBER"),
                            "x2" to obj("NUMBER"),
                            "y2" to obj("NUMBER"),
                            "direction" to obj("STRING"),
                            "text" to obj("STRING"),
                            "name" to obj("STRING"),
                            "app" to obj("STRING"),
                            "query" to obj("STRING"),
                            "submit" to obj("BOOLEAN"),
                            "wait" to obj("NUMBER"),
                            "steps" to JSONObject().put("type", "ARRAY")
                                .put("description", "최대 5개 동작을 220ms 간격으로 순서대로 실행")
                                .put("items", STEP_ITEM_SCHEMA)
                        ),
                        listOf("action")
                    )
                )
        )
        .put(
            JSONObject()
                .put("name", "play_youtube")
                .put(
                    "description",
                    "유튜브에서 검색어로 영상을 찾아 검색 결과 화면을 연다. 결과의 screen에서 첫 영상 항목 id를 tap_id로 눌러 재생 화면까지 들어가 확인한다."
                )
                .put("parameters", schema(props("query" to obj("STRING")), listOf("query")))
        )
        .put(
            JSONObject()
                .put("name", "set_timer")
                .put("description", "타이머를 설정하고 끝나면 음성으로 알린다")
                .put("parameters", schema(props("seconds" to obj("NUMBER")), listOf("seconds")))
        )
        .put(
            JSONObject()
                .put("name", "get_time")
                .put("description", "현재 날짜와 시간")
                .put("parameters", schema(props(), emptyList()))
        )

    /** v0.2.12: 설정에서 '화면 캡처(비전)'를 켰을 때만 도구 선언에 넣는다(기본 꺼짐 = 순수 텍스트 트리). */
    private val LOOK_SCREEN_DECL: JSONObject = JSONObject()
        .put("name", "look_screen")
        .put(
            "description",
            "지금 화면을 이미지로 직접 본다. 글자(screen.items)만으로는 알 수 없을 때만 드물게 쓴다 — 아이콘만 있는 버튼, 영상 썸네일이 어느 것인지, 이미지 안의 내용. 평소에는 read_screen이나 device_action 결과의 screen으로 판단해."
        )
        .put("parameters", schema(props(), emptyList()))

    /** 비전 토글이 꺼져 있으면 look_screen 선언을 아예 싣지 않는다. */
    private fun toolsFor(allowVision: Boolean): JSONArray {
        val decls = JSONArray()
        for (i in 0 until BASE_DECLARATIONS.length()) decls.put(BASE_DECLARATIONS.get(i))
        if (allowVision) decls.put(LOOK_SCREEN_DECL)
        return JSONArray().put(JSONObject().put("functionDeclarations", decls))
    }

    // ------------------------------------------------------------------ 에이전트 루프

    /**
     * history는 앱 세션 동안 유지되는 contents 배열이다(모델 content 객체를 그대로 보관해
     * thoughtSignature 등을 잃지 않는다). 사용자 발화는 여기서 추가된다.
     */
    suspend fun runAgent(
        apiKey: String,
        systemPrompt: String,
        history: MutableList<JSONObject>,
        userText: String,
        onStatus: (String) -> Unit = {},
        /** v0.2.12: 설정의 화면 캡처(비전) 토글. false면 look_screen 선언도 캡처도 쓰지 않는다. */
        allowVision: Boolean = false,
        /** v0.2.9 look_screen용 캡처 공급자. 실패·미지원이면 null을 돌려준다. */
        capture: (suspend () -> String?)? = null,
        executor: suspend (String, JSONObject) -> JSONObject
    ): AgentResult {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            return AgentResult("Gemini API 키가 비어 있어. 설정에서 키를 먼저 넣어 줘.", emptyList(), false, "")
        }

        history.add(
            JSONObject().put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", userText)))
        )

        val notes = ArrayList<String>()
        var lastModel = ""

        repeat(MAX_ROUNDS) {
            onStatus("생각 중…")
            // v0.2.12 기록 다이어트: 오래된 functionResponse의 items를 {"ok": true}로 줄이고,
            // 비전이 꺼져 있으면 남아 있는 inlineData 이미지도 뺀다.
            dietHistory(history, allowVision)
            val contents = JSONArray()
            for (h in history) contents.put(h)

            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
                .put("contents", contents)
                .put("tools", toolsFor(allowVision))
            applyThinkingConfig(body)

            val attempt = callWithFallback(key, body, onStatus)
            if (!attempt.ok) {
                trimHistory(history)
                return AgentResult(attempt.reason, notes, false, attempt.model)
            }
            lastModel = attempt.model
            val content = attempt.content ?: run {
                trimHistory(history)
                return AgentResult("응답이 비어 있어.", notes, false, attempt.model)
            }
            if (!content.has("role")) content.put("role", "model")
            history.add(content)

            val parts = content.optJSONArray("parts") ?: JSONArray()
            val calls = ArrayList<JSONObject>()
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (part.has("functionCall")) calls.add(part)
            }

            if (calls.isEmpty()) {
                val sb = StringBuilder()
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    if (part.has("functionCall")) continue
                    if (part.optBoolean("thought", false)) continue
                    val t = part.optString("text")
                    if (t.isNotBlank()) sb.append(t)
                }
                trimHistory(history)
                val text = sb.toString().trim()
                return AgentResult(text.ifBlank { "할 말을 만들지 못했어." }, notes, true, lastModel)
            }

            val responses = JSONArray()
            // v0.2.9: look_screen일 때만 화면 이미지를 같은 user 턴에 inlineData로 붙인다.
            val imageParts = JSONArray()
            for (part in calls) {
                val fc = part.optJSONObject("functionCall") ?: continue
                val name = fc.optString("name")
                val args = fc.optJSONObject("args") ?: JSONObject()
                notes.add(describeCall(name, args))
                onStatus(statusFor(name, args))
                val result = if (name == "look_screen") {
                    if (!allowVision) {
                        JSONObject().put(
                            "error",
                            "화면 캡처(비전)가 꺼져 있어. screen.items의 id로 tap_id(id)를 써서 진행해."
                        )
                    } else {
                        val base64 = try {
                            capture?.invoke()
                        } catch (e: Exception) {
                            null
                        }
                        if (base64.isNullOrBlank()) {
                            JSONObject().put(
                                "error",
                                "화면 캡처를 하지 못했어(미지원 기기이거나 보안 화면). screen.items 글자 정보로 계속 진행해."
                            )
                        } else {
                            imageParts.put(
                                JSONObject().put(
                                    "inlineData",
                                    JSONObject().put("mimeType", "image/jpeg").put("data", base64)
                                )
                            )
                            JSONObject().put("ok", true)
                                .put("note", "방금 찍은 화면을 이미지로 첨부했어. 이미지를 보고 다음 행동을 정해.")
                        }
                    }
                } else {
                    try {
                        executor(name, args)
                    } catch (e: Exception) {
                        JSONObject().put("error", e.message ?: "도구 실행 실패")
                    }
                }
                responses.put(
                    JSONObject().put(
                        "functionResponse",
                        JSONObject().put("name", name).put("response", result)
                    )
                )
            }
            val userParts = JSONArray()
            for (i in 0 until imageParts.length()) userParts.put(imageParts.optJSONObject(i))
            for (i in 0 until responses.length()) userParts.put(responses.optJSONObject(i))
            history.add(JSONObject().put("role", "user").put("parts", userParts))
        }

        trimHistory(history)
        return AgentResult(
            "작업이 너무 길어져서 $MAX_ROUNDS 단계에서 멈췄어. 하던 일을 다시 말해 줘.",
            notes,
            false,
            lastModel
        )
    }

    private fun describeCall(name: String, args: JSONObject): String {
        val extra = when (name) {
            "device_action" -> args.optString("action").ifBlank { "" }
            "play_youtube" -> args.optString("query")
            "set_timer" -> args.optInt("seconds", 0).toString() + "초"
            "read_screen" -> "화면 읽기"
            "tap_id" -> "id " + args.optInt("id", -1)
            "look_screen" -> "화면 캡처"
            "get_time" -> "시간"
            else -> ""
        }
        return if (extra.isBlank()) name else "$name · $extra"
    }

    /** UI에 바로 보여 줄 진행 문구("유튜브 여는 중…" 등). */
    private fun statusFor(name: String, args: JSONObject): String = when (name) {
        "read_screen" -> "화면 보는 중…"
        "tap_id" -> "id " + args.optInt("id", -1) + " 누르는 중…"
        "look_screen" -> "화면 캡처하는 중…"
        "get_time" -> "시간 확인 중…"
        "set_timer" -> "타이머 맞추는 중…"
        "play_youtube" -> "유튜브에서 '" + args.optString("query").take(16) + "' 찾는 중…"
        "device_action" -> when (args.optString("action").lowercase()) {
            "tap_id" -> "id " + args.optInt("id", -1) + " 누르는 중…"
            "open_app" -> "'" + args.optString("app", args.optString("text")).take(16) + "' 여는 중…"
            "open_url" -> "주소 여는 중…"
            "tap" -> "(" + args.optInt("x") + ", " + args.optInt("y") + ") 누르는 중…"
            "swipe" -> "밀어 넘기는 중…"
            "scroll" -> when (args.optString("direction").lowercase()) {
                "up" -> "위로 스크롤하는 중…"
                "down" -> "아래로 스크롤하는 중…"
                else -> "스크롤하는 중…"
            }
            "type" -> "'" + args.optString("text").take(16) + "' 입력 중…"
            "tap_text" -> "'" + args.optString("text").take(16) + "' 누르는 중…"
            "key" -> "키 누르는 중…"
            "play_youtube" -> "유튜브에서 '" + args.optString("query", args.optString("text")).take(16) + "' 찾는 중…"
            else -> "조작하는 중…"
        }
        else -> "처리 중…"
    }

    /**
     * v0.2.12 기록 다이어트: 가장 최근 tool 응답(가장 마지막 functionResponse가 든 턴)만 items를 남기고,
     * 그보다 오래된 functionResponse의 response는 {"ok": true}로 줄여 매 턴 컨텍스트가 커지지 않게 한다.
     * 비전이 꺼져 있으면 남아 있는 inlineData 이미지도 뺀다.
     */
    private fun dietHistory(history: MutableList<JSONObject>, allowVision: Boolean) {
        var lastTool = -1
        for (i in history.indices) {
            val parts = history[i].optJSONArray("parts") ?: continue
            for (j in 0 until parts.length()) {
                val part = parts.optJSONObject(j) ?: continue
                if (part.has("functionResponse")) {
                    lastTool = i
                    break
                }
            }
        }
        for (i in history.indices) {
            val parts = history[i].optJSONArray("parts") ?: continue
            for (j in 0 until parts.length()) {
                val part = parts.optJSONObject(j) ?: continue
                if (part.has("inlineData") && !allowVision) {
                    part.remove("inlineData")
                    part.remove("mimeType")
                    part.put("text", "(이전 화면 캡처는 비전이 꺼져 있어 생략됨)")
                }
                if (i < lastTool && part.has("functionResponse")) {
                    val fr = part.optJSONObject("functionResponse") ?: continue
                    val old = fr.optJSONObject("response")
                    val slim = JSONObject()
                    if (old != null && (!old.optBoolean("ok", true) || old.has("error"))) {
                        slim.put("ok", old.optBoolean("ok", false))
                        old.optString("error").takeIf { it.isNotBlank() }?.let { slim.put("error", it.take(160)) }
                    } else {
                        slim.put("ok", true)
                    }
                    fr.put("response", slim)
                }
            }
        }
    }

    /** 도구 호출과 응답 짝이 깨지지 않도록, 앞에서부터 user 텍스트 발화가 나올 때까지 잘라낸다. */
    private fun trimHistory(history: MutableList<JSONObject>) {
        while (history.size > MAX_HISTORY) {
            if (history.isNotEmpty()) history.removeAt(0)
            while (history.isNotEmpty() && !isUserText(history[0])) history.removeAt(0)
        }
    }

    private fun isUserText(content: JSONObject): Boolean {
        if (content.optString("role") != "user") return false
        val parts = content.optJSONArray("parts") ?: return false
        for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            if (p.has("functionResponse")) return false
            if (p.has("text") && p.optString("text").isNotBlank()) return true
        }
        return false
    }

    // ------------------------------------------------------------------ 모델 목록

    /**
     * 시도할 모델 목록. 목록이 없거나 오래됐으면 기본 목록을 곧바로 돌려주고,
     * 실제 /v1beta/models 조회는 백그라운드로 미룬다(첫 요청 지연 제거).
     * force=true(404 직후)일 때만 동기로 받아 온다.
     */
    private fun resolveModels(apiKey: String, force: Boolean = false): List<String> {
        val now = System.currentTimeMillis()
        val cached = liveModels
        val stale = cached == null || now - liveModelsAt > CACHE_MS
        if (force) {
            val fetched = fetchModels(apiKey)
            if (fetched.isNotEmpty()) {
                liveModels = fetched
                liveModelsAt = now
            }
        } else if (stale) {
            kickRefresh(apiKey)
        }
        val merged = ArrayList<String>()
        // 이미 검증된 기본 목록을 먼저, 발견된 추가 모델을 뒤에 붙인다.
        for (m in DEFAULT_MODELS) merged.add(m)
        for (m in (liveModels ?: emptyList())) if (!merged.contains(m)) merged.add(m)
        return merged.take(MAX_MODELS)
    }

    /** 목록 조회를 백그라운드 스레드로 넘긴다. 실패해도 60초 안에는 다시 시도하지 않는다. */
    private fun kickRefresh(apiKey: String) {
        val now = System.currentTimeMillis()
        if (now - lastRefreshAt < 60_000L) return
        lastRefreshAt = now
        runCatching {
            modelRefresher.execute {
                val fetched = fetchModels(apiKey)
                if (fetched.isNotEmpty()) {
                    liveModels = fetched
                    liveModelsAt = System.currentTimeMillis()
                }
            }
        }
    }

    /** 404가 난 모델은 캐시에서 빼서 다음 요청부터 건너뛴다. */
    private fun dropModel(model: String) {
        val current = liveModels ?: return
        if (!current.contains(model)) return
        liveModels = current.filter { it != model }
        liveModelsAt = System.currentTimeMillis()
    }

    private fun fetchModels(apiKey: String): List<String> {
        var connection: HttpURLConnection? = null
        return try {
            val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200")
            connection = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = LIST_TIMEOUT
                readTimeout = LIST_TIMEOUT
                setRequestProperty("x-goog-api-key", apiKey)
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                emptyList()
            } else {
                val models = JSONObject(raw).optJSONArray("models") ?: JSONArray()
                val out = ArrayList<String>()
                for (i in 0 until models.length()) {
                    val item = models.optJSONObject(i) ?: continue
                    var name = item.optString("name")
                    if (name.startsWith("models/")) name = name.removePrefix("models/")
                    if (!name.startsWith("gemini") || !name.contains("flash")) continue
                    if (name.contains("embedding") || name.contains("image") || name.contains("tts")) continue
                    val methods = item.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                    var canGenerate = false
                    for (j in 0 until methods.length()) {
                        if (methods.optString(j) == "generateContent") {
                            canGenerate = true
                            break
                        }
                    }
                    if (!canGenerate) continue
                    if (!out.contains(name)) out.add(name)
                }
                // lite를 먼저, 그다음 버전 이름 오름차순 — 기본 목록과 같은 결
                out.sortedWith(compareBy({ if (it.contains("lite")) 0 else 1 }, { it }))
            }
        } catch (e: Exception) {
            emptyList()
        } finally {
            connection?.disconnect()
        }
    }

    // ------------------------------------------------------------------ thinking 끄기 (v0.2.5)

    private fun applyThinkingConfig(body: JSONObject): JSONObject {
        if (thinkingAllowed) {
            body.put(
                "generationConfig",
                JSONObject().put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
            )
        }
        return body
    }

    private fun hasThinkingConfig(body: JSONObject): Boolean =
        body.optJSONObject("generationConfig")?.has("thinkingConfig") == true

    private fun stripThinkingConfig(body: JSONObject): JSONObject {
        val copy = JSONObject(body.toString())
        copy.remove("generationConfig")
        return copy
    }

    // ------------------------------------------------------------------ HTTP

    private suspend fun callWithFallback(
        apiKey: String,
        body: JSONObject,
        onStatus: (String) -> Unit = {}
    ): Attempt =
        withContext(Dispatchers.IO) {
            var models = resolveModels(apiKey)
            if (models.isEmpty()) models = DEFAULT_MODELS

            val failures = ArrayList<String>()
            var lastCode = 0
            var lastModel = ""
            var lastReason = ""
            var refreshed = false
            var lap = 0

            while (lap < MAX_LAPS) {
                for ((index, model) in models.withIndex()) {
                    // v0.2.7: 정지(■) 버튼으로 취소하면 다음 모델로 넘어가기 전에 바로 멈춘다.
                    if (!isActive) throw CancellationException("cancelled")
                    lastModel = model
                    // v0.2.7: 왜 재시도하는지 직전 실패 코드를 같이 보여 준다 (503, 429 등).
                    if (index > 0 || lap > 0) onStatus("다른 모델로 재시도 중 (${if (lastCode > 0) lastCode else "연결 오류"})…")
                    var attempt = callModel(apiKey, model, body)
                    if (!attempt.ok && attempt.code == 400 && hasThinkingConfig(body)) {
                        // 모델이 thinkingConfig를 거부하면(HTTP 400) 그 설정만 빼고 같은 모델로 1회 재시도한다.
                        onStatus("모델 설정 조정 중…")
                        val stripped = callModel(apiKey, model, stripThinkingConfig(body))
                        if (stripped.ok) {
                            thinkingAllowed = false
                            return@withContext stripped
                        }
                        if (stripped.code == 400) attempt = stripped
                    }
                    if (attempt.ok) return@withContext attempt
                    if (attempt.code > 0) lastCode = attempt.code
                    lastReason = attempt.reason
                    failures.add("$model → ${attempt.reason}")
                    if (!attempt.retryable) {
                        // 키나 요청 자체가 잘못된 경우는 다른 모델로 넘어가도 같다.
                        return@withContext Attempt(
                            false,
                            null,
                            model,
                            attempt.code,
                            "Gemini 오류 (${attempt.code}): ${attempt.reason}\n($model)",
                            false
                        )
                    }
                    if (attempt.code == 404) dropModel(model)
                    val isLast = lap == MAX_LAPS - 1 && index == models.lastIndex
                    if (!isLast) {
                        delay(BACKOFF_MIN + Random.nextLong(BACKOFF_EXTRA))
                    }
                }
                lap++
                // 첫 바퀴가 모델 없음(404)으로 끝났으면 실제 목록을 한 번 새로 받는다.
                if (lap < MAX_LAPS && lastCode == 404 && !refreshed) {
                    refreshed = true
                    val updated = resolveModels(apiKey, force = true)
                    if (updated.isNotEmpty()) models = updated
                }
            }

            val head = if (lastCode > 0) "Gemini 오류 ($lastCode)" else "Gemini 오류"
            Attempt(
                false,
                null,
                lastModel,
                0,
                "$head: 모델 ${models.size}개 × ${MAX_LAPS}바퀴 모두 실패 (마지막: $lastReason)\n" +
                    failures.distinct().joinToString("\n") { "· $it" },
                false
            )
        }

    private fun callModel(apiKey: String, model: String, body: JSONObject): Attempt {
        var connection: HttpURLConnection? = null
        return try {
            val endpoint = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
            )
            connection = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("x-goog-api-key", apiKey)
            }
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() } ?: ""

            if (code !in 200..299) {
                return Attempt(false, null, model, code, "HTTP $code - ${errorMessage(raw)}", code in RETRY_CODES)
            }

            val parsed = JSONObject(raw)
            val candidates = parsed.optJSONArray("candidates")
            val content = candidates?.optJSONObject(0)?.optJSONObject("content")
            if (content == null) {
                val block = candidates?.optJSONObject(0)?.optString("finishReason").orEmpty()
                val reason = if (block.isNotBlank()) "응답이 비었어 (finishReason=$block)" else "응답 내용을 읽지 못했어"
                if (block == "SAFETY" || block == "PROHIBITED_CONTENT" || block == "RECITATION") {
                    return Attempt(false, null, model, code, reason, false)
                }
                return Attempt(false, null, model, code, reason, true)
            }
            Attempt(true, content, model, code, "", false)
        } catch (e: SocketTimeoutException) {
            Attempt(false, null, model, 0, "타임아웃 - ${e.message ?: "응답 지연"}", true)
        } catch (e: IOException) {
            Attempt(false, null, model, 0, "연결 오류 - ${e.message ?: "네트워크 문제"}", true)
        } catch (e: Exception) {
            Attempt(false, null, model, 0, "오류 - ${e.message ?: "알 수 없는 오류"}", true)
        } finally {
            connection?.disconnect()
        }
    }

    private fun errorMessage(raw: String): String {
        val parsed = try {
            JSONObject(raw).optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            null
        }
        return parsed ?: raw.trim().take(200).ifBlank { "요청 실패" }
    }
}
