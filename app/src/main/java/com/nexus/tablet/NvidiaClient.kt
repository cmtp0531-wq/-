package com.nexus.tablet

import org.json.JSONObject

/**
 * v0.2.6: NVIDIA NIM 초고속 무료 API 엔진 (OpenAI 호환 chat/completions).
 *
 * - POST https://integrate.api.nvidia.com/v1/chat/completions
 * - 헤더 Authorization: Bearer <nvapi-... 키>
 * - 기본 모델 openai/gpt-oss-20b → 404/429/500/503이면 nvidia/nemotron-3.5-lightning-30b-a3b
 *   → z-ai/glm-5.3-flash → nvidia/nemotron-3-ultra-550b-a55b → nvidia/nemotron-3-super-120b 순차 폴백
 * - 도구 9종은 Groq·OpenRouter와 똑같이 [OpenAiCompatibleClient]가 실행한다. (토큰 상한 필드는 NIM이 가장 안전한 max_tokens)
 */
object NvidiaClient {

    const val ENDPOINT = "https://integrate.api.nvidia.com/v1/chat/completions"

    /** 2026년 12월 NVIDIA NIM 무료 티어 기준 기본 모델. */
    const val DEFAULT_MODEL = "openai/gpt-oss-20b"

    /**
     * 공개 카탈로그(GET https://integrate.api.nvidia.com/v1/models)에서 실제 ID를 확인한 모델을 3번째 폴백부터 넣었다.
     * 카탈로그는 인증 없이 200으로 열리지만 `Vary: Authorization`이라 인증 키에는 목록이 더 넓다 —
     * 그래서 브리프의 기본 모델(openai/gpt-oss-20b)과 nemotron-3-super-120b은 그대로 두고, 확인된 모델을 사이에 보강한다.
     */
    val FALLBACK_MODELS = listOf(
        "openai/gpt-oss-20b",
        "nvidia/nemotron-3.5-lightning-30b-a3b",
        "z-ai/glm-5.3-flash",
        "nvidia/nemotron-3-ultra-550b-a55b",
        "nvidia/nemotron-3-super-120b"
    )

    val SPEC = OpenAiEngineSpec(
        id = "nvidia",
        label = "NVIDIA NIM",
        endpoint = ENDPOINT,
        defaultModel = DEFAULT_MODEL,
        fallbackModels = FALLBACK_MODELS,
        maxTokensField = "max_tokens",
        keyPlaceholder = "nvapi-...",
        rateNote = "NVIDIA NIM 무료 티어는 분당 40회 안팎이야."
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
