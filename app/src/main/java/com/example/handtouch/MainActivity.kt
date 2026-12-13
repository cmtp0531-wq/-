package com.example.handtouch

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.WebView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    companion object {
        private const val REQ_PERMISSIONS = 1
        var web: WebView? = null          // 캐릭터 화면이 보일 때만 연결
    }

    private lateinit var view: WebView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        view = WebView(this).apply {
            settings.javaScriptEnabled = true
            setBackgroundColor(Color.BLACK)
            loadUrl("file:///android_asset/clock.html")
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(0x99101426.toInt())
                setStroke(dp(1), 0x33FFFFFF)
            }
        }

        panel.addView(TextView(this).apply {
            text = "1번에서 접근성을 켜고, 2번으로 손 조종을 시작하세요."
            setTextColor(0xFFE6E7F5.toInt())
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(8))
        })
        panel.addView(makeButton("1. 접근성에서 ‘손터치’ 켜기") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        panel.addView(makeButton("2. 손 조종 시작") { onStartClicked() })
        panel.addView(makeButton("정지") { stopService(Intent(this, CamService::class.java)) })

        setContentView(FrameLayout(this).apply {
            addView(view)
            addView(
                panel,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                ).apply { setMargins(dp(16), 0, dp(16), dp(20)) }
            )
        })

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.insetsController?.hide(WindowInsets.Type.systemBars())
    }

    /** 카메라 권한이 있으면 바로 시작하고, 없으면 권한을 요청한다. */
    private fun onStartClicked() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS)
            } else {
                arrayOf(Manifest.permission.CAMERA)   // 13 미만에는 알림 권한이 없다
            }
            requestPermissions(needed, REQ_PERMISSIONS)
            return
        }
        startCam()
    }

    /** 접근성 서비스가 켜져 있을 때만 카메라 서비스를 띄운다. */
    private fun startCam() {
        if (TouchService.instance == null) {
            Toast.makeText(this, "먼저 1번에서 ‘손터치’ 접근성을 켜 주세요", Toast.LENGTH_SHORT).show()
            return
        }
        startForegroundService(Intent(this, CamService::class.java))
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_PERMISSIONS) return
        val camera = permissions.indexOf(Manifest.permission.CAMERA)
        val granted = camera >= 0 &&
            camera < grantResults.size &&
            grantResults[camera] == PackageManager.PERMISSION_GRANTED
        if (granted) {
            startCam()   // 허용 직후 바로 손 조종 시작
        } else {
            Toast.makeText(this, "카메라 권한이 없으면 손 조종을 쓸 수 없어요", Toast.LENGTH_SHORT).show()
        }
    }

    private fun makeButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        textSize = 14f
        isAllCaps = false
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onResume() {
        super.onResume()
        web = view
    }

    override fun onPause() {
        web = null
        super.onPause()
    }
}
