package com.nexus.tablet

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object GeminiClient {
    fun generate(apiKey: String, prompt: String): String {
        var connection: HttpURLConnection? = null
        return try {
            val endpoint = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash:generateContent?key=$apiKey"
            )
            connection = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20000
                readTimeout = 30000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            val body = JSONObject()
                .put("contents", JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(
                        JSONObject().put("text",
                            "너는 NEXUS라는 한국어 태블릿 비서야. 아직 실제 화면 조작 도구는 제한적으로만 제공돼. " +
                            "실행하지 않은 작업을 실행했다고 말하지 마. 위험하거나 중요한 작업은 사용자 확인을 요청해.\n사용자 요청: $prompt")
                    ))
                ))
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val response = stream.bufferedReader().use { it.readText() }
            if (connection.responseCode !in 200..299) {
                "Gemini 오류 (${connection.responseCode}): " +
                    (JSONObject(response).optJSONObject("error")?.optString("message") ?: "요청 실패")
            } else {
                val candidates = JSONObject(response).optJSONArray("candidates")
                candidates?.optJSONObject(0)?.optJSONObject("content")
                    ?.optJSONArray("parts")?.optJSONObject(0)?.optString("text")
                    ?: "응답 내용을 읽지 못했어."
            }
        } catch (e: Exception) {
            "연결 오류: ${e.message ?: "알 수 없는 오류"}"
        } finally {
            connection?.disconnect()
        }
    }
}
