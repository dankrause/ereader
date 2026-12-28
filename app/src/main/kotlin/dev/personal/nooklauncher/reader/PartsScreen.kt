package dev.personal.nooklauncher.reader

import android.graphics.Typeface
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.style.StyleSpan
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.Mark
import dev.personal.nooklauncher.books.PassageList
import dev.personal.nooklauncher.books.Reached
import dev.personal.nooklauncher.books.Word
import dev.personal.nooklauncher.pages.ListRow
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.dots
import dev.personal.nooklauncher.pages.field
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.hideKeyboard
import dev.personal.nooklauncher.pages.intoPages
import dev.personal.nooklauncher.pages.lineCount
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.showKeyboard
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Tabs
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight

private const val LINE = 17.5f

/** The places in a book you can go to: its contents, your bookmarks and highlights, and the words you looked up. */
class PartsScreen(
    host: MainActivity, private val reader: ReaderScreen, private val open: OpenBook, private val book: Book, private var tab: Int, private val here: Sheet
) : Screen(host) {
    private var contents: List<ContentsLine>? = null
    /** Each word with its sentence. One you removed since is still among them. */
    private var sentences: List<Pair<Word, Hit>>? = null
    private var page = -1
    private val passages = PassageList(host, book, { Reached(here.number, here.page.end) }, { passage, pages -> reader.goTo(Place(passage.chapter, passage.from), pages) }) {
        page = 0
        host.change(area) { draw() }
    }
    private var pages: List<List<ListRow>> = emptyList()
    private lateinit var area: FrameLayout
    private lateinit var pager: PagerBar

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header(book.title, { host.back() }))
        screen.addView(Tabs(host, listOf("Contents", "Bookmarks", "Highlights", "Words"), tab) {
            if (it != tab) {
                tab = it
                page = -1
                load()
                host.change(area) { draw() }
            }
        }, host.size(-1f, TARGET).margins(host, top = 4f))
        area = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        screen.addPages(area, pager)
        load()
        draw()
        return screen
    }

    /** What the book's own thread has to work out first. */
    private fun load() {
        if (tab == 0 && contents == null) open.contents {
            contents = it
            loaded(0)
        }
        val words = store.reading(book.key).words
        if (tab == 3 && sentences == null && words.isNotEmpty()) open.sentences(words) {
            sentences = words.zip(it)
            loaded(3)
        }
    }

    private fun loaded(tab: Int) {
        if (tab == this.tab && host.shows(this)) host.change(area) { draw() }
    }

    override fun onLeave() = open.rest()

    override fun onReturn() = load()

    private fun go(chapter: Int, at: Int) = reader.goTo(Place(chapter, at))

    // ---------- rows ----------

    private fun rows(): List<ListRow>? = when (tab) {
        0 -> contents?.let { all ->
            contentsRows(host, all, here) { go(it.chapter, it.at) }
        }
        1 -> store.reading(book.key).bookmarks.map { mark ->
            ListRow(MARK_ROW + LINE * lines(mark.text, 2)) { bookmark(mark) }
        }
        2 -> passages.rows()
        else -> words()
    }

    private fun words(): List<ListRow>? {
        val words = store.reading(book.key).words
        if (words.isEmpty()) return emptyList()
        return sentences?.filter { it.first in words }?.map { (word, hit) ->
            ListRow(WORD_ROW) { hitRow(host, hit, { host.open(WordScreen(host, reader, book, word, hit)) }) { reader.goTo(hit.place) } }
        }
    }

    private fun lines(text: String, most: Int) = if (text.isEmpty()) 0 else minOf(most, host.lineCount(text, Type.TEXT))

    private fun bookmark(mark: Mark): View {
        val box = host.column()
        box.addText(mark.text, Type.TEXT, 11f, lines = 2)
        val foot = host.row()
        foot.addView(host.label("Page ${mark.page}" + if (mark.heading.isEmpty()) "" else " · ${mark.heading}", Type.SMALL, color = GREY), weight())
        foot.addView(host.dots { host.open(MarkScreen(host, reader, book, mark)) })
        box.addView(foot, host.size(-1f, TARGET))
        box.addView(host.rule())
        box.setOnClickListener { go(mark.chapter, mark.from) }
        return box
    }

    // ---------- the list ----------

    private fun draw() {
        val rows = rows()
        val top = if (tab == 2) passages.top() else null
        pages = rows.orEmpty().intoPages(if (top == null) ROOM else ROOM - PassageList.TOP)
        // The contents open where you are.
        if (page < 0) page = if (tab == 0) contents?.let { maxOf(0, currentLine(it, here)) / (ROOM / CONTENTS_ROW).toInt() } ?: -1 else 0
        if (rows != null) page = page.coerceIn(0, maxOf(0, pages.size - 1))
        val column = host.column()
        top?.let { column.addView(it, host.size(-1f, PassageList.TOP)) }
        if (rows == null) column.addText("Looking through the book…", Type.TEXT, 14f)
        else if (rows.isEmpty()) column.addText(
            when (tab) {
                1 -> "No bookmarks yet. Tap the middle of a page, then “Bookmark”."
                2 -> "No highlights yet. Hold a word on a page, then tap where the passage ends."
                else -> "No words yet. Hold a word on a page to look it up."
            }, Type.TEXT, 14f, lines = 3
        )
        pages.getOrNull(page)?.forEach { column.addView(it.view(), LinearLayout.LayoutParams(MATCH, -2)) }
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        pager.nextUpdate { pager.show(maxOf(0, page), maxOf(1, pages.size)) }
    }

    override fun turn(direction: Int) {
        if (page + direction !in pages.indices) return
        page += direction
        host.change(area) { draw() }
    }

    private companion object {
        // In dp: the list, and what is around the lines of text of each kind of row.
        const val ROOM = 484f
        const val MARK_ROW = 45f
    }
}

internal const val CONTENTS_ROW = 40f

/** The line of the contents you are in. */
internal fun currentLine(all: List<ContentsLine>, here: Sheet) = all.indexOfLast { it.place.chapter < here.number || it.place.chapter == here.number && it.place.at < maxOf(1, here.page.end) }

/** The table of contents, with where you are. */
internal fun contentsRows(host: MainActivity, all: List<ContentsLine>, here: Sheet, onTap: (Place) -> Unit): List<ListRow> {
    val current = currentLine(all, here)
    return all.mapIndexed { i, line -> ListRow(CONTENTS_ROW) { contentsRow(host, line, i == current) { onTap(line.place) } } }
}

private fun contentsRow(host: MainActivity, line: ContentsLine, isHere: Boolean, onTap: () -> Unit): View {
    val box = host.column()
    val row = host.row()
    val names = host.row()
    names.addView(host.label(line.title, Type.MEDIUM, bold = isHere), LinearLayout.LayoutParams(-2, -2, 0f).apply { leftMargin = host.dp(16f * minOf(3, line.depth)) })
    if (isHere) names.addView(host.label("you are here", Type.SMALL, color = GREY), host.size(-2f, -2f).margins(host, left = 8f))
    row.addView(names, weight())
    row.addView(host.label("${line.page}", Type.LABEL, color = GREY), host.size(-2f, -2f).margins(host, left = 12f))
    box.addView(row, host.size(-1f, CONTENTS_ROW - 1))
    box.addView(host.rule())
    box.setOnClickListener { onTap() }
    return box
}

private const val WORD_ROW = 66f

/** The words that were found are bold. */
private fun Hit.passage() = SpannableStringBuilder(before).append(words).append(after).also {
    it.setSpan(StyleSpan(Typeface.BOLD), before.length, before.length + words.length, 0)
}

/** A passage around some words, and its page. With [onMore] it has the dots that open its details. */
private fun hitRow(host: MainActivity, hit: Hit, onMore: (() -> Unit)? = null, onTap: () -> Unit): View {
    val box = host.column()
    val row = host.row()
    row.addView(host.text("", Type.TEXT, 3).apply { text = hit.passage() }, weight())
    row.addView(host.label("${hit.page}", Type.LABEL, color = GREY), host.size(-2f, -2f).margins(host, left = 14f))
    onMore?.let { row.addView(host.dots(it)) }
    box.addView(row, host.size(-1f, WORD_ROW - 1))
    box.addView(host.rule())
    box.setOnClickListener { onTap() }
    return box
}

/** One bookmark, and what you can do with it. */
class MarkScreen(host: MainActivity, private val reader: ReaderScreen, private val book: Book, private val mark: Mark) : Screen(host) {
    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Bookmark", { host.back() }))
        screen.addText("Page ${mark.page}" + if (mark.heading.isEmpty()) "" else " · ${mark.heading}", Type.SMALL, 0f, GREY)
        screen.addText(mark.text, Type.MEDIUM, 14f, lines = 12)
        val line = host.row()
        line.addView(host.mainButton("Go to the page") { reader.goTo(Place(mark.chapter, mark.from), 2) }, weight(1f, host.dp(ACTION)))
        line.addView(host.confirmButton("Remove", "Tap again to remove") {
            store.removeMark(book, mark)
            host.back()
        }, weight(1f, host.dp(ACTION)).margins(host, left = 10f))
        screen.addView(line, host.size(-1f, ACTION).margins(host, top = 20f))
        return screen
    }
}

/** One word you looked up, and what you can do with it. */
class WordScreen(host: MainActivity, private val reader: ReaderScreen, private val book: Book, private val word: Word, private val hit: Hit) : Screen(host) {
    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Word", { host.back() }))
        screen.addText("Page ${hit.page}", Type.SMALL, 0f, GREY)
        screen.addView(host.text("", Type.MEDIUM, 12).apply { text = hit.passage() }, host.size(-1f, -2f).margins(host, top = 14f))
        val line = host.row()
        line.addView(host.mainButton("Go to the page") { reader.goTo(hit.place, 2) }, weight(1f, host.dp(ACTION)))
        line.addView(host.confirmButton("Remove", "Tap again to remove") {
            store.removeWord(book, word)
            host.back()
        }, weight(1f, host.dp(ACTION)).margins(host, left = 10f))
        screen.addView(line, host.size(-1f, ACTION).margins(host, top = 20f))
        return screen
    }
}

/** Looks for a text in the whole book, or in [what] else is being read. */
class FindScreen(host: MainActivity, private val reader: PagesScreen, private val open: OpenBook, private val title: String, private var wanted: String, private val what: String = "book") : Screen(host) {
    private var hits: List<Hit> = emptyList()
    private var done = false
    private var isStopped = false
    private var page = 0
    private lateinit var area: FrameLayout
    private lateinit var pager: PagerBar
    private lateinit var status: TextView
    private lateinit var field: EditText

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Find", { host.back() }))
        val line = host.row()
        field = host.field(wanted, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, EditorInfo.IME_ACTION_SEARCH) { search() }
        line.addView(field, weight(1f, host.dp(ACTION)))
        line.addView(host.mainButton("Find") { search() }, host.size(90f, ACTION).margins(host, left = 10f))
        screen.addView(line, host.size(-1f, ACTION).margins(host, top = 4f))
        status = host.label("In “$title”", Type.SMALL, color = GREY)
        screen.addView(status, host.size(-1f, -2f).margins(host, top = 8f))
        area = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        screen.addPages(area, pager, top = 4f)
        // A search that was left halfway starts again.
        if (done) draw() else if (wanted.isEmpty()) field.showKeyboard() else search()
        return screen
    }

    private fun search() {
        field.hideKeyboard()
        wanted = field.text.toString().trim()
        if (wanted.isEmpty()) return
        page = 0
        done = false
        isStopped = false
        hits = emptyList()
        status.update("Looking through the $what…")
        open.find(wanted) { found, all ->
            hits = found
            done = all
            if (host.shows(this)) host.change(area) { draw() }
        }
    }

    private fun draw() {
        val pages = hits.chunked(ON_PAGE)
        val column = host.column()
        pages.getOrNull(page)?.forEach { hit ->
            column.addView(hitRow(host, hit) { reader.goTo(hit.place) }, LinearLayout.LayoutParams(MATCH, -2))
        }
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        val count = when (hits.size) {
            0 -> "Not in this $what"
            1 -> "Once in this $what"
            else -> if (hits.size >= OpenBook.MOST_HITS) "The first ${hits.size} places" else "${hits.size} places in this $what"
        }
        status.nextUpdate { status.update(if (done) count else "Looking through the $what…") }
        pager.nextUpdate { pager.show(page, maxOf(1, pages.size), more = !done) }
    }

    override fun turn(direction: Int) {
        if (page + direction !in 0..(hits.size - 1) / ON_PAGE || hits.isEmpty()) return
        page += direction
        host.change(area) { draw() }
    }

    override fun onLeave() {
        if (::field.isInitialized) field.hideKeyboard()
        if (done || wanted.isEmpty()) return
        open.stopSearch()
        isStopped = true
    }

    override fun onReturn() {
        if (isStopped) search()
    }

    private companion object {
        const val ON_PAGE = 6
    }
}
