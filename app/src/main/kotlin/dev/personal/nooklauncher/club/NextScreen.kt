package dev.personal.nooklauncher.club

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.Filter
import dev.personal.nooklauncher.books.LetterGroup
import dev.personal.nooklauncher.books.Sort
import dev.personal.nooklauncher.books.arrange
import dev.personal.nooklauncher.books.letterGroups
import dev.personal.nooklauncher.catalogs.Owned
import dev.personal.nooklauncher.pages.LetterStrip
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.SwapGroup
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.pageCount
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.textPainter
import dev.personal.nooklauncher.ui.weight

/** A book somebody put forward, and who would read it. */
class Idea(val book: Title, val by: Reader, val likes: List<Reader>)

/** The books put forward, those most would read first. Who puts one forward would read it. */
fun Circle.ideas(): List<Idea> = people.flatMap { by -> by.picks.map { Pair(it, by) } }.distinctBy { it.first.key }.map { (book, by) ->
    Idea(book, by, people.filter { it.id == by.id || book.key in it.likes || it.picks.any { p -> p.key == book.key } })
}.sortedWith(compareBy({ -it.likes.size }, { it.book.title }))

/** Which book to read next with the same people. */
class NextScreen(host: MainActivity, private val id: String) : TogetherPage(host) {
    private lateinit var area: FrameLayout
    private lateinit var pager: PagerBar
    private var page = 0
    private var shown = ""

    private fun circle() = Together.circles.find(id)

    override fun build(): View {
        val screen = host.page()
        val circle = circle()
        screen.addView(host.header("What next?", { host.back() }, host.link("Put a book forward ›") { host.open(PickScreen(host, "Put a book forward") {
            Together.pick(id, Together.title(it), true)
            host.back()
        }) }))
        screen.addSubtitle("With " + namesText(circle?.people.orEmpty().filter { it.id != Club.id }.map { it.person }))
        area = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        screen.addPages(area, pager, top = 6f)
        fill()
        return screen
    }

    private fun state() = page.toString() + circle()?.ideas().orEmpty().joinToString { it.book.key + it.likes.joinToString { r -> r.id } }

    private fun fill() {
        shown = state()
        val circle = circle() ?: return
        val ideas = circle.ideas()
        val owned = Owned(store.books)
        val column = host.column()
        if (ideas.isEmpty()) column.addText("Nobody has put a book forward yet.", Type.TEXT, 14f, GREY)
        page = page.coerceIn(0, pageCount(ideas.size, ROWS) - 1)
        ideas.drop(page * ROWS).take(ROWS).forEachIndexed { i, idea ->
            if (i > 0) column.addView(host.rule())
            val mine = idea.by.id == Club.id
            val book = owned.find(idea.book.entry)
            val names = host.column()
            names.addView(host.label(idea.book.title, Type.ROW, bold = true), host.size(-1f, -2f).margins(host, top = 10f))
            names.addText(idea.book.authors, Type.LABEL, 2f)
            val readers = idea.likes.map { if (it.id == Club.id) "you" else it.person }
            names.addText("Put forward by ${if (mine) "you" else idea.by.person} · ${namesText(readers).replaceFirstChar { it.uppercase() }} would read it", Type.SMALL, 3f, GREY)
            val line = host.row()
            val on = idea.likes.any { it.id == Club.id }
            if (mine) line.addView(host.button("Take it back") { Together.pick(id, idea.book, false) }, host.size(120f, TARGET))
            else line.addView(SwapGroup(host, listOf("Not for me", "I’d read this").map { host.textPainter(it) }, listOf(1f, 1.1f), if (on) 1 else 0) { Together.like(id, idea.book.key, it == 1) }, host.size(190f, TARGET))
            line.addView(View(host), weight())
            if (book != null) line.addView(host.link("Read it together ›") { host.open(ReadTogetherScreen(host, book, from = circle)) }, host.size(-2f, TARGET))
            else line.addView(host.label("${idea.by.person} has it and can begin", Type.SMALL, color = GREY))
            names.addView(line, host.size(-1f, TARGET).margins(host, top = 8f))
            column.addView(names, host.size(-1f, ROW))
        }
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        pager.nextUpdate { pager.show(page, pageCount(ideas.size, ROWS)) }
    }

    override fun turn(direction: Int) {
        if (page + direction !in 0 until pageCount(circle()?.ideas().orEmpty().size, ROWS)) return
        page += direction
        host.change(area) { fill() }
    }

    override fun onClub() {
        if (::area.isInitialized && state() != shown) host.change(area) { fill() }
    }

    private companion object {
        const val ROWS = 4
        const val ROW = 120f
    }
}

/** Chooses one of your books. */
class PickScreen(host: MainActivity, private val name: String, private val use: (Book) -> Unit) : TogetherPage(host) {
    private var books: List<Book> = emptyList()
    private var page = 0
    private lateinit var area: FrameLayout
    private lateinit var letters: LetterStrip
    private lateinit var pager: PagerBar

    override fun build(): View {
        books = store.books.filter { !it.isPrivate }.arrange(Filter.ALL, Sort.TITLE)
        val screen = host.page()
        screen.addView(host.header(name, { host.back() }))
        area = FrameLayout(host)
        letters = LetterStrip(host) {
            page = it / ROWS
            host.change(area) { fill() }
        }
        val list = host.column()
        list.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
        list.addView(letters, host.size(-1f, LetterStrip.HEIGHT).margins(host, top = LetterStrip.GAP))
        pager = PagerBar(host) { turn(it) }
        screen.addPages(list, pager)
        fill()
        return screen
    }

    private fun fill() {
        val column = host.column()
        books.drop(page * ROWS).take(ROWS).forEachIndexed { i, book ->
            if (i > 0) column.addView(host.rule())
            val names = host.column()
            names.gravity = Gravity.CENTER_VERTICAL
            names.addView(host.label(book.title, Type.TEXT, bold = true))
            names.addText(book.authors, Type.SMALL, 2f, GREY)
            names.setOnClickListener { use(book) }
            column.addView(names, host.size(-1f, ROW))
        }
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        val groups: List<LetterGroup> = letterGroups(books.mapNotNull { it.letter(Sort.TITLE) }, pages(), LetterStrip.MOST)
        if (letters.isOther(groups)) letters.show(groups, page * ROWS)
        pager.nextUpdate {
            pager.show(page, pages())
            letters.show(groups, page * ROWS)
        }
    }

    private fun pages() = pageCount(books.size, ROWS)

    override fun turn(direction: Int) {
        if (page + direction !in 0 until pages()) return
        page += direction
        host.change(area) { fill() }
    }

    private companion object {
        const val ROWS = 11
        const val ROW = 42f
    }
}
