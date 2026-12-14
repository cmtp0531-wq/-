package com.example.handtouch

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/**
 * 앱 첫 화면. 배경은 전부 검은색이다.
 * 캐릭터(clock.html)가 화면을 채우고, 아래 검은 패널에서 손 조종·자비스·설정을 다룬다.
 */
class MainActivity : Activity() {
    companion object {
        private const val REQ_PERMISSIONS = 1
        private const val REQ_JARVIS = 2

        /** 캐릭터 화면이 보일 때만 연결. CamService 가 손·얼굴 위치를 여기로 보낸다. */
        var web: WebView? = null
    }

    private lateinit var view: WebView
    private lateinit var prefs: Prefs
    private lateinit var speedText: TextView
    private lateinit var whoText: TextView

    override fun onResume() {
        super.onResume()
        if (!::view.isInitialized) return   // 가입 화면으로 넘어간 경우
        web = view
        refreshWho()
    }

    override fun onPause() {
        if (::view.isInitialized) web = null
        super.onPause()
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = Prefs(this)
        if (!prefs.signedIn) {
            startActivity(Intent(this, SignInActivity::class.java))
            finish()
            return
        }
        CamService.sensitivity = prefs.sensitivity
        window.setBackgroundDrawable(ColorDrawable(Ui.BG))

        view = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            loadUrl("file:///android_asset/clock.html")
        }

        val root = FrameLayout(this).apply { setBackgroundColor(Ui.BG) }
        root.addView(view, FrameLayout.LayoutParams(-1, -1))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.round(this@MainActivity, Color.argb(232, 0, 0, 0), 20, Ui.LINE)
            setPadding(Ui.dp(this@MainActivity, 14), Ui.dp(this@MainActivity, 10), Ui.dp(this@MainActivity, 14), Ui.dp(this@MainActivity, 12))
        }

        // 계정 줄
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        whoText = Ui.text(this, "", 13f, Ui.GOLD).apply {
            text = (prefs.currentUser.ifBlank { prefs.name }) + " · 손터치"
        }
        top.addView(whoText, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(Ui.button(this, "설정") { settings() }, LinearLayout.LayoutParams(-2, -2))
        panel.addView(top, LinearLayout.LayoutParams(-1, -2))

        panel.addView(Ui.space(this, 8))

        // 손 조종 줄
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun small(label: String, primary: Boolean = false, f: () -> Unit) {
            row.addView(Ui.button(this, label, primary, f), LinearLayout.LayoutParams(0, -2, 1f).apply {
                rightMargin = Ui.dp(this@MainActivity, 6)
            })
        }
        small("접근성 켜기") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        small("손 조종 시작", true) { startTracking() }
        small("정지") { stopService(Intent(this, CamService::class.java)) }
        small("자비스", true) { startJarvis() }
        panel.addView(row, LinearLayout.LayoutParams(-1, -2))

        panel.addView(Ui.space(this, 6))

        // 커서 속도(감도)
        val speed = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        speedText = Ui.text(this, "커서 감도 ${"%.2f".format(prefs.sensitivity)}×", 12.5f, Ui.TEXT)
        speed.addView(speedText, LinearLayout.LayoutParams(Ui.dp(this, 108), -2))
        val span = Prefs.MAX_SENSITIVITY - Prefs.MIN_SENSITIVITY
        speed.addView(SeekBar(this).apply {
            max = 100
            progress = (((prefs.sensitivity - Prefs.MIN_SENSITIVITY) / span) * 100).toInt().coerceIn(0, 100)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, v: Int, user: Boolean) {
                    val gain = Prefs.MIN_SENSITIVITY + span * v / 100f
                    CamService.sensitivity = gain
                    prefs.sensitivity = gain
                    speedText.text = "커서 감도 ${"%.2f".format(gain)}×"
                }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(speed, LinearLayout.LayoutParams(-1, -2))

        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            leftMargin = Ui.dp(this@MainActivity, 10)
            rightMargin = Ui.dp(this@MainActivity, 10)
            bottomMargin = Ui.dp(this@MainActivity, 10)
        })
        setContentView(root)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.insetsController?.hide(WindowInsets.Type.systemBars())
    }

    private fun refreshWho() {
        if (!::whoText.isInitialized) return
        whoText.text = (prefs.currentUser.ifBlank { prefs.name }) + " · 손터치"
    }

    // ── 설정 ────────────────────────────────────────────────────────────────
    private fun settings() {
        val d = Dialog(this)
        d.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        d.window?.setDimAmount(0.7f)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.round(this@MainActivity, Ui.PANEL, 22, Ui.LINE)
            setPadding(Ui.dp(this@MainActivity, 18), Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 18), Ui.dp(this@MainActivity, 16))
        }
        box.addView(Ui.title(this, "설정", 22f))
        box.addView(Ui.space(this, 4))
        box.addView(Ui.text(this, "제미나이(자비스) 연결", 13f, Ui.GOLD))
        box.addView(Ui.space(this, 6))

        val key = Ui.field(this, "Gemini API 키", prefs.geminiKey, secret = true)
        box.addView(key, LinearLayout.LayoutParams(-1, -2))
        box.addView(Ui.space(this, 6))
        val model = Ui.field(this, "모델 이름", prefs.geminiModel)
        box.addView(model, LinearLayout.LayoutParams(-1, -2))
        box.addView(Ui.space(this, 4))
        box.addView(Ui.text(this, "키는 이 기기에만 저장돼. 모델은 models/gemini-2.0-flash-live-001 처럼 live 모델 이름으로 적어 줘.", 11.5f, Ui.SUB))
        box.addView(Ui.space(this, 10))

        val save = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        save.addView(Ui.button(this, "저장", true) {
            prefs.geminiKey = key.text.toString()
            prefs.geminiModel = model.text.toString()
            Toast.makeText(this, "저장했어", Toast.LENGTH_SHORT).show()
            d.dismiss()
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = Ui.dp(this@MainActivity, 8) })
        save.addView(Ui.button(this, "닫기", false) { d.dismiss() }, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(save, LinearLayout.LayoutParams(-1, -2))

        box.addView(Ui.space(this, 14))
        val faces = FaceStore(this).list()
        box.addView(Ui.text(this, "얼굴 기억 ${faces.size} / ${Prefs.MAX_FACES}명", 13f, Ui.GOLD))
        box.addView(Ui.space(this, 6))
        box.addView(Ui.button(this, "얼굴 관리 (등록·삭제)", false) {
            d.dismiss()
            startActivity(Intent(this, FaceActivity::class.java))
        }, LinearLayout.LayoutParams(-1, -2))

        box.addView(Ui.space(this, 14))
        box.addView(Ui.text(this, "계정  ${prefs.name}${if (prefs.email.isNotBlank()) " · " + prefs.email else ""}", 12.5f, Ui.TEXT))
        box.addView(Ui.space(this, 6))
        box.addView(Ui.button(this, "로그아웃", false) {
            d.dismiss()
            prefs.signedIn = false
            startActivity(Intent(this, SignInActivity::class.java))
            finish()
        }, LinearLayout.LayoutParams(-1, -2))

        val scroll = android.widget.ScrollView(this).apply { addView(box) }
        d.setContentView(scroll)
        d.show()
        d.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT
        )
    }

    // ── 손 조종 시작 ────────────────────────────────────────────────────────
    private fun startTracking() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            // 알림 권한은 Android 13(API 33)부터 있다.
            val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS)
            else arrayOf(Manifest.permission.CAMERA)
            requestPermissions(needed, REQ_PERMISSIONS)
            return
        }
        startCam()
    }

    /** 접근성 서비스가 켜져 있을 때만 카메라 서비스를 띄운다. */
    private fun startCam() {
        if (TouchService.instance == null) {
            Toast.makeText(this, "먼저 '접근성 켜기'에서 '손터치'를 켜 주세요", Toast.LENGTH_SHORT).show()
            return
        }
        startForegroundService(Intent(this, CamService::class.java))
    }

    /**
     * 자비스(음성 비서)는 카메라 서비스 안에서 같이 돈다.
     * 그래서 카메라와 마이크 권한이 모두 있어야 켤 수 있다.
     */
    private fun startJarvis() {
        if (prefs.geminiKey.isBlank()) {
            Toast.makeText(this, "설정에서 제미나이 API 키를 먼저 넣어 주세요", Toast.LENGTH_LONG).show()
            settings()
            return
        }
        val need = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (need.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            val list = need.toMutableList()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) list.add(Manifest.permission.POST_NOTIFICATIONS)
            requestPermissions(list.toTypedArray(), REQ_JARVIS)
            return
        }
        startJarvisService()
    }

    private fun startJarvisService() {
        if (TouchService.instance == null) {
            Toast.makeText(this, "먼저 '접근성 켜기'에서 '손터치'를 켜 주세요", Toast.LENGTH_SHORT).show()
            return
        }
        startForegroundService(Intent(this, CamService::class.java).setAction("jarvis"))
    }

    /** 권한을 허용한 직후 바로 손 조종이 시작되게 한다. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        fun granted(permission: String): Boolean {
            val i = permissions.indexOf(permission)
            return i >= 0 && i < grantResults.size && grantResults[i] == PackageManager.PERMISSION_GRANTED
        }
        when (requestCode) {
            REQ_PERMISSIONS -> {
                if (granted(Manifest.permission.CAMERA)) startCam()
                else Toast.makeText(this, "카메라 권한이 없으면 손 조종을 쓸 수 없어요", Toast.LENGTH_LONG).show()
            }
            REQ_JARVIS -> {
                if (granted(Manifest.permission.CAMERA) && granted(Manifest.permission.RECORD_AUDIO)) startJarvisService()
                else Toast.makeText(this, "카메라·마이크 권한이 있어야 자비스를 쓸 수 있어요", Toast.LENGTH_LONG).show()
            }
        }
    }
}
