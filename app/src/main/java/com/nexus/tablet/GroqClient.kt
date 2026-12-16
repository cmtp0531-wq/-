package com.nexus.tablet

import org.json.JSONObject

/**
 * v0.2.5: Groq 초고속 AI 엔진 (OpenAI 호환 chat/completions).
 * v0.2.6: 요청·폴백·도구 루프는 [OpenAiCompatibleClient]로 공통화하고, 여기서는 Groq 설정만 정의한다.
 *
 * - POST https://api.groq.com/openai/v1/chat/completions
 * - 기본 모델 openai/gpt-oss-20b → 404/429면 qwen/qwen3.8-27b → openai/gpt-oss-120b 순차 폴백
 * - 도구 9종(read_screen, tap, swipe, scroll, type, key, open_app, open_url, play_youtube)을
 *   OpenAI function 스키마로 전달하고, tool_calls → 실행 → role:"tool" 응답으로 최대 10라운드 돈다.
 */
object GroqClient {

    const val ENDPOINT = "https://api.groq.com/openai/v1/chat/completions"
    const val DEFAULT_MODEL = "openai/gpt-oss-20b"
    val FALLBACK_MODELS = listOf(
        "openai/gpt-oss-20b",
        "qwen/qwen3.8-27b",
        "openai/gpt-oss-120b"
    )

    val SPEC = OpenAiEngineSpec(
        id = "groq",
        label = "Groq",
        endpoint = ENDPOINT,
        defaultModel = DEFAULT_MODEL,
        fallbackModels = FALLBACK_MODELS,
        maxTokensField = "max_completion_tokens",
        keyPlaceholder = "gsk_...",
        rateNote = "Groq 무료 한도(분당 30회·하루 1,000회)에 걸렸어."
    )

    suspend fun runAgent(
        apiKey: String,
        systemPrompt: String,
        model: String,
        history: MutableList<JSONObject>,
        userText: String,
        onStatus: (String) -> Unit = {},
        allowVision: Boolean = false,
        capture: (suspend () -> String?)? = null,
        executor: suspend (String, JSONObject) -> JSONObject
    ): OpenAiCompatibleClient.AgentResult = OpenAiCompatibleClient.runAgent(
        spec = SPEC,
        apiKey = apiKey,
        systemPrompt = systemPrompt,
        model = model,
        history = history,
        userText = userText,
        onStatus = onStatus,
        allowVision = allowVision,
        capture = capture,
        executor = executor
    )
}
