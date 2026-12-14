package com.example.handtouch

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/**
 * v9 첫 화면. 화면은 세 칸뿐이다.
 *   위  : 얇은 한 줄 (상태 점 · 제어 · 설정)
 *   가운데: 블래키(clock.html) 크게
 *   아래 : 채팅창 (대화 · 입력 · 마이크)
 * 손 조종·접근성·자비스·커서 감도는 '제어'를 눌렀을 때만 내려오는 패널 안에 있다.
 */
class MainActivity : Activity() {
    companion object {
        const val REQ_PERMISSIONS = 1
        const val REQ_JARVIS = 2
        const val REQ_MIC = 3

        /** 캐릭터 화면이 보일 때만 연결. CamService 가 손·얼굴 위치를 여기로 보낸다. */
        var web: WebView? = null
    }

    private lateinit var prefs: Prefs
    private lateinit var view: WebView
    private lateinit var speaker: Speaker
    private lateinit var engine: ChatEngine
    private lateinit var mic: MicInput
    private lateinit var chat: ChatPanel
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var controls: LinearLayout
    private lateinit var speedText: TextView
    private var controlsOpen = false

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onResume() {
        super.onResume()
        if (!::view.isInitialized) return   // 가입 화면으로 넘어간 경우
        web = view
        refreshStatus()
    }

    override fun onPause() {
        if (::view.isInitialized) web = null
        super.onPause()
    }

    override fun onDestroy() {
        if (::speaker.isInitialized) speaker.shutdown()
        super.onDestroy()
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

        // ── 캐릭터 ────────────────────────────────────────────────────────────
        view = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            loadUrl("file:///android_asset/clock.html")
        }

        val root = FrameLayout(this).apply { setBackgroundColor(Ui.BG) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // ── 위: 얇은 한 줄 ─────────────────────────────────────────────────────
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(10), dp(4))
        }
        statusDot = View(this).apply { background = oval(Color.rgb(110, 110, 110)) }
        statusText = Ui.text(this, "", 11.5f, Ui.SUB)
        // 왼쪽(상태 점 + 글자)을 누르면 손 조종을 켜고 끈다.
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
            setOnClickListener { toggleTracking() }
        }
        left.addView(statusDot, LinearLayout.LayoutParams(dp(7), dp(7)).apply { rightMargin = dp(8) })
        left.addView(statusText, LinearLayout.LayoutParams(-2, -2))
        bar.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(chip("제어") { toggleControls() }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) })
        bar.addView(chip("⚙") { settings() }, LinearLayout.LayoutParams(-2, -2))
        col.addView(bar, LinearLayout.LayoutParams(-1, -2))

        // ── 가운데: 블래키 ─────────────────────────────────────────────────────
        val stage = FrameLayout(this)
        stage.addView(view, FrameLayout.LayoutParams(-1, -1))
        controls = controlPanel()
        stage.addView(controls, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
            leftMargin = dp(10)
            rightMargin = dp(10)
            topMargin = dp(6)
        })
        col.addView(stage, LinearLayout.LayoutParams(-1, 0, 1.55f))

        // ── 아래: 채팅창 ──────────────────────────────────────────────────────
        chat = ChatPanel(
            this,
            onSend = { send(it) },
            onMic = { mic.toggle() }
        )
        col.addView(chat, LinearLayout.LayoutParams(-1, 0, 1f))

        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

        // 키보드가 올라오면 채팅 입력칸이 가려지지 않게 아래 여백을 준다.
        root.setOnApplyWindowInsetsListener { v, insets ->
            val ime = insets.getInsets(WindowInsets.Type.ime()).bottom
            val base = dp(10)
            chat.setPadding(chat.paddingLeft, chat.paddingTop, chat.paddingRight, if (ime > 0) ime + dp(4) else base)
            insets
        }

        // ── 목소리·대화 엔진 ──────────────────────────────────────────────────
        speaker = Speaker(this, prefs).apply {
            onTalking = { on ->
                web?.evaluateJavascript(if (on) "talking(true)" else "talking(false)", null)
            }
            onNote = { msg -> chat.addNote(msg) }
        }
        engine = ChatEngine(
            this,
            prefs,
            mood = { m -> act(m) },
            onReply = { reply ->
                chat.busy(false)
                chat.addBot(reply)
                speaker.speak(reply)
            },
            onError = { msg ->
                chat.busy(false)
                chat.addNote(msg)
            }
        )
        mic = MicInput(
            this,
            onText = { text -> send(text) },
            onListening = { on -> chat.listening(on) },
            onError = { msg -> chat.addNote(msg) }
        )

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        refreshStatus()
    }

    private fun refreshStatus() {
        if (!::statusText.isInitialized) return
        val acc = TouchService.instance != null
        val cam = CamService.running
        statusText.text = when {
            cam -> "손 조종 중 · 눌러 정지"
            acc -> "대기 · 눌러 시작"
            else -> "접근성 꺼짐 · 눌러 시작"
        }
        (statusDot.background as? GradientDrawable)?.setColor(
            when {
                cam -> Ui.GOLD
                acc -> Color.rgb(120, 120, 120)
                else -> Ui.RED
            }
        )
    }

    // ── 작은 부품 ────────────────────────────────────────────────────────────
    private fun oval(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun chip(label: String, f: () -> Unit): TextView = TextView(this).apply {
        text = label
        setTextColor(Ui.SUB)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        background = Ui.round(this@MainActivity, Ui.PANEL2, 12, Ui.LINE)
        setPadding(dp(10), dp(5), dp(10), dp(5))
        gravity = Gravity.CENTER
        setOnClickListener { f() }
    }

    private fun controlPanel(): LinearLayout {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.round(this@MainActivity, Color.argb(245, 10, 10, 10), 18, Ui.LINE)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            visibility = View.GONE
        }
        fun tiny(label: String, primary: Boolean = false, f: () -> Unit): TextView = TextView(this).apply {
            text = label
            setTextColor(if (primary) Color.BLACK else Ui.TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            background = if (primary) Ui.round(this@MainActivity, Ui.GOLD, 12)
            else Ui.round(this@MainActivity, Ui.PANEL2, 12, Ui.LINE)
            setPadding(dp(6), dp(8), dp(6), dp(8))
            gravity = Gravity.CENTER
            setOnClickListener { f() }
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(tiny("접근성") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        row.addView(tiny("손 조종", true) { startTracking() },
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        row.addView(tiny("정지") { stopTracking() },
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        row.addView(tiny("자비스", true) { startJarvis() }, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(row, LinearLayout.LayoutParams(-1, -2))

        panel.addView(Ui.space(this, 8))

        val speed = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        speedText = Ui.text(this, "커서 감도 ${"%.2f".format(prefs.sensitivity)}×", 12f, Ui.TEXT)
        speed.addView(speedText, LinearLayout.LayoutParams(dp(104), -2))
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
        return panel
    }

    private fun toggleControls() {
        controlsOpen = !controlsOpen
        if (controlsOpen) {
            controls.visibility = View.VISIBLE
            controls.alpha = 0f
            controls.animate().alpha(1f).setDuration(150).start()
        } else {
            controls.visibility = View.GONE
        }
    }

    // ── 채팅 ────────────────────────────────────────────────────────────────
    private fun send(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        chat.addUser(t)
        if (prefs.geminiKey.isBlank()) {
            chat.addNote("설정(⚙)에서 Gemini API 키를 먼저 넣어 줘")
            return
        }
        chat.busy(true)
        engine.send(t)
    }

    private fun act(mode: String) {
        val safe = mode.replace("'", "").replace("\\", "")
        web?.evaluateJavascript("act('$safe')", null)
    }

    // ── 설정 ────────────────────────────────────────────────────────────────
    private fun settings() {
        val d = Dialog(this)
        d.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        d.window?.setDimAmount(0.75f)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.round(this@MainActivity, Ui.PANEL, 22, Ui.LINE)
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        box.addView(Ui.title(this, "설정", 22f))
        box.addView(Ui.space(this, 12))

        box.addView(Ui.text(this, "목소리 · ElevenLabs", 13f, Ui.GOLD))
        box.addView(Ui.space(this, 6))
        val elevenKey = Ui.field(this, "ElevenLabs API 키", prefs.elevenKey, secret = true)
        box.addView(elevenKey, LinearLayout.LayoutParams(-1, -2))
        box.addView(Ui.space(this, 6))
        val voice = Ui.field(this, "Voice ID", prefs.elevenVoice)
        box.addView(voice, LinearLayout.LayoutParams(-1, -2))
        box.addView(Ui.space(this, 4))
        box.addView(Ui.text(this, "비워 두면 기기 기본 한국어 목소리로 말해. Voice ID 는 ElevenLabs 의 Voices 에서 복사해.", 11.5f, Ui.SUB))
        box.addView(Ui.space(this, 8))
        box.addView(Ui.button(this, "목소리 미리 듣기", false) {
            prefs.elevenKey = elevenKey.text.toString()
            prefs.elevenVoice = voice.text.toString()
            speaker.speak("안녕, 나는 블래키야. 이 목소리로 말할게.")
        }, LinearLayout.LayoutParams(-1, -2))

        box.addView(Ui.space(this, 14))
        box.addView(Ui.text(this, "제미나이", 13f, Ui.GOLD))
        box.addView(Ui.space(this, 6))
        val key = Ui.field(this, "Gemini API 키", prefs.geminiKey, secret = true)
        box.addView(key, LinearLayout.LayoutParams(-1, -2))
        box.addView(Ui.space(this, 6))
        val chatModel = Ui.field(this, "채팅 모델", prefs.chatModel)
        box.addView(chatModel, LinearLayout.LayoutParams(-1, -2))
        box.addView(Ui.space(this, 6))
        val liveModel = Ui.field(this, "자비스(라이브) 모델", prefs.geminiModel)
        box.addView(liveModel, LinearLayout.LayoutParams(-1, -2))
        box.addView(Ui.space(this, 4))
        box.addView(Ui.text(this, "채팅은 gemini-3.8-flash 같은 보통 모델, 자비스는 models/gemini-4-live 처럼 -live 모델을 써.", 11.5f, Ui.SUB))

        box.addView(Ui.space(this, 14))
        val save = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        save.addView(Ui.button(this, "저장", true) {
            prefs.geminiKey = key.text.toString()
            prefs.chatModel = chatModel.text.toString()
            prefs.geminiModel = liveModel.text.toString()
            prefs.elevenKey = elevenKey.text.toString()
            prefs.elevenVoice = voice.text.toString()
            Toast.makeText(this, "저장했어", Toast.LENGTH_SHORT).show()
            d.dismiss()
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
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

    // ── 손 조종 ─────────────────────────────────────────────────────────────
    private fun startTracking() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS)
            else arrayOf(Manifest.permission.CAMERA)
            requestPermissions(needed, REQ_PERMISSIONS)
            return
        }
        startCam()
    }

    private fun startCam() {
        if (TouchService.instance == null) {
            chat.addNote("먼저 접근성에서 '손터치'를 켜 줘")
            return
        }
        startForegroundService(Intent(this, CamService::class.java))
        refreshStatus()
    }

    private fun stopTracking() {
        stopService(Intent(this, CamService::class.java))
        // 서비스가 꺼질 때까지 조금 기다렸다가 상태 점을 갱신한다.
        statusText.postDelayed({ refreshStatus() }, 600)
    }

    /** 상단 상태 점을 눌렀을 때: 켜져 있으면 끄고, 꺼져 있으면 켠다. */
    private fun toggleTracking() {
        if (CamService.running) stopTracking() else startTracking()
    }

    /** 자비스(라이브 음성 비서)는 카메라 서비스 안에서 같이 돈다. */
    private fun startJarvis() {
        if (prefs.geminiKey.isBlank()) {
            chat.addNote("설정(⚙)에서 Gemini API 키를 먼저 넣어 줘")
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
            chat.addNote("먼저 접근성에서 '손터치'를 켜 줘")
            return
        }
        startForegroundService(Intent(this, CamService::class.java).setAction("jarvis"))
        refreshStatus()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        fun granted(permission: String): Boolean {
            val i = permissions.indexOf(permission)
            return i >= 0 && i < grantResults.size && grantResults[i] == PackageManager.PERMISSION_GRANTED
        }
        when (requestCode) {
            REQ_PERMISSIONS -> {
                if (granted(Manifest.permission.CAMERA)) startCam()
                else chat.addNote("카메라 권한이 없으면 손 조종을 쓸 수 없어")
            }

            REQ_JARVIS -> {
                if (granted(Manifest.permission.CAMERA) && granted(Manifest.permission.RECORD_AUDIO)) startJarvisService()
                else chat.addNote("카메라·마이크 권한이 있어야 자비스를 쓸 수 있어")
            }
        }
    }
}
