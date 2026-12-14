package com.example.handtouch

import android.content.Context
import android.content.SharedPreferences

/**
 * 앱 설정 저장소.
 * 가입 정보, 제미나이 키·모델, 커서 감도, 기억한 얼굴 명단을 한 곳에서 읽고 쓴다.
 * (기기 밖으로 나가지 않고 MODE_PRIVATE 파일에만 저장한다.)
 */
class Prefs(ctx: Context) {
    private val p: SharedPreferences =
        ctx.applicationContext.getSharedPreferences("handtouch", Context.MODE_PRIVATE)

    private fun put(k: String, v: Any?) {
        val e = p.edit()
        when (v) {
            null -> e.remove(k)
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            is Long -> e.putLong(k, v)
            is Float -> e.putFloat(k, v)
            is String -> e.putString(k, v)
            else -> return
        }
        e.apply()
    }

    // ── 가입 / 로그인 ────────────────────────────────────────────────────────
    var signedIn: Boolean
        get() = p.getBoolean("signedIn", false)
        set(v) {
            put("signedIn", v)
        }

    var name: String
        get() = p.getString("name", "") ?: ""
        set(v) {
            put("name", v.trim())
        }

    var email: String
        get() = p.getString("email", "") ?: ""
        set(v) {
            put("email", v.trim())
        }

    /** 구글 계정으로 들어왔는지 */
    var google: Boolean
        get() = p.getBoolean("google", false)
        set(v) {
            put("google", v)
        }

    /** 지금 카메라가 보고 있는 사람 (얼굴 인식으로 바뀐다) */
    var currentUser: String
        get() = p.getString("currentUser", "") ?: ""
        set(v) {
            put("currentUser", v)
        }

    // ── 자비스(제미나이) ─────────────────────────────────────────────────────
    var geminiKey: String
        get() = p.getString("geminiKey", "") ?: ""
        set(v) {
            put("geminiKey", v.trim())
        }

    var geminiModel: String
        get() = fixModel(p.getString("geminiModel", DEFAULT_MODEL) ?: DEFAULT_MODEL)
        set(v) {
            put("geminiModel", v.trim().ifBlank { DEFAULT_MODEL })
        }

    /** 채팅창이 쓰는 일반 텍스트 모델 (자비스의 live 모델과 따로 둔다) */
    var chatModel: String
        get() = fixChatModel(p.getString("chatModel", DEFAULT_CHAT_MODEL) ?: DEFAULT_CHAT_MODEL)
        set(v) {
            put("chatModel", v.trim().ifBlank { DEFAULT_CHAT_MODEL })
        }

    // ── 목소리 (ElevenLabs) ──────────────────────────────────────────────────
    var elevenKey: String
        get() = p.getString("elevenKey", "") ?: ""
        set(v) {
            put("elevenKey", v.trim())
        }

    var elevenVoice: String
        get() = (p.getString("elevenVoice", DEFAULT_VOICE) ?: DEFAULT_VOICE).let {
            // v10: 예전에 저장된 구형 Default 보이스(pNIn...)는 새 계정에서 404 가 나므로 됨을 살린다.
            if (it.trim() == OLD_VOICE) DEFAULT_VOICE else it
        }
        set(v) {
            val t = v.trim()
            put("elevenVoice", if (t.isBlank() || t == OLD_VOICE) DEFAULT_VOICE else t)
        }

    // ── 커서 ────────────────────────────────────────────────────────────────
    var sensitivity: Float
        get() = p.getFloat("sensitivity", DEFAULT_SENSITIVITY)
        set(v) {
            put("sensitivity", v)
        }

    fun raw(): SharedPreferences = p

    companion object {
        /** 사용자가 키를 넣기 전에도 열리도록 두는 기본 모델 이름. 설정에서 바로 바꿀 수 있다. */
        const val DEFAULT_MODEL = "models/gemini-4-live"

        /** 채팅창 기본 모델. live 모델 이름을 넣어도 ChatEngine 이 이 이름으로 바꿔 부른다. */
        const val DEFAULT_CHAT_MODEL = "gemini-3.8-flash"

        /** v10: 2025-12-09 에 종료(shutdown)된 옛 기본 live 모델. 저장된 값을 만나면 DEFAULT_MODEL 로 살린다. */
        const val OLD_MODEL = "models/gemini-2.0-flash-live-001"

        /** v10: 2026-12-01 에 deprecated 된 옛 채팅 기본 모델. 만나면 DEFAULT_CHAT_MODEL 로 살린다. */
        const val OLD_CHAT_MODEL = "gemini-2.5-flash"

        /** ElevenLabs 기본 목소리(Warren, Infinity 보이스). 무료 API 로도 바로 동작한다. */
        const val DEFAULT_VOICE = "7QN34D2r3hCNwbOYIeK0"

        /** v10: 2026년 3월 이후 만들어진 계정에서 404·만료되는 구형 Default 보이스 */
        const val OLD_VOICE = "pNInz6obpgDQGcFmaJgB"

        /** v10: 모델 이름을 아직 못 받은 기기에서 자동 보정하는 함수 ("models/" 가 불거나 빠져도 같게 본다). */
        private fun fixModel(v: String): String {
            val bare = v.trim().removePrefix("models/")
            return if (bare == OLD_MODEL.removePrefix("models/")) DEFAULT_MODEL else v
        }

        private fun fixChatModel(v: String): String {
            val bare = v.trim().removePrefix("models/")
            return if (bare == OLD_CHAT_MODEL) DEFAULT_CHAT_MODEL else v
        }

        /** ElevenLabs 모델. 한국어가 되면서 빠른 모델. */
        const val ELEVEN_MODEL = "eleven_flash_v2_5"

        /** 커서 기본 감도. 너무 빠르다는 피드백을 받아 0.55 로 낮춰 두었다. */
        const val DEFAULT_SENSITIVITY = 0.55f

        const val MIN_SENSITIVITY = 0.2f
        const val MAX_SENSITIVITY = 1.4f

        /** 기억할 수 있는 얼굴 수 */
        const val MAX_FACES = 4
    }
}
