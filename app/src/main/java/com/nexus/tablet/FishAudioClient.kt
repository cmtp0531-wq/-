package com.nexus.tablet

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Fish Audio 음성 출력 (v0.2.3).
 *
 * - 엔드포인트: POST https://api.fish.audio/v1/tts
 * - model 헤더: s3-pro-free (무료 개발자 티어 · $0.00, 한국어와 라이브러리 reference_id 지원)
 * - 응답은 JSON이 아니라 raw MP3 바이트 스트림이라 캐시 폴더에 .mp3로 저장한 뒤 MediaPlayer로 재생한다.
 * - s3-pro-free에서는 latency "low"가 지원되지 않으므로 항상 "normal"을 보낸다.
 * - 실패하면 상태 코드별 사유 + 서버가 준 message/detail을 그대로 돌려주고, 호출한 쪽이 Android TTS로 넘어간다.
 */
object FishAudioClient {

    /** s3-pro와 같은 모델을 $0로 쓰는 무료 개발자 티어 이름. model 요청 헤더로 나간다. */
    const val MODEL = "s3-pro-free"

    const val ENDPOINT = "https://api.fish.audio/v1/tts"

    private const val CONNECT_TIMEOUT = 15000
    private const val READ_TIMEOUT = 60000
    private const val MAX_CHARS = 1800
    private const val MAX_ATTEMPTS = 3

    class Speech(
        val file: File?,
        val error: String?,
        val model: String,
        val voiceId: String,
        val byteCount: Int
    )

    private class Call(
        val ok: Boolean,
        val bytes: ByteArray?,
        val reason: String,
        val retryable: Boolean,
        val code: Int
    )

    /**
     * 문장을 MP3로 받아 캐시에 저장한다.
     *
     * @param apiKey      Fish Audio API 키 (Bearer). 비어 있으면 실패 사유를 담아 돌려준다.
     * @param referenceId 목소리 ID (reference_id). 비어 있으면 요청에서 생략해 기본 목소리를 쓴다.
     */
    fun synthesize(
        context: Context,
        apiKey: String,
        referenceId: String,
        text: String
    ): Speech {
        val key = apiKey.trim()
        val voice = referenceId.trim()
        val body = text.trim().replace(Regex("\\s+"), " ").take(MAX_CHARS)

        if (key.isEmpty()) {
            return Speech(
                null,
                "Fish Audio API 키가 비어 있어. 설정 > 목소리에서 키를 넣어 줘. (Android 기본 음성으로 대체)",
                MODEL,
                voice,
                0
            )
        }
        if (body.isEmpty()) {
            return Speech(null, "읽을 문장이 없어.", MODEL, voice, 0)
        }

        var attempt = 1
        var call = request(key, voice, body)
        // 429/5xx만 잠깐 쉬었다 다시 시도한다. 401/402/400은 반복해도 같으니 바로 사유를 돌려준다.
        while (!call.ok && call.retryable && attempt < MAX_ATTEMPTS) {
            runCatching { Thread.sleep(700L * attempt) }
            attempt++
            call = request(key, voice, body)
        }

        val data = call.bytes
        if (call.ok && data != null) {
            val file = File(context.cacheDir, "fish_${System.currentTimeMillis()}.mp3")
            return try {
                file.writeBytes(data)
                prune(context, file)
                Speech(file, null, MODEL, voice, data.size)
            } catch (e: Exception) {
                Speech(null, "음성 파일 저장 실패: ${e.message ?: "알 수 없는 오류"}", MODEL, voice, 0)
            }
        }
        return Speech(null, call.reason, MODEL, voice, 0)
    }

    private fun request(apiKey: String, referenceId: String, text: String): Call {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                doOutput = true
                useCaches = false
                setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "audio/mpeg")
                setRequestProperty("model", MODEL)
            }

            val payload = JSONObject()
                .put("text", text)
                .put("format", "mp3")
                .put("mp3_bitrate", 128)
                .put("latency", "normal")
            if (referenceId.isNotEmpty()) {
                payload.put("reference_id", referenceId)
            }
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

            val code = connection.responseCode
            if (code in 200..299) {
                val bytes = connection.inputStream.use { it.readBytes() }
                val contentType = connection.contentType.orEmpty().lowercase()
                when {
                    bytes.isEmpty() ->
                        Call(false, null, "빈 음성 응답 (200 · 0 byte)", true, code)
                    // 200인데 JSON이 오면 메시지 본문을 그대로 사유로 쓴다.
                    bytes.size < 2048 && contentType.contains("json") -> {
                        val raw = String(bytes, Charsets.UTF_8)
                        Call(false, null, detailOf(raw, code), false, code)
                    }
                    else -> Call(true, bytes, "", false, code)
                }
            } else {
                val raw = connection.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                val fishCode = connection.getHeaderField("x-fish-error-code").orEmpty().trim()
                val detail = detailOf(raw, code)
                Call(
                    false,
                    null,
                    if (fishCode.isEmpty()) detail else "$detail [$fishCode]",
                    code == 429 || code >= 500,
                    code
                )
            }
        } catch (e: SocketTimeoutException) {
            Call(false, null, "타임아웃 - ${e.message ?: "응답 지연"}", true, 0)
        } catch (e: IOException) {
            Call(false, null, "연결 오류 - ${e.message ?: "네트워크 문제"}", true, 0)
        } catch (e: Exception) {
            Call(false, null, "오류 - ${e.message ?: "알 수 없는 오류"}", true, 0)
        } finally {
            connection?.disconnect()
        }
    }

    /** 상태 코드를 사람이 읽을 수 있는 사유로 바꾼다. 서버가 준 message/detail이 있으면 붙인다. */
    private fun detailOf(raw: String, code: Int): String {
        val extracted: String = try {
            val json = JSONObject(raw)
            val detail = json.opt("detail")
            when (detail) {
                is JSONObject -> detail.optString("message").ifBlank { detail.toString() }
                is String -> detail
                else -> json.optString("message").ifBlank { raw.trim().take(200) }
            }
        } catch (e: Exception) {
            raw.trim().take(200)
        }
        val message = extracted.ifBlank { "요청 실패" }

        val label = when (code) {
            400 -> "목소리 ID나 요청 값이 잘못됐어 (400 · reference_id를 확인해 줘)"
            401 -> "Fish Audio 키가 올바르지 않아 (401 Unauthorized)"
            402 -> "이 모델에 쓸 수 있는 크레딧이 없어 (402 · model이 s3-pro-free인지 확인)"
            403 -> "이 키로는 못 쓰는 목소리야 (403 Forbidden)"
            404 -> "목소리 ID를 찾지 못했어 (404 Not Found)"
            413 -> "문장이 너무 길어 (413)"
            422 -> "이 문장은 Fish Audio가 거부했어 (422 Unprocessable)"
            429 -> "Fish Audio 요청 한도를 넘었어 (429 Too Many Requests)"
            else -> "Fish Audio 오류 ($code)"
        }
        return "$label: $message"
    }

    /** 캐시 폴더에 이전 MP3가 쌓이지 않게 지금 파일만 남긴다. */
    private fun prune(context: Context, keep: File) {
        runCatching {
            context.cacheDir.listFiles { f -> f.name.startsWith("fish_") && f.name.endsWith(".mp3") }
                ?.filter { it.absolutePath != keep.absolutePath }
                ?.forEach { it.delete() }
        }
    }
}
