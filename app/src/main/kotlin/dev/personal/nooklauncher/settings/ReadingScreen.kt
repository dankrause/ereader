package dev.personal.nooklauncher.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.reader.Faces
import dev.personal.nooklauncher.reader.Face
import dev.personal.nooklauncher.reader.Footer
import dev.personal.nooklauncher.reader.Hyphens
import dev.personal.nooklauncher.reader.SampleView
import dev.personal.nooklauncher.reader.TextChoices
import dev.personal.nooklauncher.reader.Touch
import dev.personal.nooklauncher.reader.textStyle
import dev.personal.nooklauncher.ui.BLACK
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.PAGE
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Tabs
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.WHITE
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import kotlin.math.roundToInt

/** How books and articles look, and what taps on their pages do. */
class ReadingScreen(host: MainActivity, tool: Tool? = Tool.SETTINGS) : SettingsPage(host, tool) {
    private var tab = 0
    private lateinit var area: FrameLayout
    private var faces: List<Face> = emptyList()
    private var hyphens = Hyphens.NONE

    override fun build(): View {
        val screen = titled("Reading")
        screen.addView(Tabs(host, listOf("Text", "Pages and taps"), tab) {
            if (it != tab) {
                tab = it
                host.change(area) { fill() }
            }
        }, host.size(-2f, TARGET))
        area = FrameLayout(host)
        screen.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
        fill()
        // The files of the fonts take a moment the first time.
        if (faces.isEmpty()) background({ Pair(Faces.all(host), Hyphens.load(host)) }) { (all, points) ->
            faces = all
            hyphens = points
            if (tab == 0) host.change(area) { fill() }
        }
        return screen
    }

    private fun fill() {
        area.removeAllViews()
        area.addView(if (tab == 0) text() else pages(), FrameLayout.LayoutParams(MATCH, MATCH))
    }

    // ---------- text ----------

    private fun text() = host.column().apply {
        if (faces.isEmpty()) return@apply
        val sample = SampleView(host, faces, hyphens)
        fun changed() = sample.show(prefs.textStyle(host, false))
        TextChoices(host, prefs, ::changed).addTo(this, faces)
        changed()
        // From edge to edge, as a page is.
        val around = host.column()
        around.addView(host.rule())
        around.addView(sample, LinearLayout.LayoutParams(MATCH, 0, 1f))
        around.addView(host.rule())
        addView(around, LinearLayout.LayoutParams(host.resources.displayMetrics.widthPixels, host.dp(SAMPLE)).margins(host, left = -PAGE, top = 14f))
        val left = host.column().apply {
            item(toggle("Hyphens at line ends", prefs.textHyphens) {
                prefs.textHyphens = it
                changed()
            }, 14f)
            choice("New paragraphs", listOf("Like the book", "Indent", "Gap"), prefs.textParagraphs) {
                prefs.textParagraphs = it
                changed()
            }
        }
        val right = host.column().apply {
            choice("New books open in", listOf("Plain", "Book’s own style"), if (prefs.ownStyle) 1 else 0, weights = listOf(1f, 1.3f)) { prefs.ownStyle = it == 1 }
            note("You can change it in each book.")
        }
        addView(columns(left, right))
        note("For every book and article. Put more fonts in the “Fonts” folder.", 16f)
    }

    // ---------- pages and taps ----------

    private fun pages() = columns(turning(), below())

    private fun turning() = host.column().apply {
        section("Turning pages")
        lateinit var why: TextView
        val zones = ZonesView(host)
        choice("A tap on the sides", listOf("Back and forward", "Both forward"), if (prefs.bothForward) 1 else 0, 10f) {
            prefs.bothForward = it == 1
            why.update(tapText())
            zones.show(prefs.tapSides, prefs.bothForward)
        }
        why = note(tapText())
        choice("Where a tap turns the page", listOf("Edges only", "Normal", "Most of it"), prefs.tapSides, weights = listOf(1.1f, 1f, 1.05f)) {
            prefs.tapSides = it
            zones.show(it, prefs.bothForward)
        }
        zones.show(prefs.tapSides, prefs.bothForward)
        addView(zones, host.size(-1f, ZONES).margins(host, top = 10f))
        item(toggle("Swipe to set the light", prefs.swipeLight) { prefs.swipeLight = it }, 14f)
        note("Up for more, down for less")
    }

    private fun tapText() = if (prefs.bothForward) "Both go on. Swipe to go back" else "Left goes back, right goes on"

    private fun below() = host.column().apply {
        section("Below the text")
        lateinit var example: TextView
        item(group(listOf("Chapter, page", "Page", "Nothing"), prefs.textFoot) {
            prefs.textFoot = it
            example.nextUpdate { example.update(footText()) }
        })
        example = note(footText())
        item(toggle("Time and battery", prefs.textClock) { prefs.textClock = it }, 14f)
        note("Change only when you turn a page")
        section("Words")
        item(toggle("Keep words you look up", prefs.keepWords) { prefs.keepWords = it })
        note("With their sentence, in the book’s list")
    }

    private fun footText() = when (prefs.textFoot) {
        Footer.CHAPTER -> "Chapter 1 · Page 12 of 640"
        Footer.PAGE -> "Page 12 of 640"
        else -> "More room for the text"
    }

    private companion object {
        const val SAMPLE = 122f
        const val ZONES = 200f
    }
}

/** A small page that shows what a tap does where. */
@SuppressLint("ViewConstructor")
private class ZonesView(context: Context) : View(context) {
    private var choice = 1
    private var isForward = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BLACK
        textSize = context.dp(Type.TINY).toFloat()
        textAlign = Paint.Align.CENTER
    }

    fun show(choice: Int, isForward: Boolean) {
        this.choice = choice
        this.isForward = isForward
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(WHITE)
        val unit = context.dp(1f).toFloat()
        val w = width.toFloat()
        val h = height.toFloat()
        val side = Touch.side(choice) * w
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = unit
        canvas.drawRect(unit / 2, unit / 2, w - unit / 2, h - unit / 2, paint)
        paint.pathEffect = DashPathEffect(floatArrayOf(4 * unit, 3 * unit), 0f)
        for (x in listOf(side, w - side)) canvas.drawPath(Path().apply {
            moveTo(x, 0f)
            lineTo(x, h)
        }, paint)
        paint.pathEffect = null
        paint.style = Paint.Style.FILL
        val part = (Touch.side(choice) * 100).roundToInt()
        fun write(what: String, percent: Int, x: Float) {
            canvas.drawText(what, x, h / 2 - paint.descent(), paint)
            canvas.drawText("$percent%", x, h / 2 - paint.ascent() + paint.descent(), paint)
        }
        write(if (isForward) "Next" else "Back", part, side / 2)
        write("Controls", 100 - 2 * part, w / 2)
        write("Next", part, w - side / 2)
    }
}
