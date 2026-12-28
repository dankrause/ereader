package dev.personal.nooklauncher.reader

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import dev.personal.nooklauncher.books.Passage
import dev.personal.nooklauncher.ui.BLACK
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.WHITE
import dev.personal.nooklauncher.ui.dp
import kotlin.math.abs

/** What is drawn on top of a page: a bookmark, and the passages somebody marked. */
class Marks(val bookmarked: Boolean, val passages: List<Passage>, val signs: Map<String, String>) {
    val state get() = "$bookmarked" + passages.joinToString { it.state }
}

/** Draws a page of a book with your marks on it, and says where it was touched. */
@SuppressLint("ViewConstructor")
class PageView(context: Context, private val onTap: (Float, Float) -> Unit, private val onHold: (Float, Float) -> Unit) : View(context) {
    var sheet: Sheet? = null
        private set
    private var bookmarked = false
    /** What you and others marked on this page. */
    var passages: List<Passage> = emptyList()
        private set
    /** The letters that stand for others in the margin, by the number of their Nook. */
    private var signs: Map<String, String> = emptyMap()
    /** At the bottom left; the name of the chapter unless there is a way back to offer. */
    private var footer = ""
    /** At the bottom right. */
    private var pages = ""
    private var selected = IntRange.EMPTY

    /** Written in the place of a picture that isn't here. */
    var missing = ""
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = context.dp(Type.SMALL).toFloat()
        color = GREY
    }
    private val letters = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = context.dp(Type.SMALL).toFloat()
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val room = RectF()
    private var chars = CharArray(200)

    fun show(sheet: Sheet, marks: Marks, footer: String, pages: String, selected: IntRange) {
        this.sheet = sheet
        bookmarked = marks.bookmarked
        passages = marks.passages
        signs = marks.signs
        this.footer = footer
        this.pages = pages
        this.selected = selected
        invalidate()
    }

    /** Black with white letters. Only the lines it touches are drawn again. */
    fun select(range: IntRange) {
        val before = areas(selected.first, selected.last + 1)
        selected = range
        for (r in before + areas(range.first, range.last + 1)) invalidate(r.left.toInt() - 2, r.top.toInt() - 1, r.right.toInt() + 2, r.bottom.toInt() + 1)
    }

    private fun left(s: Sheet) = (width - s.width) / 2

    private fun top() = context.dp(TOP).toFloat()

    // ---------- where things are ----------

    private fun widthOf(s: Sheet, from: Int, to: Int, look: Int): Float {
        val n = to - from
        if (n <= 0) return 0f
        if (n > chars.size) chars = CharArray(2 * n)
        s.chapter.text.toCharArray(chars, 0, from, to)
        return s.pens.width(chars, n, s.chapter, look)
    }

    /** The letter at a point. Null beside the text, or a little further off when it doesn't have to be [exact]. */
    fun placeAt(x: Float, y: Float, exact: Boolean): Int? {
        val s = sheet ?: return null
        val px = x - left(s)
        val py = y - top()
        val line = s.page.lines.firstOrNull { py >= it.top && py < it.bottom } ?: return null
        val near = if (exact) 0f else context.dp(NEAR).toFloat()
        val piece = line.pieces.firstOrNull { px >= it.x - near && px < it.x + it.width + near } ?: return null
        for (i in piece.from until piece.to) if (piece.x + widthOf(s, piece.from, i + 1, piece.look) > px) return i
        return piece.to - 1
    }

    /** The picture at a point. */
    fun pictureAt(x: Float, y: Float): String? {
        val s = sheet ?: return null
        val px = x - left(s)
        val py = y - top()
        return s.page.images.firstOrNull { px >= it.x && px < it.x + it.width && py >= it.y && py < it.y + it.height }?.file
    }

    /** Pictures from the web can have another shape than their place, which was a guess until they came. A book says itself how they look. */
    var keepsShapes = false

    /** Where the last line or picture of the page ends. */
    fun textEnd(): Float {
        val page = sheet?.page ?: return 0f
        return top() + maxOf(page.lines.maxOfOrNull { it.bottom } ?: 0f, page.images.maxOfOrNull { it.y + it.height } ?: 0f)
    }

    /** The parts of lines between two places, on this view. */
    fun areas(from: Int, to: Int): List<RectF> {
        val s = sheet ?: return emptyList()
        if (to <= from) return emptyList()
        val dx = left(s)
        val dy = top()
        return s.page.lines.filter { it.from < to && it.to > from }.map { line ->
            val first = line.pieces.first { it.to > from }
            val last = line.pieces.last { it.from < to }
            RectF(
                dx + first.x + widthOf(s, first.from, maxOf(first.from, from), first.look), dy + line.top,
                dx + if (to >= last.to) last.x + last.width else last.x + widthOf(s, last.from, to, last.look), dy + line.bottom
            )
        }
    }

    /** Whether there is a bookmark here, with some room around it. */
    fun isOnBookmark(x: Float, y: Float) =
        bookmarked && x > width - context.dp(RIBBON_RIGHT + RIBBON + NEAR) && y < context.dp(RIBBON_LONG + NEAR)

    // ---------- drawing ----------

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(WHITE)
        val s = sheet ?: return
        val dx = left(s)
        val dy = top()
        val unit = context.dp(1f).toFloat()
        val chosen = areas(selected.first, selected.last + 1)
        paint.color = BLACK
        chosen.forEach { canvas.drawRect(it.left - unit, it.top, it.right + unit, it.bottom, paint) }
        for (image in s.page.images) {
            room.set(dx + image.x, dy + image.y, dx + image.x + image.width, dy + image.y + image.height)
            val picture = s.pictures[image.file]
            if (picture == null) frame(canvas, unit) else {
                if (keepsShapes) fit(picture)
                canvas.drawBitmap(picture, null, room, paint)
            }
        }
        for (stroke in s.page.strokes) canvas.drawRect(dx + stroke.x, dy + stroke.y, dx + stroke.x + stroke.width, dy + stroke.y + unit, paint)
        for (line in s.page.lines) for (piece in line.pieces) draw(canvas, s, piece, dx + piece.x, dy + piece.y, piece.from in selected)
        links(canvas, s)
        if (bookmarked) ribbon(canvas, unit)
        for (passage in passages) underline(canvas, passage, unit)
        footer(canvas, s, dx)
    }

    /** Makes the room as wide or as high as the picture needs. */
    private fun fit(picture: Bitmap) {
        val scale = minOf(room.width() / picture.width, room.height() / picture.height)
        val aside = room.width() - picture.width * scale
        val above = room.height() - picture.height * scale
        // Less than this is only rounding.
        if (aside > room.width() * SAME || above > room.height() * SAME) room.inset(aside / 2, above / 2)
    }

    /** The place of a picture that isn't here yet. */
    private fun frame(canvas: Canvas, unit: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = unit
        paint.color = GREY
        room.inset(unit / 2, unit / 2)
        canvas.drawRect(room, paint)
        paint.style = Paint.Style.FILL
        paint.color = BLACK
        val wide = small.measureText(missing)
        // Not in one among words.
        if (wide < room.width()) canvas.drawText(missing, room.centerX() - wide / 2, room.centerY(), small)
    }

    private fun draw(canvas: Canvas, s: Sheet, piece: Page.Piece, x: Float, y: Float, inverted: Boolean) {
        val n = piece.to - piece.from
        if (s.chapter.text[piece.from] == Chapter.PICTURE_MARK) return
        if (n + 1 > chars.size) chars = CharArray(2 * n + 1)
        s.chapter.text.toCharArray(chars, 0, piece.from, piece.to)
        val look = s.chapter.looks[piece.look]
        if (look.upper) for (i in 0 until n) chars[i] = chars[i].uppercaseChar()
        if (piece.hyphen) chars[n] = '-'
        val count = if (piece.hyphen) n + 1 else n
        val pen = s.pens.paint(s.chapter, piece.look)
        val colour = pen.color
        if (inverted) pen.color = WHITE
        if (look.spacing > 0) {
            // Android 4.4 has no setting for the space between letters.
            var at = x
            for (i in 0 until count) {
                canvas.drawText(chars, i, 1, at, y, pen)
                at += pen.measureText(chars, i, 1) + look.spacing * s.pens.em
            }
        } else canvas.drawText(chars, 0, count, x, y, pen)
        pen.color = colour
    }

    /** A thin line under links, apart from the small numbers of notes and headings that lead back to the contents. */
    private fun links(canvas: Canvas, s: Sheet) {
        paint.color = GREY
        for (link in s.chapter.links) {
            if (s.chapter.blocks[s.chapter.blockAt(link.start)].kind == Kind.HEADING) continue
            if (link.end <= s.page.start || link.start >= s.page.end || s.chapter.looks[s.chapter.look(link.start)].raise != 0) continue
            for (r in areas(link.start, link.end)) canvas.drawRect(r.left, r.top + r.height() * UNDER, r.right, r.top + r.height() * UNDER + 1, paint)
        }
        paint.color = BLACK
    }

    /** A line for what you marked, and dots for what only others did. */
    private fun underline(canvas: Canvas, passage: Passage, unit: Float) {
        val parts = areas(passage.from, passage.to)
        for (r in parts) {
            val y = r.top + r.height() * UNDER
            if (passage.mine != null) canvas.drawRect(r.left, y, r.right, y + 1.5f * unit, paint) else {
                var x = r.left
                while (x < r.right) {
                    canvas.drawRect(x, y, minOf(r.right, x + 2 * unit), y + 2 * unit, paint)
                    x += DOTS * unit
                }
            }
        }
        if (parts.isEmpty() || passage.from < sheet!!.page.start) return
        val noted = passage.noted
        when {
            noted.isEmpty() -> Unit
            noted.size > 1 -> sign(canvas, parts[0], "${noted.size}", unit)
            noted[0].isMine -> noteSign(canvas, parts[0], unit)
            else -> sign(canvas, parts[0], signs[noted[0].member] ?: "?", unit)
        }
    }

    /** A box in the margin with who wrote a note, or how many did. */
    private fun sign(canvas: Canvas, line: RectF, text: String, unit: Float) {
        val margin = left(sheet!!)
        val w = minOf(maxOf(13 * unit, letters.measureText(text) + 5 * unit), margin - 2 * unit)
        val h = 13 * unit
        val x = width - margin + minOf(4 * unit, (margin - w) / 2)
        val y = line.centerY() - h / 2
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = unit
        canvas.drawRect(x, y, x + w, y + h, paint)
        paint.style = Paint.Style.FILL
        canvas.drawText(text, x + w / 2, y + h / 2 - (letters.ascent() + letters.descent()) / 2, letters)
    }

    /** A sheet of paper in the margin, beside the first line of a passage with a note. */
    private fun noteSign(canvas: Canvas, line: RectF, unit: Float) {
        val w = 9 * unit
        val h = 11 * unit
        val x = width - left(sheet!!) + minOf(5 * unit, (left(sheet!!) - w) / 2)
        val y = line.centerY() - h / 2
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = unit
        canvas.drawRect(x, y, x + w, y + h, paint)
        paint.style = Paint.Style.FILL
        for (i in 1..3) canvas.drawRect(x + 2 * unit, y + (2.5f * i) * unit, x + w - 2 * unit, y + (2.5f * i) * unit + unit * 0.75f, paint)
    }

    private fun ribbon(canvas: Canvas, unit: Float) {
        val right = width - RIBBON_RIGHT * unit
        val left = right - RIBBON * unit
        canvas.drawPath(Path().apply {
            moveTo(left, 0f)
            lineTo(right, 0f)
            lineTo(right, RIBBON_LONG * unit)
            lineTo((left + right) / 2, (RIBBON_LONG - 6) * unit)
            lineTo(left, RIBBON_LONG * unit)
            close()
        }, paint)
    }

    private fun footer(canvas: Canvas, s: Sheet, dx: Float) {
        val y = height - context.dp(FOOTER).toFloat()
        val wide = small.measureText(pages)
        canvas.drawText(pages, width - dx - wide, y, small)
        canvas.drawText(TextUtils.ellipsize(footer, small, width - 2 * dx - wide - context.dp(16f), TextUtils.TruncateAt.END).toString(), dx, y, small)
    }

    // ---------- touch ----------

    private var downX = 0f
    private var downY = 0f
    private var waiting = false
    private val hold = Runnable {
        waiting = false
        onHold(downX, downY)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                waiting = true
                postDelayed(hold, HOLD_MS)
            }
            MotionEvent.ACTION_MOVE -> if (abs(event.x - downX) > context.dp(MOVED) || abs(event.y - downY) > context.dp(MOVED)) stopWaiting()
            MotionEvent.ACTION_CANCEL -> stopWaiting()
            MotionEvent.ACTION_UP -> if (waiting) {
                stopWaiting()
                onTap(downX, downY)
            }
        }
        return true
    }

    private fun stopWaiting() {
        waiting = false
        removeCallbacks(hold)
    }

    override fun onDetachedFromWindow() {
        stopWaiting()
        super.onDetachedFromWindow()
    }

    companion object {
        /** Above the text, and from the footer's letters to the bottom of the screen. */
        const val TOP = 26f
        const val FOOTER = 14f
        /** Below the text, with the footer. */
        const val BOTTOM = 46f
        /** From one dot under a passage to the next. */
        private const val DOTS = 4f
        private const val NEAR = 8f
        /** The bookmark, which ends above the text: its width, its length, and how far it is from the edge. */
        private const val RIBBON = 16f
        private const val RIBBON_LONG = 25f
        private const val RIBBON_RIGHT = 18f
        private const val MOVED = 12f
        private const val HOLD_MS = 450L
        /** Where a line under words is, in the height of the line. */
        private const val UNDER = 0.88f
        private const val SAME = 0.03f
    }
}
