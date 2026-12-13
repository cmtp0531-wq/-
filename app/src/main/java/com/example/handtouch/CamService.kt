package com.example.handtouch

import android.accessibilityservice.AccessibilityService
import android.app.*
import android.content.pm.ServiceInfo
import android.graphics.*
import android.hardware.display.DisplayManager
import android.os.*
import android.util.Log
import android.view.Display
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.lifecycle.LifecycleService
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizerResult
import com.google.mediapipe.tasks.vision.facedetector.FaceDetector
import com.google.mediapipe.tasks.core.Delegate
import java.util.concurrent.Executors
import kotlin.math.hypot

class CamService : LifecycleService() {
    private companion object { const val TAG = "CamService" }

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
        var start: PointF? = null; var startAt = 0L
        var pose = ""; var since = 0L; var fired = false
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
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)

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
                    if (++frame % 3 == 0) {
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
        val found = r.landmarks().indices.sortedBy { r.landmarks()[it][0].x() }
        val slot = HashMap<Int, Int>()   // 손 칸(0=왼쪽, 1=오른쪽) -> 결과 번호
        if (found.size >= 2) { slot[0] = found[0]; slot[1] = found[1] }
        else if (found.size == 1) {
            val x = r.landmarks()[0][0].x()
            val near = (0..1).filter { hands[it].wrist != null }.minByOrNull { kotlin.math.abs(hands[it].wrist!!.x - x) }
            slot[near ?: if (x < 0.5f) 0 else 1] = 0
        }
        if (slot.isNotEmpty()) seenAt = SystemClock.uptimeMillis()
        for (i in 0..1) {
            val n = slot[i]
            if (n == null) {
                hands[i].apply { cur = null; wrist = null; start = null; pose = "" }
                touch.cursor(i, null, false)
            } else track(touch, i, r.landmarks()[n], r.gestures().getOrNull(n)?.firstOrNull()?.let { if (it.score() > 0.5f) it.categoryName() else "" } ?: "")
        }
        if (slot.isEmpty()) touch.hideDots()
    }

    private fun track(touch: TouchService, i: Int, p: List<NormalizedLandmark>, model: String) {
        val hand = hands[i]
        val other = hands[1 - i]
        val now = SystemClock.uptimeMillis()
        fun d(a: Int, b: Int) = hypot((p[a].x() - p[b].x()) * w, (p[a].y() - p[b].y()) * h)
        fun up(tip: Int) = d(tip, 0) > d(tip - 2, 0) * 1.1f
        val size = d(0, 9).coerceAtLeast(1f)
        val ratio = d(4, 8) / size
        val wrist = PointF(p[0].x(), p[0].y())
        val still = hand.wrist?.let { hypot(it.x - wrist.x, it.y - wrist.y) < 0.04f } ?: false
        hand.wrist = wrist
        val pinching = if (hand.start == null) ratio < 0.3f && d(8, 0) > d(5, 0) * 1.2f else ratio < 0.45f

        val pose = when {
            pinching -> ""
            up(12) && !up(8) && !up(16) && !up(20) -> "middle"
            model == "Open_Palm" || model == "Thumb_Up" || model == "Closed_Fist" -> model
            else -> ""
        }
        if (pose != hand.pose || (pose == "Open_Palm" && !still && !hand.fired)) { hand.pose = pose; hand.since = now; hand.fired = false }
        if (pose != "") {
            hand.start = null
            touch.cursor(i, null, false)
            val need = when (pose) { "middle" -> 250; "Thumb_Up" -> 400; else -> 600 }
            if (!hand.fired && now - hand.since > need && now - actionAt > 2500) {
                hand.fired = true; actionAt = now
                when (pose) {
                    "middle" -> emit("sulk")
                    "Thumb_Up" -> emit("study")
                    "Open_Palm" -> touch.capture()
                    else -> touch.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                }
            }
            return
        }
        if (!up(8) && !pinching) { hand.start = null; hand.cur = null; touch.cursor(i, null, false); return }

        val s = touch.screen()
        fun map(v: Float, len: Int) = ((v - 0.2f) / 0.6f).coerceIn(0f, 1f) * (len - 2) + 1
        val tx = map((p[4].x() + p[8].x()) / 2, s.width())
        val ty = map((p[4].y() + p[8].y()) / 2, s.height())
        val old = hand.cur ?: PointF(tx, ty)
        val a = (hypot(tx - old.x, ty - old.y) / 150f).coerceIn(0.2f, 0.9f)   // 느리면 안 떨리게, 빠르면 바로 따라감
        val c = PointF(old.x + (tx - old.x) * a, old.y + (ty - old.y) * a)
        hand.cur = c

        val from = hand.start
        if (from == null && pinching) { hand.start = c; hand.startAt = now }
        else if (from != null && !pinching) {
            hand.start = null
            val held = now - hand.startAt
            val tap = hypot(c.x - from.x, c.y - from.y) < 70f
            val stroke = from to (if (tap) from else c)
            val wait = other.pending?.takeIf { now - other.pendingAt < 700 }
            when {
                other.start != null -> { hand.pending = stroke; hand.pendingAt = now }   // 양손 확대/축소
                wait != null -> { other.pending = null; touch.gesture(listOf(wait, stroke), 300) }
                tap -> touch.gesture(listOf(stroke), if (held > 700) 700 else 60)
                MainActivity.web == null -> touch.gesture(listOf(stroke), held.coerceIn(120, 500))
            }
        }
        touch.cursor(i, c, hand.start != null)
        MainActivity.web?.evaluateJavascript("hand(${c.x / s.width()},${c.y / s.height()},${hand.start != null})", null)
    }

    override fun onDestroy() {
        alive = false
        TouchService.instance?.run { hideDots(); hideChar() }
        exec.execute { recognizer?.close(); faces?.close(); recognizer = null; faces = null }
        exec.shutdown()
        super.onDestroy()
    }
}
