package dev.personal.nooklauncher.catalogs

import android.text.InputType
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.CoverSize
import dev.personal.nooklauncher.pages.ListRow
import dev.personal.nooklauncher.pages.SUBTITLE
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.bookRow
import dev.personal.nooklauncher.pages.chevron
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.coverView
import dev.personal.nooklauncher.pages.field
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.hideKeyboard
import dev.personal.nooklauncher.pages.intoPages
import dev.personal.nooklauncher.pages.listCover
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.offOn
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.scriptSection
import dev.personal.nooklauncher.settings.Words
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.Stepper
import dev.personal.nooklauncher.ui.SwapGroup
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.textPainter
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight
import java.util.Date

/** What a page you follow says about itself in the lists of them. */
fun MainActivity.aboutFollow(follow: Follow) =
    Following.about(follow, Follows.catalog(follow).name, System.currentTimeMillis(), DateFormat.getTimeFormat(this).format(Date(follow.looked)))

/** Follows a page of a catalog, or changes how. [below] is how many pages go when it is no longer followed. */
class FollowScreen(host: MainActivity, private val follow: Follow, override val tool: Tool? = Tool.CATALOGS, private val below: Int = 1) : CatalogPage(host) {
    private val isNew = Follows.find(follow.address) == null
    private var now = follow
    private lateinit var name: EditText

    override fun quiet() = Follows.catalog(follow).name + if (follow.isLinks) " · a page with ways to other pages" else ""

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header(if (isNew) "Follow this page" else "Change what you follow", { host.back() }))
        screen.addView(statusLine(), host.size(-1f, SUBTITLE))
        name = host.field(now.name, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS, EditorInfo.IME_ACTION_DONE) { name.hideKeyboard() }
        val line = host.row()
        line.addView(host.label("Name", Type.LABEL), host.size(90f, -2f))
        line.addView(name, weight(1f, host.dp(ACTION)))
        screen.addView(line, host.size(-1f, ACTION).margins(host, top = 9f))
        if (!follow.isLinks) screen.addBooks()
        val actions = host.row()
        actions.addView(host.mainButton(if (isNew) "Follow" else "Save") { save() }, host.size(120f, ACTION))
        if (!isNew) {
            actions.addView(View(host), weight())
            actions.addView(host.confirmButton("Stop following", "Tap again to stop") {
                Follows.remove(follow)
                host.back(below)
            }, host.size(170f, ACTION))
        }
        screen.addView(actions, host.size(-1f, ACTION).margins(host, top = 22f))
        screen.addText(why(), Type.SMALL, 12f, GREY, 4)
        return screen
    }

    private fun LinearLayout.addBooks() {
        fun add(view: View, top: Float = 16f) = addView(view, host.size(-1f, -2f).margins(host, top = top))
        add(host.offOn("Download new books by themselves", "Off only lists them, and you choose.", now.gets) { now = now.copy(gets = it) }, 18f)
        val most = host.row()
        val words = host.column()
        words.addView(host.label("Most books at a time", Type.LABEL, bold = true))
        words.addText("If more are new, the rest wait in the list.", Type.SMALL, 3f, GREY)
        most.addView(words, weight())
        most.addView(Stepper(host, Words.count(now.most, "book")) { direction ->
            now = now.copy(most = Words.step(Following.AMOUNTS, now.most, direction))
            Words.count(now.most, "book")
        }, host.size(STEPPER, TARGET).margins(host, left = 20f))
        add(most)
        if (follow.saysLanguage) add(host.offOn("Only books in English", "This catalog says when a book is in another language.", now.onlyEnglish) { now = now.copy(onlyEnglish = it) })
        add(host.offOn("Put them on a shelf", "The shelf has the name of the list.", now.onShelf) { now = now.copy(onShelf = it) })
        if (!isNew || !follow.isSorted) return
        add(host.label("To begin with", Type.LABEL, bold = true))
        addView(SwapGroup(host, listOf("Only what comes from now on", "The newest ones too").map { host.textPainter(it) }, listOf(1f, 1f), if (now.begins) 1 else 0) {
            now = now.copy(begins = it == 1)
        }, host.size(-1f, TARGET).margins(host, top = 6f))
    }

    private fun why() = when {
        !isNew -> "Books that came from it stay on the Nook."
        follow.isLinks -> "There are no books on this page itself. The Nook tells you when a new page appears on it. To get books, follow one of those pages."
        follow.isSorted -> "The Nook asks for the newest books first, also when this page shows them in another order. A book you delete doesn’t come back."
        else -> "This catalog doesn’t say which books are the newest. The Nook compares the first ones with those of the last time, so it begins with what comes from now on. A book you delete doesn’t come back."
    }

    private fun save() {
        val new = now.copy(name = name.text.toString().trim().ifEmpty { follow.name })
        if (isNew) Follows.add(new) else Follows.edit(new)
        host.back()
    }

    override fun onLeave() {
        super.onLeave()
        if (!::name.isInitialized) return
        now = now.copy(name = name.text.toString())
        name.hideKeyboard()
    }

    private companion object {
        const val STEPPER = 132f
    }
}

/** What was new on a page you follow, the latest first. */
class FollowedScreen(host: MainActivity, private val address: String) : CatalogPage(host) {
    private var page = 0
    private var pages: List<List<ListRow>> = emptyList()
    private var shown: List<String> = emptyList()
    private var owned = Owned(store.books)
    private val coverSize = host.listCover()
    private val buttons = ArrayList<Pair<Found, TextView>>()
    private val covers = ArrayList<Pair<Entry, ImageView>>()
    private lateinit var list: FrameLayout
    private lateinit var pager: PagerBar

    private fun follow() = Follows.find(address)

    override fun quiet(): String {
        if (Follows.isLooking) return "Looking for what is new…"
        return downloads.summary().ifEmpty { follow()?.let { host.aboutFollow(it) }.orEmpty() }
    }

    override fun build(): View {
        val follow = follow()
        val screen = host.page()
        screen.addView(host.header(follow?.name.orEmpty(), { host.back() }, host.link("Look now") { follow()?.let { Follows.look(listOf(it)) } }, host.link("Change ›") {
            follow()?.let { host.open(FollowScreen(host, it, below = 2)) }
        }))
        screen.addView(statusLine(), host.size(-1f, SUBTITLE))
        list = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        screen.addPages(list, pager)
        draw()
        return screen
    }

    /** Those of the first page or two. */
    override fun covers(): List<Pair<Book, CoverSize>> {
        owned = Owned(store.books)
        return follow()?.found.orEmpty().take(8).mapNotNull { owned.find(it.entry) }.map { Pair(it, coverSize) }
    }

    private fun state() = follow()?.found.orEmpty().map { "${it.key} ${it.time} ${it.isWanted || it.isGot}" }

    private fun draw() {
        shown = state()
        buttons.clear()
        covers.clear()
        if (!owned.isFor(store.books)) owned = Owned(store.books)
        val follow = follow()
        pages = if (follow == null) emptyList() else rows(follow).intoPages(ROOM)
        page = page.coerceIn(0, maxOf(0, pages.size - 1))
        val column = host.column()
        pages.getOrNull(page)?.forEachIndexed { i, row ->
            if (i > 0) column.addView(host.rule())
            column.addView(row.view(), host.size(-1f, row.height - 1f))
        }
        if (pages.isEmpty()) column.addView(host.label("Nothing new yet. What comes shows up here.", Type.TEXT).apply { setPadding(0, host.dp(24f), 0, 0) })
        list.removeAllViews()
        list.addView(column)
        pager.nextUpdate { pager.show(page, maxOf(1, pages.size)) }
        loadCovers()
        if (follow != null && follow.news > 0) Follows.visit(address)
    }

    private fun rows(follow: Follow): List<ListRow> {
        val out = ArrayList<ListRow>()
        val now = System.currentTimeMillis()
        for ((time, all) in follow.found.groupBy { it.time }) {
            val (came, others) = all.partition { it.isWanted || it.isGot }
            val day = Following.newOn(time, now)
            out.addPart(follow, day, came, emptyList())
            out.addPart(follow, if (came.isEmpty()) day else "Also new", others, if (follow.isLinks) emptyList() else others)
        }
        return out
    }

    /** The heading and the first row are one, so that no page ends with a heading. */
    private fun ArrayList<ListRow>.addPart(follow: Follow, title: String, these: List<Found>, toGet: List<Found>) = these.forEachIndexed { i, one ->
        val height = if (follow.isLinks) LINE else BOOK
        if (i > 0) add(ListRow(height) { row(follow, one) })
        else add(ListRow(height + HEADING) {
            val links = if (toGet.size < 2) emptyArray() else arrayOf<View>(host.link(if (toGet.size == 2) "Get both" else "Get all ${toGet.size}") { Follows.get(follow, toGet) })
            host.column().apply {
                addView(host.scriptSection(title, *links), host.size(-1f, HEADING - 6f).margins(host, top = 6f))
                addView(row(follow, one), LinearLayout.LayoutParams(-1, 0, 1f))
            }
        })
    }

    private fun row(follow: Follow, one: Found): View {
        val entry = one.entry
        val line: LinearLayout
        if (follow.isLinks) {
            line = host.row()
            val names = host.column()
            names.addView(host.label(one.title, Type.ROW, bold = true))
            names.addText(one.by, Type.SMALL, 3f, GREY)
            line.addView(names, weight())
            line.addView(host.chevron(), host.size(24f, -1f))
        } else {
            // Some lists come without pictures, but the book itself has one.
            val mine = owned.find(entry)
            val cover = if (mine != null) host.coverView(mine, coverSize) else ImageView(host).apply {
                setImageBitmap(WebCovers.now(entry, entry.thumbnail, coverSize))
                scaleType = ImageView.ScaleType.CENTER
                layoutParams = LinearLayout.LayoutParams(coverSize.width, coverSize.height)
                covers.add(Pair(entry, this))
            }
            line = host.bookRow(cover, one.title, one.by, "")
            val button = host.button("") { act(follow, one) }.apply {
                setPadding(0, 0, 0, 0)
                gravity = Gravity.CENTER
            }
            button.update(words(one))
            buttons.add(Pair(one, button))
            line.addView(button, host.size(72f, TARGET))
        }
        val catalog = Follows.catalog(follow)
        line.setOnClickListener {
            if (entry.offers.isNotEmpty()) host.open(EntryScreen(host, catalog, entry)) else entry.page?.let { openPage(catalog, one.title, it) }
        }
        return line
    }

    private fun words(one: Found): String {
        val download = downloads.of(one.entry)
        return when {
            download?.running == true -> download.progress
            download?.path != null || owned.find(one.entry) != null -> "Read"
            download?.error != null -> "Try again"
            follow()?.found?.firstOrNull { it.key == one.key }?.isWanted == true -> "Waiting"
            else -> "Get"
        }
    }

    private fun act(follow: Follow, one: Found) {
        val download = downloads.of(one.entry)
        if (download?.running == true) return
        val book = bookFor(download, store.books) ?: owned.find(one.entry)
        // Saved a moment ago, and not in the library yet.
        if (book == null && download?.path != null) return
        if (book != null) host.read(book) else Follows.get(follow, listOf(one))
    }

    private fun loadCovers() {
        val at = page
        val missing = covers.filter { (entry, _) -> entry.thumbnail?.let { !WebCovers.has(it, coverSize) } == true }
        val catalog = follow()?.let { Follows.catalog(it) } ?: return
        WebCovers.load(host, missing.mapNotNull { it.first.thumbnail }, coverSize, catalog, { page == at }) { any ->
            // All in one frame: one e-ink update for the whole column.
            if (any && page == at && host.shows(this)) missing.forEach { (entry, view) ->
                if (WebCovers.has(entry.thumbnail!!, coverSize)) view.setImageBitmap(WebCovers.now(entry, entry.thumbnail, coverSize))
            }
        }
    }

    override fun turn(direction: Int) {
        if (page + direction !in pages.indices) return
        page += direction
        host.change(list) { draw() }
    }

    private fun refresh() {
        if (!::list.isInitialized) return
        quietAgain()
        if (state() != shown) host.change(list) { draw() }
        else {
            if (!owned.isFor(store.books)) owned = Owned(store.books)
            for ((one, button) in buttons) button.update(words(one))
        }
    }

    override fun onFollows() = refresh()

    override fun onDownloads() = refresh()

    override fun onBooks() = refresh()

    private companion object {
        // In dp, with the line below each.
        const val ROOM = 502f
        const val BOOK = 92f
        const val LINE = 53f
        const val HEADING = 42f
    }
}
