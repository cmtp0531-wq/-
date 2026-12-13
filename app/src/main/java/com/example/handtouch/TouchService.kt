package com.example.handtouch

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.Rect
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * 화면 위에 손가락 대신 점을 띄우고, 접근성 제스처로 탭·끌기를 대신 보낸다.
 * 접근성 서비스라 사용자가 설정에서 직접 켜야 동작한다.
 */
class TouchService : AccessibilityService() {

    companion object {
        private const val TAG = "TouchService"

        /** 켜져 있을 때만 값이 들어 있다. MainActivity 가 이 값으로 시작 가능 여부를 판단한다. */
        @Volatile
        var instance: TouchService? = null
    }

    private val wm by lazy { getSystemService(Context.WINDOW_SERVICE) as WindowManager }
    private val size = 60
    private var dot: CursorView? = null
    private var pinched = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val lp = WindowManager.LayoutParams(
        size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        fitInsetsTypes = 0
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }

    private inner class CursorView(context: Context) : View(context) {
        override fun onDraw(canvas: Canvas) {
            paint.color = if (pinched) {
                Color.argb(235, 255, 70, 70)
            } else {
                Color.argb(205, 235, 240, 20)
            }
            val r = if (pinched) size / 3f else size / 2f
            canvas.drawCircle(size / 2f, size / 2f, r, paint)
        }
    }

    /** 화면 전체 크기. 오버레이 창이 없을 때도 계산할 수 있게 방어한다. */
    fun screen(): Rect = try {
        wm.maximumWindowMetrics.bounds
    } catch (t: Throwable) {
        Log.w(TAG, "화면 크기를 읽지 못했습니다", t)
        val dm = resources.displayMetrics
        Rect(0, 0, dm.widthPixels, dm.heightPixels)
    }

    /** 커서를 (x, y)로 옮긴다. 처음 호출될 때 오버레이 창을 만든다. */
    fun cursor(x: Float, y: Float, down: Boolean) {
        pinched = down
        lp.x = (x - size / 2f).toInt()
        lp.y = (y - size / 2f).toInt()

        val view = dot ?: CursorView(this).also { created ->
            dot = created
            try {
                wm.addView(created, lp)
            } catch (t: Throwable) {
                // 오버레이 권한이 풀렸거나 다른 창과 부딪힌 경우: 다음 프레임에 다시 시도
                Log.w(TAG, "커서를 띄우지 못했습니다", t)
                dot = null
                return
            }
        }
        try {
            wm.updateViewLayout(view, lp)
            view.invalidate()
        } catch (t: Throwable) {
            // 창이 이미 사라진 경우: 참조를 버리고 다음 프레임에 새로 만든다
            Log.w(TAG, "커서 위치를 옮기지 못했습니다", t)
            dot = null
        }
    }

    /** 커서를 지운다. 이미 없으면 아무 일도 하지 않는다. */
    fun hide() {
        pinched = false
        val view = dot ?: return
        dot = null
        try {
            wm.removeView(view)
        } catch (t: Throwable) {
            Log.w(TAG, "커서를 지우지 못했습니다", t)
        }
    }

    /** 접근성 제스처로 탭·끌기를 보낸다. */
    fun gesture(from: PointF, to: PointF, ms: Long) {
        val path = Path().apply {
            moveTo(from.x.coerceAtLeast(1f), from.y.coerceAtLeast(1f))
            if (from.x != to.x || from.y != to.y) {
                lineTo(to.x.coerceAtLeast(1f), to.y.coerceAtLeast(1f))
            }
        }
        try {
            dispatchGesture(
                GestureDescription.Builder()
                    .addStroke(
                        GestureDescription.StrokeDescription(path, 0, ms.coerceAtLeast(1L))
                    )
                    .build(),
                null,
                null
            )
        } catch (t: Throwable) {
            Log.w(TAG, "제스처를 보내지 못했습니다", t)
        }
    }

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        hide()
        instance = null
        return false
    }

    override fun onDestroy() {
        hide()
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}
}
