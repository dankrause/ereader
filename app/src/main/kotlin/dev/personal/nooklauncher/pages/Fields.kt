package dev.personal.nooklauncher.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import dev.personal.nooklauncher.ui.BLACK
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.OnOff
import dev.personal.nooklauncher.ui.outline
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.weight

/** Text entry, with the stock e-ink keyboard. */

/** Android's cursor blinks twice a second, and every blink is an e-ink update. This one stands still. */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
class StillCursorEditText(context: Context) : EditText(context) {
    private val paint = Paint().apply { color = BLACK }

    init {
        isCursorVisible = false
        setTextColor(BLACK)
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, Type.MEDIUM)
        background = context.outline()
    }

    override fun onSelectionChanged(start: Int, end: Int) {
        super.onSelectionChanged(start, end)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val at = selectionStart
        val lines = layout
        if (!isFocused || at < 0 || at != selectionEnd || lines == null) return
        val line = lines.getLineForOffset(at)
        val x = totalPaddingLeft + lines.getPrimaryHorizontal(at)
        val top = (totalPaddingTop + lines.getLineTop(line)).toFloat()
        canvas.drawRect(x, top, x + context.dp(1.5f), (totalPaddingTop + lines.getLineBottom(line)).toFloat(), paint)
    }
}

/** A field for one line of text. */
fun Context.field(value: String, type: Int, action: Int, onAction: (() -> Unit)? = null): EditText =
    StillCursorEditText(this).apply {
        inputType = type
        imeOptions = action or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        setSingleLine()
        setText(value)
        setSelection(value.length)
        typeface = Typeface.SANS_SERIF
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10f), 0, dp(10f), 0)
        if (onAction != null) setOnEditorActionListener { _, _, _ ->
            onAction()
            true
        }
    }

private fun Context.keyboard() = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

/** Once the field is on screen. */
fun EditText.showKeyboard() = post {
    requestFocus()
    context.keyboard().showSoftInput(this, 0)
}

fun EditText.hideKeyboard() = context.keyboard().hideSoftInputFromWindow(windowToken, 0)

/** A name with a line of explanation, and Off and On at the right. */
fun Context.offOn(name: String, why: String, on: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
    val line = row()
    val words = column()
    words.addView(label(name, Type.LABEL, bold = true))
    words.addView(label(why, Type.SMALL, color = GREY).apply { maxLines = 2 }, size(-1f, -2f).margins(this, top = 3f))
    line.addView(words, weight())
    line.addView(OnOff(this, on, onChange), size(110f, TARGET).margins(this, left = 20f))
    return line
}
