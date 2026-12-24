package dev.personal.nooklauncher.books

import android.graphics.Canvas
import android.graphics.Paint
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.device.cutToLines
import dev.personal.nooklauncher.pages.LetterStrip
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.field
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.hideKeyboard
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.showKeyboard
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.PAGE
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.SwapToggle
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Tabs
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.WHITE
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
import dev.personal.nooklauncher.ui.textPainter
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight

/** Your shelves and tags: naming them, and putting books in them. */

/** Names a new shelf or tag, or renames or removes [old]. [done] gets it with its new name, after this page has closed. */
class GroupScreen(host: MainActivity, private val kind: Kind, private val old: Group?, private val done: (Group) -> Unit) : Screen(host) {
    private var text = old?.name.orEmpty()
    private lateinit var name: EditText
    private lateinit var message: TextView

    override val tool = Tool.LIBRARY

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header(if (old == null) "New ${kind.label}" else "Edit ${kind.label}", { host.back() }))
        message = screen.addSubtitle(if (old == null) "" else "Renaming or removing it leaves your books as they are.")
        name = host.field(text, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, EditorInfo.IME_ACTION_DONE) { save() }
        val line = host.row()
        line.addView(host.label("Name", Type.LABEL), host.size(60f, -2f))
        line.addView(name, weight(1f, host.dp(ACTION)))
        line.addView(host.mainButton("Save") { save() }, host.size(90f, ACTION).margins(host, left = 10f))
        screen.addView(line, host.size(-1f, ACTION).margins(host, top = 9f))
        if (old == null) name.showKeyboard() else screen.addView(actions(old), host.size(-1f, ACTION).margins(host, top = 14f).apply { leftMargin = host.dp(60f) })
        return screen
    }

    private fun actions(group: Group): View {
        val line = host.row()
        line.addView(host.button("Choose books") { host.open(ChooseScreen(host, group)) }, host.size(150f, ACTION))
        line.addView(View(host), weight())
        val remove = host.confirmButton("Remove", "Tap again to remove") {
            store.removeGroup(group)
            // Its own page is gone too.
            host.back(2)
        }
        line.addView(remove, host.size(170f, ACTION))
        return line
    }

    private fun save() {
        val typed = name.text.toString().trim().replace(Regex("\\s+"), " ")
        if (typed.isEmpty()) {
            message.update("The name is missing.")
            return
        }
        val same = store.groups.named(kind, typed)
        if (same != null && same != old) {
            message.update("There is already a ${kind.label} called “${same.name}”.")
            return
        }
        val group = Group(kind, typed)
        if (old == null) store.addGroup(group) else store.renameGroup(old, typed)
        // Before going back: the page below is built from it.
        if (old != null) done(group)
        host.back()
        if (old == null) done(group)
    }

    override fun onLeave() {
        if (!::name.isInitialized) return
        text = name.text.toString()
        name.hideKeyboard()
    }
}

/** The shelves and tags of one book, as switches. Leaving saves them. */
class OrganizeScreen(host: MainActivity, private val path: String) : Screen(host) {
    /** What was switched since the last save. */
    private val changed = LinkedHashMap<Group, Boolean>()
    private var page = 0
    private lateinit var list: FrameLayout
    private lateinit var pager: PagerBar

    override val tool = Tool.LIBRARY

    private fun book() = store.books.firstOrNull { it.path == path }

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Shelves and tags", { host.back() }))
        val book = book()
        screen.addSubtitle(book?.let { "${it.title} · ${it.authors}" } ?: "This book is no longer on the Nook.")
        list = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        screen.addPages(list, pager, top = 4f)
        draw()
        return screen
    }

    private fun draw() {
        val book = book() ?: return
        val pages = pages(book)
        page = page.coerceIn(0, pages.size - 1)
        val column = host.column()
        pages[page].forEach { it(column) }
        list.removeAllViews()
        list.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        pager.nextUpdate { pager.show(page, pages.size) }
    }

    /** Lines of the same height, split into pages. A heading goes along with the line below it. */
    private fun pages(book: Book): List<List<(LinearLayout) -> Unit>> {
        val pages = arrayListOf(ArrayList<(LinearLayout) -> Unit>())
        for (section in sections(book)) section.chunked(2).let { pairs ->
            // The heading and the first line stay together, the others go one by one.
            listOf(pairs.first()) + pairs.drop(1).flatten().map { listOf(it) }
        }.forEach { block ->
            if (pages.last().size + block.size > LINES) pages.add(ArrayList())
            pages.last().addAll(block)
        }
        return pages
    }

    private fun sections(book: Book): List<List<(LinearLayout) -> Unit>> {
        val own = Kind.values().map { kind ->
            val all = store.groups.filter { it.kind == kind }.sortedBy { foldTitle(it.name) }
            val lines = if (all.isEmpty()) listOf(textLine("No ${kind.plural} yet.")) else chips(all, book)
            listOf(heading(kind.plural.replaceFirstChar { it.uppercaseChar() }, kind, book)) + lines
        }
        val ideas = book.subjects.split(',').map { it.trim() }.filter { it.length in 2..MAX_IDEA && store.groups.named(Kind.TAG, it) == null }
            .distinctBy { fold(it) }.take(MAX_IDEAS).map { Group(Kind.TAG, it) }
        return if (ideas.isEmpty()) own else own + listOf(listOf(heading("From the book file: tap to add as a tag", null, book)) + chips(ideas, book))
    }

    private fun heading(text: String, kind: Kind?, book: Book): (LinearLayout) -> Unit = { column ->
        val line = host.row()
        line.addView(host.label(text, Type.MEDIUM, bold = true), weight())
        if (kind != null) line.addView(host.link("New ${kind.label} ›") {
            // The new one is meant for this book.
            host.open(GroupScreen(host, kind, null) {
                store.changeGroups(listOf(Pair(it, book.key)), emptyList())
                draw()
            })
        })
        column.addView(line, host.size(-1f, LINE))
    }

    private fun textLine(text: String): (LinearLayout) -> Unit = { it.addView(host.label(text, Type.LABEL, color = GREY), host.size(-1f, LINE)) }

    /** As many switches on a line as fit. */
    private fun chips(groups: List<Group>, book: Book): List<(LinearLayout) -> Unit> {
        val room = host.resources.displayMetrics.widthPixels - 2 * host.dp(PAGE)
        val gap = host.dp(9f)
        val lines = ArrayList<MutableList<Pair<Group, Int>>>()
        var used = 0
        for (group in groups) {
            val width = minOf(room, host.label(group.name, CHIP_TEXT, bold = true).paint.measureText(group.name).toInt() + host.dp(28f))
            if (lines.isEmpty() || used + gap + width > room) {
                lines.add(ArrayList())
                used = -gap
            }
            lines.last().add(Pair(group, width))
            used += gap + width
        }
        return lines.map { line ->
            { column: LinearLayout ->
                val row = host.row()
                line.forEachIndexed { i, (group, width) ->
                    row.addView(SwapToggle(host, changed[group] ?: (group in book.groups), host.textPainter(short(group.name, width), CHIP_TEXT)) { changed[group] = it },
                        LinearLayout.LayoutParams(width, host.dp(TARGET)).apply { if (i > 0) leftMargin = gap })
                }
                column.addView(row, host.size(-1f, LINE))
            }
        }
    }

    private fun short(name: String, width: Int): String = cutToLines(name, host.label(name, CHIP_TEXT, bold = true).paint, width - host.dp(12f), 1)

    override fun turn(direction: Int) {
        val count = pages(book() ?: return).size
        if (page + direction !in 0 until count) return
        page += direction
        host.change(list) { draw() }
    }

    override fun onLeave() {
        val book = book() ?: return
        val now = changed.filter { (group, on) -> on != (group in book.groups) }
        changed.clear()
        store.changeGroups(now.filterValues { it }.keys.map { Pair(it, book.key) }, now.filterValues { !it }.keys.map { Pair(it, book.key) })
    }

    private companion object {
        const val LINE = 41f
        const val LINES = 11
        const val CHIP_TEXT = Type.LABEL
        const val MAX_IDEAS = 12
        const val MAX_IDEA = 30
    }
}

/** All books with a box to tick: those on a shelf, or with a tag. Leaving saves them. */
class ChooseScreen(host: MainActivity, private val group: Group) : Screen(host) {
    private val changed = HashMap<String, Boolean>()
    private var sort = Sort.TITLE
    private var page = 0
    private var books: List<Book> = emptyList()
    private lateinit var list: FrameLayout
    private lateinit var letters: LetterStrip
    private lateinit var pager: PagerBar

    override val tool = Tool.LIBRARY

    override fun build(): View {
        books = store.books.arrange(Filter.ALL, sort)
        val screen = host.page()
        screen.addView(host.header("Choose books", { host.back() }))
        val line = host.row()
        line.addView(host.label("For the ${group.kind.label} “${group.name}”", Type.LABEL, color = GREY).besideTabs(), host.size(0f, -1f).apply { weight = 1f })
        line.addView(Tabs(host, SORTS.map { it.label }, SORTS.indexOf(sort), bold = false) {
            sort = SORTS[it]
            books = store.books.arrange(Filter.ALL, sort)
            page = 0
            redraw()
        }, host.size(-2f, -1f).margins(host, left = 14f))
        screen.addView(line, host.size(-1f, TARGET))
        list = FrameLayout(host)
        letters = LetterStrip(host) {
            page = it / ROWS
            redraw()
        }
        val area = host.column()
        area.addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f))
        area.addView(letters, host.size(-1f, LetterStrip.HEIGHT).margins(host, top = LetterStrip.GAP))
        pager = PagerBar(host) { turn(it) }
        screen.addPages(area, pager)
        draw()
        return screen
    }

    private fun redraw() = host.change(list) { draw() }

    /** From the store, not [books]: leaving for a moment, or sleep, saves and changes it. */
    private fun members() = store.books.filter { group in it.groups }.map { it.key }.toSet()

    private fun draw() {
        page = page.coerceIn(0, pages() - 1)
        list.removeAllViews()
        list.addView(rows(), FrameLayout.LayoutParams(MATCH, MATCH))
        val groups = letterGroups(books.mapNotNull { it.letter(sort) }, pages(), LetterStrip.MOST)
        if (letters.isOther(groups)) letters.show(groups, page * ROWS)
        pager.nextUpdate {
            pager.show(page, pages())
            letters.show(groups, page * ROWS)
        }
    }

    private fun rows(): View {
        val members = members()
        val column = host.column()
        column.setPadding(0, host.dp(6f), 0, 0)
        books.drop(page * ROWS).take(ROWS).forEachIndexed { i, book ->
            if (i > 0) column.addView(host.rule())
            val line = host.row()
            val names = host.column()
            names.addView(host.label(book.title, Type.TEXT, bold = true))
            names.addText(book.authors, Type.SMALL, 2f, GREY)
            line.addView(names, weight())
            val tick = SwapToggle(host, changed[book.key] ?: (book.key in members), ::paintTick) { changed[book.key] = it }
            line.addView(tick, host.size(28f, 28f).margins(host, left = 14f))
            line.setOnClickListener { tick.performClick() }
            column.addView(line, host.size(-1f, 40f))
        }
        return column
    }

    private fun pages() = pageCount(books.size, ROWS)

    override fun turn(direction: Int) {
        if (page + direction !in 0 until pages()) return
        page += direction
        redraw()
    }

    override fun onLeave() {
        val before = members()
        val now = changed.filter { (key, on) -> on != (key in before) }
        changed.clear()
        store.changeGroups(now.filterValues { it }.keys.map { Pair(group, it) }, now.filterValues { !it }.keys.map { Pair(group, it) })
    }

    private companion object {
        const val ROWS = 11
        val SORTS = listOf(Sort.TITLE, Sort.AUTHOR)
    }
}

/** Nothing when off: the tick has the color of the paint, which is only white on black when on. */
fun paintTick(canvas: Canvas, paint: Paint, w: Float, h: Float) {
    if (paint.color != WHITE) return
    paint.strokeWidth = h / 9
    canvas.drawLine(w * 0.24f, h * 0.52f, w * 0.43f, h * 0.71f, paint)
    canvas.drawLine(w * 0.41f, h * 0.71f, w * 0.77f, h * 0.30f, paint)
}
