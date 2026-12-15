package com.nexus.tablet

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * ElevenLabs 음성 출력. 받은 MP3를 캐시 폴더에 저장해 MediaPlayer로 재생한다.
 * 실패하면 UI에 정확한 사유(상태 코드 + ElevenLabs detail)를 돌려주고 호출한 쪽이 Android TTS로 넘어간다.
 *
 * v0.2.1: 무료 계정에서 공유 라이브러리 보이스(Warren 등)를 부르면 402가 나므로,
 * 402/404가 나면 /v1/voices로 이 계정에서 실제로 쓸 수 있는 보이스를 받아
 * 첫 번째(공유가 아닌 premade 우선)로 자동 전환해 바로 다시 시도한다.
 */
object ElevenLabsClient {

    /** Rachel — 계정에 기본으로 들어 있는 premade 보이스. 무료 플랜에서도 API로 바로 된다. */
    const val DEFAULT_VOICE_ID = "21m00Tcm4TlvDq8ikWAM"

    private val MODELS = listOf("eleven_flash_v2_5", "eleven_multilingual_v2")
    private const val CONNECT_TIMEOUT = 15000
    private const val READ_TIMEOUT = 30000
    private const val MAX_CHARS = 1800

    class Voice(val id: String, val name: String, val category: String, val labels: String)

    class VoiceList(val voices: List<Voice>, val error: String?)

    class Speech(val file: File?, val error: String?, val model: String, val voiceId: String)

    private class Call(
        val ok: Boolean,
        val bytes: ByteArray?,
        val reason: String,
        val retryable: Boolean,
        val code: Int
    )

    /**
     * @param onVoiceSwitch 402/404 때문에 다른 보이스로 바꿔 성공했을 때 불린다(호출한 쪽이 저장).
     */
    fun synthesize(
        context: Context,
        apiKey: String,
        voiceId: String,
        text: String,
        onVoiceSwitch: ((Voice) -> Unit)? = null
    ): Speech {
        val key = apiKey.trim()
        var voice = voiceId.trim().ifBlank { DEFAULT_VOICE_ID }
        val body = text.trim().replace(Regex("\\s+"), " ").take(MAX_CHARS)

        if (key.isEmpty()) {
            return Speech(null, "ElevenLabs API 키가 비어 있어. 설정에서 키를 넣어 줘. (Android 기본 음성으로 대체)", "", voice)
        }
        if (body.isEmpty()) {
            return Speech(null, "읽을 문장이 없어.", "", voice)
        }

        val failures = ArrayList<String>()
        var lastModel = ""
        var switched = false

        for (model in MODELS) {
            lastModel = model
            var call = request(key, voice, model, body)

            if ((call.code == 402 || call.code == 404) && !switched) {
                val available = fetchAvailableVoices(key)
                val pick = pickVoice(available.voices, voice)
                if (pick == null) {
                    failures.add("허용 보이스 조회 실패 → ${available.error ?: "쓸 수 있는 보이스 없음"}")
                } else {
                    val retry = request(key, pick.id, model, body)
                    if (retry.ok) {
                        voice = pick.id
                        switched = true
                        onVoiceSwitch?.invoke(pick)
                        call = retry
                    } else {
                        failures.add("${pick.name}(${pick.id}) → ${retry.reason}")
                        call = retry
                    }
                }
            }

            val data = call.bytes
            if (call.ok && data != null) {
                val file = File(context.cacheDir, "eleven_${System.currentTimeMillis()}.mp3")
                return try {
                    file.writeBytes(data)
                    prune(context, file)
                    Speech(file, null, model, voice)
                } catch (e: Exception) {
                    Speech(null, "음성 파일 저장 실패: ${e.message ?: "알 수 없는 오류"}", model, voice)
                }
            }
            failures.add("$model → ${call.reason}")
            if (!call.retryable) {
                return Speech(null, call.reason, model, voice)
            }
        }
        return Speech(null, "ElevenLabs 실패: " + failures.joinToString(" / "), lastModel, voice)
    }

    /** GET /v1/voices — 이 API 키로 실제 쓸 수 있는 보이스만 골라 돌려준다. */
    fun fetchAvailableVoices(apiKey: String): VoiceList {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            return VoiceList(emptyList(), "ElevenLabs API 키를 먼저 넣어 줘.")
        }
        var connection: HttpURLConnection? = null
        return try {
            val endpoint = URL("https://api.elevenlabs.io/v1/voices")
            connection = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                setRequestProperty("xi-api-key", key)
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                VoiceList(emptyList(), detailOf(raw, code))
            } else {
                val arr = JSONObject(raw).optJSONArray("voices") ?: JSONArray()
                val all = ArrayList<Voice>()
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val id = item.optString("voice_id")
                    if (id.isBlank()) continue
                    val name = item.optString("name").ifBlank { id }
                    val category = item.optString("category").ifBlank { "unknown" }
                    val labelsObj = item.optJSONObject("labels")
                    val labels = if (labelsObj == null) {
                        ""
                    } else {
                        val keys = labelsObj.keys()
                        val sb = StringBuilder()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = labelsObj.optString(k)
                            if (v.isBlank()) continue
                            if (sb.isNotEmpty()) sb.append(" · ")
                            sb.append(v)
                        }
                        sb.toString()
                    }
                    all.add(Voice(id, name, category, labels))
                }
                val usable = all
                    .filter { !it.category.equals("shared", true) }
                    .sortedWith(compareBy({ if (it.category.equals("premade", true)) 0 else 1 }, { it.name.lowercase() }))
                val error = if (usable.isEmpty()) {
                    "이 계정에는 API로 쓸 수 있는 보이스가 없어. ElevenLabs 웹에서 내 보이스를 하나 만들어 줘."
                } else {
                    null
                }
                VoiceList(usable, error)
            }
        } catch (e: SocketTimeoutException) {
            VoiceList(emptyList(), "타임아웃 - ${e.message ?: "응답 지연"}")
        } catch (e: IOException) {
            VoiceList(emptyList(), "연결 오류 - ${e.message ?: "네트워크 문제"}")
        } catch (e: Exception) {
            VoiceList(emptyList(), "오류 - ${e.message ?: "알 수 없는 오류"}")
        } finally {
            connection?.disconnect()
        }
    }

    /** 지금 보이스 말고 쓸 수 있는 첫 보이스(공유 아님, premade 우선). */
    private fun pickVoice(voices: List<Voice>, current: String): Voice? {
        val usable = voices.filter { !it.category.equals("shared", true) }
        return usable.firstOrNull { it.id != current } ?: usable.firstOrNull()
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
                if (bytes.isEmpty()) Call(false, null, "빈 음성 응답", true, code)
                else Call(true, bytes, "", false, code)
            } else {
                val raw = connection.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                val detail = detailOf(raw, code)
                Call(false, null, detail, code == 429 || code >= 500, code)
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
            402 -> "이 보이스는 무료 계정 API에서 막혀 있어 (402 · 공유 라이브러리 보이스 또는 크레딧 부족)"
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
