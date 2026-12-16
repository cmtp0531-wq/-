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

/**
 * v0.2.6: OpenAI 호환 chat/completions 공통 엔진.
 * v0.2.10: Z.ai 추가 + look_screen 이미지가 들어온 턴에만 쓰는 visionModels + 429 한 번 재시도.
 * v0.2.11: disableThinking(thinking.type=disabled) + tool_calls.arguments 객체/문자열 둘 다 허용.
 * v0.2.12: 순수 텍스트 트리(tap_id) + 비전 토글(allowVision) + 기록 다이어트 + Cloudflare Workers AI.
 *
 * Groq · NVIDIA NIM · OpenRouter · Z.ai · Cloudflare는 요청·응답 프로토콜이 완전히 같고 엔드포인트·헤더·모델 이름만 다르다.
 * 그래서 한 번만 구현하고 엔진별 차이는 [OpenAiEngineSpec]으로 넘긴다.
 *
 * - 기본 도구 10종(read_screen, tap_id, tap_text, swipe, scroll, type, key, open_app, open_url, play_youtube)을
 *   OpenAI function 스키마로 전달하고, tool_calls → 실행 → role:"tool" 응답으로 최대 10라운드 돈다.
 *   look_screen은 allowVision(설정의 '화면 캡처(비전)' 토글, 기본 꺼짐)이 켜졌을 때만 도구 목록에 붙는다.
 * - 좌표 tap 대신 screen.items의 id로 누르는 tap_id를 기본 클릭 도구로 노출한다.
 * - 404(모델 없음)·429(한도)·5xx·네트워크 오류는 다음 모델로 순차 폴백한다.
 * - 401(키 오류)·429(한도 초과)는 사유를 분명히 남긴다.
 */
class OpenAiEngineSpec(
    /** "groq" / "nvidia" / "openrouter" / "zai" */
    val id: String,
    /** 화면·오류 문구에 쓰는 이름 */
    val label: String,
    val endpoint: String,
    val defaultModel: String,
    val fallbackModels: List<String>,
    /** 이 제공자에서 가장 안전한 토큰 상한 필드 이름 */
    val maxTokensField: String,
    /** 키 입력칸 안내 문구 */
    val keyPlaceholder: String,
    /** 한도 초과(429) 때 보여 줄 설명 */
    val rateNote: String,
    val extraHeaders: Map<String, String> = emptyMap(),
    /** v0.2.10: 대화 기록에 look_screen 이미지가 들어온 턴에만 쓰는 모델 목록(예: Z.ai `glm-4.6v-flash`). 비어 있으면 텍스트 모델을 그대로 쓴다. */
    val visionModels: List<String> = emptyList(),
    /** v0.2.10: 429(한도·동시성 제한)가 나면 다음 모델로 넘기기 전에 한 번 짧게 쉬었다가 같은 모델을 재시도한다. */
    val retryOnceOn429: Boolean = false,
    /**
     * v0.2.11: Z.ai GLM처럼 생각(thinking/reasoning)이 기본 켜짐인 엔진은 요청에 `"thinking":{"type":"disabled"}`를 넣는다.
     * 생각이 켜져 있으면 max_tokens(1024)를 추론에 다 써 버려 정답이 비거나 25초 타임아웃이 나서
     * "다른 모델로 재시도 중…" 폴백만 반복했다. 비전 모델(glm-4.6v-flash)은 이미지 턴에만 쓰므로 넣지 않는다.
     */
    val disableThinking: Boolean = false,
    /** 429 재시도 전 대기(ms). retry-after 헤더/본문 값이 있으면 그 값을 우선한다. */
    val retry429DelayMs: Long = 1500
)

object OpenAiCompatibleClient {

    // v0.2.8: 15초는 너무 짧아 응답이 오기 전에 끊겼다 → 연결 10초 · 응답 25초로 조정.
    private const val CONNECT_TIMEOUT = 10000
    private const val READ_TIMEOUT = 25000
    private const val MAX_ROUNDS = 10
    // v0.2.8 컨텍스트 다이어트: 매 턴 보내는 대화 기록을 최근 10개 항목으로 줄여 첫 응답을 빠르게.
    private const val MAX_HISTORY = 10
    private const val MAX_TOKENS = 1024
    // v0.2.10: 429 재시도는 짧게만 — 오래 기다리느니 다음 모델로 폴백하는 편이 빠르다.
    private const val MIN_429_RETRY_MS = 500L
    private const val MAX_429_RETRY_MS = 5000L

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
        val retryAfter: Long,
        val retryable: Boolean
    )

    // ------------------------------------------------------------------ 도구 9종 (OpenAI function 스키마)

    private fun p(type: String) = JSONObject().put("type", type)

    private fun fn(
        name: String,
        description: String,
        props: JSONObject,
        required: List<String>
    ): JSONObject {
        val params = JSONObject().put("type", "object").put("properties", props)
        val req = JSONArray()
        for (r in required) req.put(r)
        params.put("required", req)
        return JSONObject().put("type", "function").put(
            "function",
            JSONObject().put("name", name).put("description", description).put("parameters", params)
        )
    }

    private val TOOLS: JSONArray = JSONArray()
        .put(
            fn(
                "read_screen",
                "지금 화면을 다시 읽는다. 모든 도구 결과에 최신 화면(screen.items)이 함께 들어 있으므로 화면이 바뀌었는지 더 볼 때만 쓴다.",
                JSONObject(),
                emptyList()
            )
        )
        .put(
            fn(
                "tap_id",
                "screen.items 목록의 id 번호 항목을 누른다. 화면을 누를 때는 좌표 대신 항상 이 도구를 쓴다.",
                JSONObject().put("id", p("number")),
                listOf("id")
            )
        )
        .put(
            fn(
                "swipe",
                "화면을 (x, y)에서 (x2, y2)로 민다.",
                JSONObject()
                    .put("x", p("number")).put("y", p("number"))
                    .put("x2", p("number")).put("y2", p("number")),
                listOf("x", "y", "x2", "y2")
            )
        )
        .put(
            fn(
                "scroll",
                "화면을 스크롤한다. direction은 up/down/left/right 중 하나.",
                JSONObject().put("direction", p("string")),
                listOf("direction")
            )
        )
        .put(
            fn(
                "type",
                "포커스된 입력창에 text를 넣는다. submit이 true면 입력 뒤 검색·전송(엔터)까지 누른다.",
                JSONObject().put("text", p("string")).put("submit", p("boolean")),
                listOf("text")
            )
        )
        .put(
            fn(
                "key",
                "시스템 키를 누른다. name은 back/home/recents/enter/notifications 중 하나.",
                JSONObject().put("name", p("string")),
                listOf("name")
            )
        )
        .put(
            fn(
                "open_app",
                "앱 이름·줄임말·패키지명으로 앱을 연다. (카톡, 윱, 배민 등)",
                JSONObject().put("app", p("string")),
                listOf("app")
            )
        )
        .put(
            fn(
                "open_url",
                "주소를 브라우저로 연다.",
                JSONObject().put("url", p("string")),
                listOf("url")
            )
        )
        .put(
            fn(
                "play_youtube",
                "유튜브에서 검색어로 영상을 찾아 검색 결과 화면을 연다. 결과의 screen에서 첫 영상 항목 id를 tap_id로 눌러 재생 화면까지 들어가 확인한다.",
                JSONObject().put("query", p("string")),
                listOf("query")
            )
        )
        .put(
            fn(
                "tap_text",
                "화면에 보이는 글자(text 또는 설명)로 찾아 누른다. id를 모를 때 이름으로 누르는 보조 도구다.",
                JSONObject().put("text", p("string")),
                listOf("text")
            )
        )

    /** v0.2.12: 설정에서 '화면 캡처(비전)'를 켰을 때만 도구 목록에 넣는다(기본 꺼짐 = 순수 텍스트 트리). */
    private val LOOK_SCREEN_TOOL: JSONObject = fn(
        "look_screen",
        "지금 화면을 이미지로 직접 본다. 글자(screen.items)만으로 알 수 없을 때만 드물게 쓴다 — 아이콘만 있는 버튼, 영상 썸네일, 이미지 안의 내용.",
        JSONObject(),
        emptyList()
    )

    /** 비전 토글이 꺼져 있으면 look_screen을 아예 싣지 않는다. 켜져 있을 때만 맨 뒤에 붙인다. */
    private fun toolsFor(allowVision: Boolean): JSONArray {
        val arr = JSONArray()
        for (i in 0 until TOOLS.length()) arr.put(TOOLS.get(i))
        if (allowVision) arr.put(LOOK_SCREEN_TOOL)
        return arr
    }

    // ------------------------------------------------------------------ 에이전트 루프

    suspend fun runAgent(
        spec: OpenAiEngineSpec,
        apiKey: String,
        systemPrompt: String,
        model: String,
        history: MutableList<JSONObject>,
        userText: String,
        onStatus: (String) -> Unit = {},
        /** v0.2.12: 설정의 화면 캡처(비전) 토글. false면 look_screen 도구도 캡처도 쓰지 않는다. */
        allowVision: Boolean = false,
        /** v0.2.9 look_screen용 캡처 공급자. 실패·미지원이면 null을 돌려준다. */
        capture: (suspend () -> String?)? = null,
        executor: suspend (String, JSONObject) -> JSONObject
    ): AgentResult {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            return AgentResult(
                "${spec.label} API 키가 비어 있어. 설정에서 ${spec.label} API 키(${spec.keyPlaceholder})를 먼저 넣어 줘.",
                emptyList(), false, ""
            )
        }

        history.add(JSONObject().put("role", "user").put("content", userText))

        val notes = ArrayList<String>()
        var lastModel = model.trim().ifBlank { spec.defaultModel }

        repeat(MAX_ROUNDS) {
            onStatus("생각 중…")
            // v0.2.12 기록 다이어트: 오래된 tool 결과의 items를 {"ok": true}로 줄이고,
            // 비전이 꺼져 있으면 남아 있는 화면 캡처 이미지 메시지도 빼서 보낸다.
            dietHistory(history)
            if (!allowVision) stripImages(history)
            val messages = JSONArray()
            messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
            for (h in history) messages.put(h)

            // v0.2.10: look_screen 이미지가 기록에 들어 있으면 그 엔진의 비전 모델(예: Z.ai glm-4.6v-flash)로 보낸다.
            // v0.2.12: 비전 토글이 꺼져 있으면 이미지도 비전 모델 전환도 쓰지 않는다.
            val useVision = allowVision && spec.visionModels.isNotEmpty() && hasImageInput(history)
            val preferredModel = if (useVision) spec.visionModels.first() else lastModel

            val body = JSONObject()
                .put("model", preferredModel)
                .put("messages", messages)
                .put("tools", toolsFor(allowVision))
                .put("tool_choice", "auto")
                .put("temperature", 0.2)
                .put(spec.maxTokensField, MAX_TOKENS)

            // v0.2.11: 생각(thinking) 끄기 — 추론에 토큰·시간을 쓰지 않고 바로 답하게 한다.
            if (spec.disableThinking && !useVision) {
                body.put("thinking", JSONObject().put("type", "disabled"))
            }

            val attempt = callWithFallback(spec, key, preferredModel, body, onStatus, useVision)
            if (!attempt.ok) {
                trimHistory(history)
                return AgentResult(attempt.reason, notes, false, attempt.model)
            }
            // 비전 모델은 이미지가 기록에 남아 있는 동안에만 쓰고, 텍스트 모델 선택은 그대로 유지한다.
            if (!useVision) lastModel = attempt.model
            val message = attempt.content
            if (message == null) {
                trimHistory(history)
                return AgentResult("응답이 비어 있어.", notes, false, lastModel)
            }

            val toolCalls = message.optJSONArray("tool_calls")
            val contentText = if (message.isNull("content")) "" else message.optString("content").trim()

            if (toolCalls != null && toolCalls.length() > 0) {
                // v0.2.11: Z.ai가 arguments를 JSON 문자열이 아니라 객체로 보내는 경우가 있어 객체로 통일해 두고,
                // 기록에 되돌려 보낼 때는 다시 문자열로 바꾼다(대부분의 엔진이 문자열만 받는다).
                val calls = normalizeToolCalls(toolCalls)
                val assistant = JSONObject().put("role", "assistant")
                assistant.put("content", if (contentText.isEmpty()) JSONObject.NULL else contentText)
                assistant.put("tool_calls", stringifyToolCalls(calls))
                history.add(assistant)

                for (i in 0 until calls.length()) {
                    val call = calls.optJSONObject(i) ?: continue
                    val id = call.optString("id")
                    val f = call.optJSONObject("function") ?: continue
                    val name = f.optString("name")
                    val args = f.optJSONObject("arguments") ?: JSONObject()
                    notes.add(describeCall(name, args))
                    onStatus(statusFor(name, args))
                    var imageBase64: String? = null
                    val result = if (name == "look_screen") {
                        if (!allowVision) {
                            JSONObject().put(
                                "error",
                                "화면 캡처(비전)가 꺼져 있어. screen.items의 id로 tap_id(id)를 써서 진행해."
                            )
                        } else {
                            imageBase64 = try {
                                capture?.invoke()
                            } catch (e: Exception) {
                                null
                            }
                            if (imageBase64.isNullOrBlank()) {
                                JSONObject().put(
                                    "error",
                                    "화면 캡처를 하지 못했어(미지원 기기이거나 보안 화면). screen.items 글자 정보로 계속 진행해."
                                )
                            } else {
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
                    history.add(
                        JSONObject().put("role", "tool")
                            .put("tool_call_id", id)
                            .put("name", name)
                            .put("content", result.toString())
                    )
                    // v0.2.9: 캡처가 있으면 같은 턴에 이미지 user 메시지를 붙인다(비전 모델용).
                    val shot = imageBase64
                    if (!shot.isNullOrBlank()) {
                        val imageContent = JSONArray()
                            .put(
                                JSONObject().put("type", "text")
                                    .put("text", "방금 캡처한 화면이야. 이미지를 보고 다음 행동을 정해.")
                            )
                            .put(
                                JSONObject().put("type", "image_url")
                                    .put(
                                        "image_url",
                                        JSONObject().put("url", "data:image/jpeg;base64," + shot)
                                    )
                            )
                        history.add(
                            JSONObject().put("role", "user").put("content", imageContent)
                        )
                    }
                }
                return@repeat
            }

            history.add(JSONObject().put("role", "assistant").put("content", contentText))
            trimHistory(history)
            return AgentResult(contentText.ifBlank { "할 말을 만들지 못했어." }, notes, true, lastModel)
        }

        trimHistory(history)
        return AgentResult(
            "작업이 너무 길어져서 $MAX_ROUNDS 단계에서 멈췄어. 하던 일을 다시 말해 줘.",
            notes,
            false,
            lastModel
        )
    }

    /** v0.2.11: tool_calls[i].function.arguments를 JSONObject로 통일한다(문자열·객체·빈 값 모두). */
    private fun normalizeToolCalls(toolCalls: JSONArray): JSONArray {
        val out = JSONArray()
        for (i in 0 until toolCalls.length()) {
            val call = toolCalls.optJSONObject(i) ?: continue
            val copy = JSONObject(call.toString())
            val f = copy.optJSONObject("function") ?: continue
            val args = f.optJSONObject("arguments") ?: try {
                JSONObject(f.optString("arguments").ifBlank { "{}" })
            } catch (e: Exception) {
                JSONObject()
            }
            f.put("arguments", args)
            out.put(copy)
        }
        return out
    }

    /** v0.2.11: 기록에 되돌려 보낼 때 arguments를 JSON 문자열로 되돌린다. */
    private fun stringifyToolCalls(calls: JSONArray): JSONArray {
        val out = JSONArray()
        for (i in 0 until calls.length()) {
            val call = calls.optJSONObject(i) ?: continue
            val copy = JSONObject(call.toString())
            val f = copy.optJSONObject("function") ?: continue
            val args = f.opt("arguments")
            if (args is JSONObject) f.put("arguments", args.toString())
            out.put(copy)
        }
        return out
    }

    private fun describeCall(name: String, args: JSONObject): String {
        val extra = when (name) {
            "read_screen" -> "화면 읽기"
            "tap_id" -> "id " + args.optInt("id", -1)
            "tap" -> "(" + args.optInt("x") + ", " + args.optInt("y") + ")"
            "swipe" -> "밀기"
            "scroll" -> args.optString("direction")
            "type" -> args.optString("text").take(20)
            "key" -> args.optString("name")
            "open_app" -> args.optString("app", args.optString("text"))
            "open_url" -> args.optString("url", args.optString("text"))
            "play_youtube" -> args.optString("query", args.optString("text"))
            "tap_text" -> args.optString("text")
            "look_screen" -> "화면 캡처"
            else -> ""
        }
        return if (extra.isBlank()) name else "$name · $extra"
    }

    /** UI·HUD에 바로 보여 줄 진행 문구. */
    private fun statusFor(name: String, args: JSONObject): String = when (name) {
        "read_screen" -> "화면 보는 중…"
        "open_app" -> "'" + args.optString("app", args.optString("text")).take(16) + "' 여는 중…"
        "open_url" -> "주소 여는 중…"
        "tap_id" -> "id " + args.optInt("id", -1) + " 누르는 중…"
        "tap" -> "(" + args.optInt("x") + ", " + args.optInt("y") + ") 누르는 중…"
        "swipe" -> "밀어 넘기는 중…"
        "scroll" -> when (args.optString("direction").lowercase()) {
            "up" -> "위로 스크롤하는 중…"
            "down" -> "아래로 스크롤하는 중…"
            else -> "스크롤하는 중…"
        }
        "type" -> "'" + args.optString("text").take(16) + "' 입력 중…"
        "key" -> "키 누르는 중…"
        "play_youtube" -> "유튜브에서 '" + args.optString("query", args.optString("text")).take(16) + "' 찾는 중…"
        "tap_text" -> "'" + args.optString("text").take(16) + "' 누르는 중…"
        "look_screen" -> "화면 캡처하는 중…"
        else -> "처리 중…"
    }

    private fun trimHistory(history: MutableList<JSONObject>) {
        while (history.size > MAX_HISTORY) {
            if (history.isNotEmpty()) history.removeAt(0)
            while (history.isNotEmpty() && !isPlainUser(history[0])) history.removeAt(0)
        }
    }

    private fun isPlainUser(message: JSONObject): Boolean =
        message.optString("role") == "user" && message.has("content")

    /**
     * v0.2.12 기록 다이어트: 매 턴 보내기 전에 가장 최근 tool 결과만 items를 남기고,
     * 그보다 오래된 tool 결과는 {"ok": true}로 줄인다(오류였으면 짧은 error만 남김).
     * 지난 화면 덤프가 매 턴 컨텍스트를 불려 추론을 느리게 하지 않게 한다.
     */
    private fun dietHistory(history: MutableList<JSONObject>) {
        var lastTool = -1
        for (i in history.indices) {
            if (history[i].optString("role") == "tool") lastTool = i
        }
        if (lastTool <= 0) return
        for (i in 0 until lastTool) {
            val msg = history[i]
            if (msg.optString("role") != "tool") continue
            val old = try {
                JSONObject(msg.optString("content"))
            } catch (e: Exception) {
                null
            } ?: continue
            if (!old.has("items") && !old.has("screen") && !old.has("steps") && !old.has("error")) continue
            val slim = JSONObject()
            if (!old.optBoolean("ok", true) || old.has("error")) {
                slim.put("ok", old.optBoolean("ok", false))
                old.optString("error").takeIf { it.isNotBlank() }?.let { slim.put("error", it.take(160)) }
            } else {
                slim.put("ok", true)
            }
            msg.put("content", slim.toString())
        }
    }

    /** v0.2.12: 비전이 꺼져 있으면 기록에 남아 있는 화면 캡처 이미지 메시지도 빼고 보낸다(클라우드로 이미지가 가지 않게). */
    private fun stripImages(history: MutableList<JSONObject>) {
        for (msg in history) {
            if (msg.optString("role") != "user") continue
            val content = msg.opt("content")
            if (content !is JSONArray) continue
            var hasImage = false
            for (i in 0 until content.length()) {
                val part = content.optJSONObject(i) ?: continue
                if (part.optString("type") == "image_url") {
                    hasImage = true
                    break
                }
            }
            if (hasImage) msg.put("content", "(이전 화면 캡처는 비전이 꺼져 있어 생략됨)")
        }
    }

    /** v0.2.10: 보낼 기록에 look_screen이 붙인 image_url(content JSONArray)이 들어 있는지. */
    private fun hasImageInput(history: List<JSONObject>): Boolean {
        for (message in history) {
            val content = message.opt("content") ?: continue
            if (content !is JSONArray) continue
            for (i in 0 until content.length()) {
                val part = content.optJSONObject(i) ?: continue
                if (part.optString("type") == "image_url") return true
            }
        }
        return false
    }

    // ------------------------------------------------------------------ HTTP

    private suspend fun callWithFallback(
        spec: OpenAiEngineSpec,
        apiKey: String,
        preferred: String,
        bodyTemplate: JSONObject,
        onStatus: (String) -> Unit,
        useVision: Boolean = false
    ): Attempt = withContext(Dispatchers.IO) {
        val ordered = ArrayList<String>()
        if (useVision) {
            // v0.2.10: 이미지가 들어온 턴에는 그 엔진의 비전 모델만 쓴다 (예: Z.ai glm-4.6v-flash).
            ordered.addAll(spec.visionModels)
        } else {
            val pref = preferred.trim().ifBlank { spec.defaultModel }
            ordered.add(pref)
            for (m in spec.fallbackModels) if (!ordered.contains(m)) ordered.add(m)
        }

        var lastCode = 0
        var lastReason = ""
        var lastModel = ordered.firstOrNull() ?: preferred.trim().ifBlank { spec.defaultModel }
        var rateLimited = false
        var maxRetryAfter = 0L
        val failures = ArrayList<String>()

        for ((index, model) in ordered.withIndex()) {
            // v0.2.7: 정지(■) 버튼으로 취소하면 다음 모델로 넘어가기 전에 바로 멈춘다.
            if (!isActive) throw CancellationException("cancelled")
            // v0.2.7: 왜 재시도하는지 직전 실패 코드를 같이 보여 준다 (503, 429 등).
            if (index > 0) onStatus("다른 모델로 재시도 중 (${if (lastCode > 0) lastCode else "연결 오류"})…")
            val body = JSONObject(bodyTemplate.toString()).put("model", model)
            var attempt = callModel(spec, apiKey, model, body)
            // v0.2.11: 엔진이 thinking 필드를 모르는 모델(예: glm-4.5-flash)이면 400이 난다 → 그 필드만 빼고 한 번 더.
            // 400은 폴백 없이 끝나는 오류라, 문구를 안 가리고 thinking을 뺐을 때만 한 번 더 시도한다.
            if (!attempt.ok && attempt.code == 400 && body.has("thinking")) {
                onStatus("생각 모드 설정을 빼고 다시 시도 중…")
                body.remove("thinking")
                attempt = callModel(spec, apiKey, model, body)
            }
            // v0.2.10: 429(한도·동시성 제한)는 한 번만 짧게 쉬었다가 같은 모델을 재시도한다.
            if (!attempt.ok && attempt.code == 429 && spec.retryOnceOn429) {
                val waitMs = if (attempt.retryAfter > 0L) {
                    (attempt.retryAfter * 1000L).coerceIn(MIN_429_RETRY_MS, MAX_429_RETRY_MS)
                } else {
                    spec.retry429DelayMs
                }
                onStatus("한도 대기 중 (429) · 잠시 뒤 같은 모델로 한 번 더 시도…")
                delay(waitMs)
                if (!isActive) throw CancellationException("cancelled")
                attempt = callModel(spec, apiKey, model, body)
            }
            lastModel = model
            if (attempt.ok) return@withContext attempt
            lastCode = attempt.code
            lastReason = attempt.reason
            failures.add("$model → ${attempt.reason}")

            if (attempt.code == 401) {
                // 키 오류는 모델을 바꿔도 같다.
                return@withContext Attempt(
                    false, null, model, 401,
                    "${spec.label} API 키가 올바르지 않아 (401). 설정에서 ${spec.label} API 키를 다시 확인해 줘. " +
                        "키는 ${spec.keyPlaceholder} 형식이야.",
                    0, false
                )
            }
            if (attempt.code == 400 || attempt.code == 403 || attempt.code == 422) {
                return@withContext Attempt(
                    false, null, model, attempt.code,
                    "${spec.label} 요청 오류 (${attempt.code}): ${attempt.reason}",
                    0, false
                )
            }
            if (attempt.code == 429) {
                rateLimited = true
                if (attempt.retryAfter > maxRetryAfter) maxRetryAfter = attempt.retryAfter
            }
            // 404(모델 없음)·429(한도)·5xx·네트워크 오류는 다음 모델로 순차 폴백한다.
        }

        val reason = if (rateLimited) {
            val waitText = if (maxRetryAfter > 0) "${maxRetryAfter}초 뒤에" else "잠시 뒤에"
            val retryHeader = if (maxRetryAfter > 0) "retry-after ${maxRetryAfter}초" else "retry-after 없음"
            "${spec.label} 한도 초과 (429): ${spec.rateNote} ($retryHeader) — $waitText 다시 시도해 줘."
        } else {
            val head = if (lastCode > 0) "${spec.label} 오류 ($lastCode)" else "${spec.label} 오류"
            "$head: 모델 ${ordered.size}개 모두 실패 (마지막: $lastReason)"
        }
        Attempt(
            false, null, lastModel, lastCode,
            reason + "\n" + failures.distinct().joinToString("\n") { "· $it" },
            maxRetryAfter, false
        )
    }

    private fun callModel(spec: OpenAiEngineSpec, apiKey: String, model: String, body: JSONObject): Attempt {
        var connection: HttpURLConnection? = null
        return try {
            val endpoint = URL(spec.endpoint)
            connection = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Accept", "application/json")
                for ((name, value) in spec.extraHeaders) setRequestProperty(name, value)
            }
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() } ?: ""

            if (code !in 200..299) {
                val retryAfter = parseRetrySeconds(connection.getHeaderField("retry-after"), raw)
                return Attempt(
                    false, null, model, code,
                    "HTTP $code - ${errorMessage(raw)}",
                    retryAfter,
                    code in setOf(404, 429, 500, 502, 503)
                )
            }

            val parsed = JSONObject(raw)
            val choices = parsed.optJSONArray("choices")
            val message = choices?.optJSONObject(0)?.optJSONObject("message")
                ?: return Attempt(false, null, model, code, "응답 내용을 읽지 못했어", 0, true)
            Attempt(true, message, model, code, "", 0, false)
        } catch (e: SocketTimeoutException) {
            Attempt(false, null, model, 0, "타임아웃 - ${e.message ?: "응답 지연"}", 0, true)
        } catch (e: IOException) {
            Attempt(false, null, model, 0, "연결 오류 - ${e.message ?: "네트워크 문제"}", 0, true)
        } catch (e: Exception) {
            Attempt(false, null, model, 0, "오류 - ${e.message ?: "알 수 없는 오류"}", 0, true)
        } finally {
            connection?.disconnect()
        }
    }

    /** retry-after 헤더(초) 또는 본문의 "try again in 2.5s" 안내에서 대기 시간을 읽는다. */
    private fun parseRetrySeconds(header: String?, raw: String): Long {
        val h = header?.trim().orEmpty()
        h.toLongOrNull()?.let { return it.coerceAtLeast(0L) }
        h.toDoubleOrNull()?.let { return it.toLong().coerceAtLeast(0L) }
        val m = Regex("(?i)try again in\\s*([0-9.]+)\\s*s").find(raw)
        m?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let { return it.toLong() + 1 }
        return 0L
    }

    private fun errorMessage(raw: String): String {
        val parsed = try {
            val obj = JSONObject(raw)
            obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: obj.optJSONArray("errors")?.optJSONObject(0)?.optString("message")?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            null
        }
        return parsed ?: raw.trim().take(200).ifBlank { "요청 실패" }
    }
}
