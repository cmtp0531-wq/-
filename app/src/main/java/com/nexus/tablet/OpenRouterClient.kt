package com.nexus.tablet

import org.json.JSONObject

/**
 * v0.2.6: OpenRouter 무료 모델 엔진 (OpenAI 호환 chat/completions).
 *
 * - POST https://openrouter.ai/api/v1/chat/completions
 * - 헤더: Authorization: Bearer <sk-or-v1-... 키>, HTTP-Referer: https://nexus.tablet, X-Title: NEXUS AI
 * - 기본 모델 google/gemma-4-31b-it:free → 404/429/503이면 nvidia/nemotron-3.5-super-vl:free
 *   → nvidia/nemotron-3-ultra-550b-a55b:free → nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free
 *   → openrouter/free(무료 모델 자동 라우터) 순차 폴백
 * - 모델 ID는 OpenRouter 공개 카탈로그(GET https://openrouter.ai/api/v1/models)에서 무료 + tools 지원으로 확인했다.
 * - 도구 9종은 Groq·NVIDIA와 똑같이 [OpenAiCompatibleClient]가 실행한다.
 */
object OpenRouterClient {

    const val ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"

    /** 무료 + function calling(tools) 지원이 확인된 기본 모델. */
    const val DEFAULT_MODEL = "google/gemma-4-31b-it:free"

    val FALLBACK_MODELS = listOf(
        "google/gemma-4-31b-it:free",
        "nvidia/nemotron-3.5-super-vl:free",
        "nvidia/nemotron-3-ultra-550b-a55b:free",
        "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free",
        "openrouter/free"
    )

    /** OpenRouter는 이 두 헤더로 앱을 식별해 무료 모델 순위·통계에 쓴다. */
    val HEADERS = mapOf(
        "HTTP-Referer" to "https://nexus.tablet",
        "X-Title" to "NEXUS AI"
    )

    val SPEC = OpenAiEngineSpec(
        id = "openrouter",
        label = "OpenRouter",
        endpoint = ENDPOINT,
        defaultModel = DEFAULT_MODEL,
        fallbackModels = FALLBACK_MODELS,
        maxTokensField = "max_tokens",
        keyPlaceholder = "sk-or-v1-...",
        rateNote = "무료 모델은 분당 20회·하루 50회까지고, 계정에 10달러 이상 충전하면 하루 1,000회로 늘어.",
        extraHeaders = HEADERS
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
