package dev.personal.nooklauncher.books

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.online.Online
import dev.personal.nooklauncher.online.goalText
import dev.personal.nooklauncher.pages.Blurb
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Script
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.coverView
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.PAGE
import dev.personal.nooklauncher.ui.SCRIPT_GREY
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size

/** The book being read, and below it what to read next. */
class HomeScreen(host: MainActivity) : Screen(host) {
    private val large = CoverSize(host.dp(208f), host.dp(298f))
    private val small = CoverSize(host.dp(120f), host.dp(159f))
    private lateinit var area: FrameLayout
    private var drawn: List<Any?>? = null

    /** Books your clubs read now, before those to read next. Four of them fill the row. */
    private fun ofClubs() = store.current()?.key.let { now -> Online.atHome().filter { it.key != now }.take(MOST_OF_CLUBS) }

    private fun candidates(): List<Book> {
        val club = ofClubs()
        if (club.size == MOST_OF_CLUBS) return club
        val keys = club.map { it.key }
        return (club + store.upNext().filter { it.key !in keys }).take(MAX_NEXT)
    }

    override fun covers() =
        listOfNotNull(store.current()).map { Pair(it, large) } + candidates().map { Pair(it, small) }

    override fun build(): View {
        area = FrameLayout(host)
        fill()
        return area
    }

    /** What the page depends on, so that other library updates don't redraw it. */
    private fun state() = listOf(store.current()) + candidates() + store.books.isEmpty() + ofClubs().size + clubLine()

    override fun onClub() = onBooks()

    override fun onBooks() {
        if (drawn != state()) host.change(area, { covers() }) { fill() }
    }

    private fun fill() {
        drawn = state()
        area.removeAllViews()
        val page = host.page()
        area.addView(page, FrameLayout.LayoutParams(MATCH, MATCH))
        page.addView(host.header("Reading now"))
        val current = store.current()
        val top = host.row()
        top.gravity = Gravity.TOP
        if (current != null) {
            top.addView(host.coverView(current, large).apply { setOnClickListener { host.read(current) } })
            top.addView(details(current), LinearLayout.LayoutParams(0, MATCH, 1f).margins(host, left = 18f))
        } else {
            val text = if (store.books.isEmpty()) "Looking for books…" else "Nothing yet. Open a book below or from the Library."
            top.addView(host.label(text, Type.TEXT), host.size(-1f, -2f).margins(host, top = 12f))
        }
        page.addView(top, host.size(-1f, 298f))
        val next = nextRow()
        if (next.childCount == 0) return
        val heads = FrameLayout(host)
        val clubs = minOf(ofClubs().size, next.childCount)
        fun head(text: String, left: Int) = heads.addView(Script(host, text, Type.SECTION, SCRIPT_GREY), FrameLayout.LayoutParams(MATCH, MATCH).apply { leftMargin = left })
        if (clubs > 0) head("Book club", 0)
        // Above the first one that isn't a club's, but clear of the words before it.
        val before = (0 until clubs).sumOf { i -> (next.getChildAt(i).layoutParams as LinearLayout.LayoutParams).run { width + leftMargin } }
        if (clubs < next.childCount) head("Up next", if (clubs == 0) 0 else maxOf(host.dp(CLUB_HEAD), before + (next.getChildAt(clubs).layoutParams as LinearLayout.LayoutParams).leftMargin))
        page.addView(heads, host.size(-1f, 38f).margins(host, top = 24f))
        page.addView(next, host.size(-1f, -2f))
    }

    private fun details(book: Book): View {
        val box = host.column()
        box.addView(host.text(book.title, Type.LARGE, 4, bold = true))
        box.addText(book.authors, Type.MEDIUM, 7f)
        box.addText(book.series.orEmpty(), Type.LABEL, 6f)
        box.addText(clubLine().ifEmpty { book.details }, Type.SMALL, 6f, GREY)
        box.addText(readingLine(book), Type.SMALL, 6f, GREY)
        if (book.description.isNotEmpty()) {
            box.addView(host.rule(), host.size(-1f, 1f).margins(host, top = 11f))
            box.addView(Blurb(host, book.description.replace("\n\n", " "), Type.LABEL, 1.12f),
                LinearLayout.LayoutParams(MATCH, 0, 1f).margins(host, top = 11f))
        }
        box.setOnClickListener { host.open(BookScreen(host, book.path)) }
        return box
    }

    /** The club that reads the current book, and its target. */
    private fun clubLine(): String {
        val club = store.current()?.let { Online.clubOf(it) } ?: return ""
        return club.name + if (club.goal == null) "" else " · " + goalText(club.goal).replaceFirstChar { it.lowercase() }
    }

    /** As many books as fit side by side. */
    private fun nextRow(): LinearLayout {
        val line = host.row()
        line.gravity = Gravity.TOP
        val room = host.resources.displayMetrics.widthPixels - 2 * host.dp(PAGE)
        val books = ArrayList<Pair<Book, Int>>()
        var used = 0
        for (book in candidates()) {
            val width = Covers.get(host, book, small).width
            if (used + width + books.size * host.dp(MIN_GAP) > room) break
            books.add(Pair(book, width))
            used += width
        }
        // A full row reaches both margins. A short one keeps an ordinary distance.
        val gap = if (books.size < 2) 0 else minOf((room - used) / (books.size - 1), host.dp(40f))
        books.forEachIndexed { i, (book, width) ->
            val tile = host.column()
            tile.addView(host.coverView(book, small).apply { setOnClickListener { host.read(book) } })
            val names = host.column()
            names.setPadding(0, host.dp(4f), 0, 0)
            names.minimumHeight = host.dp(TARGET)
            names.addView(host.label(book.title, Type.TINY, bold = true))
            names.addText(book.authors, Type.TINY, 2f, GREY)
            names.setOnClickListener { host.open(BookScreen(host, book.path)) }
            tile.addView(names, host.size(-1f, -2f))
            line.addView(tile, LinearLayout.LayoutParams(width, -2).apply { if (i > 0) leftMargin = gap })
        }
        return line
    }

    private companion object {
        const val MAX_NEXT = 6
        const val MOST_OF_CLUBS = 4
        /** The width of the words “Book club”. */
        const val CLUB_HEAD = 126f
        const val MIN_GAP = 12f
    }
}
