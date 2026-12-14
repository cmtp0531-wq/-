package com.example.handtouch

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 얼굴 하나를 "비교할 수 있는 숫자 묶음"으로 바꾼다.
 *
 * MediaPipe FaceLandmarker(face_landmarker.task)로 얼굴 격자 478점을 얻은 뒤
 *  - 눈 양 끝점을 기준으로 위치·회전·크기를 없앤(정규화한) 점 40개의 좌표 (80개 숫자)
 *  - 얼굴 상자만 잘라 16x16 밝기로 줄인 모양 (256개 숫자)
 * 를 돌려준다. 같은 사람은 두 묶음이 가깝고, 다른 사람은 멀어진다.
 */
class FaceId(private val ctx: Context) {

    /** geo = 정규화한 얼굴 점 좌표, app = 얼굴 상자 밝기 모양 */
    class Sig(val geo: FloatArray, val app: FloatArray)

    private var lm: FaceLandmarker? = null

    val ready: Boolean get() = lm != null

    fun load(): Boolean {
        if (lm != null) return true
        return runCatching {
            val base = BaseOptions.builder().setModelAssetPath(MODEL).setDelegate(Delegate.CPU).build()
            val opt = FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(base)
                .setRunningMode(RunningMode.IMAGE)
                .setNumFaces(1)
                .setMinFaceDetectionConfidence(0.35f)
                .setMinFacePresenceConfidence(0.35f)
                .setMinTrackingConfidence(0.35f)
                .build()
            lm = FaceLandmarker.createFromOptions(ctx, opt)
            true
        }.onFailure { Log.w(TAG, "얼굴 특징 모델을 열지 못했습니다", it) }.getOrDefault(false)
    }

    fun close() {
        runCatching { lm?.close() }
        lm = null
    }

    /** 화면에 얼굴이 있으면 특징을, 없으면 null 을 돌려준다. (부르는 쪽은 작업 스레드) */
    fun signature(bmp: Bitmap): Sig? {
        val model = lm ?: return null
        val res = runCatching { model.detect(BitmapImageBuilder(bmp).build()) }.getOrNull() ?: return null
        val faces = res.faceLandmarks()
        if (faces.isEmpty()) return null
        val pts = faces[0]
        if (pts.size < 400) return null

        // 눈 양 끝(33, 263)으로 회전·크기·위치를 없앤다.
        val e0 = pts[33]
        val e1 = pts[263]
        val dx = e1.x() - e0.x()
        val dy = e1.y() - e0.y()
        val scale = hypot(dx, dy)
        if (scale < 0.01f) return null
        val ang = atan2(dy, dx)
        val ca = cos(-ang)
        val sa = sin(-ang)
        val cx = (e0.x() + e1.x()) / 2f
        val cy = (e0.y() + e1.y()) / 2f

        var minX = 1f
        var minY = 1f
        var maxX = 0f
        var maxY = 0f
        val geo = FloatArray(KEY_POINTS.size * 2)
        KEY_POINTS.forEachIndexed { i, idx ->
            val p = pts.getOrNull(idx) ?: return null
            val ux = p.x() - cx
            val uy = p.y() - cy
            geo[i * 2] = (ux * ca - uy * sa) / scale
            geo[i * 2 + 1] = (ux * sa + uy * ca) / scale
            if (p.x() < minX) minX = p.x()
            if (p.y() < minY) minY = p.y()
            if (p.x() > maxX) maxX = p.x()
            if (p.y() > maxY) maxY = p.y()
        }

        // 얼굴 상자만 잘라 16x16 밝기 모양으로 (조명은 평균을 빼서 어느 정도 상쇄)
        val app = FloatArray(GRID * GRID)
        runCatching {
            val padW = (maxX - minX) * 0.15f
            val padH = (maxY - minY) * 0.15f
            val left = ((minX - padW) * bmp.width).toInt().coerceIn(0, bmp.width - 2)
            val top = ((minY - padH) * bmp.height).toInt().coerceIn(0, bmp.height - 2)
            val right = ((maxX + padW) * bmp.width).toInt().coerceIn(left + 2, bmp.width)
            val bottom = ((maxY + padH) * bmp.height).toInt().coerceIn(top + 2, bmp.height)
            val crop = Bitmap.createBitmap(bmp, left, top, right - left, bottom - top)
            val small = Bitmap.createScaledBitmap(crop, GRID, GRID, true)
            val px = IntArray(GRID * GRID)
            small.getPixels(px, 0, GRID, 0, 0, GRID, GRID)
            var sum = 0f
            for (i in px.indices) {
                val c = px[i]
                val g = ((c shr 16 and 0xFF) * 0.299f + (c shr 8 and 0xFF) * 0.587f + (c and 0xFF) * 0.114f) / 255f
                app[i] = g
                sum += g
            }
            val mean = sum / app.size
            var n = 0f
            for (i in app.indices) {
                app[i] -= mean
                n += app[i] * app[i]
            }
            n = sqrt(n)
            if (n > 1e-4f) for (i in app.indices) app[i] /= n
            small.recycle()
            crop.recycle()
        }
        return Sig(geo, app)
    }

    companion object {
        private const val TAG = "FaceId"
        const val MODEL = "face_landmarker.task"
        private const val GRID = 16

        /** 눈썹·눈·코·입·턱·볼에서 고른 40점 */
        private val KEY_POINTS = intArrayOf(
            33, 133, 159, 145, 362, 263, 386, 374,   // 눈
            70, 300, 63, 293, 105, 334,               // 눈썹·눈꼬리
            1, 4, 6, 168, 197, 195, 5,                // 코
            61, 291, 13, 14, 78, 308, 191, 80, 310,   // 입
            0, 17, 152, 234, 454, 127, 356,           // 턱·볼
            10, 151, 199, 175, 200, 269              // 이마
        )

        /** 얼굴 점 사이 평균 거리(눈 간격 기준)를 비교한다. 작을수록 같은 사람이다. */
        fun geoDistance(a: FloatArray, b: FloatArray): Float {
            val n = minOf(a.size, b.size)
            if (n == 0) return 9f
            var sum = 0f
            for (i in 0 until n) {
                val d = a[i] - b[i]
                sum += d * d
            }
            return sqrt(sum / n)
        }

        /** 밝기 모양의 코사인 유사도 (-1~1) */
        fun appearance(a: FloatArray, b: FloatArray): Float {
            val n = minOf(a.size, b.size)
            if (n == 0) return 0f
            var dot = 0f
            var na = 0f
            var nb = 0f
            for (i in 0 until n) {
                dot += a[i] * b[i]
                na += a[i] * a[i]
                nb += b[i] * b[i]
            }
            if (na < 1e-6f || nb < 1e-6f) return 0f
            return dot / sqrt(na * nb)
        }
    }
}
