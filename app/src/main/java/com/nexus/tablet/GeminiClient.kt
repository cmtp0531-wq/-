package com.nexus.tablet

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

object GeminiClient {
    // 앞에서부터 시도하고, 과부하·한도·없는 모델이면 다음 걸로 넘어간다.
    private val MODELS = listOf(
        "gemini-3.5-flash-lite",
        "gemini-2.5-flash-lite",
        "gemini-3.8-flash"
    )
    private val RETRY_CODES = setOf(503, 429, 500, 404)
    private const val CONNECT_TIMEOUT = 20000
    private const val READ_TIMEOUT = 45000

    private val SYSTEM_PROMPT =
        "너는 NEXUS라는 한국어 태블릿 비서야. 아직 실제 화면 조작 도구는 제한적으로만 제공돼. " +
            "실행하지 않은 작업을 실행했다고 말하지 마. 위험하거나 중요한 작업은 사용자 확인을 요청해.\n사용자 요청: "

    private class Attempt(
        val ok: Boolean,
        val text: String,
        val code: Int,
        val reason: String,
        val retryable: Boolean
    )

    fun generate(apiKey: String, prompt: String): String {
        val key = apiKey.trim()
        if (key.isEmpty()) return "Gemini API 키가 비어 있어. 키를 입력해 줘."

        val failures = ArrayList<String>()
        var lastCode = 0
        for (model in MODELS) {
            val attempt = callModel(key, model, prompt)
            if (attempt.ok) return attempt.text
            if (attempt.code > 0) lastCode = attempt.code
            failures += "$model → ${attempt.reason}"
            if (!attempt.retryable) {
                // 키나 요청 자체가 잘못된 경우라 다른 모델로 넘어가도 결과가 같다.
                return "Gemini 오류 (${attempt.code}): ${attempt.reason}\n($model)"
            }
        }
        val head = if (lastCode > 0) "Gemini 오류 ($lastCode)" else "Gemini 오류"
        return "$head: 모델 ${MODELS.size}개 모두 실패\n" +
            failures.joinToString("\n") { "· $it" }
    }

    private fun callModel(apiKey: String, model: String, prompt: String): Attempt {
        var connection: HttpURLConnection? = null
        return try {
            val endpoint = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
            )
            connection = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            val body = JSONObject()
                .put("contents", JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(
                        JSONObject().put("text", SYSTEM_PROMPT + prompt)
                    ))
                ))
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() } ?: ""

            if (code !in 200..299) {
                Attempt(false, "", code, "HTTP $code - ${errorMessage(response)}", code in RETRY_CODES)
            } else {
                val text = JSONObject(response).optJSONArray("candidates")
                    ?.optJSONObject(0)?.optJSONObject("content")
                    ?.optJSONArray("parts")?.optJSONObject(0)?.optString("text")
                if (text.isNullOrBlank()) {
                    Attempt(false, "", code, "응답 내용을 읽지 못했어", true)
                } else {
                    Attempt(true, text, code, "", false)
                }
            }
        } catch (e: SocketTimeoutException) {
            Attempt(false, "", 0, "타임아웃 - ${e.message ?: "응답 지연"}", true)
        } catch (e: IOException) {
            Attempt(false, "", 0, "연결 오류 - ${e.message ?: "네트워크 문제"}", true)
        } catch (e: Exception) {
            Attempt(false, "", 0, "오류 - ${e.message ?: "알 수 없는 오류"}", true)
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
