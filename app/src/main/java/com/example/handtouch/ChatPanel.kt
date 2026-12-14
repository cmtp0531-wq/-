package com.example.handtouch

import android.content.Context
import android.graphics.Color
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * 블래키 아래에 붙는 채팅창. 대화 기록이 쌓이고, 글자나 마이크로 말을 건다.
 * (모양은 Ui 의 검은 테마 색만 쓴다.)
 */
class ChatPanel(
    ctx: Context,
    private val onSend: (String) -> Unit,
    private val onMic: () -> Unit
) : LinearLayout(ctx) {

    private val list = LinearLayout(ctx).apply { orientation = VERTICAL }
    private val scroll = ScrollView(ctx)
    private val input = EditText(ctx)
    private val mic = TextView(ctx)
    private var thinking: TextView? = null

    init {
        orientation = VERTICAL
        background = Ui.round(ctx, Color.argb(255, 6, 6, 6), 24, Ui.LINE)
        setPadding(dp(12), dp(10), dp(12), dp(10))

        scroll.isFillViewport = true
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(list, LayoutParams(-1, -2))
        addView(scroll, LayoutParams(-1, 0, 1f))

        val row = LinearLayout(ctx).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        input.apply {
            hint = "블래키에게 말 걸기"
            setTextColor(Ui.TEXT)
            setHintTextColor(Color.rgb(110, 110, 110))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            background = Ui.round(ctx, Color.rgb(18, 18, 18), 16, Ui.LINE)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 4
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    submit()
                    true
                } else false
            }
        }
        row.addView(input, LayoutParams(0, -2, 1f).apply { rightMargin = dp(7) })

        mic.apply {
            text = "🎙"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            gravity = Gravity.CENTER
            setTextColor(Ui.TEXT)
            background = Ui.round(ctx, Ui.PANEL2, 16, Ui.LINE)
            setPadding(dp(11), dp(8), dp(11), dp(8))
            setOnClickListener { onMic() }
        }
        row.addView(mic, LayoutParams(-2, -2).apply { rightMargin = dp(7) })

        val send = TextView(ctx).apply {
            text = "↑"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            background = Ui.round(ctx, Ui.GOLD, 16)
            setPadding(dp(13), dp(6), dp(13), dp(6))
            setOnClickListener { submit() }
        }
        row.addView(send, LayoutParams(-2, -2))
        addView(row, LayoutParams(-1, -2))

        addBot("안녕, 나 블래키야. 뭐든 말해 봐.")
    }

    // ── 대화 쌓기 ────────────────────────────────────────────────────────────
    fun addUser(text: String) = bubble(text, mine = true, note = false)

    fun addBot(text: String) = bubble(text, mine = false, note = false)

    fun addNote(text: String) = bubble(text, mine = false, note = true)

    /** 대답을 기다리는 동안 "…" 를 띄웠다 지운다. */
    fun busy(on: Boolean) {
        thinking?.let {
            list.removeView(it.parent as View)
            thinking = null
        }
        if (on) thinking = bubble("…", mine = false, note = true)
    }

    /** 마이크가 듣는 중이면 버튼이 빨개진다. */
    fun listening(on: Boolean) {
        mic.background = Ui.round(context, if (on) Ui.RED else Ui.PANEL2, 16, if (on) 0 else Ui.LINE)
    }

    fun focusInput() {
        input.requestFocus()
    }

    private fun submit() {
        val t = input.text.toString().trim()
        if (t.isEmpty()) return
        input.setText("")
        onSend(t)
    }

    private fun bubble(text: String, mine: Boolean, note: Boolean): TextView {
        val tv = TextView(context).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (note) 11.5f else 13.5f)
            setTextColor(
                when {
                    note -> Ui.SUB
                    mine -> Color.BLACK
                    else -> Ui.TEXT
                }
            )
            background = if (note) null else Ui.round(
                context,
                if (mine) Ui.GOLD else Ui.PANEL2,
                18,
                if (mine) 0 else Ui.LINE
            )
            setPadding(if (note) dp(4) else dp(13), if (note) dp(2) else dp(9), if (note) dp(4) else dp(13), if (note) dp(2) else dp(9))
            maxWidth = (resources.displayMetrics.widthPixels * 0.76f).toInt()
            setLineSpacing(dp(2).toFloat(), 1.08f)
        }
        val wrap = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = if (mine) Gravity.END else Gravity.START
            setPadding(0, dp(2), 0, dp(2))
            addView(tv)
        }
        list.addView(wrap, LayoutParams(-1, -2))
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        return tv
    }

    private fun dp(v: Int) = Ui.dp(context, v)
}
