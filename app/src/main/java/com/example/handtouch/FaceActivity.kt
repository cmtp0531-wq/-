package com.example.handtouch

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import java.util.concurrent.Executors
import kotlin.math.sqrt

/**
 * 얼굴 기억 관리. 최대 4명까지 이름을 붙여 저장하고, 지울 수 있다.
 * 등록할 때는 앞면 카메라로 1.5초 동안 여러 장을 모아 평균 낸다.
 */
class FaceActivity : Activity(), LifecycleOwner {
    companion object {
        private const val TAG = "FaceActivity"
        private const val REQ_CAM = 21
        private const val SAMPLES = 14
    }

    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry

    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var store: FaceStore
    private var fid: FaceId? = null

    private lateinit var listBox: LinearLayout
    private lateinit var status: TextView
    private lateinit var overlay: FrameLayout
    private lateinit var enrollStatus: TextView
    private var preview: PreviewView? = null
    private var provider: ProcessCameraProvider? = null

    private val samples = ArrayList<FaceId.Sig>()
    @Volatile private var collecting = false
    private var target = ""
    private var lastSample = 0L
    private var pendingName = ""

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = FaceStore(this)
        window.setBackgroundDrawable(ColorDrawable(Ui.BG))

        val root = FrameLayout(this).apply { setBackgroundColor(Ui.BG) }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@FaceActivity, 20), Ui.dp(this@FaceActivity, 40), Ui.dp(this@FaceActivity, 20), Ui.dp(this@FaceActivity, 20))
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Ui.title(this, "얼굴 기억", 24f), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(Ui.button(this, "닫기", false) { finish() }, LinearLayout.LayoutParams(-2, -2))
        content.addView(head, LinearLayout.LayoutParams(-1, -2))
        content.addView(Ui.space(this, 6))
        status = Ui.text(this, "얼굴 모델 준비 중...", 12.5f, Ui.SUB)
        content.addView(status, LinearLayout.LayoutParams(-1, -2))
        content.addView(Ui.space(this, 12))

        listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.round(this@FaceActivity, Ui.PANEL, 18, Ui.LINE)
            setPadding(Ui.dp(this@FaceActivity, 14), Ui.dp(this@FaceActivity, 12), Ui.dp(this@FaceActivity, 14), Ui.dp(this@FaceActivity, 12))
        }
        content.addView(listBox, LinearLayout.LayoutParams(-1, -2))
        content.addView(Ui.space(this, 12))
        content.addView(Ui.button(this, "얼굴 등록 (최대 4명)", true) { askName() }, LinearLayout.LayoutParams(-1, -2))
        content.addView(Ui.space(this, 10))
        content.addView(Ui.text(this, "카메라를 1~2초 바라보면 얼굴 특징을 숫자로만 저장해. 사진은 남기지 않아.", 11.5f, Ui.SUB))

        root.addView(ScrollView(this).apply { addView(content) }, FrameLayout.LayoutParams(-1, -1))

        // 등록 중 화면(카메라 미리보기)
        overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = FrameLayout.GONE
        }
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

        registry.currentState = Lifecycle.State.CREATED
        fid = FaceId(this)
        exec.execute {
            val ok = fid?.load() == true
            main.post {
                status.text = if (ok) "얼굴 모델 준비 완료" else "얼굴 모델을 열지 못했어 (모델 파일 확인 필요)"
            }
        }
        refresh()
    }

    override fun onStart() { super.onStart(); registry.currentState = Lifecycle.State.STARTED }
    override fun onResume() { super.onResume(); registry.currentState = Lifecycle.State.RESUMED }

    override fun onPause() {
        registry.currentState = Lifecycle.State.STARTED
        super.onPause()
    }

    override fun onDestroy() {
        collecting = false
        runCatching { provider?.unbindAll() }
        registry.currentState = Lifecycle.State.DESTROYED
        exec.execute { fid?.close(); fid = null }
        exec.shutdown()
        super.onDestroy()
    }

    private fun refresh() {
        listBox.removeAllViews()
        val people = store.list()
        listBox.addView(Ui.text(this, "기억한 얼굴 ${people.size} / ${Prefs.MAX_FACES}명", 13f, Ui.GOLD))
        if (people.isEmpty()) {
            listBox.addView(Ui.space(this, 6))
            listBox.addView(Ui.text(this, "아직 아무도 없어. '얼굴 등록'을 눌러 줘.", 12.5f, Ui.SUB))
            return
        }
        people.forEachIndexed { i, p ->
            listBox.addView(Ui.space(this, 8))
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(Ui.text(this, "${i + 1}. ${p.name}", 14.5f, Ui.TEXT), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Ui.button(this, "삭제", false) {
                store.removeAt(i)
                refresh()
                Toast.makeText(this, "${p.name} 삭제했어", Toast.LENGTH_SHORT).show()
                if (Prefs(this).currentUser == p.name) Prefs(this).currentUser = ""
            }, LinearLayout.LayoutParams(-2, -2))
            listBox.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun askName() {
        if (store.list().size >= Prefs.MAX_FACES) {
            Toast.makeText(this, "4명이 다 찼어. 한 명을 지우고 등록해 줘", Toast.LENGTH_LONG).show()
            return
        }
        val d = Dialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.round(this@FaceActivity, Ui.PANEL, 20, Ui.LINE)
            setPadding(Ui.dp(this@FaceActivity, 18), Ui.dp(this@FaceActivity, 16), Ui.dp(this@FaceActivity, 18), Ui.dp(this@FaceActivity, 16))
        }
        box.addView(Ui.title(this, "누구인지 알려 줘", 18f))
        box.addView(Ui.space(this, 8))
        val field = Ui.field(this, "이름 (예: 승후, 엄마)")
        box.addView(field, LinearLayout.LayoutParams(-1, -2))
        box.addView(Ui.space(this, 10))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(Ui.button(this, "등록 시작", true) {
            val nm = field.text.toString().trim()
            if (nm.isBlank()) { Toast.makeText(this, "이름을 적어 줘", Toast.LENGTH_SHORT).show(); return@button }
            d.dismiss()
            startEnroll(nm)
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = Ui.dp(this@FaceActivity, 8) })
        row.addView(Ui.button(this, "취소", false) { d.dismiss() }, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(row, LinearLayout.LayoutParams(-1, -2))
        d.setContentView(box)
        d.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        d.show()
        d.window?.setLayout((resources.displayMetrics.widthPixels * 0.9f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun startEnroll(name: String) {
        if (fid?.ready != true) {
            Toast.makeText(this, "얼굴 모델이 아직 준비되지 않았어", Toast.LENGTH_SHORT).show()
            return
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            pendingName = name
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAM)
            return
        }
        begin(name)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_CAM) return
        val ok = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        if (ok && pendingName.isNotBlank()) begin(pendingName)
        else Toast.makeText(this, "카메라 권한이 있어야 얼굴을 등록할 수 있어", Toast.LENGTH_LONG).show()
    }

    private fun begin(name: String) {
        target = name
        samples.clear()
        lastSample = 0
        // 미리보기 + 안내
        val pv = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        preview = pv
        overlay.removeAllViews()
        overlay.addView(pv, FrameLayout.LayoutParams(-1, -1))
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.round(this@FaceActivity, Color.argb(220, 0, 0, 0), 18, Ui.LINE)
            setPadding(Ui.dp(this@FaceActivity, 16), Ui.dp(this@FaceActivity, 12), Ui.dp(this@FaceActivity, 16), Ui.dp(this@FaceActivity, 12))
        }
        enrollStatus = Ui.text(this, "$name 님, 카메라를 1~2초 바라봐 줘 (0/$SAMPLES)", 14f, Ui.TEXT)
        bar.addView(enrollStatus, LinearLayout.LayoutParams(-1, -2))
        bar.addView(Ui.space(this, 8))
        bar.addView(Ui.button(this, "취소", false) { stopEnroll() }, LinearLayout.LayoutParams(-1, -2))
        overlay.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            leftMargin = Ui.dp(this@FaceActivity, 12)
            rightMargin = Ui.dp(this@FaceActivity, 12)
            bottomMargin = Ui.dp(this@FaceActivity, 24)
        })
        overlay.visibility = FrameLayout.VISIBLE
        collecting = true
        bindCamera(pv)
    }

    private fun bindCamera(pv: PreviewView) {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            runCatching {
                val p = future.get()
                provider = p
                val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
                val previewUse = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(exec) { img -> analyze(img, display.rotation) }
                p.unbindAll()
                p.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, previewUse, analysis)
            }.onFailure { Log.w(TAG, "카메라를 열지 못했습니다", it); main.post { status.text = "카메라를 열지 못했어" } }
        }, mainExecutor)
    }

    private fun analyze(img: androidx.camera.core.ImageProxy, rotation: Int) {
        try {
            val m = Matrix().apply { postRotate(img.imageInfo.rotationDegrees.toFloat()); postScale(-1f, 1f) }
            val src = img.toBitmap()
            val bmp = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
            img.close()
            if (bmp !== src) src.recycle()
            val now = SystemClock.uptimeMillis()
            if (!collecting || now - lastSample < 120) return
            lastSample = now
            val sig = fid?.signature(bmp) ?: return
            samples.add(sig)
            val n = samples.size
            main.post {
                if (!collecting) return@post
                if (::enrollStatus.isInitialized) enrollStatus.text = "$target 님, 조금만 더 ($n/$SAMPLES)"
                if (n >= SAMPLES) finishEnroll()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "얼굴 사진을 처리하지 못했습니다", t)
            runCatching { img.close() }
        }
    }

    /** 여러 장을 평균 내서 한 사람의 특징으로 저장한다. */
    private fun finishEnroll() {
        collecting = false
        val list = samples.toList()
        samples.clear()
        if (list.isEmpty()) { stopEnroll(); return }
        val geo = FloatArray(list[0].geo.size)
        val app = FloatArray(list[0].app.size)
        for (s in list) {
            for (i in geo.indices) geo[i] += s.geo.getOrElse(i) { 0f } / list.size
            for (i in app.indices) app[i] += s.app.getOrElse(i) { 0f } / list.size
        }
        var norm = 0f
        for (v in app) norm += v * v
        norm = sqrt(norm)
        if (norm > 1e-4f) for (i in app.indices) app[i] /= norm

        val name = target
        val ok = store.upsert(name, geo, app)
        main.post {
            runCatching { provider?.unbindAll() }
            preview = null
            overlay.removeAllViews()
            overlay.visibility = FrameLayout.GONE
            refresh()
            Toast.makeText(
                this,
                if (ok) "${name} 님 얼굴을 기억했어 (${list.size}장 평균)" else "4명이 다 차서 저장하지 못했어",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun stopEnroll() {
        collecting = false
        samples.clear()
        runCatching { provider?.unbindAll() }
        preview = null
        overlay.removeAllViews()
        overlay.visibility = FrameLayout.GONE
    }
}
