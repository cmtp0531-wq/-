package com.example.handtouch

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** 검은 테마 화면을 만드는 작은 도구들. 색은 여기 한 곳에서만 정한다. */
object Ui {
    val BG = Color.rgb(0, 0, 0)
    val PANEL = Color.rgb(14, 14, 14)
    val PANEL2 = Color.rgb(24, 24, 24)
    val TEXT = Color.rgb(242, 242, 242)
    val SUB = Color.rgb(150, 150, 150)
    val GOLD = Color.rgb(255, 213, 74)   // 블래키 고리 색
    val RED = Color.rgb(226, 59, 78)     // 블래키 눈 색
    val LINE = Color.rgb(42, 42, 42)

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    fun round(c: Context, fill: Int, radius: Int = 16, stroke: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(c, radius).toFloat()
            if (stroke != 0) setStroke(dp(c, 1), stroke)
        }

    fun title(c: Context, s: String, size: Float = 26f): TextView = TextView(c).apply {
        text = s
        setTextColor(TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        typeface = Typeface.DEFAULT_BOLD
    }

    fun text(c: Context, s: String, size: Float = 13.5f, color: Int = SUB): TextView = TextView(c).apply {
        text = s
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
    }

    fun field(c: Context, hint: String, value: String = "", secret: Boolean = false): EditText = EditText(c).apply {
        this.hint = hint
        setText(value)
        setTextColor(TEXT)
        setHintTextColor(Color.rgb(110, 110, 110))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        background = round(c, Color.rgb(20, 20, 20), 12, LINE)
        setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10))
        setSingleLine(true)
        inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        else InputType.TYPE_CLASS_TEXT
    }

    fun button(c: Context, label: String, primary: Boolean = true, onClick: () -> Unit): Button = Button(c).apply {
        text = label
        isAllCaps = false
        setTextColor(if (primary) Color.BLACK else TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
        background = if (primary) round(c, GOLD, 14) else round(c, PANEL2, 14, LINE)
        stateListAnimator = null
        minHeight = 0
        minWidth = 0
        setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12))
        setOnClickListener { onClick() }
    }

    fun row(c: Context, gap: Int = 8): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        if (gap > 0) setPadding(0, 0, 0, 0)
    }

    fun col(c: Context): LinearLayout = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }

    fun space(c: Context, v: Int): View = View(c).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(c, v))
    }

    fun weight(v: View): View = v.apply { layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }
}
