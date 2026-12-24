package dev.personal.nooklauncher.books

import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.pages.LetterStrip
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.bookRow
import dev.personal.nooklauncher.pages.chevron
import dev.personal.nooklauncher.pages.coverView
import dev.personal.nooklauncher.pages.dots
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.listCover
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.SwapGroup
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Tabs
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.besideTabs
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.pageCount
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight

/** What the Library lists. */
enum class Section(val label: String) { BOOKS("Books"), AUTHORS("Authors"), SERIES("Series"), SHELVES("Shelves"), TAGS("Tags") }

/**
 * All books, or only those of [scope]: an author, a series, a shelf, a tag or a search. Shown as a shelf of covers or as
 * a list. Tap a cover or row to read, a title or "•••" for the details. The whole library can also be listed by author,
 * series, shelf and tag; tapping one opens its books.
 */
class LibraryScreen(host: MainActivity, private var scope: Scope? = null) : Screen(host) {
    private val shelfCover get() = CoverSize(host.dp(108f), host.dp(if (tight) 150f else 163f))
    private val listCover = host.listCover()
    private var section = Section.BOOKS
    private var filter = if (scope == null) prefs.filter else Filter.ALL
    private var sort = scope?.sorts?.first() ?: prefs.sort
    private var grid = prefs.grid
    private var page = 0
    private var groups: List<LetterGroup> = emptyList()

    /** The letter groups and both lines of tabs together leave less room for the list. */
    private val tight get() = scope == null && groups.isNotEmpty()
    private var books: List<Book> = emptyList()
    private var facets: List<Facet> = emptyList()
    private var drawn: Any? = null
    private lateinit var area: LinearLayout
    private lateinit var options: FrameLayout
    private lateinit var list: FrameLayout
    private lateinit var letters: LetterStrip
    private lateinit var pager: PagerBar
    private var count: TextView? = null

    override val tool = Tool.LIBRARY
    val isWhole get() = scope == null

    private val perPage get() = when (section) {
        Section.BOOKS -> if (grid) COLUMNS * 2 else ROWS
        Section.AUTHORS, Section.TAGS -> NAME_ROWS * 2
        Section.SERIES, Section.SHELVES -> FACET_ROWS
    }

    private val sorts get() = scope?.sorts ?: Sort.WHOLE

    /** Works out the list again from the library. */
    private fun collect() {
        val all = store.books
        if (section == Section.BOOKS) {
            val part = scope?.let { s -> all.filter { s.has(it) } } ?: all
            books = part.arrange(filter, sort)
        } else facets = when (section) {
            Section.AUTHORS -> authorFacets(all)
            Section.SERIES -> seriesFacets(all)
            Section.SHELVES -> groupFacets(all, store.groups, Kind.SHELF)
            else -> groupFacets(all, store.groups, Kind.TAG)
        }
        page = page.coerceIn(0, pages() - 1)
        groups = letterGroups(alphabet(), pages(), LetterStrip.MOST)
    }

    override fun covers(): List<Pair<Book, CoverSize>> {
        collect()
        if (section != Section.BOOKS) return emptyList()
        return onPage(books).map { Pair(it, if (grid) shelfCover else listCover) }
    }

    override fun build(): View {
        val modes = SwapGroup(host, listOf(::paintGrid, ::paintList), listOf(1f, 1f), if (grid) 0 else 1) { setGrid(it == 0) }
        modes.layoutParams = host.size(64f, TARGET).margins(host, left = 13f, top = 7f)
        val screen = host.page()
        when (val shown = scope) {
            null -> {
                val status = host.label(store.status, Type.SMALL, color = GREY).apply { gravity = Gravity.CENTER_VERTICAL }
                count = status
                screen.addView(host.header("Library", null, status, modes))
                val sections = host.row()
                sections.addView(Tabs(host, Section.values().map { it.label }, section.ordinal) { open(Section.values()[it]) }, host.size(-2f, -1f))
                sections.addView(View(host), weight())
                sections.addView(host.link("Search ›") { host.open(FindScreen(host)) }.besideTabs(), host.size(-2f, -1f))
                screen.addView(sections, host.size(-1f, TARGET))
            }
            is Scope.InGroup -> screen.addView(host.header(shown.title, { host.back() }, host.link("Edit ›") {
                host.open(GroupScreen(host, shown.group.kind, shown.group) { scope = Scope.InGroup(it) })
            }.apply { setPadding(host.dp(16f), 0, host.dp(4f), 0) }, modes))
            else -> screen.addView(host.header(shown.title, { host.back() }, modes))
        }

        options = FrameLayout(host)
        list = FrameLayout(host)
        area = host.column()
        area.addView(options, host.size(-1f, TARGET).margins(host, top = if (scope == null) 0f else -4f))
        area.addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f))
        letters = LetterStrip(host) {
            page = it / perPage
            redraw()
        }
        area.addView(letters, host.size(-1f, LetterStrip.HEIGHT).margins(host, top = LetterStrip.GAP))
        pager = PagerBar(host) { turn(it) }
        screen.addPages(area, pager)
        collect()
        drawOptions()
        draw()
        return screen
    }

    /** The line between the headings and the list: filter and sort for books, a new shelf or tag for those. */
    private fun drawOptions() {
        options.removeAllViews()
        val line = host.row()
        if (section == Section.BOOKS) {
            line.addView(Tabs(host, Filter.values().map { it.label }, filter.ordinal, bold = false) {
                filter = Filter.values()[it]
                rearrange()
            }, host.size(-2f, -1f))
            line.addView(View(host), weight())
            line.addView(Tabs(host, sorts.map { it.label }, sorts.indexOf(sort), bold = false) {
                sort = sorts[it]
                rearrange()
            }, host.size(-2f, -1f))
        } else {
            val total = when (section) {
                Section.AUTHORS -> "${facets.size} authors, by last name"
                Section.SERIES -> "${facets.size} series"
                Section.SHELVES -> "Your own groups of books"
                else -> "Your own labels, as many per book as you like"
            }
            line.addView(host.label(total, Type.SMALL, color = GREY), weight())
            newKind()?.let { kind -> line.addView(host.link("New ${kind.label} ›") { create(kind) }, host.size(-2f, -1f)) }
        }
        options.addView(line, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun newKind() = when (section) {
        Section.SHELVES -> Kind.SHELF
        Section.TAGS -> Kind.TAG
        else -> null
    }

    /** A new one is empty, so choosing its books comes next. */
    private fun create(kind: Kind) = host.open(GroupScreen(host, kind, null) { host.open(ChooseScreen(host, it)) })

    private fun open(next: Section) {
        if (next == section) return
        section = next
        page = 0
        host.change(area, { covers() }) {
            drawOptions()
            draw()
        }
    }

    /** Keeps the first book on the page in view. */
    private fun setGrid(on: Boolean) {
        if (on == grid) return
        val first = page * perPage
        grid = on
        prefs.grid = on
        // The lists of names look the same either way.
        if (section != Section.BOOKS) return
        page = first / perPage
        redraw()
    }

    /** A tap on a tab: the line under it has already moved in the fast mode, the list follows. */
    private fun rearrange() {
        page = 0
        redraw()
    }

    private fun redraw() {
        collect()
        // When the letter groups come or go, the list changes size.
        val resized = groups.isEmpty() != (letters.visibility == View.GONE)
        host.change(if (resized) area else list, { covers() }) { draw() }
    }

    override fun onBooks() {
        count?.update(store.status)
        collect()
        // Most library updates don't touch the visible books, and then nothing should redraw.
        if (drawn != state()) redraw() else showPager()
    }

    override fun turn(direction: Int) {
        val target = page + direction
        if (target !in 0 until pages()) return
        page = target
        redraw()
    }

    private fun <T> onPage(items: List<T>) = items.drop(page * perPage).take(perPage)

    private fun pages() = pageCount(if (section == Section.BOOKS) books.size else facets.size, perPage)

    /** The A–Z entry of everything in the list, or nothing when the list isn't in that order. */
    private fun alphabet(): List<Char> = if (section == Section.BOOKS) books.mapNotNull { it.letter(sort) } else facets.map { it.letter }

    /** What the list shows. */
    private fun state(): Any = when {
        section != Section.BOOKS -> Triple(section, tight, onPage(facets).ifEmpty { listOf(emptyText()) })
        else -> Pair(tight, onPage(books).ifEmpty { listOf(emptyText()) })
    }

    private fun draw() {
        drawn = state()
        // Other groups are part of this update; which one is black follows with the pager.
        if (letters.isOther(groups)) letters.show(groups, page * perPage)
        list.removeAllViews()
        list.addView(
            when {
                section == Section.BOOKS && books.isNotEmpty() -> onPage(books).let { if (grid) shelf(it) else rows(it) }
                section != Section.BOOKS && facets.isNotEmpty() -> onPage(facets).let {
                    if (section == Section.AUTHORS || section == Section.TAGS) names(it) else facetRows(it)
                }
                else -> empty()
            }, FrameLayout.LayoutParams(MATCH, MATCH)
        )
        pager.nextUpdate { showPager() }
    }

    private fun showPager() {
        pager.show(page, pages())
        letters.show(groups, page * perPage)
    }

    private fun empty(): View {
        val box = host.column()
        box.setPadding(0, host.dp(24f), 0, 0)
        box.addView(host.text(emptyText(), Type.TEXT, 4, 1.2f), host.size(-1f, -2f))
        val group = (scope as? Scope.InGroup)?.group
        if (group != null && filter == Filter.ALL) {
            box.addView(host.button("Choose books") { host.open(ChooseScreen(host, group)) }, host.size(150f, ACTION).margins(host, top = 16f))
        }
        return box
    }

    private fun emptyText() = when {
        store.books.isEmpty() -> "Looking for books…"
        section == Section.SERIES -> "None of your books name a series."
        section == Section.SHELVES -> "No shelves yet. A shelf is a group of books you put together yourself."
        section == Section.TAGS -> "No tags yet. A tag is a word you add to books, such as “funny” or “to lend”."
        filter == Filter.READING -> "Nothing in progress. Try Unread or All."
        filter == Filter.ALL && scope is Scope.InGroup -> "No books here yet."
        else -> "No books here."
    }

    // ---------- authors, series, shelves and tags ----------

    private fun openFacet(facet: Facet) = host.open(LibraryScreen(host, facet.scope))

    /** Two columns of names, the left one first. */
    private fun names(facets: List<Facet>): View {
        val columns = host.row()
        columns.gravity = Gravity.TOP
        columns.setPadding(0, host.dp(6f), 0, 0)
        for (side in 0..1) {
            val column = host.column()
            for (facet in facets.drop(side * NAME_ROWS).take(NAME_ROWS)) {
                val line = host.row()
                line.addView(host.label(facet.name, Type.MEDIUM, bold = true), weight())
                line.addView(host.label("${facet.count}", Type.LABEL, color = GREY), host.size(-2f, -2f).margins(host, left = 8f))
                line.setOnClickListener { openFacet(facet) }
                column.addView(line, host.size(-1f, if (tight) 34f else 38f))
            }
            columns.addView(column, weight().margins(host, left = if (side == 0) 0f else 34f))
        }
        return columns
    }

    private fun facetRows(facets: List<Facet>): View {
        val column = host.column()
        column.setPadding(0, host.dp(6f), 0, 0)
        facets.forEachIndexed { i, facet ->
            if (i > 0) column.addView(host.rule())
            val line = host.row()
            val names = host.column()
            names.addView(host.label(facet.name, Type.ROW, bold = true))
            names.addText(listOf(booksText(facet.count), facet.detail).filter { it.isNotEmpty() }.joinToString(" · "), Type.SMALL, 4f, GREY)
            line.addView(names, weight())
            line.addView(host.chevron(), host.size(-2f, -2f).margins(host, left = 10f))
            line.setOnClickListener { openFacet(facet) }
            column.addView(line, host.size(-1f, if (tight) 51f else 56f))
        }
        return column
    }

    // ---------- covers side by side ----------

    private fun shelf(books: List<Book>): View {
        val column = host.column()
        books.chunked(COLUMNS).forEachIndexed { i, four ->
            val line = host.row()
            line.gravity = Gravity.TOP
            for (k in 0 until COLUMNS) {
                if (k > 0) line.addView(View(host), weight())
                line.addView(four.getOrNull(k)?.let { shelfBook(it) } ?: View(host), host.size(108f, if (tight) 202f else 215f))
            }
            column.addView(line, host.size(-1f, if (tight) 202f else 215f).margins(host, top = if (tight) 9f else if (i == 0) 12f else 13f))
        }
        return column
    }

    private fun shelfBook(book: Book): View {
        val tile = host.column()
        val stand = FrameLayout(host)
        val cover = host.coverView(book, shelfCover)
        // Covers stand on the same line, whatever their height.
        stand.addView(cover, FrameLayout.LayoutParams(cover.layoutParams.width, cover.layoutParams.height, Gravity.BOTTOM))
        stand.setOnClickListener { host.read(book) }
        tile.addView(stand, host.size(-1f, if (tight) 150f else 163f))
        val names = host.column()
        names.setPadding(0, host.dp(6f), 0, 0)
        names.addView(host.text(book.title, Type.SMALL, 2, bold = true))
        names.addText(book.authors, Type.TINY, 2f, GREY)
        names.setOnClickListener { host.open(BookScreen(host, book.path)) }
        tile.addView(names, LinearLayout.LayoutParams(MATCH, 0, 1f))
        return tile
    }

    // ---------- one per row ----------

    private fun rows(books: List<Book>): View {
        val column = host.column()
        column.setPadding(0, host.dp(6f), 0, 0)
        books.forEachIndexed { i, book ->
            if (i > 0) column.addView(host.rule())
            column.addView(listBook(book), host.size(-1f, if (tight) 82f else 90f))
        }
        return column
    }

    private fun listBook(book: Book): View {
        val more = listOfNotNull(book.series, if (book.note.isEmpty()) null else "has note").joinToString(" · ")
        val line = host.bookRow(host.coverView(book, listCover), book.title, book.authors, more)
        val state = host.column()
        state.gravity = Gravity.END
        listOf(progressText(book), if (book.opened > 0) dayText(book.opened) else "").filter { it.isNotEmpty() }.forEach {
            state.addView(host.label(it, Type.SMALL, color = GREY), host.size(-2f, -2f).margins(host, top = 2f))
        }
        line.addView(state, host.size(56f, -2f))
        line.addView(host.dots { host.open(BookScreen(host, book.path)) })
        line.setOnClickListener { host.read(book) }
        return line
    }

    private companion object {
        const val COLUMNS = 4
        const val ROWS = 5
        const val NAME_ROWS = 12
        const val FACET_ROWS = 8
    }
}

private fun paintGrid(canvas: Canvas, paint: Paint, w: Float, h: Float) {
    val u = h / 28f
    // As high as the list beside it.
    for (x in listOf(-7.5f, 1.5f)) for (y in listOf(-9f, 1f)) {
        canvas.drawRect(w / 2 + x * u, h / 2 + y * u, w / 2 + (x + 6) * u, h / 2 + (y + 8) * u, paint)
    }
}

private fun paintList(canvas: Canvas, paint: Paint, w: Float, h: Float) {
    val u = h / 28f
    for (y in listOf(-7f, 0f, 7f)) {
        canvas.drawRect(w / 2 - 10.5f * u, h / 2 + (y - 2) * u, w / 2 - 6.5f * u, h / 2 + (y + 2) * u, paint)
        canvas.drawRect(w / 2 - 3.5f * u, h / 2 + (y - 1.5f) * u, w / 2 + 10.5f * u, h / 2 + (y + 1.5f) * u, paint)
    }
}

