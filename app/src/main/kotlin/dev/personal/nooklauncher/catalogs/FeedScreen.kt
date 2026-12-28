package dev.personal.nooklauncher.catalogs

import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.pages.SUBTITLE
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.bookRow
import dev.personal.nooklauncher.pages.chevron
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.listCover
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.PagerBar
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
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight
import java.util.concurrent.Executors

/** One page of a catalog: ways to other pages as short lines, books with their covers. */
open class FeedScreen(host: MainActivity, protected val catalog: Catalog, feed: Feed, private val name: String) : CatalogPage(host) {
    private var owned = Owned(store.books)
    /** Books left out because you have them. */
    private var hidden = 0
    private val entries = ArrayList(wanted(feed.entries))
    // Some titles are file names, such as Wikisource's "Category:Ready_for_export".
    private val title = feed.title.takeIf { it.isNotEmpty() && '_' !in it } ?: name
    private val search = feed.search
    private var next = feed.next
    /** Null for what isn't a page of a catalog, such as the shelf of a club. */
    private val follow = if (feed.url.isEmpty() || Net.isInside(catalog.url)) null else Following.begin(feed, name, catalog)
    private var fetching = false
    /** The reader wants the page that is still being fetched. */
    private var waiting = false
    private val coverSize = host.listCover()
    private var pages: List<List<Entry>> = emptyList()
    /** Also read by the threads that load covers. */
    @Volatile private var page = 0
    private val buttons = ArrayList<Pair<Entry, TextView>>()
    /** What is happening to books whose files are one page further on, which have no button of their own. */
    private val states = ArrayList<Pair<Entry, TextView>>()
    private val covers = ArrayList<Pair<Entry, ImageView>>()
    private val all = host.link("") { getAll() }.apply { gravity = Gravity.CENTER_VERTICAL or Gravity.END }
    private lateinit var list: FrameLayout
    private lateinit var pager: PagerBar

    override val tool = catalog.tool

    init {
        divide()
    }

    /** Without the books you have, if you don’t want to see them. Only once, so that one you get now stays in its place. */
    private fun wanted(all: List<Entry>): List<Entry> {
        if (prefs.showOwned || Net.isInside(catalog.url)) return all
        return all.filter { !canGet(it) || owned.find(it) == null }.also { hidden += all.size - it.size }
    }

    /** A row of controls between the title and the list. Five books still fit below it. */
    protected open fun above(): View? = null

    /** The page of one book. */
    protected open fun details(entry: Entry) = EntryScreen(host, catalog, entry)

    /** Shows other entries in the same place. */
    protected fun list(new: List<Entry>) {
        entries.clear()
        entries.addAll(new)
        page = 0
        divide()
        host.change(list) { draw() }
    }

    override fun quiet() =
        if (downloads.active || pages.getOrNull(page).orEmpty().any { downloads.of(it)?.error != null }) downloads.summary().ifEmpty { catalog.name }
        else if (title == catalog.name) "" else catalog.name

    /** Fills pages from the top, so a page holds five books, nine lines, or some of each. */
    private fun divide() {
        val out = ArrayList<ArrayList<Entry>>()
        var room = 0f
        for (entry in entries) {
            val height = if (entry.looksLikeBook) BOOK else LINE
            if (height > room) {
                out.add(ArrayList())
                room = ROOM
            }
            out.last().add(entry)
            room -= height
        }
        pages = out
    }

    override fun build(): View {
        val screen = host.page()
        // Without a search of its own, the catalog page itself can still be searched.
        val find = if (search == null && entries.size < 10) emptyArray() else arrayOf<View>(host.link("Search ›") {
            host.open(SearchScreen(host, catalog, search, if (search == null) ArrayList(entries) else emptyList()))
        })
        (all.parent as? ViewGroup)?.removeView(all)
        // A fixed width, so that the title doesn't move when the words change.
        all.layoutParams = host.size(66f, TARGET).margins(host, left = 13f, top = 7f)
        // Only where there are books at all.
        val getAll = if (entries.none { canGet(it) }) emptyArray() else arrayOf<View>(all)
        val isFollowed = follow != null && Follows.find(follow.address) != null
        val following = if (follow == null) emptyArray() else arrayOf<View>(host.link(if (isFollowed) "Following ›" else "Follow ›") {
            host.open(FollowScreen(host, Follows.find(follow.address) ?: follow))
        })
        screen.addView(host.header(title, { host.back() }, *getAll, *following, *find))
        screen.addView(statusLine(), host.size(-1f, SUBTITLE))
        above()?.let { screen.addView(it, host.size(-1f, TARGET).margins(host, top = 4f)) }
        list = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        screen.addPages(list, pager)
        waiting = false
        draw()
        return screen
    }

    private fun draw() {
        buttons.clear()
        states.clear()
        covers.clear()
        if (!owned.isFor(store.books)) owned = Owned(store.books)
        val column = host.column()
        pages.getOrNull(page)?.forEachIndexed { i, entry ->
            if (i > 0) column.addView(host.rule())
            column.addView(if (entry.looksLikeBook) book(entry) else line(entry), host.size(-1f, (if (entry.looksLikeBook) BOOK else LINE) - 1f))
        }
        if (entries.isEmpty()) column.addView(host.label(if (next != null) "Loading more…" else if (hidden > 0) "You have all the books here." else "Nothing here.", Type.TEXT).apply { setPadding(0, host.dp(24f), 0, 0) })
        list.removeAllViews()
        list.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        pager.nextUpdate {
            pager.show(page, maxOf(1, pages.size), next != null)
            // At the other end of the page.
            all.nextUpdate { showAll() }
        }
        loadCovers()
        // One page ahead, so that "Next" is ready when you are.
        if (page >= pages.size - 1) fetchMore()
    }

    private fun line(entry: Entry): View {
        val line = host.row()
        val names = host.column()
        names.addView(host.label(entry.title, Type.ROW, bold = true))
        names.addText(entry.by.ifEmpty { entry.text.replace('\n', ' ') }, Type.SMALL, 3f, GREY)
        line.addView(names, weight())
        val end = host.chevron()
        line.addView(end, host.size(if (entry.behind != null) 64f else 24f, -1f))
        if (entry.behind != null) {
            states.add(Pair(entry, end))
            showState(entry, end)
        }
        line.setOnClickListener { open(entry) }
        return line
    }

    private fun book(entry: Entry): View {
        val cover = ImageView(host)
        cover.setImageBitmap(WebCovers.now(entry, entry.thumbnail, coverSize))
        cover.scaleType = ImageView.ScaleType.CENTER
        cover.layoutParams = LinearLayout.LayoutParams(coverSize.width, coverSize.height)
        covers.add(Pair(entry, cover))
        val line = host.bookRow(cover, entry.title, entry.by, entry.inList.ifEmpty { entry.series }.ifEmpty { entry.details })
        when {
            entry.offers.isNotEmpty() -> {
                val button = host.button("") { act(entry) }.apply { setPadding(0, 0, 0, 0) }
                button.update(buttonText(entry))
                buttons.add(Pair(entry, button))
                line.addView(button, host.size(64f, TARGET))
            }
            entry.behind != null -> {
                val end = host.label("", Type.LABEL, bold = true).apply { gravity = Gravity.CENTER_VERTICAL or Gravity.END }
                line.addView(end, host.size(64f, -1f))
                states.add(Pair(entry, end))
                showState(entry, end)
            }
            entry.isBook -> line.addView(host.label("No EPUB", Type.SMALL, color = GREY).apply { gravity = Gravity.END }, host.size(64f, -2f))
        }
        line.setOnClickListener { open(entry) }
        return line
    }

    private fun open(entry: Entry) {
        when {
            entry.isBook -> host.open(details(entry))
            entry.page != null -> openPage(catalog, entry.title, entry.page)
        }
    }

    private fun buttonText(entry: Entry): String {
        val download = downloads.of(entry)
        return when {
            download?.path != null -> "Read"
            download?.error != null -> "Try again"
            download != null -> download.progress
            owned.find(entry) != null -> "Read"
            else -> "Get"
        }
    }

    private fun showState(entry: Entry, end: TextView) {
        val download = downloads.of(entry)
        val text = when {
            download == null -> if (entry.looksLikeBook) "" else "›"
            download.already -> "Owned"
            download.path != null -> "Saved"
            download.error != null -> "Failed"
            else -> download.progress
        }
        if (text == end.text.toString()) return
        end.setTextSize(TypedValue.COMPLEX_UNIT_DIP, if (text == "›") Type.LARGE else Type.LABEL)
        end.update(text)
    }

    private fun canGet(entry: Entry) = entry.offers.isNotEmpty() || entry.behind != null

    /** The books on this page that aren't here yet, or on their way. */
    private fun wanted() = pages.getOrNull(page).orEmpty().filter { entry ->
        val download = downloads.of(entry)
        canGet(entry) && download?.running != true && download?.path == null && owned.find(entry) == null
    }

    private fun underway() = pages.getOrNull(page).orEmpty().filter { downloads.of(it)?.running == true }

    private fun showAll() {
        val running = underway().isNotEmpty()
        val any = running || wanted().isNotEmpty()
        if (any) all.update(if (running) "Cancel all" else "Get all")
        all.visibility = if (any) View.VISIBLE else View.INVISIBLE
    }

    private fun getAll() {
        val running = underway()
        if (running.isNotEmpty()) downloads.cancelAll(running) else downloads.startAll(wanted(), catalog)
    }

    private fun act(entry: Entry) {
        val download = downloads.of(entry)
        val book = bookFor(download, store.books) ?: if (download == null) owned.find(entry) else null
        when {
            book != null -> host.read(book)
            // Running, or saved a moment ago and not in the library list yet.
            download != null && download.error == null -> host.open(details(entry))
            else -> downloads.start(entry, bestOffer(entry), catalog)
        }
    }

    private fun loadCovers() {
        val shown = page
        val all = covers.toList()
        val missing = all.filter { (entry, _) -> entry.thumbnail?.let { !WebCovers.has(it, coverSize) } == true }
        WebCovers.load(host, missing.mapNotNull { it.first.thumbnail }, coverSize, catalog, { page == shown }) { any ->
            // All in one frame: one e-ink update for the whole column.
            if (any && page == shown && host.shows(this)) missing.forEach { (entry, view) ->
                if (WebCovers.has(entry.thumbnail!!, coverSize)) view.setImageBitmap(WebCovers.now(entry, entry.thumbnail, coverSize))
            }
        }
    }

    private fun fetchMore() {
        val url = next ?: return
        if (fetching) return
        fetching = true
        more.execute {
            val result = try {
                Opds.open(host, url, catalog)
            } catch (t: Throwable) {
                Log.w("Catalogs", "next page failed", t)
                t
            }
            host.runOnUiThread { arrived(result) }
        }
    }

    private fun arrived(result: Any) {
        fetching = false
        val wanted = waiting && host.shows(this)
        waiting = false
        if (result is Feed) {
            entries.addAll(wanted(result.entries))
            next = result.next.takeIf { it != next && result.entries.isNotEmpty() }
            val before = pages.size
            val last = pages.lastOrNull()?.size ?: 0
            divide()
            if (!host.shows(this)) return
            say(quiet())
            if (wanted && page + 1 < pages.size) turn(1)
            // Only books you have came, so the ones after them.
            else if (next != null && (before == 0 && pages.isEmpty() || wanted)) {
                waiting = wanted
                fetchMore()
            } else if (before == 0) host.change(list) { draw() }
            // The last page may have had room left.
            else if (page == before - 1 && pages[page].size != last) host.change(list) { draw() }
            else pager.show(page, maxOf(1, pages.size), next != null)
        } else if (wanted || pages.isEmpty() && host.shows(this)) say(Net.describe(result as Throwable))
    }

    override fun turn(direction: Int) {
        val target = page + direction
        if (target < 0) return
        if (target >= pages.size) {
            if (next == null) return
            waiting = true
            say("Loading more…")
            fetchMore()
            return
        }
        page = target
        waiting = false
        host.change(list) { draw() }
    }

    override fun onBooks() = refreshButtons()

    override fun onDownloads() {
        super.onDownloads()
        refreshButtons()
    }

    private fun refreshButtons() {
        if (!owned.isFor(store.books)) owned = Owned(store.books)
        for ((entry, button) in buttons) button.update(buttonText(entry))
        for ((entry, end) in states) showState(entry, end)
        showAll()
    }

    private companion object {
        val more = Executors.newSingleThreadExecutor { Thread(it, "next page") }

        // In dp, with the line below each.
        const val ROOM = 502f
        const val BOOK = 92f
        const val LINE = 53f
    }
}
