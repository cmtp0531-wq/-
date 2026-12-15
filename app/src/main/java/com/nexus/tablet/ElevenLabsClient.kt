package com.nexus.tablet

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * ElevenLabs 음성 출력. 받은 MP3를 캐시 폴더에 저장해 MediaPlayer로 재생한다.
 * 실패하면 UI에 정확한 사유(상태 코드 + ElevenLabs detail)를 돌려주고 호출한 쪽이 Android TTS로 넘어간다.
 */
object ElevenLabsClient {

    const val DEFAULT_VOICE_ID = "7QN34D2r3hCNwbOYIeK0" // Warren (무료 플랜에서 바로 되는 목소리)
    private val MODELS = listOf("eleven_flash_v2_5", "eleven_multilingual_v2")
    private const val CONNECT_TIMEOUT = 15000
    private const val READ_TIMEOUT = 30000
    private const val MAX_CHARS = 1800

    class Speech(val file: File?, val error: String?, val model: String)

    private class Call(val ok: Boolean, val bytes: ByteArray?, val reason: String, val retryable: Boolean)

    fun synthesize(context: Context, apiKey: String, voiceId: String, text: String): Speech {
        val key = apiKey.trim()
        val voice = voiceId.trim().ifBlank { DEFAULT_VOICE_ID }
        val body = text.trim().replace(Regex("\\s+"), " ").take(MAX_CHARS)

        if (key.isEmpty()) {
            return Speech(null, "ElevenLabs API 키가 비어 있어. 설정에서 키를 넣어 줘. (Android 기본 음성으로 대체)", "")
        }
        if (body.isEmpty()) {
            return Speech(null, "읽을 문장이 없어.", "")
        }

        val failures = ArrayList<String>()
        var lastModel = ""
        for (model in MODELS) {
            lastModel = model
            val call = request(key, voice, model, body)
            val data = call.bytes
            if (call.ok && data != null) {
                val file = File(context.cacheDir, "eleven_${System.currentTimeMillis()}.mp3")
                return try {
                    file.writeBytes(data)
                    prune(context, file)
                    Speech(file, null, model)
                } catch (e: Exception) {
                    Speech(null, "음성 파일 저장 실패: ${e.message ?: "알 수 없는 오류"}", model)
                }
            }
            failures.add("$model → ${call.reason}")
            if (!call.retryable) {
                return Speech(null, call.reason, model)
            }
        }
        return Speech(null, "ElevenLabs 실패: " + failures.joinToString(" / "), lastModel)
    }

    private fun request(apiKey: String, voiceId: String, model: String, text: String): Call {
        var connection: HttpURLConnection? = null
        return try {
            val endpoint = URL(
                "https://api.elevenlabs.io/v1/text-to-speech/$voiceId?output_format=mp3_44100_128"
            )
            connection = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "audio/mpeg")
                setRequestProperty("xi-api-key", apiKey)
            }
            val payload = JSONObject()
                .put("text", text)
                .put("model_id", model)
                .put(
                    "voice_settings",
                    JSONObject()
                        .put("stability", 0.5)
                        .put("similarity_boost", 0.8)
                        .put("style", 0.2)
                        .put("use_speaker_boost", true)
                )
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

            val code = connection.responseCode
            if (code in 200..299) {
                val bytes = connection.inputStream.use { it.readBytes() }
                if (bytes.isEmpty()) Call(false, null, "빈 음성 응답", true)
                else Call(true, bytes, "", false)
            } else {
                val raw = connection.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                val detail = detailOf(raw, code)
                Call(false, null, detail, code == 429 || code >= 500)
            }
        } catch (e: SocketTimeoutException) {
            Call(false, null, "타임아웃 - ${e.message ?: "응답 지연"}", true)
        } catch (e: IOException) {
            Call(false, null, "연결 오류 - ${e.message ?: "네트워크 문제"}", true)
        } catch (e: Exception) {
            Call(false, null, "오류 - ${e.message ?: "알 수 없는 오류"}", true)
        } finally {
            connection?.disconnect()
        }
    }

    /** 상태 코드를 사람이 읽을 수 있는 사유로 바꾼다. */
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
            401 -> "ElevenLabs 키가 올바르지 않아 (401 Unauthorized)"
            402 -> "ElevenLabs 무료 크레딧이 부족해 (402 Payment Required)"
            403 -> "이 키로는 쓸 수 없는 목소리야 (403 Forbidden)"
            404 -> "Voice ID를 찾지 못했어 (404 Not Found)"
            422 -> "이 문장은 ElevenLabs가 거부했어 (422 Unprocessable)"
            429 -> "ElevenLabs 요청 한도를 넘었어 (429 Too Many Requests)"
            else -> "ElevenLabs 오류 ($code)"
        }
        return "$label: $message"
    }

    /** 캐시 폴더에 이전 MP3가 쌓이지 않게 지금 파일만 남긴다. */
    private fun prune(context: Context, keep: File) {
        runCatching {
            context.cacheDir.listFiles { f -> f.name.startsWith("eleven_") && f.name.endsWith(".mp3") }
                ?.filter { it.absolutePath != keep.absolutePath }
                ?.forEach { it.delete() }
        }
    }
}
