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
        get() = p.getString("geminiModel", DEFAULT_MODEL) ?: DEFAULT_MODEL
        set(v) {
            put("geminiModel", v.trim().ifBlank { DEFAULT_MODEL })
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
        const val DEFAULT_MODEL = "models/gemini-2.0-flash-live-001"

        /** 커서 기본 감도. 너무 빠르다는 피드백을 받아 0.55 로 낮춰 두었다. */
        const val DEFAULT_SENSITIVITY = 0.55f

        const val MIN_SENSITIVITY = 0.2f
        const val MAX_SENSITIVITY = 1.4f

        /** 기억할 수 있는 얼굴 수 */
        const val MAX_FACES = 4
    }
}
