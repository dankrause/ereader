package dev.personal.nooklauncher.club

import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.scriptSection
import dev.personal.nooklauncher.reader.OpenBook
import dev.personal.nooklauncher.ui.BLACK
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.WHITE
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.pageCount
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.weight

/** How far everybody is, and until where you read before you talk about it. */
class WhereScreen(host: MainActivity, private val id: String) : TogetherPage(host) {
    private lateinit var area: FrameLayout
    private var shown = ""
    private var page = 0
    /** The ends of the chapters, once the book has been looked through. */
    private var ends: List<Spotted>? = null
    private var open: OpenBook? = null

    private fun circle() = Together.circles.find(id)

    override fun build(): View {
        val screen = host.page()
        val circle = circle()
        screen.addView(host.header("Where everyone is", { host.back() }))
        screen.addSubtitle(circle?.book?.title.orEmpty() + (pages(circle).takeIf { it > 0 }?.let { " · $it pages" } ?: ""))
        area = FrameLayout(host)
        screen.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
        if (circle != null) fill(circle)
        val book = circle?.let { Together.book(it) }
        if (ends == null && open == null && book != null) open = OpenBook(host, book.path, false).also { reader ->
            reader.contents { lines ->
                val all = pages(circle)
                ends = lines.mapIndexedNotNull { i, line ->
                    val end = if (i + 1 < lines.size) maxOf(line.page, lines[i + 1].page - 1) else all
                    if (all <= 0 || i + 1 < lines.size && lines[i + 1].page == line.page) null else Spotted(end, all, line.title)
                }
                close()
                if (host.shows(this)) circle()?.let { host.change(area) { fill(it) } }
            }
        }
        return screen
    }

    /** In your copy of the book. */
    private fun pages(circle: Circle?) = circle?.let { Together.book(it) }?.let { store.reading(it.key).place?.pages ?: it.pages } ?: 0

    private fun state(circle: Circle) = circle.people.joinToString { "${it.id}${it.place}${it.finished}" } + circle.stop + page

    private fun fill(circle: Circle) {
        shown = state(circle)
        val total = pages(circle)
        val column = host.column()
        // How far each is, then those who don't say.
        val people = circle.people.filter { it.part == Part.JOINED }.sortedByDescending { if (it.finished) 2f else it.place?.let { p -> p.page.toFloat() / maxOf(1, p.pages) } ?: -1f }
        val marks = people.mapNotNull { r -> (if (r.finished) 1f else r.place?.let { it.page.toFloat() / maxOf(1, it.pages) })?.let { Pair(it, r.id == Club.id) } }
        column.addView(Line(host, marks, circle.stop?.end?.let { it.page.toFloat() / maxOf(1, it.pages) }), host.size(-1f, 44f).margins(host, top = 8f))
        val turns = pageCount(people.size, ROWS)
        page = page.coerceIn(0, turns - 1)
        people.drop(page * ROWS).take(ROWS).forEachIndexed { i, reader ->
            if (i > 0) column.addView(host.rule())
            val where = when {
                reader.finished -> "Has finished"
                reader.place != null -> "Page ${reader.place.pageOf(total)}" + if (reader.place.heading.isEmpty()) "" else " · ${reader.place.heading}"
                reader.hidesPlace -> "Doesn’t show it"
                else -> "Hasn’t begun"
            }
            column.person(if (reader.id == Club.id) "You" else reader.person, where, ROW)
        }
        if (turns > 1) column.addView(host.link("Page ${page + 1} of $turns ›") { turnTo((page + 1) % turns) }, host.size(-2f, TARGET))
        stop(column, circle, total)
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun stop(column: LinearLayout, circle: Circle, total: Int) {
        column.addView(host.scriptSection("Next stop"), host.size(-1f, 36f).margins(host, top = 16f))
        val all = ends
        val stop = circle.stop?.end
        val here = Together.book(circle)?.let { if (it.finished) total else store.reading(it.key).place?.page } ?: 0
        val line = host.row()
        val words = host.column()
        val end = stop?.pageOf(total)
        words.addText(if (stop == null) "None yet. Read as far as you like." else "The end of “${stop.heading}”, page $end.", Type.TEXT, 0f, lines = 2)
        if (end != null) words.addText(if (end <= here) "You are there." else if (end - here == 1) "You have 1 page to go." else "You have ${end - here} pages to go.", Type.SMALL, 3f, GREY)
        line.addView(words, weight())
        if (all != null && all.isNotEmpty()) {
            val at = if (end == null) -1 else all.indexOfLast { it.page <= end }
            fun step(name: String, to: Int) = line.addView(host.button(name) { all.getOrNull(to)?.let { Together.setStop(id, it) } }, host.size(TARGET, TARGET).margins(host, left = 10f))
            step("‹", at - 1)
            step("›", if (end == null) all.indexOfFirst { it.page >= here }.coerceAtLeast(0) else at + 1)
        }
        column.addView(line, host.size(-1f, -2f).margins(host, top = 8f))
        column.addText("Everybody sees the same stop, and anybody can move it.", Type.SMALL, 10f, GREY)
    }

    private fun turnTo(to: Int) {
        page = to
        circle()?.let { host.change(area) { fill(it) } }
    }

    override fun onClub() {
        val circle = circle() ?: return
        if (::area.isInitialized && state(circle) != shown) host.change(area) { fill(circle) }
    }

    private fun close() {
        open?.close()
        open = null
    }

    override fun onClose() = close()

    /** The book as a line, with a dot for each person, a ring for you, and a bar at the next stop. */
    private class Line(host: MainActivity, private val people: List<Pair<Float, Boolean>>, private val stop: Float?) : View(host) {
        private val unit = host.dp(1f).toFloat()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BLACK }

        override fun onDraw(canvas: Canvas) {
            val y = height / 2f
            val left = 8 * unit
            val wide = width - 2 * left
            paint.style = Paint.Style.FILL
            canvas.drawRect(left, y - unit, left + wide, y + unit, paint)
            stop?.let { canvas.drawRect(left + wide * it - 1.5f * unit, y - 14 * unit, left + wide * it + 1.5f * unit, y + 14 * unit, paint) }
            for ((at, isYou) in people.sortedBy { it.second }) {
                val x = left + wide * at.coerceIn(0f, 1f)
                paint.color = if (isYou) WHITE else BLACK
                canvas.drawCircle(x, y, (if (isYou) 8 else 6) * unit, paint)
                paint.color = BLACK
                if (isYou) {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 2.5f * unit
                    canvas.drawCircle(x, y, 7 * unit, paint)
                    paint.style = Paint.Style.FILL
                }
            }
        }
    }

    private companion object {
        const val ROWS = 5
        const val ROW = 48f
    }
}
