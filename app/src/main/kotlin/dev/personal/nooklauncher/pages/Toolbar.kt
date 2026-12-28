package dev.personal.nooklauncher.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import dev.personal.nooklauncher.R
import dev.personal.nooklauncher.device.EInk
import dev.personal.nooklauncher.ui.BLACK
import dev.personal.nooklauncher.ui.WHITE
import dev.personal.nooklauncher.ui.dp

/** In the order of the bar. */
enum class Tool(val icon: Int) {
    LIBRARY(R.drawable.ic_library), WIKIPEDIA(R.drawable.ic_wikipedia), CATALOGS(R.drawable.ic_catalogs), OPEN_BOOK(R.drawable.ic_open_book),
    FEEDS(R.drawable.ic_feeds), CLUB(R.drawable.ic_friends), SETTINGS(R.drawable.ic_settings)
}

/**
 * The bar at the bottom of every page. The book button sits in a circle that rises above the bar and runs off the
 * bottom of the screen, so this view is a little taller than the bar itself.
 */
@SuppressLint("ViewConstructor")
class Toolbar(context: Context, private val onTool: (Tool) -> Unit) : View(context) {
    private val tools = Tool.values()
    private val icons = tools.map { BitmapFactory.decodeResource(resources, it.icon) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    /** Where the drawing in the picture of each icon begins and ends. */
    private val drawn = icons.map { drawnPart(it) }
    /** The edge of the book button is its circle. */
    private val widths = drawn.mapIndexed { i, part -> if (i == Tool.OPEN_BOOK.ordinal) context.dp(1f) * 2 * RADIUS else part.count().toFloat() }
    private var spread = Spread(widths, 0f)
    private var down: Tool? = null

    private fun drawnPart(icon: Bitmap): IntRange {
        val pixels = IntArray(icon.width * icon.height)
        icon.getPixels(pixels, 0, icon.width, 0, 0, icon.width, icon.height)
        val columns = (0 until icon.width).filter { x -> (0 until icon.height).any { pixels[it * icon.width + x] ushr 24 > FAINT } }
        return columns.first()..columns.last()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        spread = Spread(widths, w.toFloat())
    }

    /** The page that is open gets a mark above its icon. */
    var open: Tool? = null
        set(value) {
            if (value == field) return
            field = value
            // Only black and white change, so the fast mode will do.
            EInk.invalidate(this, EInk.DU)
        }

    /** Tools with a dot: the book club when a Nook is nearby, the feeds when there are new articles, the settings when there is a new version. */
    var badges = emptySet<Tool>()
        set(value) {
            if (value == field) return
            field = value
            EInk.invalidate(this, EInk.DU)
        }

    override fun onDraw(canvas: Canvas) {
        fun d(v: Float) = context.dp(1f) * v
        val middles = spread.middles
        val line = d(RISE)
        canvas.drawColor(WHITE)
        paint.color = BLACK
        paint.style = Paint.Style.FILL
        canvas.drawRect(0f, line, width.toFloat(), line + d(1f), paint)
        open?.let { canvas.drawRect(middles[it.ordinal] - d(22f), line, middles[it.ordinal] + d(22f), line + d(5f), paint) }
        val middle = d(RADIUS)
        val center = middles[Tool.OPEN_BOOK.ordinal]
        paint.color = WHITE
        canvas.drawCircle(center, middle, d(RADIUS), paint)
        paint.color = BLACK
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d(1.5f)
        canvas.drawCircle(center, middle, d(RADIUS - 0.75f), paint)
        icons.forEachIndexed { i, icon ->
            val y = if (i == Tool.OPEN_BOOK.ordinal) middle else line + d(26.5f)
            val left = middles[i] - (drawn[i].first + drawn[i].last + 1) / 2f
            // On whole pixels, or its lines blur.
            canvas.drawBitmap(icon, Math.round(left).toFloat(), y - icon.height / 2f, paint)
        }
        for (tool in badges) {
            val x = middles[tool.ordinal] + d(14.5f)
            paint.style = Paint.Style.FILL
            // The white ring keeps it apart from the icon.
            for ((color, radius) in listOf(WHITE to 6.5f, BLACK to 4.5f)) {
                paint.color = color
                canvas.drawCircle(x, line + d(13f), d(radius), paint)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val under = tools[spread.at(event.x)]
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> down = under
            MotionEvent.ACTION_CANCEL -> down = null
            MotionEvent.ACTION_UP -> if (down == under) onTool(under)
        }
        return true
    }

    companion object {
        const val RISE = 8f
        const val HEIGHT = 52f + RISE
        private const val RADIUS = 34f
        /** Of 255. Less than this is only the soft edge of a line. */
        private const val FAINT = 40
    }
}
