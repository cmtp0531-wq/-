package com.example.handtouch

import android.accessibilityservice.AccessibilityService
import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.speech.tts.TextToSpeech
import android.graphics.*
import android.hardware.display.DisplayManager
import android.os.*
import android.util.Log
import android.view.Display
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.lifecycle.LifecycleService
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.Landmark
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facedetector.FaceDetector
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizerResult
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

class CamService : LifecycleService() {
    companion object {
        private const val TAG = "CamService"
        @Volatile var sensitivity = 1f   // 커서 속도 배율
    }

    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: GestureRecognizer? = null
    private var faces: FaceDetector? = null
    @Volatile private var w = 1f
    @Volatile private var h = 1f
    private var frame = 0
    private var alive = true
    private var seenAt = 0L
    private var gone = false
    private var actionAt = 0L
    private class Hand {
        var cur: PointF? = null; var wrist: PointF? = null
        var start: PointF? = null; var startAt = 0L; var dragging = false; val moved = PointF()
        var pose = ""; var since = 0L; var fired = false; var scrollAt = 0L; var twoAt = 0L
        var raw: PointF? = null; val last = PointF(); var speed = 0f; var time = 0L
        var pending: Pair<PointF, PointF>? = null; var pendingAt = 0L
    }
    private val hands = arrayOf(Hand(), Hand())

    private fun makeRecognizer(d: Delegate) = GestureRecognizer.createFromOptions(this, GestureRecognizer.GestureRecognizerOptions.builder()
        .setBaseOptions(BaseOptions.builder().setModelAssetPath("gesture_recognizer.task").setDelegate(d).build())
        .setRunningMode(RunningMode.LIVE_STREAM).setNumHands(2)
        .setMinHandDetectionConfidence(0.4f).setMinTrackingConfidence(0.4f)
        .setResultListener { r, _ -> main.post { if (alive) handle(r) } }
        .build())

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("c", "손터치", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "c").setContentTitle("손 조종 켜짐 (앱에서 정지)")
            .setSmallIcon(android.R.drawable.ic_menu_camera).build()
        // 자비스가 마이크를 같이 쓰므로 마이크 타입으로 띄운다.
        // 마이크 권한이 없거나 기기가 거부하면 마이크 없이(손 조종만) 띄워서 서비스가 죽지 않게 한다.
        try {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (t: Throwable) {
            Log.w(TAG, "마이크를 포함해 알림을 띄우지 못해 손 조종만 켭니다", t)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        }
        tts = TextToSpeech(this) { status -> if (status == TextToSpeech.SUCCESS) runCatching { tts?.language = java.util.Locale.KOREAN } }

        exec.execute {   // GPU는 사용하는 스레드에서 만들어야 함
            recognizer = runCatching { makeRecognizer(Delegate.GPU) }
                .recoverCatching { makeRecognizer(Delegate.CPU) }
                .onFailure { Log.e(TAG, "손 제스처 모델을 열지 못했습니다", it) }
                .getOrNull()
            faces = runCatching {
                FaceDetector.createFromOptions(this, FaceDetector.FaceDetectorOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("blaze_face_short_range.tflite").build())
                    .setRunningMode(RunningMode.IMAGE).build())
            }.onFailure { Log.e(TAG, "얼굴 감지 모델을 열지 못했습니다", it) }.getOrNull()
        }

        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            val analysis = ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(exec) { img ->
                try {
                    analysis.targetRotation = display.rotation   // 화면 회전 따라가기
                    val m = Matrix().apply { postRotate(img.imageInfo.rotationDegrees.toFloat()); postScale(-1f, 1f) }
                    val src = img.toBitmap()
                    val bmp = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
                    img.close()
                    w = bmp.width.toFloat(); h = bmp.height.toFloat()
                    val image = BitmapImageBuilder(bmp).build()
                    recognizer?.recognizeAsync(image, SystemClock.uptimeMillis())
                    if (++frame % 6 == 0) {
                        val box = faces?.detect(image)?.detections()?.firstOrNull()?.boundingBox()
                        main.post { if (alive) face(box) }
                    }
                } catch (t: Throwable) {
                    // 한 프레임이 실패해도 다음 프레임으로 넘어간다(이미지는 반드시 닫는다).
                    Log.w(TAG, "프레임을 처리하지 못했습니다", t)
                    try { img.close() } catch (_: Throwable) {}
                }
            }
            future.get().bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
        }, mainExecutor)
    }

    private var tts: TextToSpeech? = null
    private var jarvis: Jarvis? = null

    private fun speak(text: String) {
        val t = tts ?: return
        runCatching { t.language = java.util.Locale.KOREAN; t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis") }
            .onFailure { Log.w(TAG, "말하지 못했습니다", it) }
    }

    /** "자비스" 버튼/제스처로 켜고 끈다. */
    private fun toggleJarvis() {
        val cur = jarvis
        if (cur != null) { cur.stop(); jarvis = null; speak("자비스 꺼짐"); return }
        val j = Jarvis(this, { emit(it) }, { msg -> main.post { jarvis = null; speak(msg) } })
        if (j.start()) { jarvis = j; speak("자비스 켜짐") }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == "jarvis") toggleJarvis()
        return START_NOT_STICKY
    }

    private fun emit(mode: String) {
        val web = MainActivity.web
        if (web != null) { TouchService.instance?.hideChar(); web.evaluateJavascript("act('$mode')", null); return }
        val touch = TouchService.instance ?: return
        if (mode == "") { touch.hideChar(); return }
        touch.showChar(mode)
        main.removeCallbacksAndMessages("char")
        if (mode != "scared") main.postAtTime({ touch.hideChar() }, "char",
            SystemClock.uptimeMillis() + if (mode == "study") 12800 else 4600)
    }

    private fun face(box: RectF?) {
        val now = SystemClock.uptimeMillis()
        if (box != null) {
            seenAt = now
            if (gone) { gone = false; emit("") }
            MainActivity.web?.evaluateJavascript("face(${(box.centerX() / w - 0.5f) * 2.5f},${(box.centerY() / h - 0.5f) * 2.5f})", null)
        } else if (!gone && seenAt > 0 && now - seenAt > 60_000) { gone = true; emit("scared") }   // 자리 비움
    }

    private fun handle(r: GestureRecognizerResult) {
        val touch = TouchService.instance ?: return
        val all = r.landmarks()
        val found = all.indices.filter { all[it].size >= 21 }.sortedBy { all[it][0].x() }
        val slot = HashMap<Int, Int>()   // 손 칸(0=왼쪽, 1=오른쪽) -> 결과 번호
        if (found.size >= 2) { slot[0] = found[0]; slot[1] = found[1] }
        else if (found.size == 1) {
            val x = all[found[0]][0].x()
            val near = (0..1).filter { hands[it].wrist != null }.minByOrNull { abs(hands[it].wrist!!.x - x) }
            slot[near ?: 0] = found[0]
        }
        if (slot.isNotEmpty()) seenAt = SystemClock.uptimeMillis()
        for (i in 0..1) {
            val n = slot[i]
            if (n == null) {
                hands[i].apply { wrist = null; start = null; raw = null; pose = "" }
                touch.cursor(i, null, false)
            } else {
                // 결과 배열 길이가 손 개수보다 짧게 오는 경우가 있어 인덱스를 가드한다.
                val p = all.getOrNull(n) ?: emptyList()
                val q = r.worldLandmarks().getOrNull(n) ?: emptyList()
                val model = r.gestures().getOrNull(n)?.firstOrNull()
                    ?.let { if (it.score() > 0.5f) it.categoryName() else "" } ?: ""
                track(touch, i, p, q, model)
            }
        }
        if (slot.isEmpty()) touch.hideDots()
    }

    private fun track(touch: TouchService, i: Int, p: List<NormalizedLandmark>, q: List<Landmark>, model: String) {
        if (p.size < 21 || q.size < 21) return   // 관절이 덜 읽힌 프레임은 건너뛴다
        val hand = hands[i]
        val other = hands[1 - i]
        val now = SystemClock.uptimeMillis()
        // 3D 좌표로 판정해서 손을 돌리거나 기울여도 인식됨
        fun d(a: Int, b: Int): Float {
            val x = q[a].x() - q[b].x(); val y = q[a].y() - q[b].y(); val z = q[a].z() - q[b].z()
            return sqrt(x * x + y * y + z * z)
        }
        fun ext(tip: Int): Boolean {   // 가운데 마디가 60도 이내로 펴졌는지
            val m = q[tip - 3]; val j = q[tip - 2]; val t = q[tip]
            val dot = (j.x() - m.x()) * (t.x() - j.x()) + (j.y() - m.y()) * (t.y() - j.y()) + (j.z() - m.z()) * (t.z() - j.z())
            return dot > 0.5f * d(tip - 3, tip - 2) * d(tip - 2, tip)
        }
        val wrist = PointF(p[0].x(), p[0].y())
        val still = hand.wrist?.let { hypot(it.x - wrist.x, it.y - wrist.y) < 0.04f } ?: false
        hand.wrist = wrist
        val size = d(0, 9).coerceAtLeast(0.01f)
        val index = ext(8); val middle = ext(12); val ring = ext(16); val pinky = ext(20)
        val two = index && middle && !(ring && pinky)   // 약지가 살짝 펴져도 조작 자세로 인정
        if (two) hand.twoAt = now
        // 손끝이 손목에서 얼마나 멀리 있는지로 주먹(쥐기)을 판정
        val reach = (d(0, 8) + d(0, 12) + d(0, 16) + d(0, 20)) / 4 / size
        val grabbing = reach < if (hand.pose == "grab") 1.45f else 1.15f
        val mouse = hand.pose == "move" && now - hand.twoAt < 900
        val dx = (p[8].x() - p[5].x()) * w
        val dy = (p[8].y() - p[5].y()) * h

        val pose = when {
            model == "Thumb_Up" -> model
            index && pinky && !middle && !ring && minOf(d(4, 12), d(4, 16)) < 0.6f * size -> "hello"   // 엄지+새끼(전화 모양)
            two || (mouse && middle) -> "move"
            grabbing -> "grab"
            index && !middle && !ring && !pinky && abs(dy) > abs(dx) * 1.2f -> if (dy < 0) "up" else "down"
            !index && middle && !ring && !pinky -> "middle"
            pinky && !index && !middle && !ring -> "back"
            index && middle && ring && !pinky -> "jarvis"
            model == "Open_Palm" -> model
            else -> ""
        }
        if (pose != hand.pose || (pose == "Open_Palm" && !still && !hand.fired)) { hand.pose = pose; hand.since = now; hand.fired = false }

        val s = touch.screen()
        val c = hand.cur ?: PointF(s.width() * (0.5f + 0.15f * i), s.height() * 0.5f).also { hand.cur = it }

        if (pose != "move" && pose != "grab") {
            hand.raw = null; hand.start = null
            touch.cursor(i, c, false)
            if (pose == "up" || pose == "down") {   // 검지로 가리키는 동안 계속 스크롤
                if (now - hand.since > 400 && now - hand.scrollAt > 650) {
                    hand.scrollAt = now
                    touch.scroll(pose == "up")
                }
                return
            }
            val need = when (pose) { "middle" -> 250; "Thumb_Up", "back" -> 400; "jarvis" -> 900; else -> 600 }
            if (pose != "" && !hand.fired && now - hand.since > need && now - actionAt > 2500) {
                hand.fired = true; actionAt = now
                when (pose) {
                    "middle" -> emit("sulk")
                    "Thumb_Up" -> emit("study")
                    "Open_Palm" -> touch.capture()
                    "hello" -> speak("안녕하세요 추서율님")
                    "jarvis" -> toggleJarvis()
                    "back" -> touch.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                }
            }
            return
        }

        // 터치패드 방식 + 손떨림 방지. 손가락 뿌리(관절 5·9)는 까딱해도 거의 안 움직임
        val mx = (p[5].x() + p[9].x()) / 2
        val my = (p[5].y() + p[9].y()) / 2
        var moveX = 0f
        var moveY = 0f
        val old = hand.raw
        if (old == null) { hand.raw = PointF(mx, my); hand.last.set(mx, my); hand.speed = 0f }
        else {
            val dt = ((now - hand.time) / 1000f).coerceIn(0.01f, 0.1f)
            hand.speed += (hypot(mx - hand.last.x, my - hand.last.y) / dt - hand.speed) * 0.4f
            val cutoff = 1.5f + 15f * hand.speed          // 멈추면 떨림 제거, 움직이면 즉시 반응
            val a = 1f / (1f + 1f / (6.283f * cutoff * dt))
            val nx = old.x + (mx - old.x) * a
            val ny = old.y + (my - old.y) * a
            val gain = sensitivity * (4f + 14f * hand.speed).coerceAtMost(10f)
            moveX = (nx - old.x) * s.width() * gain
            moveY = (ny - old.y) * s.height() * gain
            old.set(nx, ny)
            hand.last.set(mx, my)
        }
        hand.time = now

        // 클릭 중에는 100px 넘게 움직이기 전까지 커서 고정
        if (hand.start != null && !hand.dragging) {
            hand.moved.offset(moveX, moveY)
            if (hand.moved.length() > 100f) { hand.dragging = true; moveX = hand.moved.x; moveY = hand.moved.y }
            else { moveX = 0f; moveY = 0f }
        }
        c.set((c.x + moveX).coerceIn(1f, s.width() - 1f), (c.y + moveY).coerceIn(1f, s.height() - 1f))

        // 검지 까딱(마우스 왼쪽 버튼) 또는 주먹 쥐기 = 누르기, 검지 펴기 = 떼기
        fun straight(tip: Int): Float {
            val a = tip - 3; val b = tip - 2
            return ((q[b].x() - q[a].x()) * (q[tip].x() - q[b].x()) + (q[b].y() - q[a].y()) * (q[tip].y() - q[b].y()) +
                (q[b].z() - q[a].z()) * (q[tip].z() - q[b].z())) / (d(a, b) * d(b, tip)).coerceAtLeast(1e-6f)
        }
        val bend = straight(8)
        val press = pose == "grab" || (bend < 0.7f && straight(12) > 0.7f)
        val release = pose == "move" && bend > 0.85f
        val from = hand.start
        if (from == null && press) {
            hand.start = PointF(c.x, c.y); hand.startAt = now; hand.dragging = false; hand.moved.set(0f, 0f)
        } else if (from != null && release) {
            hand.start = null
            val held = now - hand.startAt
            val stroke = from to (if (hand.dragging) PointF(c.x, c.y) else from)
            val wait = other.pending?.takeIf { now - other.pendingAt < 700 }
            when {
                other.start != null -> { hand.pending = stroke; hand.pendingAt = now }   // 양손 확대/축소
                wait != null -> { other.pending = null; touch.gesture(listOf(wait, stroke), 300) }
                !hand.dragging -> touch.gesture(listOf(stroke), if (held > 700) 700 else 60)
                MainActivity.web == null -> touch.gesture(listOf(stroke), held.coerceIn(120, 500))
            }
        }
        touch.cursor(i, c, hand.start != null)
        MainActivity.web?.evaluateJavascript("hand(${c.x / s.width()},${c.y / s.height()},${hand.start != null})", null)
    }

    override fun onDestroy() {
        alive = false
        jarvis?.stop(); jarvis = null
        runCatching { tts?.shutdown() }
        TouchService.instance?.run { hideDots(); hideChar() }
        exec.execute { recognizer?.close(); faces?.close(); recognizer = null; faces = null }
        exec.shutdown()
        super.onDestroy()
    }
}
