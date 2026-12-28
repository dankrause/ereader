package dev.personal.nooklauncher.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.device.cutToLines
import dev.personal.nooklauncher.ui.BLACK
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.PAGE
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.outline
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight
import kotlin.math.roundToInt

/** Pieces every page of the launcher is built from. */

private var script: Typeface? = null

private fun scriptFace(context: Context) =
    script ?: Typeface.createFromAsset(context.assets, "MeowScript-Regular.ttf").also { script = it }

/** A heading in the cursive font. Drawn by hand: its long strokes don't fit the line height a TextView reserves. */
@SuppressLint("ViewConstructor")
class Script(context: Context, private val text: String, size: Float, color: Int = BLACK) : View(context) {
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = scriptFace(context)
        textSize = context.dp(size).toFloat()
        this.color = color
    }
    private val bounds = Rect()

    override fun onDraw(canvas: Canvas) {
        val metrics = paint.fontMetrics
        val shown = TextUtils.ellipsize(text, paint, width.toFloat(), TextUtils.TruncateAt.END).toString()
        // Some letters, such as a small f, begin to the left of where they are drawn.
        paint.getTextBounds(shown, 0, shown.length, bounds)
        canvas.drawText(shown, maxOf(0, -bounds.left).toFloat(), (paint.textSize - metrics.ascent - metrics.descent) / 2, paint)
    }
}

fun Context.page(): LinearLayout = MarginReach(this).apply { setPadding(dp(PAGE), 0, dp(PAGE), 0) }

/**
 * A column whose margins belong to what is beside them. Android only looks for the view under a touch inside its
 * parent, so a control that merely sticks out into the margin doesn't react there.
 */
@SuppressLint("ViewConstructor")
class MarginReach(context: Context) : LinearLayout(context) {
    private var shift = 0f

    init {
        orientation = VERTICAL
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // The same shift until the finger lifts, or the control would think that it moved away.
        if (event.actionMasked == MotionEvent.ACTION_DOWN) shift = event.x.coerceIn(paddingLeft.toFloat(), width - paddingRight - 1f) - event.x
        event.offsetLocation(shift, 0f)
        return super.dispatchTouchEvent(event).also { event.offsetLocation(-shift, 0f) }
    }
}

/** The title at the top of a page, with an arrow back where the toolbar can't take you, and controls at the right. */
fun Context.header(title: String, onBack: (() -> Unit)? = null, vararg extras: View): View {
    val line = row()
    line.gravity = Gravity.TOP
    if (onBack != null) {
        // From the edge of the screen and the status bar down to the end of the title.
        line.addView(backArrow(HEADER - 27f, onBack), size(42f, HEADER).apply { setMargins(-dp(12f), 0, 0, 0) })
    }
    line.addView(Script(this, title, Type.TITLE), weight(1f, dp(54f)).margins(this, top = 8f))
    for (extra in extras) line.addView(extra, (extra.layoutParams as? LinearLayout.LayoutParams ?: size(-2f, TARGET).margins(this, left = 13f, top = 7f)).apply { topMargin += dp(8f) })
    return line
}

private const val HEADER = 62f

/** Give it room to reach into the margin and past the arrow, to be easy to hit. [middle] is where the arrow is, in dp from the top. */
fun Context.backArrow(middle: Float = 0f, onBack: () -> Unit): View = Arrow(this, middle).apply { setOnClickListener { onBack() } }

@SuppressLint("ViewConstructor")
private class Arrow(context: Context, private val middle: Float) : View(context) {
    private val u = context.dp(1f).toFloat()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * u
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path().apply { moveTo(24 * u, -10 * u); lineTo(14 * u, 0f); lineTo(24 * u, 10 * u) }

    override fun onDraw(canvas: Canvas) {
        canvas.translate(0f, if (middle > 0) middle * u else height / 2f)
        canvas.drawPath(path, paint)
    }
}

/** A smaller heading in the cursive font, with links such as "More ›" at the right. */
fun Context.scriptSection(title: String, vararg links: View): View {
    val line = row()
    line.gravity = Gravity.BOTTOM
    line.addView(Script(this, title, Type.SECTION, GREY), weight(1f, dp(36f)))
    links.forEach { line.addView(it, size(-2f, TARGET).margins(this, left = 20f)) }
    return line
}

/** Several lines of text, cut off with "…" after the last one that fits. */
fun Context.text(value: String, size: Float, lines: Int, spacing: Float = 1f, bold: Boolean = false, color: Int = BLACK): TextView =
    label(value, size, bold, color).apply {
        maxLines = lines
        setLineSpacing(0f, spacing)
    }

/** A heading with the first lines of a text. "More" opens all of it when it doesn't fit. */
fun MainActivity.textSection(screen: LinearLayout, title: String, value: String, lines: Int, tool: Tool, vararg links: View) {
    // Every paragraph on one line here, so that empty lines don't use up the space.
    val flat = value.replace(Regex("\\s*\\n\\s*"), "\n")
    val more = if (lineCount(flat, Type.TEXT) <= lines) emptyArray() else arrayOf(link("More ›") {
        open(TextScreen(this, title, value, tool))
    })
    screen.addView(scriptSection(title, *more, *links), size(-1f, 36f).margins(this, top = 15f))
    val text = if (value.isEmpty()) label("Nothing here yet.", Type.TEXT, color = GREY)
    else Blurb(this, flat, Type.TEXT, 1.12f)
    screen.addView(text, size(-1f, if (value.isEmpty()) -2f else lines * SECTION_LINE).margins(this, top = 5f))
}

private const val SECTION_LINE = 19f

/** How many lines a text takes at the full width of a page or another one in pixels. */
fun Context.lineCount(value: String, size: Float, width: Int = resources.displayMetrics.widthPixels - 2 * dp(PAGE)): Int {
    if (value.isEmpty()) return 0
    val paint = label(value, size).paint
    return StaticLayout(value, paint, width, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false).lineCount
}

/** Another line of text below the others; left out when there is nothing to say. */
fun LinearLayout.addText(value: String, size: Float, top: Float, color: Int = BLACK, lines: Int = 1) {
    if (value.isNotEmpty()) addView(context.text(value, size, lines, color = color), context.size(-1f, -2f).margins(context, top = top))
}

/** The part of a page that turns, and the pager below it. */
fun LinearLayout.addPages(area: View, pager: PagerBar, top: Float = 0f) {
    addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f).margins(context, top = top))
    addView(pager, context.size(-1f, TARGET).apply { bottomMargin = context.dp(12f) })
}

/** The grey line below a page's title: what the page is about, or what is happening. */
fun LinearLayout.addSubtitle(text: String): TextView = context.label(text, Type.SMALL, color = GREY).also { addView(it, context.size(-1f, SUBTITLE)) }

const val SUBTITLE = 20f

/** The "›" at the end of a row that opens another page. */
fun Context.chevron() = label("›", Type.LARGE, bold = true).apply { gravity = Gravity.CENTER_VERTICAL or Gravity.END }

/** For what can't be undone. The first tap only changes the words to [question], the second one does it.
 * With [stays] the page is still there after that, so the button begins again. */
fun Context.confirmButton(text: String, question: String, stays: Boolean = false, onConfirm: () -> Unit): TextView {
    var sure = false
    lateinit var button: TextView
    button = button(text) {
        val now = sure
        sure = !now || !stays
        if (now) {
            if (stays) button.update(text)
            onConfirm()
        } else button.update(question)
    }
    return button
}

/** The button for what you most likely want, with a thicker border. */
fun Context.mainButton(text: String, onClick: () -> Unit) = button(text, onClick).apply { background = outline(stroke = 2.5f) }

/** Text that fills the space it gets and ends in "…" at the last whole line. */
@SuppressLint("ViewConstructor")
class Blurb(context: Context, private val value: String, size: Float, private val spacing: Float) : View(context) {
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BLACK
        typeface = Typeface.SANS_SERIF
        textSize = context.dp(size).toFloat()
    }
    private var layout: StaticLayout? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w <= 0) return
        val lines = maxOf(1, h / (paint.getFontMetricsInt(null) * spacing).roundToInt())
        layout = StaticLayout(cutToLines(value, paint, w, lines), paint, w, Layout.Alignment.ALIGN_NORMAL, spacing, 0f, false)
    }

    override fun onDraw(canvas: Canvas) {
        layout?.draw(canvas)
    }
}
