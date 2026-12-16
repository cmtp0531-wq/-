package com.nexus.tablet

import org.json.JSONObject

/**
 * v0.2.10: Z.ai (Zhipu GLM 국제 포털) 무료 모델 엔진 (OpenAI 호환 chat/completions).
 *
 * - POST https://api.z.ai/api/paas/v4/chat/completions
 * - 헤더: Authorization: Bearer <Z.ai API 키>, Content-Type: application/json
 * - 무료 텍스트 모델: glm-4.7-flash → 404/429/5xx면 glm-4.5-flash 순차 폴백.
 *   유료 모델(glm-4.7, glm-5.3-flash, glm-4.7-flashx 등)은 넣지 않는다 — 1113 잔액 부족으로 실패하거나 과금될 수 있다.
 * - look_screen으로 이미지(imageBase64)가 대화 기록에 들어온 턴에는 무료 비전 모델 glm-4.6v-flash로 자동 전환한다.
 * v0.2.11: 생각(thinking) 모드 끄기 — glm-4.7-flash는 기본이 강제 추론이라 max_tokens(1024)를 추론에 다 써
 *   정답이 비거나 25초 타임아웃이 나 "다른 모델로 재시도 중…" 폴백만 반복됐다.
 *   -> OpenAiEngineSpec.disableThinking = true로 `"thinking":{"type":"disabled"}`를 보낸다.
 * - Z.ai 무료 티어는 동시 요청 1개 제한이라 429가 나면 1.5초 쉬었다가 같은 모델을 한 번 재시도한 뒤
 *   그래도 실패하면 다음 모델로 폴백한다.
 * - 도구 10종은 Groq·NVIDIA·OpenRouter와 똑같이 [OpenAiCompatibleClient]가 실행한다.
 */
object ZaiClient {

    const val ENDPOINT = "https://api.z.ai/api/paas/v4/chat/completions"

    /** Z.ai 무료 티어 대표 텍스트 모델. */
    const val DEFAULT_MODEL = "glm-4.7-flash"

    /** 반드시 소문자 정확한 무료 모델 ID만 — 유료 모델을 넣으면 1113(잔액 부족)이나 과금이 난다. */
    val FALLBACK_MODELS = listOf(
        "glm-4.7-flash",
        "glm-4.5-flash"
    )

    /** look_screen 이미지가 들어온 턴에만 쓰는 무료 비전 모델. */
    val VISION_MODELS = listOf("glm-4.6v-flash")

    val SPEC = OpenAiEngineSpec(
        id = "zai",
        label = "Z.ai",
        endpoint = ENDPOINT,
        defaultModel = DEFAULT_MODEL,
        fallbackModels = FALLBACK_MODELS,
        maxTokensField = "max_tokens",
        keyPlaceholder = "id.secret",
        rateNote = "Z.ai 무료 티어는 동시 요청 1개 제한이야. 잠시 뒤 다시 시도해 줘.",
        visionModels = VISION_MODELS,
        retryOnceOn429 = true,
        retry429DelayMs = 1500L,
        // v0.2.11: glm-4.7-flash·glm-4.5-flash의 기본 생각(추론) 모드를 끈다. 비전 모델(glm-4.6v-flash) 턴에는 넣지 않는다.
        disableThinking = true
    )

    suspend fun runAgent(
        apiKey: String,
        systemPrompt: String,
        model: String,
        history: MutableList<JSONObject>,
        userText: String,
        onStatus: (String) -> Unit = {},
        /** v0.2.12: 설정의 화면 캡처(비전) 토글. 기본 꺼짐(순수 텍스트 트리). */
        allowVision: Boolean = false,
        /** v0.2.10 look_screen용 캡처 공급자. 실패·미지원이면 null을 돌려준다. */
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
