package com.example.handtouch

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.*
import android.webkit.WebView

class MainActivity : Activity() {
    companion object {
        private const val REQ_PERMISSIONS = 1
        var web: WebView? = null   // 캐릭터 화면이 보일 때만 연결
    }

    private lateinit var view: WebView

    override fun onResume() { super.onResume(); web = view }
    override fun onPause() { web = null; super.onPause() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER }
        fun button(t: String, f: () -> Unit) = buttons.addView(Button(this).apply { text = t; setOnClickListener { f() } })
        button("1. 접근성에서 '손터치' 켜기") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        button("2. 손 조종 시작") { startTracking() }
        button("정지") { stopService(Intent(this, CamService::class.java)) }
        // 커서 속도는 버튼과 같은 줄에 두면 화면 폭에 밀려 안 보여서 한 줄 따로 둔다.
        val speed = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        speed.addView(TextView(this).apply { text = "커서 속도" })
        speed.addView(SeekBar(this).apply {
            max = 100
            progress = ((CamService.sensitivity - 0.4f) / 0.012f).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar, v: Int, user: Boolean) { CamService.sensitivity = 0.4f + v * 0.012f }
                override fun onStartTrackingTouch(b: SeekBar) {}
                override fun onStopTrackingTouch(b: SeekBar) {}
            })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 0, 20, 10)
            addView(buttons, LinearLayout.LayoutParams(-1, -2))
            addView(speed, LinearLayout.LayoutParams(-1, -2))
        }
        view = WebView(this).apply { settings.javaScriptEnabled = true; loadUrl("file:///android_asset/clock.html") }
        setContentView(FrameLayout(this).apply {
            addView(view)
            addView(box, FrameLayout.LayoutParams(-1, -2, android.view.Gravity.BOTTOM))
        })
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.insetsController?.hide(android.view.WindowInsets.Type.systemBars())
    }

    /** 카메라 권한이 있으면 바로 시작하고, 없으면 권한을 요청한다. */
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
            Toast.makeText(this, "먼저 1번에서 '손터치' 접근성을 켜 주세요", Toast.LENGTH_SHORT).show()
            return
        }
        startForegroundService(Intent(this, CamService::class.java))
    }

    /** 권한을 허용한 직후 바로 손 조종이 시작되게 한다. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_PERMISSIONS) return
        val camera = permissions.indexOf(Manifest.permission.CAMERA)
        val granted = camera >= 0 && camera < grantResults.size &&
            grantResults[camera] == PackageManager.PERMISSION_GRANTED
        if (granted) startCam()
        else Toast.makeText(this, "카메라 권한이 없으면 손 조종을 쓸 수 없어요", Toast.LENGTH_LONG).show()
    }
}
