package com.nexus.tablet

import org.json.JSONObject

/**
 * v0.2.12: Cloudflare Workers AI 엔진 (OpenAI 호환 chat/completions).
 *
 * - POST https://api.cloudflare.com/client/v4/accounts/{ACCOUNT_ID}/ai/v1/chat/completions
 * - 헤더: Authorization: Bearer <Cloudflare API Token>
 * - Account ID마다 엔드포인트가 달라서 [spec]으로 OpenAiEngineSpec을 동적으로 만든다.
 * - Workers Free 플랜도 하루 10,000 Neurons까지 무료(2026-12 문서 확인).
 *   유료 플랜 전용 모델(glm-5.x, kimi-k2.6/2.7, deepseek-v4.x, inkling-2-small)은 넣지 않는다.
 * - 기본 `@cf/zai-org/glm-4.7-flash` — 한국어 포함 100+ 언어, 131K 컨텍스트, 멀티턴 도구 호출, 무료.
 *   → `@cf/google/gemma-4-26b-a4b-it` (MoE, 함수 호출, 무료)
 *   → `@cf/openai/gpt-oss-20b` (함수 호출, 무료)
 *   → `@cf/meta/llama-3.3-70b-instruct-fp8-fast` (함수 호출, 무료) 순차 폴백.
 *   (브리프에 적힌 llama-3.1-8b-instruct-fast / qwen2.5-7b-instruct는 2026-12 카탈로그에서 내려가 없어서 쓰지 않는다.)
 * - 도구 호출은 [OpenAiCompatibleClient]가 실행한다(tap_id, tap_text 등).
 */
object CloudflareClient {

    const val ENDPOINT_PREFIX = "https://api.cloudflare.com/client/v4/accounts/"

    fun endpoint(accountId: String): String =
        "$ENDPOINT_PREFIX${accountId.trim()}/ai/v1/chat/completions"

    /** 무료 티어에서 도구 호출이 되고 한국어가 되는 기본 모델. */
    const val DEFAULT_MODEL = "@cf/zai-org/glm-4.7-flash"

    val FALLBACK_MODELS = listOf(
        "@cf/zai-org/glm-4.7-flash",
        "@cf/google/gemma-4-26b-a4b-it",
        "@cf/openai/gpt-oss-20b",
        "@cf/meta/llama-3.3-70b-instruct-fp8-fast"
    )

    fun spec(accountId: String): OpenAiEngineSpec = OpenAiEngineSpec(
        id = "cloudflare",
        label = "Cloudflare",
        endpoint = endpoint(accountId),
        defaultModel = DEFAULT_MODEL,
        fallbackModels = FALLBACK_MODELS,
        maxTokensField = "max_tokens",
        keyPlaceholder = "API Token",
        rateNote = "Cloudflare Workers AI 무료 한도(하루 10,000 Neurons)에 걸렸어. 잠시 뒤 다시 시도해 줘."
    )

    suspend fun runAgent(
        accountId: String,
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
        spec = spec(accountId),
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
