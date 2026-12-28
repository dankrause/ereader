package dev.personal.nooklauncher.reader

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import android.widget.LinearLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.ui.BLACK
import dev.personal.nooklauncher.ui.Stepper
import dev.personal.nooklauncher.ui.SwapGroup
import dev.personal.nooklauncher.ui.SwapToggle
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.WHITE
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.textPainter
import dev.personal.nooklauncher.ui.weight

/** How text looks on this screen with the settings of now. */
fun Prefs.textStyle(host: MainActivity, own: Boolean): TextStyle {
    val screen = host.resources.displayMetrics
    val size = host.dp(textSize.toFloat()).toFloat()
    val width = screen.widthPixels - 2 * host.dp(TextChoices.MARGINS[textMargins])
    val bottom = if (Footer.isEmpty(textFoot, textClock)) PageView.TOP else PageView.BOTTOM
    val height = screen.heightPixels - host.dp(PageView.TOP) - host.dp(bottom)
    val paragraphs = if (own) Paragraphs.BOOK else Paragraphs.values().getOrElse(textParagraphs) { Paragraphs.BOOK }
    return TextStyle(textFont, size, Math.round(size * TextChoices.LINES[textLines]).toFloat(), width.toFloat(), height.toFloat(), textEven, own, textHyphens, paragraphs)
}

/** The choices for font, size, lines, margins and right edge, for the panel over a page and for Settings. */
class TextChoices(private val host: MainActivity, private val prefs: Prefs, private val changed: () -> Unit) {
    fun addTo(box: LinearLayout, faces: List<Face>) {
        fonts(box, faces)
        box.pair(14f, half("Size", size()), half("Lines", choice(listOf("Close", "Normal", "Wide"), prefs.textLines) { prefs.textLines = it }))
        box.pair(12f, margins(), half("Right edge", choice(listOf("Even", "Ragged"), if (prefs.textEven) 0 else 1) { prefs.textEven = it == 0 }, 150f))
    }

    /** What still counts when the book brings its own style. */
    fun addOwn(box: LinearLayout) = box.pair(10f, half("Size", size()), margins())

    private fun fonts(box: LinearLayout, faces: List<Face>) {
        val shown = with(Faces) { faces.named(prefs.textFont) }
        val buttons = ArrayList<SwapToggle>()
        // Your own fonts take the last places when there are more than fit.
        val some = if (faces.size <= FONTS) faces else (faces.take(STOCK_FONTS) + faces.drop(STOCK_FONTS).takeLast(FONTS - STOCK_FONTS)).distinct()
        some.chunked(FONTS_IN_ROW).forEachIndexed { r, names ->
            val line = host.row()
            names.forEachIndexed { i, face ->
                val one = SwapToggle(host, face === shown, painter(face)) {
                    val me = buttons[r * FONTS_IN_ROW + i]
                    buttons.forEach { b -> b.show(b === me) }
                    prefs.textFont = face.name
                    changed()
                }
                buttons.add(one)
                line.addView(one, weight(1f, host.dp(TARGET)).margins(host, left = if (i == 0) 0f else 8f))
            }
            repeat(FONTS_IN_ROW - names.size) { line.addView(View(host), weight(1f, host.dp(TARGET)).margins(host, left = 8f)) }
            box.addView(line, host.size(-1f, TARGET).margins(host, top = if (r == 0) 6f else 8f))
        }
    }

    private fun margins() = half("Margins", choice(listOf("Small", "Normal", "Large"), prefs.textMargins) { prefs.textMargins = it })

    private fun LinearLayout.pair(top: Float, left: View, right: View) {
        val line = host.row()
        line.addView(left, weight())
        line.addView(right, weight().margins(host, left = 32f))
        addView(line, host.size(-1f, TARGET).margins(host, top = top))
    }

    private fun half(name: String, control: View, width: Float = 172f): View {
        val line = host.row()
        line.addView(host.label(name, Type.LABEL), weight())
        line.addView(control, host.size(width, TARGET))
        return line
    }

    private fun choice(names: List<String>, selected: Int, onPick: (Int) -> Unit) = SwapGroup(host, names.map { host.textPainter(it) }, names.map { 1f }, selected) {
        onPick(it)
        changed()
    }

    private fun size() = Stepper(host, "${prefs.textSize}") {
        val now = prefs.textSize
        val new = (now + it * if (now + it > LARGE_SIZE) 2 else 1).coerceIn(SMALLEST, LARGEST)
        if (new != now) {
            prefs.textSize = new
            changed()
        }
        "$new"
    }

    private fun painter(face: Face) = { canvas: Canvas, paint: Paint, w: Float, h: Float ->
        host.textPainter("", Type.TEXT)(canvas, paint, w, h)
        paint.typeface = face.regular
        while (paint.measureText(face.name) > w - host.dp(8f)) paint.textSize *= 0.95f
        canvas.drawText(face.name, w / 2, h / 2 - (paint.ascent() + paint.descent()) / 2, paint)
        paint.typeface = Typeface.SANS_SERIF
        Unit
    }

    companion object {
        val MARGINS = listOf(14f, 24f, 48f)
        val LINES = listOf(1.28f, 1.44f, 1.68f)
        const val SMALLEST = 12
        const val LARGEST = 40
        private const val LARGE_SIZE = 24
        private const val FONTS = 12
        private const val FONTS_IN_ROW = 4
        private const val STOCK_FONTS = 7
    }
}

/** The beginning of a book in the chosen settings, as wide as a page. */
@SuppressLint("ViewConstructor")
class SampleView(private val host: MainActivity, private val faces: List<Face>, private val hyphens: Hyphens) : View(host) {
    private val chapter = ChapterReader("<html><body>$MOBY</body></html>", Css(), false, { it }, { null }).read()
    private var page = Page(0)
    private var pens: Pens? = null
    private var margin = 0f

    fun show(style: TextStyle) {
        val face = with(Faces) { faces.named(style.font) }
        val measured = Pens(face, emptyMap(), style.size)
        pens = Pens(face, emptyMap(), style.size)
        margin = (host.resources.displayMetrics.widthPixels - style.width) / 2
        // More than there is room for: the lower edge cuts it off, as on a page that goes on.
        page = Layout(measured, style.shape(), if (style.hyphens) hyphens else Hyphens.NONE).page(chapter, 0)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(WHITE)
        val pens = pens ?: return
        // Without the space a chapter begins with.
        val top = host.dp(TOP) - (page.lines.firstOrNull()?.top ?: 0f)
        for (line in page.lines) for (piece in line.pieces) {
            // Only whole lines.
            if (top + line.bottom > height) return
            val pen = pens.paint(chapter, piece.look)
            pen.color = BLACK
            canvas.drawText(chapter.text.substring(piece.from, piece.to) + if (piece.hyphen) "-" else "", margin + piece.x, top + piece.y, pen)
        }
    }

    private companion object {
        const val TOP = 6f
        /** Herman Melville, 1851. */
        const val MOBY = "<p>Call me Ishmael. Some years ago—never mind how long precisely—having little or no money in my purse, and nothing particular to interest me on shore, " +
            "I thought I would sail about a little and see the watery part of the world.</p><p>It is a way I have of driving off the spleen and regulating the circulation. " +
            "Whenever I find myself growing grim about the mouth; whenever it is a damp, drizzly November in my soul; then, I account it high time to get to sea as soon as I can.</p>"
    }
}
