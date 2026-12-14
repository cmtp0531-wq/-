package com.example.handtouch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.view.View
import kotlin.math.abs

/**
 * 블래키 얼굴 모양 커서. 두 손까지 따로 그린다.
 * 누르는 동안(까딱·길게 누르기)에는 살짝 작아지고 노란 빛무리가 퍼진다.
 */
class CursorView(ctx: Context) : View(ctx) {

    private val target = arrayOfNulls<PointF>(2)
    private val shown = arrayOfNulls<PointF>(2)
    private val down = BooleanArray(2)
    private val press = FloatArray(2)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = android.graphics.RectF()
    private val unit = resources.displayMetrics.density
    private val side = 66f * unit               // 커서 크기(px)
    private val img: Bitmap? = runCatching {
        BitmapFactory.decodeResource(resources, R.drawable.blakey_cursor)
    }.getOrNull()

    fun set(i: Int, p: PointF?, pressed: Boolean) {
        target[i] = p
        down[i] = pressed
        if (p == null) {
            shown[i] = null
            press[i] = 0f
            down[i] = false
        }
        invalidate()
    }

    fun clear() {
        target.fill(null)
        shown.fill(null)
        down.fill(false)
        press.fill(0f)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        var animating = false
        for (i in 0..1) {
            val t = target[i] ?: continue
            val s = shown[i] ?: PointF(t.x, t.y).also { shown[i] = it }
            s.x += (t.x - s.x) * 0.5f
            s.y += (t.y - s.y) * 0.5f
            if (abs(t.x - s.x) + abs(t.y - s.y) > 0.8f) animating = true
            val goal = if (down[i]) 1f else 0f
            if (abs(press[i] - goal) > 0.02f) {
                press[i] += (goal - press[i]) * 0.35f
                animating = true
            } else press[i] = goal
            drawOne(c, s, press[i])
        }
        if (animating) postInvalidateOnAnimation()
    }

    private fun drawOne(c: Canvas, p: PointF, k: Float) {
        val r = side * 0.5f * (1f - 0.12f * k)
        // 빛무리: 평소엔 은은하게, 누르면 노랗게 번진다
        fill.color = Color.argb((22 + 105 * k).toInt(), 255, 213, 74)
        c.drawCircle(p.x, p.y, r * 1.22f, fill)
        ring.strokeWidth = unit * (1.5f + 1.5f * k)
        ring.color = Color.argb((70 + 150 * k).toInt(), 255, 213, 74)
        c.drawCircle(p.x, p.y, r * 1.05f, ring)

        val b = img
        if (b != null && !b.isRecycled) {
            val scale = (r * 2f) / maxOf(b.width, b.height)
            val w = b.width * scale
            val h = b.height * scale
            rect.set(p.x - w / 2f, p.y - h / 2f, p.x + w / 2f, p.y + h / 2f)
            fill.isFilterBitmap = true
            c.drawBitmap(b, null, rect, fill)
        } else {
            fill.color = Color.rgb(32, 32, 32)
            c.drawCircle(p.x, p.y, r * 0.9f, fill)
            fill.color = Color.rgb(255, 213, 74)
            c.drawCircle(p.x, p.y, r * 0.22f, fill)
        }
    }
}
