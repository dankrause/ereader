package dev.personal.nooklauncher.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** Small builders for plain Views, and the few sizes and greys the whole launcher uses. See “Visual design” in the design doc. */

const val BLACK = Color.BLACK
const val WHITE = Color.WHITE

/** For text that matters less. */
val GREY = Color.rgb(0x55, 0x55, 0x55)

/** For large cursive headings below the title, whose thin lines look darker than they are. */
val SCRIPT_GREY = Color.rgb(0x66, 0x66, 0x66)

/** For the parts of an icon that are switched off. */
val DIM = Color.rgb(0xAA, 0xAA, 0xAA)
const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** Space at the left and right of every page. */
const val PAGE = 24f

/** Height of every tap target, at least. */
const val TARGET = 32f

/** Height of text fields, and of the buttons for what a page is there for. */
const val ACTION = 36f

/** The text sizes, in dp. A new text uses one of these. */
object Type {
    /** Names under a small cover. */
    const val TINY = 10.5f
    /** Details, hints and what a control says. */
    const val SMALL = 12.5f
    /** Buttons, links and the names of settings. */
    const val LABEL = 13f
    /** Running text and tabs. */
    const val TEXT = 14f
    /** Text to read or type, authors, and short names in a list. */
    const val MEDIUM = 15f
    /** Titles in a list, and headings in Settings. */
    const val ROW = 16.5f
    /** The title of the current book, and the "›" at the end of a row. */
    const val LARGE = 21f
    /** The title on a book's own page. */
    const val BOOK = 23f
    /** Cursive headings. */
    const val SECTION = 32f
    /** Cursive page titles. */
    const val TITLE = 45f
}

fun Context.dp(v: Float) = (v * resources.displayMetrics.density).roundToInt()

fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun Context.row() = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun Context.label(value: String, size: Float, bold: Boolean = false, color: Int = BLACK) = TextView(this).apply {
    text = value
    setTextColor(color)
    setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
    setTypeface(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
    includeFontPadding = false
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
}

/** Bold text without a border, for "Next ›" and the like. */
fun Context.link(text: String, onClick: () -> Unit) = label(text, Type.LABEL, bold = true).apply {
    gravity = Gravity.CENTER_VERTICAL
    minHeight = dp(TARGET)
    setOnClickListener { onClick() }
}

/** Changes the text only when it differs, because every change costs an e-ink update. */
fun TextView.update(value: String) {
    if (text.toString() != value) text = value
}

fun Context.outline(radius: Float = 5f, stroke: Float = 1f) = GradientDrawable().apply {
    setColor(WHITE)
    cornerRadius = dp(radius).toFloat()
    setStroke(dp(stroke), BLACK)
}

fun Context.button(text: String, onClick: () -> Unit) = label(text, Type.LABEL, bold = true).apply {
    gravity = Gravity.CENTER
    background = outline()
    setPadding(dp(12f), 0, dp(12f), 0)
    minHeight = dp(TARGET)
    setOnClickListener { onClick() }
}

fun Context.rule() = View(this).apply {
    setBackgroundColor(BLACK)
    layoutParams = LinearLayout.LayoutParams(MATCH, dp(1f))
}

fun Context.size(width: Float, height: Float) = LinearLayout.LayoutParams(
    if (width < 0) width.toInt() else dp(width), if (height < 0) height.toInt() else dp(height)
)

fun weight(w: Float = 1f, height: Int = WRAP) = LinearLayout.LayoutParams(0, height, w)

fun LinearLayout.LayoutParams.margins(view: Context, left: Float = 0f, top: Float = 0f, right: Float = 0f) = apply {
    setMargins(view.dp(left), view.dp(top), view.dp(right), 0)
}
