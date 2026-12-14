package com.example.handtouch

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 블래키의 목소리.
 *  1) ElevenLabs 키가 있으면 https://api.elevenlabs.io/v1/text-to-speech/{voiceId} 로 mp3 를 받아 재생
 *  2) 키가 없거나 네트워크·API 오류가 나면 기기의 기본 한국어 TTS 로 대신 읽는다 (크래시 없이)
 * 재생이 시작되고 끝날 때 onTalking(true/false) 로 알려 주면 clock.html 의 입이 움직인다.
 */
class Speaker(private val ctx: Context, private val prefs: Prefs) {
    private companion object {
        const val TAG = "Speaker"
        const val MAX_CHARS = 900
    }

    /** 입 모양 on/off. 항상 메인 스레드에서 불린다. */
    var onTalking: ((Boolean) -> Unit)? = null

    /** "기본 목소리로 대신 읽을게" 같은 안내를 채팅창에 남길 때. */
    var onNote: ((String) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()
    private val json = "application/json; charset=utf-8".toMediaType()

    private var player: MediaPlayer? = null

    /** 말을 시작할 때마다 하나씩 올린다. 늦게 도착한 옛 응답을 버리는 데 쓴다. */
    private var generation = 0

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingLocal: String? = null

    // 같은 안내를 대답할 때마다 반복하지 않는다(채팅창이 시끄러워지지 않게).
    private var noKeyNoted = false
    private var lastNote = ""
    private var lastNoteAt = 0L

    /** 글자를 소리 내어 읽는다. 앞의 말은 끊는다. */
    fun speak(text: String) {
        val say = clean(text)
        if (say.isBlank()) return
        stop()
        val token = ++generation
        val key = prefs.elevenKey
        if (key.isBlank()) {
            if (!noKeyNoted) {
                noKeyNoted = true
                note("ElevenLabs 키가 없어서 기기 기본 목소리로 읽을게 (⚙ 에서 넣으면 블래키 목소리로 말해)")
            }
            fallback(say)
            return
        }
        val voice = prefs.elevenVoice.ifBlank { Prefs.DEFAULT_VOICE }
        val body = JSONObject()
            .put("text", say)
            .put("model_id", Prefs.ELEVEN_MODEL)
            .put(
                "voice_settings",
                JSONObject().put("stability", 0.45).put("similarity_boost", 0.75)
            )
        val req = Request.Builder()
            .url("https://api.elevenlabs.io/v1/text-to-speech/$voice")
            .header("xi-api-key", key)
            .header("Accept", "audio/mpeg")
            .post(body.toString().toRequestBody(json))
            .build()
        http.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                Log.w(TAG, "ElevenLabs 연결 실패", e)
                main.post {
                    if (token != generation) return@post
                    note("ElevenLabs 연결이 안 돼서 기기 목소리로 읽을게")
                    fallback(say)
                }
            }

            override fun onResponse(call: Call, res: Response) {
                res.use { r ->
                    if (!r.isSuccessful) {
                        val detail = runCatching {
                            JSONObject(r.body?.string().orEmpty())
                                .optJSONObject("detail")?.optString("message").orEmpty()
                        }.getOrDefault("")
                        Log.w(TAG, "ElevenLabs ${r.code} $detail")
                        main.post {
                            if (token != generation) return@post
                            note(if (detail.isBlank()) "ElevenLabs ${r.code} — 기기 목소리로 읽을게"
                            else "ElevenLabs ${r.code} ($detail) — 기기 목소리로 읽을게")
                            fallback(say)
                        }
                        return
                    }
                    val bytes = runCatching { r.body?.bytes() }.getOrNull()
                    if (bytes == null || bytes.isEmpty()) {
                        main.post {
                            if (token != generation) return@post
                            note("목소리 파일이 비어 와서 기기 목소리로 읽을게")
                            fallback(say)
                        }
                        return
                    }
                    val file = File(ctx.cacheDir, "blakey_voice.mp3")
                    val ok = runCatching { file.writeBytes(bytes); true }.getOrDefault(false)
                    main.post {
                        if (token != generation) return@post
                        if (!ok) {
                            note("목소리 파일을 저장하지 못해서 기기 목소리로 읽을게")
                            fallback(say)
                        } else {
                            play(file)
                        }
                    }
                }
            }
        })
    }

    private fun play(file: File) {
        val mp = MediaPlayer()
        player = mp
        mp.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        mp.setOnPreparedListener { p ->
            talking(true)
            runCatching { p.start() }.onFailure {
                Log.w(TAG, "재생을 시작하지 못했습니다", it)
                talking(false)
            }
        }
        mp.setOnCompletionListener { p ->
            talking(false)
            runCatching { p.release() }
            if (player === p) player = null
        }
        mp.setOnErrorListener { p, what, extra ->
            Log.w(TAG, "재생 오류 $what/$extra")
            talking(false)
            runCatching { p.release() }
            if (player === p) player = null
            note("목소리를 재생하지 못해서 기기 목소리로 읽을게")
            true
        }
        val ok = runCatching {
            mp.setDataSource(file.absolutePath)
            mp.prepareAsync()
        }.isSuccess
        if (!ok) {
            talking(false)
            runCatching { mp.release() }
            if (player === mp) player = null
        }
    }

    /** 지금 나오는 소리를 끊는다. */
    fun stop() {
        player?.let { p ->
            runCatching { p.stop() }
            runCatching { p.release() }
        }
        player = null
        runCatching { tts?.stop() }
        talking(false)
    }

    fun shutdown() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        ttsReady = false
        generation++
    }

    // ── 기기 기본 TTS (fallback) ─────────────────────────────────────────────
    private fun fallback(say: String) {
        if (ttsReady) {
            sayLocal(say)
            return
        }
        pendingLocal = say
        if (tts != null) return
        tts = TextToSpeech(ctx) { status ->
            main.post {
                ttsReady = status == TextToSpeech.SUCCESS
                if (!ttsReady) {
                    Log.w(TAG, "기기 TTS 를 열지 못했습니다 ($status)")
                    pendingLocal = null
                    return@post
                }
                runCatching { tts?.language = Locale.KOREAN }
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        talking(true)
                    }

                    override fun onDone(utteranceId: String?) {
                        talking(false)
                    }

                    override fun onError(utteranceId: String?) {
                        talking(false)
                    }
                })
                pendingLocal?.let { text ->
                    pendingLocal = null
                    sayLocal(text)
                }
            }
        }
    }

    private fun sayLocal(say: String) {
        val t = tts ?: return
        talking(true)
        val r = runCatching { t.speak(say, TextToSpeech.QUEUE_FLUSH, null, "blakey") }
        if (r.isFailure || r.getOrDefault(TextToSpeech.ERROR) == TextToSpeech.ERROR) talking(false)
    }

    private fun talking(on: Boolean) {
        main.post { onTalking?.invoke(on) }
    }

    private fun note(msg: String) {
        main.post {
            val now = SystemClock.uptimeMillis()
            if (msg == lastNote && now - lastNoteAt < 120_000) return@post
            lastNote = msg
            lastNoteAt = now
            onNote?.invoke(msg)
        }
    }

    /** 읽기 좋게 다듬는다: 마크다운·이모지·과한 공백 제거, 너무 길면 자른다. */
    private fun clean(text: String): String {
        var s = text
            .replace(Regex("```[\\s\\S]*?```"), " 코드는 화면에서 봐. ")
            .replace(Regex("\\[(.*?)]\\(.*?\\)"), "$1")
            .replace(Regex("[*_#`>|~]+"), " ")
            .replace(Regex("[\\uD800-\\uDFFF]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (s.length > MAX_CHARS) {
            val cut = s.lastIndexOfAny(charArrayOf('.', '!', '?', '다'), MAX_CHARS)
            s = s.substring(0, if (cut > 200) cut + 1 else MAX_CHARS).trim()
        }
        return s
    }
}
