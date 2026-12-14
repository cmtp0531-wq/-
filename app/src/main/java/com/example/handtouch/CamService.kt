package com.example.handtouch

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.Display
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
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
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * 앞면 카메라로 손·얼굴을 읽어 커서·제스처·캐릭터·자비스를 움직이는 포그라운드 서비스.
 *
 * v10 손동작 (핵심 4가지만 남긴다. 나머지 제스처는 손이 바뀌는 프레임에서
 *             엉뚱하게 발동해 "지맘대로" 눌리는 원인이었으므로 걷어냈다.)
 *  - 검지 하나 펴고 움직이기 : 커서 이동 (터치패드 상대이동 + One Euro 손떨림 보정)
 *  - 검지 까딱                : 클릭 (굽혔다 60~600ms 안에 펴면 클릭, 650ms 넘게 굽혔다 떼면 길게 누르기)
 *  - 검지+중지 펴고 밀기       : 위/아래/좌/우 스크롤 (80ms 이상 안정될 때만 진입)
 *  - 꽉 쥔 주먹               : 뒤로가기 (550ms 이상 유지 + 1000ms 쿨다운 + 앞 동작 뒤 700ms 조용한 시간)
 *
 * v10 안정화
 *  - 검지 굽힘 임계값을 현실화(CURL_BENT 0.20 / CURL_OPEN 0.48): 편 손가락이 살짝 힘만 빠져도
 *    클릭으로 오발되거나 빨간 점에 갇히던 문제를 없앤다.
 *  - 중지·약지·새끼 펴짐에 히스테리시스(켤 때 0.55 / 끌 때 0.30)를 둬 point ↔ scroll 이 1프레임마다 오가지 않게 한다.
 *  - 손이 1~2프레임 끊겨도 150ms 유예를 두고 커서 상태를 유지한다(리셋·튐 방지).
 *  - 한 프레임 이동량을 ±85px 로 제한하고 데드존을 0.0012 로 올려, 이상치 랜드마크가 들어와도 커서가 화면 밖으로 튀지 않는다.
 *
 * v8 에서 스레드를 나눴습니다.
 *  - camExec  : 카메라 프레임 → 비트맵 → GestureRecognizer (실시간, 이 스레드는 절대 막지 않는다)
 *  - faceExec : 얼굴 감지·얼굴 식별 (2초에 한 번, 느려도 손 인식에 영향 없음)
 *  - main     : 손 관절 해석 → 커서·클릭·스크롤 (결과가 밀리면 오래된 프레임은 버린다)
 */
class CamService : LifecycleService() {
    companion object {
        private const val TAG = "CamService"

        /** 로그에 찍히는 빌드 표식. 어느 빌드가 폰에 올라갔는지 확인할 때 쓴다. */
        const val BUILD_TAG = "v10"

        /** 손 조종이 돌고 있는지. 앱 첫 화면의 상태 점이 이 값을 본다. */
        @Volatile var running = false

        /** 커서 감도(배율). 앱 설정의 슬라이더가 이 값을 바꾼다. */
        @Volatile var sensitivity = Prefs.DEFAULT_SENSITIVITY

        /**
         * 검지 굽힘 판정. 이보다 굽으면 누름, 이보다 펴지면 뗌 (히스테리시스)
         * v10: 0.65/0.80 은 검지를 편 상태에서도 조금만 힘을 빼면 아래로 내려가 오발되고,
         *      0.80 을 못 넘어 빨간 점에 갇히는 원인이었다 → 확실히 굽혔을 때만(약 78° 이상) 누르고,
         *      자연스럽게 펴면(약 61° 위) 즉시 뗀다.
         */
        private const val CURL_BENT = 0.20f
        private const val CURL_OPEN = 0.48f

        /** 까딱 유지 시간(ms) → 클릭 / 길게 누르기 */
        private const val CLICK_MIN = 60L
        private const val CLICK_MAX = 600L
        private const val HOLD_MIN = 650L

        /** 중지·약지·새끼 펴짐 판정 히스테리시스: 켤 때 이 위, 이미 켜져 있으면 이 아래로 내려가야 끈다 */
        private const val EXT_ON = 0.55f
        private const val EXT_OFF = 0.30f

        /** 검지+중지 스크롤은 이만큼 안정적으로 유지돼야 진입한다(1프레임 흔들림 방지) */
        private const val SCROLL_STABLE = 80L

        /** 주먹 뒤로가기: 유지 시간 · 쿨다운 · 앞 동작 뒤 조용한 시간 */
        private const val FIST_HOLD = 550L
        private const val BACK_COOLDOWN = 1000L
        private const val QUIET_AFTER_ACTION = 700L

        /** 손 감지가 1~2프레임 끊겨도 이만큼은 버틴다(커서 리셋·튐 방지), 그리고 한 프레임 최대 이동량(px) */
        private const val MISS_GRACE = 150L
        private const val MAX_STEP = 85f

        /** 얼굴은 이 주기로만 본다. 손 제스처에 렉을 주지 않기 위해서. */
        private const val FACE_PERIOD = 2000L
        private const val FACE_WIDTH = 480
    }

    /** 카메라 프레임 → 제스처 인식 (절대 막히면 안 되는 스레드) */
    private val camExec = Executors.newSingleThreadExecutor()

    /** 얼굴 감지·식별 (느려도 되는 스레드) */
    private val faceExec = Executors.newSingleThreadExecutor()

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: GestureRecognizer? = null
    private var faces: FaceDetector? = null
    private var faceId: FaceId? = null
    private val prefs by lazy { Prefs(this) }
    private val store by lazy { FaceStore(this) }

    @Volatile private var w = 1f
    @Volatile private var h = 1f
    private var alive = true
    private var seenAt = 0L
    private var gone = false
    private var actionAt = 0L
    private var backAt = 0L
    private var who = ""
    private var whoAt = 0L

    /** 얼굴 작업이 겹치지 않게, 그리고 자주 돌지 않게 */
    private val faceBusy = AtomicBoolean(false)
    private var faceAt = 0L
    private var peopleAt = 0L
    @Volatile private var people: List<FaceStore.Person> = emptyList()

    /** 손 결과가 화면에서 밀려 쌓이지 않게 (오래된 프레임은 버린다) */
    private val handling = AtomicBoolean(false)

    /** 캐릭터 화면(자바스크립트) 호출은 초당 몇 번으로 제한한다 */
    private var jsAt = 0L

    private class Hand {
        var cur: PointF? = null
        var wrist: PointF? = null
        var raw: PointF? = null
        val last = PointF()
        var speed = 0f
        var time = 0L

        var pose = ""
        var since = 0L
        var fired = false
        var pointAt = 0L
        var pointSince = 0L

        // 검지 까딱(클릭)
        var bent = false
        var bentAt = 0L
        var lastClick = 0L
        var clickAt = 0L
        var actedSince = 0L
        val frozen = PointF()   // 누르는 동안 커서를 붙잡아 두는 좌표

        // 손떨림 보정
        val fx = OneEuro()
        val fy = OneEuro()

        // 두 손가락 스크롤
        var scrollRaw: PointF? = null
        var scrollX = 0f
        var scrollY = 0f
        var scrollAt = 0L

        // 손가락 펴짐 히스테리시스 상태 (중지·약지·새끼)
        var middleOn = false
        var ringOn = false
        var pinkyOn = false

        /** 손이 안 보이기 시작한 시각(0이면 보이는 중). 150ms 유예 판정에 쓴다. */
        var missingSince = 0L

        /** 검지+중지 스크롤 후보가 된 시각(0이면 후보 아님) */
        var scrollCand = 0L

        /** 손을 놓쳤을 때: 커서 자리는 남기고 움직임·누름 상태만 초기화 */
        fun forget() {
            wrist = null
            raw = null
            pose = ""
            bent = false
            pointAt = 0L
            pointSince = 0L
            scrollRaw = null
            scrollX = 0f
            scrollY = 0f
            scrollCand = 0L
            middleOn = false
            ringOn = false
            pinkyOn = false
            fx.reset()
            fy.reset()
        }
    }

    private val hands = arrayOf(Hand(), Hand())

    private fun makeRecognizer(d: Delegate) = GestureRecognizer.createFromOptions(this, GestureRecognizer.GestureRecognizerOptions.builder()
        .setBaseOptions(BaseOptions.builder().setModelAssetPath("gesture_recognizer.task").setDelegate(d).build())
        .setRunningMode(RunningMode.LIVE_STREAM).setNumHands(2)
        .setMinHandDetectionConfidence(0.4f).setMinHandPresenceConfidence(0.4f).setMinTrackingConfidence(0.4f)
        .setResultListener { r, _ ->
            // 화면이 밀려 결과가 쌓이면 지난 프레임은 버린다 → 지연이 누적되지 않는다.
            if (!handling.compareAndSet(false, true)) return@setResultListener
            main.post {
                try {
                    if (alive) handle(r)
                } catch (t: Throwable) {
                    Log.w(TAG, "손 결과를 처리하지 못했습니다", t)
                } finally {
                    handling.set(false)
                }
            }
        }
        .build())

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "손터치 $BUILD_TAG 시작")
        running = true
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
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) runCatching { tts?.language = java.util.Locale.KOREAN }
        }
        sensitivity = prefs.sensitivity

        camExec.execute {   // GPU는 사용하는 스레드에서 만들어야 함
            recognizer = runCatching { makeRecognizer(Delegate.GPU) }
                .recoverCatching { makeRecognizer(Delegate.CPU) }
                .onFailure { Log.e(TAG, "손 제스처 모델을 열지 못했습니다", it) }
                .getOrNull()
        }

        // 얼굴 모델은 얼굴 전용 스레드에서 연다(손 인식 시작을 늦추지 않게).
        faceExec.execute {
            faces = runCatching {
                FaceDetector.createFromOptions(this, FaceDetector.FaceDetectorOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("blaze_face_short_range.tflite").build())
                    .setRunningMode(RunningMode.IMAGE).build())
            }.onFailure { Log.w(TAG, "얼굴 감지 모델을 열지 못했습니다", it) }.getOrNull()
            faceId = FaceId(this).also { it.load() }
            people = runCatching { store.list() }.getOrDefault(emptyList())
            peopleAt = SystemClock.uptimeMillis()
        }

        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            val analysis = ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(camExec) { img ->
                try {
                    analysis.targetRotation = display.rotation   // 화면 회전 따라가기
                    val m = Matrix().apply { postRotate(img.imageInfo.rotationDegrees.toFloat()); postScale(-1f, 1f) }
                    val src = img.toBitmap()
                    val bmp = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
                    img.close()
                    if (bmp !== src) src.recycle()
                    w = bmp.width.toFloat()
                    h = bmp.height.toFloat()
                    // ① 손 제스처가 최우선. 이 스레드에서는 이것만 한다.
                    val image = BitmapImageBuilder(bmp).build()
                    runCatching { recognizer?.recognizeAsync(image, SystemClock.uptimeMillis()) }
                        .onFailure { Log.w(TAG, "제스처 프레임을 넘기지 못했습니다", it) }
                    // ② 얼굴은 따로 만든 작은 사본으로, 다른 스레드에서, 아주 가끔만.
                    maybeFace(bmp)
                } catch (t: Throwable) {
                    // 한 프레임이 실패해도 다음 프레임으로 넘어간다(이미지는 반드시 닫는다).
                    Log.w(TAG, "프레임을 처리하지 못했습니다", t)
                    try { img.close() } catch (_: Throwable) {}
                }
            }
            future.get().bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
        }, mainExecutor)
    }

    /**
     * 얼굴 감지·식별은 손 제스처 루프와 완전히 분리한다.
     * 카메라 프레임을 살짝 줄인 사본만 얼굴 스레드로 넘기고, 이 함수는 바로 돌아온다.
     */
    private fun maybeFace(bmp: Bitmap) {
        val now = SystemClock.uptimeMillis()
        if (now - faceAt < FACE_PERIOD) return
        faceAt = now
        if (!faceBusy.compareAndSet(false, true)) return
        val small = runCatching {
            val scale = (FACE_WIDTH.toFloat() / bmp.width).coerceAtMost(1f)
            val sw = (bmp.width * scale).toInt().coerceAtLeast(2)
            val sh = (bmp.height * scale).toInt().coerceAtLeast(2)
            Bitmap.createScaledBitmap(bmp, sw, sh, true)
        }.getOrNull()
        if (small == null) {
            faceBusy.set(false)
            return
        }
        faceExec.execute {
            try {
                val image = BitmapImageBuilder(small).build()
                val box = runCatching { faces?.detect(image)?.detections()?.firstOrNull()?.boundingBox() }.getOrNull()
                main.post { if (alive) face(box) }

                // 등록된 얼굴이 있을 때만 누구인지 확인한다(무거운 작업).
                if (SystemClock.uptimeMillis() - peopleAt > 15_000L) {
                    peopleAt = SystemClock.uptimeMillis()
                    people = runCatching { store.list() }.getOrDefault(people)
                }
                val fid = faceId
                if (fid != null && people.isNotEmpty()) {
                    val sig = runCatching { fid.signature(small) }.getOrNull()
                    val hit = if (sig != null) runCatching { store.match(sig.geo, sig.app) }.getOrNull() else null
                    main.post { if (alive) greet(hit?.name) }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "얼굴을 읽지 못했습니다", t)
            } finally {
                if (!small.isRecycled) small.recycle()
                faceBusy.set(false)
            }
        }
    }

    private var tts: TextToSpeech? = null
    private var jarvis: Jarvis? = null

    private fun speak(text: String) {
        val t = tts ?: return
        runCatching { t.language = java.util.Locale.KOREAN; t.speak(text, TextToSpeech.QUEUE_ADD, null, "jarvis") }
            .onFailure { Log.w(TAG, "말하지 못했습니다", it) }
    }

    /** "자비스" 버튼/제스처로 켜고 끈다. 키·모델은 앱 설정에서 읽는다. */
    private fun toggleJarvis() {
        val cur = jarvis
        if (cur != null) {
            cur.stop()
            jarvis = null
            speak("자비스 꺼짐")
            return
        }
        val key = prefs.geminiKey
        if (key.isBlank()) {
            speak("설정에서 제미나이 키를 먼저 넣어 주세요")
            return
        }
        val j = Jarvis(this, key, prefs.geminiModel, { emit(it) }, { msg ->
            main.post { jarvis = null; speak(msg) }
        })
        if (j.start()) {
            jarvis = j
            speak("자비스 켜짐")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == "jarvis") toggleJarvis()
        return START_NOT_STICKY
    }

    private fun emit(mode: String) {
        val web = MainActivity.web
        if (web != null) {
            TouchService.instance?.hideChar()
            web.evaluateJavascript("act('$mode')", null)
            return
        }
        // v9: 다른 앱을 쓰는 중에는 캐릭터 창을 겹쳐 띄우지 않는다(시야를 가리지 않게).
        TouchService.instance?.hideChar()
    }

    private fun face(box: RectF?) {
        val now = SystemClock.uptimeMillis()
        if (box != null) {
            seenAt = now
            if (gone) { gone = false; emit("") }
            MainActivity.web?.evaluateJavascript("face(${(box.centerX() / w - 0.5f) * 2.5f},${(box.centerY() / h - 0.5f) * 2.5f})", null)
        } else if (!gone && seenAt > 0 && now - seenAt > 60_000) {
            gone = true
            emit("scared")   // 자리 비움
        }
    }

    /** 얼굴이 누구인지 알아냈을 때. 같은 사람에게 2분마다 한 번만 인사한다. */
    private fun greet(name: String?) {
        if (name == null) return
        val now = SystemClock.uptimeMillis()
        val changed = name != who
        if (!changed && now - whoAt < 120_000) return
        who = name
        whoAt = now
        if (prefs.currentUser != name) prefs.currentUser = name
        val safe = name.replace("\\", "").replace("'", "").replace("\n", " ")
        val js = "who('$safe')"
        MainActivity.web?.evaluateJavascript(js, null)
        TouchService.instance?.charJs(js)
        speak("안녕하세요 ${safe}님")
    }

    private fun handle(r: GestureRecognizerResult) {
        val touch = TouchService.instance ?: return
        val all = r.landmarks()
        val now = SystemClock.uptimeMillis()
        val found = all.indices.filter { all[it].size >= 21 }.sortedBy { all[it][0].x() }
        val slot = HashMap<Int, Int>()   // 손 칸(0=왼쪽, 1=오른쪽) -> 결과 번호
        if (found.size >= 2) {
            slot[0] = found[0]; slot[1] = found[1]
        } else if (found.size == 1) {
            val x = all[found[0]][0].x()
            val near = (0..1).filter { hands[it].wrist != null }.minByOrNull { abs(hands[it].wrist!!.x - x) }
            slot[near ?: 0] = found[0]
        }
        if (slot.isNotEmpty()) seenAt = now
        for (i in 0..1) {
            val n = slot[i]
            val hand = hands[i]
            if (n == null) {
                // v10: 1~2프레임 순간 끊김으로 곧바로 리셋하면 커서가 홱 튄다.
                //      150ms 유예 뒤에야 초기화하고, 그 전에는 커서·제스처 상태를 그대로 둔다.
                if (hand.missingSince == 0L) hand.missingSince = now
                if (now - hand.missingSince >= MISS_GRACE &&
                    (hand.wrist != null || hand.pose.isNotEmpty() || hand.bent || hand.raw != null)
                ) {
                    hand.forget()
                    touch.cursor(i, null, false)
                }
            } else {
                hand.missingSince = 0L
                // 결과 배열 길이가 손 개수보다 짧게 오는 경우가 있어 인덱스를 가드한다.
                val p = all.getOrNull(n) ?: emptyList()
                val q = r.worldLandmarks().getOrNull(n) ?: emptyList()
                val model = r.gestures().getOrNull(n)?.firstOrNull()
                    ?.let { if (it.score() > 0.45f) it.categoryName() else "" } ?: ""
                track(touch, i, p, q, model)
            }
        }
        val allGone = hands.all { it.missingSince != 0L && now - it.missingSince >= MISS_GRACE }
        if (slot.isEmpty() && allGone) touch.hideDots()
    }

    private fun track(touch: TouchService, i: Int, p: List<NormalizedLandmark>, q: List<Landmark>, model: String) {
        if (p.size < 21 || q.size < 21) return   // 관절이 덜 읽힌 프레임은 건너뛴다
        val hand = hands[i]
        val now = SystemClock.uptimeMillis()

        // 3D 좌표로 판정해서 손을 돌리거나 기울여도 인식됨
        fun d(a: Int, b: Int): Float {
            val x = q[a].x() - q[b].x()
            val y = q[a].y() - q[b].y()
            val z = q[a].z() - q[b].z()
            return sqrt(x * x + y * y + z * z)
        }
        /** 마디가 곧은 정도(코사인). 1에 가까울수록 곧게 폄, 0 근처면 직각, 음수면 접음 */
        fun straight(tip: Int): Float {
            val a = tip - 3
            val b = tip - 2
            val v1x = q[b].x() - q[a].x(); val v1y = q[b].y() - q[a].y(); val v1z = q[b].z() - q[a].z()
            val v2x = q[tip].x() - q[b].x(); val v2y = q[tip].y() - q[b].y(); val v2z = q[tip].z() - q[b].z()
            val dot = v1x * v2x + v1y * v2y + v1z * v2z
            val n1 = sqrt(v1x * v1x + v1y * v1y + v1z * v1z)
            val n2 = sqrt(v2x * v2x + v2y * v2y + v2z * v2z)
            return dot / (n1 * n2).coerceAtLeast(1e-6f)
        }
        /**
         * 중지·약지·새끼 펴짐 판정(히스테리시스).
         * 켜진 손가락은 EXT_OFF 아래로 내려가야 꺼지고, 꺼진 손가락은 EXT_ON 을 넘어야 켜진다.
         * → 손을 흔들거나 두 손가락을 편 상태에서 1프레임 흔들려도 point ↔ scroll 이 오가지 않는다.
         */
        fun flex(tip: Int, on: Boolean) = if (on) straight(tip) > EXT_OFF else straight(tip) > EXT_ON

        hand.wrist = PointF(p[0].x(), p[0].y())
        val size = d(0, 9).coerceAtLeast(0.01f)
        val index = straight(8) > 0.5f
        val middle = flex(12, hand.middleOn)
        val ring = flex(16, hand.ringOn)
        val pinky = flex(20, hand.pinkyOn)
        hand.middleOn = middle
        hand.ringOn = ring
        hand.pinkyOn = pinky
        val curl = straight(8)   // 검지가 곧은 정도: 1=곧게 폄, 0=직각, 음수=접음
        // 손끝이 손바닥(관절 9)에서 얼마나 떨어져 있는지 → 주먹 판정
        val fold = (d(9, 8) + d(9, 12) + d(9, 16) + d(9, 20)) / 4f / size

        // v10: 핵심 4동작만. 손 전환 프레임에서 엉뚱하게 발동하던 palm·pinky·jarvis·middle·thumbup·hello 는 없앴다.
        var pose = when {
            index && middle && !ring && !pinky -> "scroll"     // 두 손가락 = 스크롤
            index && !middle && !ring && !pinky -> "point"     // 검지 하나 = 커서
            !index && !middle && !ring && !pinky && fold < 1.05f -> "fist"   // 꽉 쥔 주먹 = 뒤로가기
            else -> ""
        }
        // 스크롤 진입은 80ms 이상 안정적으로 유지될 때만. 그 전까지는 이전 동작(검지 커서)을 따른다.
        if (pose == "scroll" && hand.pose != "scroll") {
            if (hand.scrollCand == 0L) hand.scrollCand = now
            if (now - hand.scrollCand < SCROLL_STABLE) pose = "point"
        } else if (pose != "scroll") {
            hand.scrollCand = 0L
        }
        if (pose != hand.pose) {
            hand.pose = pose
            hand.since = now
            hand.fired = false
            if (pose == "point") hand.pointSince = now
            if (pose != "scroll") {
                hand.scrollRaw = null
                hand.scrollX = 0f
                hand.scrollY = 0f
            }
        }

        val s = touch.screen()
        val c = hand.cur ?: PointF(s.width() * (0.5f + 0.12f * i), s.height() * 0.55f).also { hand.cur = it }

        // ── 검지 까딱 = 클릭 ─────────────────────────────────────────────────
        // 검지를 굽히면 다른 손가락 판정이 흐트러져 손이 '주먹'으로 보인다.
        // 그래서 굽힘을 가장 먼저 잡고, 굽힌 동안에는 어떤 포즈 동작도 실행하지 않는다
        // (이게 예전에 뒤로가기가 눌리던 원인이었다).
        val wasPointing = (pose == "point" || now - hand.pointAt < 350L) && now - hand.pointSince > 150L
        if (!hand.bent && wasPointing && curl < CURL_BENT) {
            hand.bent = true
            hand.bentAt = now
            hand.frozen.set(c.x, c.y)   // 누르는 동안 좌표 고정 (손떨림으로 커서가 튀지 않게)
            hand.raw = null
            hand.fx.reset()
            hand.fy.reset()
        }
        if (hand.bent) {
            val held = now - hand.bentAt
            touch.cursor(i, hand.frozen, true)   // 빨간 점
            if (curl > CURL_OPEN) {
                hand.bent = false
                hand.pointAt = now
                val free = now - hand.lastClick > 150L
                when {
                    held < CLICK_MIN -> Unit                              // 너무 짧으면 손떨림으로 본다
                    held <= CLICK_MAX -> if (free) {                        // 확실한 클릭
                        hand.lastClick = now
                        hand.clickAt = now
                        touch.click(hand.frozen.x, hand.frozen.y)
                    }
                    held >= HOLD_MIN -> if (free) {                         // 길게 누르기
                        hand.lastClick = now
                        hand.clickAt = now
                        touch.longPress(hand.frozen.x, hand.frozen.y)
                    }
                }
                return
            }
            if (held > 4000L) hand.bent = false   // 굽힌 채 손을 놓쳐도 갇히지 않게
            return
        }

        when (pose) {
            "scroll" -> {
                // 검지+중지를 펴고 민 방향으로 스크롤
                hand.raw = null   // 커서용 기준점과 섞이지 않게 따로 둔다
                hand.fx.reset()
                hand.fy.reset()
                val mx = (p[8].x() + p[12].x()) / 2f
                val my = (p[8].y() + p[12].y()) / 2f
                val old = hand.scrollRaw
                if (old == null) {
                    hand.scrollRaw = PointF(mx, my)
                } else {
                    hand.scrollX += mx - old.x
                    hand.scrollY += my - old.y
                    old.set(mx, my)
                    if (now - hand.scrollAt > 120L && hypot(hand.scrollX, hand.scrollY) > 0.035f) {
                        val dir = if (abs(hand.scrollX) > abs(hand.scrollY))
                            (if (hand.scrollX > 0) "right" else "left")
                        else (if (hand.scrollY > 0) "down" else "up")
                        touch.scrollDir(dir)
                        hand.scrollX = 0f
                        hand.scrollY = 0f
                        hand.scrollAt = now
                    }
                }
                touch.cursor(i, c, false)
                return
            }

            "point" -> {
                hand.pointAt = now
                hand.scrollRaw = null
                // 아래에서 커서를 옮긴다
            }

            "fist" -> {
                // v10: 꽉 쥔 주먹 = 뒤로가기. 오발을 막기 위해 550ms 이상 유지 +
                //      1000ms 쿨다운 + 까딱·스크롤 같은 앞 동작 뒤 700ms 조용한 시간을 모두 만족할 때만 실행한다.
                hand.raw = null
                hand.scrollRaw = null
                hand.fx.reset()
                hand.fy.reset()
                hand.scrollX = 0f
                hand.scrollY = 0f
                touch.cursor(i, c, false)
                val quiet = now - hand.bentAt > QUIET_AFTER_ACTION &&
                        now - hand.lastClick > QUIET_AFTER_ACTION &&
                        now - hand.actedSince > QUIET_AFTER_ACTION
                if (!hand.fired && now - hand.since >= FIST_HOLD && now - backAt > BACK_COOLDOWN && quiet) {
                    hand.fired = true
                    hand.actedSince = now
                    backAt = now
                    touch.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                }
                return
            }

            else -> {
                // 핵심 4동작에 해당하지 않는 손 모양: 상태만 정리하고 아무 동작도 하지 않는다.
                // (예전 v9 는 여기서 palm·pinky·jarvis·middle·thumbup·hello 를 실행해 "지맘대로" 눌렸다)
                hand.raw = null
                hand.scrollRaw = null
                hand.fx.reset()
                hand.fy.reset()
                hand.scrollX = 0f
                hand.scrollY = 0f
                hand.scrollCand = 0L
                touch.cursor(i, c, false)
                return
            }
        }

        // ── 검지 하나로 커서 이동 ────────────────────────────────────────────
        // 터치패드처럼 손 이동량만큼 움직이고, One Euro 필터로 떨림은 지우고 빠른 움직임은 따라간다.
        // 기준점은 손가락 뿌리(관절 5·9)라 검지를 까딱해도 거의 움직이지 않는다.
        val mx = (p[5].x() + p[9].x()) / 2f
        val my = (p[5].y() + p[9].y()) / 2f
        val fx = hand.fx.filter(mx, now)
        val fy = hand.fy.filter(my, now)
        var moveX = 0f
        var moveY = 0f
        val old = hand.raw
        if (old == null) {
            hand.raw = PointF(fx, fy)
            hand.last.set(mx, my)
            hand.speed = 0f
        } else {
            val dt = ((now - hand.time) / 1000f).coerceIn(0.008f, 0.12f)
            val inst = hypot(mx - hand.last.x, my - hand.last.y) / dt
            hand.speed += (inst - hand.speed) * 0.4f
            val norm = (hand.speed / (0.35f + hand.speed)).coerceIn(0f, 1f)   // 0=정지, 1=빠름
            val gain = sensitivity * (2.5f + 9.0f * norm)                      // 천천히 2.5배, 빠르게 11.5배(×감도). v10: 더 차분하게
            val dx = fx - old.x
            val dy = fy - old.y
            if (abs(dx) > 0.0012f) moveX = dx * s.width() * gain               // v10: 미세 떨림 데드존
            if (abs(dy) > 0.0012f) moveY = dy * s.height() * gain
            old.set(fx, fy)
            hand.last.set(mx, my)
        }
        hand.time = now

        // 클릭하는 순간에는 커서가 흔들리지 않게 잠깐 잠근다
        if (now - hand.clickAt < 200L) { moveX = 0f; moveY = 0f }
        // v10: 이상치 랜드마크가 들어와도 커서가 화면 밖으로 홱 튀지 않게 한 프레임 이동량을 제한한다.
        moveX = moveX.coerceIn(-MAX_STEP, MAX_STEP)
        moveY = moveY.coerceIn(-MAX_STEP, MAX_STEP)
        c.set((c.x + moveX).coerceIn(4f, s.width() - 4f), (c.y + moveY).coerceIn(4f, s.height() - 4f))
        touch.cursor(i, c, false)
        if (now - jsAt > 55L) {   // 캐릭터 화면 호출은 초당 18번까지만
            jsAt = now
            MainActivity.web?.evaluateJavascript("hand(${c.x / s.width()},${c.y / s.height()},false)", null)
        }
    }

    override fun onDestroy() {
        alive = false
        running = false
        jarvis?.stop()
        jarvis = null
        runCatching { tts?.shutdown() }
        TouchService.instance?.run { hideDots(); hideChar() }
        camExec.execute { runCatching { recognizer?.close() }; recognizer = null }
        faceExec.execute {
            runCatching { faces?.close() }
            runCatching { faceId?.close() }
            faces = null
            faceId = null
        }
        camExec.shutdown()
        faceExec.shutdown()
        super.onDestroy()
    }
}

/**
 * One Euro 필터. 천천히 움직일 때는 손떨림을 지우고, 빠르게 움직일 때는 지연 없이 따라간다.
 * (입력값이 0~1 로 정규화된 좌표라 beta 를 크게 잡았다.)
 */
private class OneEuro(
    private val minCutoff: Float = 1.8f,
    private val beta: Float = 12f,
    private val dCutoff: Float = 1.2f
) {
    private var value = Float.NaN
    private var slope = 0f
    private var at = 0L

    fun reset() {
        value = Float.NaN
        slope = 0f
        at = 0L
    }

    fun filter(x: Float, now: Long): Float {
        if (value.isNaN()) {
            value = x
            at = now
            return x
        }
        val dt = ((now - at) / 1000f).coerceIn(0.005f, 0.2f)
        at = now
        val dx = (x - value) / dt
        slope += (dx - slope) * alpha(dt, dCutoff)
        val cutoff = minCutoff + beta * abs(slope)
        value += (x - value) * alpha(dt, cutoff)
        return value
    }

    private fun alpha(dt: Float, cutoff: Float) = 1f / (1f + 1f / (2f * Math.PI.toFloat() * cutoff * dt))
}
