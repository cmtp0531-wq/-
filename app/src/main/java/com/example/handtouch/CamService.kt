package com.example.handtouch

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PointF
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Surface
import androidx.camera.core.*   // ImageProxy.toBitmap() 확장 함수까지 함께 가져온다
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.lifecycle.LifecycleService
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import java.util.concurrent.Executors
import kotlin.math.hypot

class CamService : LifecycleService() {

    private companion object {
        const val TAG = "CamService"
        const val CHANNEL_ID = "handtouch"
        const val NOTIFICATION_ID = 1
        const val MODEL_ASSET = "hand_landmarker.task"

        /** 손을 순간적으로 놓쳐도 커서가 깜빡이지 않게 기다리는 시간 */
        const val HAND_LOST_GRACE_MS = 400L

        /** 주먹을 이만큼 유지하면 뒤로가기 */
        const val FIST_HOLD_MS = 600L

        /** 손끝(검지·중지·약지·새끼)과 손목을 비교할 때 쓰는 랜드마크 번호 */
        val FINGERTIPS = intArrayOf(8, 12, 16, 20)
    }

    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var landmarker: HandLandmarker? = null

    /** 마지막으로 처리한 프레임 크기(랜드마크는 0~1 정규화 값이라 픽셀 거리 계산에 필요) */
    @Volatile private var frameW = 1f
    @Volatile private var frameH = 1f

    private var cur: PointF? = null
    private var start: PointF? = null
    private var startAt = 0L
    private var fistAt = 0L
    private var fistDone = false
    private var lastSeen = 0L

    @Volatile private var alive = true

    override fun onCreate() {
        super.onCreate()
        startInForeground()

        landmarker = createLandmarker()
        if (landmarker == null) {
            stopSelf()   // 모델을 못 읽으면 서비스를 유지할 이유가 없다
            return
        }
        bindCamera()
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "손터치", NotificationManager.IMPORTANCE_LOW)
        )
        val note: Notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("손 조종 켜짐")
            .setContentText("앱의 ‘정지’ 버튼을 누르면 꺼져요")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .build()
        startForeground(NOTIFICATION_ID, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
    }

    /**
     * IMAGE 모드로 만든다.
     * detect()가 같은 스레드에서 끝나기 때문에 프레임 비트맵을 바로 해제할 수 있다.
     * (LIVE_STREAM 모드의 detectAsync()는 비트맵을 계속 붙잡고 있어서 해제 시점이 애매하다.)
     */
    private fun createLandmarker(): HandLandmarker? = try {
        HandLandmarker.createFromOptions(
            this,
            HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL_ASSET).build())
                .setRunningMode(RunningMode.IMAGE)
                .setNumHands(1)
                .build()
        )
    } catch (t: Throwable) {
        Log.e(TAG, "손 인식 모델을 열지 못했습니다", t)
        null
    }

    private fun bindCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = try {
                future.get()
            } catch (t: Throwable) {
                Log.e(TAG, "카메라를 준비하지 못했습니다", t)
                stopSelf()
                return@addListener
            }
            if (!alive) return@addListener

            val analysis = ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setTargetRotation(currentRotation())
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(exec) { image -> analyze(image) }

            try {
                // 이전 바인딩이 남아 있으면 먼저 떼어낸 뒤 다시 연결한다.
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
            } catch (t: Throwable) {
                Log.e(TAG, "카메라를 연결하지 못했습니다", t)
                stopSelf()
            }
        }, mainExecutor)
    }

    private fun currentRotation(): Int =
        getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation
            ?: Surface.ROTATION_0

    /** 분석 스레드에서 돈다. 프레임 비트맵은 여기서 만들고 여기서 해제한다. */
    private fun analyze(image: ImageProxy) {
        var src: Bitmap? = null
        var bmp: Bitmap? = null
        try {
            val rotation = image.imageInfo.rotationDegrees
            src = image.toBitmap()

            // 앞면 카메라는 좌우가 뒤집혀 오므로 되돌리고, 화면 회전만큼 돌린다.
            val matrix = Matrix().apply {
                postRotate(rotation.toFloat())
                postScale(-1f, 1f)
            }
            // createBitmap 은 행렬이 항등이 아니면 새 비트맵을 만들어 준다(복사본).
            bmp = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)

            val engine = landmarker ?: return
            frameW = bmp.width.toFloat()
            frameH = bmp.height.toFloat()

            val result = engine.detect(BitmapImageBuilder(bmp).build())
            val hand = result.landmarks().firstOrNull()
            main.post { if (alive) handle(hand) }
        } catch (t: Throwable) {
            // 한 프레임 실패는 다음 프레임으로 넘긴다.
            Log.w(TAG, "프레임을 처리하지 못했습니다", t)
        } finally {
            if (bmp != null && bmp !== src) bmp.recycle()
            src?.recycle()
            image.close()
        }
    }

    /** 메인 스레드에서 돈다. 터치 서비스와 캐릭터 화면은 여기서만 건드린다. */
    private fun handle(p: List<NormalizedLandmark>?) {
        val touch = TouchService.instance ?: return
        val now = SystemClock.uptimeMillis()

        if (p == null) {
            start = null
            fistAt = 0
            fistDone = false
            if (now - lastSeen > HAND_LOST_GRACE_MS) {
                cur = null
                touch.hide()
                MainActivity.web?.evaluateJavascript("hand(-1,0,false)", null)
            }
            return
        }
        lastSeen = now

        fun dist(a: Int, b: Int) =
            hypot((p[a].x() - p[b].x()) * frameW, (p[a].y() - p[b].y()) * frameH)

        // 주먹 = 뒤로가기 (0.6초 유지, 한 번만)
        if (FINGERTIPS.all { dist(it, 0) < dist(it - 2, 0) }) {
            start = null
            if (fistAt == 0L) fistAt = now
            if (!fistDone && now - fistAt > FIST_HOLD_MS) {
                fistDone = true
                touch.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            }
            return
        }
        fistAt = 0
        fistDone = false

        // 커서: 엄지와 검지 끝의 중간 (화면 가운데 60% 영역을 전체로 확대)
        val screen = touch.screen()
        fun map(v: Float, len: Int) = ((v - 0.2f) / 0.6f).coerceIn(0f, 1f) * (len - 2) + 1
        val tx = map((p[4].x() + p[8].x()) / 2, screen.width())
        val ty = map((p[4].y() + p[8].y()) / 2, screen.height())
        val old = cur ?: PointF(tx, ty)
        val c = PointF(old.x + (tx - old.x) * 0.35f, old.y + (ty - old.y) * 0.35f)   // 떨림 줄이기
        cur = c

        // 핀치 = 엄지·검지 거리를 손 크기로 나눈 비율
        val ratio = dist(4, 8) / dist(0, 9).coerceAtLeast(1f)
        val from = start
        if (from == null && ratio < 0.28f) {
            start = c
            startAt = now
        } else if (from != null && ratio > 0.42f) {
            start = null
            val held = now - startAt
            if (hypot(c.x - from.x, c.y - from.y) < 70f) {
                touch.gesture(from, from, if (held > 700) 700 else 60)          // 탭
            } else if (MainActivity.web == null) {
                touch.gesture(from, c, held.coerceIn(120, 500))                  // 다른 앱에서 끌기
            }
        }

        touch.cursor(c.x, c.y, start != null)
        MainActivity.web?.evaluateJavascript(
            "hand(${c.x / screen.width()},${c.y / screen.height()},${start != null})", null
        )
    }

    override fun onDestroy() {
        alive = false
        cur = null
        start = null
        // 오버레이 제거는 반드시 메인 스레드에서.
        main.post {
            TouchService.instance?.hide()
            MainActivity.web?.evaluateJavascript("hand(-1,0,false)", null)
        }
        exec.execute {
            landmarker?.close()
            landmarker = null
        }
        exec.shutdown()
        super.onDestroy()
    }
}
