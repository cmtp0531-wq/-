package com.nexus.tablet

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import kotlin.random.Random

/**
 * Gemini 클라이언트 (v0.2.1)
 * - gemini-2.5-flash-lite는 404로 종료돼서 목록에서 뺐다.
 * - 요청 전에 /v1beta/models?pageSize=200 으로 이 키에서 generateContent가 되는
 *   flash 계열 모델을 받아 캐시하고, 받지 못하면 기본 목록과 합쳐 중복 없이 시도한다.
 * - 503 / 429 / 500 은 곧바로 포기하지 않고 모델을 바꿔 가며 최대 2바퀴(모델 간 1.2~2초 대기) 돈다.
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
    private const val CONNECT_TIMEOUT = 20000
    private const val READ_TIMEOUT = 45000
    private const val LIST_TIMEOUT = 12000
    private const val MAX_ROUNDS = 10
    private const val MAX_HISTORY = 40
    private const val MAX_MODELS = 6
    private const val MAX_LAPS = 2
    private const val BACKOFF_MIN = 1200L
    private const val BACKOFF_EXTRA = 800L
    private const val CACHE_MS = 30 * 60 * 1000L

    /** /v1beta/models 응답을 이 시간 동안 재사용한다. */
    @Volatile private var liveModels: List<String>? = null
    @Volatile private var liveModelsAt = 0L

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

    private val TOOLS: JSONArray = JSONArray().put(
        JSONObject().put(
            "functionDeclarations", JSONArray()
                .put(
                    JSONObject()
                        .put("name", "read_screen")
                        .put(
                            "description",
                            "현재 화면의 글자와 버튼 목록을 좌표와 함께 읽는다. 앱을 여는 요청이면 open_app을 먼저 쓰고, 그 밖의 조작 전에도 항상 먼저 부른다."
                        )
                        .put("parameters", schema(props(), emptyList()))
                )
                .put(
                    JSONObject()
                        .put("name", "device_action")
                        .put(
                            "description",
                            "태블릿 조작. action: tap(x,y) swipe(x,y,x2,y2) scroll(direction: up/down/left/right) " +
                                "type(text) key(name: back/home/recents/enter) open_app(app: 앱 이름 또는 패키지명) open_url(text: 주소)"
                        )
                        .put(
                            "parameters",
                            schema(
                                props(
                                    "action" to obj("STRING"),
                                    "x" to obj("NUMBER"),
                                    "y" to obj("NUMBER"),
                                    "x2" to obj("NUMBER"),
                                    "y2" to obj("NUMBER"),
                                    "direction" to obj("STRING"),
                                    "text" to obj("STRING"),
                                    "name" to obj("STRING"),
                                    "app" to obj("STRING")
                                ),
                                listOf("action")
                            )
                        )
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
        )
    )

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
            val contents = JSONArray()
            for (h in history) contents.put(h)

            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
                .put("contents", contents)
                .put("tools", TOOLS)

            val attempt = callWithFallback(key, body)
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
            for (part in calls) {
                val fc = part.optJSONObject("functionCall") ?: continue
                val name = fc.optString("name")
                val args = fc.optJSONObject("args") ?: JSONObject()
                notes.add(describeCall(name, args))
                val result = try {
                    executor(name, args)
                } catch (e: Exception) {
                    JSONObject().put("error", e.message ?: "도구 실행 실패")
                }
                responses.put(
                    JSONObject().put(
                        "functionResponse",
                        JSONObject().put("name", name).put("response", result)
                    )
                )
            }
            history.add(JSONObject().put("role", "user").put("parts", responses))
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
            "set_timer" -> args.optInt("seconds", 0).toString() + "초"
            "read_screen" -> "화면 읽기"
            "get_time" -> "시간"
            else -> ""
        }
        return if (extra.isBlank()) name else "$name · $extra"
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
     * 이 키로 실제 generateContent가 되는 flash 계열 모델을 돌려준다.
     * 조회 결과는 CACHE_MS 동안 재사용하고, 실패하면 기본 목록만 쓴다.
     */
    private fun resolveModels(apiKey: String, force: Boolean = false): List<String> {
        val now = System.currentTimeMillis()
        val cached = liveModels
        if (force || cached == null || now - liveModelsAt > CACHE_MS) {
            val fetched = fetchModels(apiKey)
            if (fetched.isNotEmpty()) {
                liveModels = fetched
                liveModelsAt = now
            }
        }
        val merged = ArrayList<String>()
        for (m in (liveModels ?: emptyList())) if (!merged.contains(m)) merged.add(m)
        for (m in DEFAULT_MODELS) if (!merged.contains(m)) merged.add(m)
        return merged.take(MAX_MODELS)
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

    // ------------------------------------------------------------------ HTTP

    private suspend fun callWithFallback(apiKey: String, body: JSONObject): Attempt =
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
                    lastModel = model
                    val attempt = callModel(apiKey, model, body)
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
