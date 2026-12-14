@file:Suppress("DEPRECATION")   // GoogleSignIn(play-services-auth)은 최신 Credential Manager 이전 방식이라 경고가 난다

package com.example.handtouch

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException

/**
 * 앱을 처음 켰을 때 나오는 가입/로그인 화면. 배경은 검은색.
 *
 * 1) 구글: 웹 클라이언트 ID가 설정돼 있으면 Google Sign-In 으로 이메일+ID 토큰을 받는다.
 *    설정이 없어도 구글 계정 선택(signInIntent)까지만 시도하고, 실패하면 크래시 없이 안내만 하고
 *    이름·이메일로 시작하는 길을 남긴다.
 * 2) 이름/이메일로 시작: 네트워크나 구글 설정 없이도 가입이 끝난다.
 */
class SignInActivity : Activity() {
    companion object {
        private const val REQ_GOOGLE = 11
    }

    private lateinit var prefs: Prefs
    private lateinit var emailField: android.widget.EditText
    private lateinit var nameField: android.widget.EditText

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = Prefs(this)
        if (prefs.signedIn && prefs.name.isNotBlank()) {   // 이미 가입한 기기
            go()
            return
        }
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Ui.BG))

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@SignInActivity, 26), Ui.dp(this@SignInActivity, 70), Ui.dp(this@SignInActivity, 26), Ui.dp(this@SignInActivity, 40))
        }
        box.addView(Ui.title(this, "손터치", 40f))
        box.addView(Ui.space(this, 6))
        box.addView(Ui.text(this, "손으로 화면을 만지는 앱", 15f, Ui.GOLD))
        box.addView(Ui.space(this, 4))
        box.addView(Ui.text(this, "처음 한 번만 가입하면 돼.", 14f, Ui.SUB))
        box.addView(Ui.space(this, 34))

        box.addView(Ui.button(this, "Google 계정으로 계속하기", true) { google() }, LinearLayout.LayoutParams(-1, -2))
        box.addView(Ui.space(this, 8))
        box.addView(Ui.text(
            this,
            if (GoogleAuth.configured) "구글 계정으로 로그인해."
            else "지금은 구글 클라이언트 ID가 비어 있어서, 계정 선택이 안 되면 아래에 이름을 적어서 시작하면 돼.",
            11.5f, Ui.SUB
        ))
        box.addView(Ui.space(this, 26))

        box.addView(Ui.text(this, "또는", 12f, Ui.SUB), LinearLayout.LayoutParams(-1, -2).apply { gravity = Gravity.CENTER })
        box.addView(Ui.space(this, 12))

        nameField = Ui.field(this, "이름 (예: 이승후)")
        box.addView(nameField, LinearLayout.LayoutParams(-1, -2))
        box.addView(Ui.space(this, 8))
        emailField = Ui.field(this, "이메일 (안 적어도 됨)")
        box.addView(emailField, LinearLayout.LayoutParams(-1, -2))
        box.addView(Ui.space(this, 14))
        box.addView(Ui.button(this, "시작하기", false) { manual() }, LinearLayout.LayoutParams(-1, -2))

        box.addView(Ui.space(this, 26))
        box.addView(Ui.text(this, "가입 정보는 이 기기 안에만 저장돼. 얼굴은 최대 4명까지 기억할 수 있어.", 11.5f, Ui.SUB))

        setContentView(ScrollView(this).apply { setBackgroundColor(Ui.BG); addView(box) })
    }

    private fun manual() {
        val nm = nameField.text.toString().trim()
        if (nm.isBlank()) {
            Toast.makeText(this, "이름을 먼저 적어 줘", Toast.LENGTH_SHORT).show()
            return
        }
        finishSign(nm, emailField.text.toString().trim(), false)
    }

    private fun google() {
        runCatching {
            val b = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).requestEmail()
            if (GoogleAuth.configured) b.requestIdToken(GoogleAuth.WEB_CLIENT_ID)
            startActivityForResult(GoogleSignIn.getClient(this, b.build()).signInIntent, REQ_GOOGLE)
        }.onFailure {
            Toast.makeText(this, "구글 로그인을 열지 못했어. 이름을 적어서 시작해 줘", Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_GOOGLE) return
        if (resultCode != RESULT_OK) {
            Toast.makeText(this, "구글 로그인을 취소했어", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val acc = GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException::class.java)
            val mail = acc?.email.orEmpty()
            val nm = acc?.displayName.orEmpty().ifBlank { mail.substringBefore("@") }
            if (mail.isBlank() && nm.isBlank()) {
                Toast.makeText(this, "구글 계정 정보를 받지 못했어. 이름을 적어서 시작해 줘", Toast.LENGTH_LONG).show()
                return
            }
            finishSign(nm, mail, true)
        } catch (e: ApiException) {
            // 12500/12501/10 등: 이 기기·이 앱에 구글 로그인이 아직 설정되지 않은 경우
            Toast.makeText(
                this,
                "이 기기에서는 구글 로그인이 아직 안 돼(코드 ${e.statusCode}). 아래에 이름을 적어서 시작해 줘.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun finishSign(rawName: String, rawEmail: String, google: Boolean) {
        val mail = rawEmail.trim()
        val nm = rawName.trim().ifBlank { mail.substringBefore("@") }.ifBlank { "주인" }
        prefs.name = nm
        prefs.email = mail
        prefs.google = google
        prefs.currentUser = nm
        prefs.signedIn = true
        go()
    }

    private fun go() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
