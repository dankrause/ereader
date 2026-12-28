package dev.personal.nooklauncher.feeds

import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.catalogs.CatalogPage
import dev.personal.nooklauncher.online.pastDay
import dev.personal.nooklauncher.pages.SUBTITLE
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.chevron
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.system.online
import dev.personal.nooklauncher.system.turnOnWifi
import dev.personal.nooklauncher.system.wifiIsOn
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Tabs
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
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight
import dev.personal.nooklauncher.wikipedia.Wikipedia
import java.util.Date

/** What the pages with lists of articles share. */
abstract class StoriesPage(host: MainActivity) : CatalogPage(host) {
    override val tool = Tool.FEEDS
    protected var tab = 0
    protected var page = 0
    protected lateinit var area: FrameLayout
    protected lateinit var pager: PagerBar
    /** What the area shows, to draw it again only when that is different. */
    private var shown = ""

    protected abstract fun fill(column: LinearLayout)
    protected abstract fun state(): String

    /** How many rows the list has, and how many fit. */
    protected abstract fun count(): Int
    protected abstract val rows: Int

    protected fun LinearLayout.addList() {
        area = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        addPages(area, pager)
        draw()
    }

    private fun draw() {
        shown = state()
        val pages = pageCount(count(), rows)
        page = page.coerceIn(0, pages - 1)
        val column = host.column()
        fill(column)
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        pager.nextUpdate { pager.show(page, pages) }
    }

    protected fun redraw() = host.change(area) { draw() }

    override fun turn(direction: Int) {
        if (page + direction !in 0 until pageCount(count(), rows)) return
        page += direction
        redraw()
    }

    override fun onFeeds() {
        quietAgain()
        if (::area.isInitialized && state() != shown) redraw()
    }

    protected fun pick(to: Int) {
        if (to == tab) return
        tab = to
        page = 0
        redraw()
    }

    protected fun <T> part(all: List<T>) = all.drop(page * rows).take(rows)

    protected fun LinearLayout.addRow(view: View, height: Float) {
        addView(view, host.size(-1f, height - 1))
        addView(host.rule())
    }

    /** Bold is new. */
    protected fun storyRow(story: Story, all: List<Story>, isOwn: Boolean = false): View {
        val box = host.column()
        box.gravity = Gravity.CENTER_VERTICAL
        box.addView(host.text(story.title, Type.ROW, 2, bold = !story.isRead))
        box.addText(Lines.about(story, System.currentTimeMillis(), isOwn), Type.SMALL, 3f, GREY)
        box.setOnClickListener { enter(story, all) }
        return box
    }

    /** The articles beside it are those of the list it was opened from. */
    private fun enter(story: Story, all: List<Story>) {
        if (isOpening) return
        isOpening = true
        say(if (Feeds.getsFull(story)) "Getting the full article…" else "Opening “${story.title}”…")
        Feeds.read(story) { problem ->
            isOpening = false
            if (!host.shows(this)) return@read
            if (problem != null) say(problem) else host.open(StoryScreen(host, all.map { it.key }, story.key))
        }
    }

    private var isOpening = false

    override fun onLeave() {
        super.onLeave()
        isOpening = false
    }

    protected companion object {
        const val STORY = 74f
        const val STORIES = 6
    }
}

/** Where Feeds begins: the new articles of all feeds, the feeds, and the articles you saved. */
class FeedsScreen(host: MainActivity) : StoriesPage(host) {
    private lateinit var add: View
    private lateinit var look: TextView

    override fun quiet(): String {
        val shelf = Feeds.shelf
        Feeds.looking?.let { (done, all) -> return "Looking for new articles… $done of $all feeds" }
        if (shelf.feeds.isEmpty()) return "News and articles from websites you choose"
        val new = if (shelf.new.isEmpty()) "" else "${shelf.new.size} new · "
        if (shelf.looked == 0L) return new + "Not looked for new articles yet"
        val time = DateFormat.getTimeFormat(host).format(Date(shelf.looked))
        val day = pastDay(shelf.looked, System.currentTimeMillis())
        return new + "Looked for new articles " + if (day == "today") "at $time" else if (day == "yesterday") "yesterday at $time" else day
    }

    override fun build(): View {
        val screen = host.page()
        add = host.link("Add ›") { host.open(AddFeedScreen(host)) }
        look = host.link(lookWords()) { if (Feeds.looking == null) lookNow() else Feeds.stop() }
        screen.addView(host.header("Feeds", null, add, host.link("Settings ›") { host.open(FeedOptionsScreen(host, tool)) }, look))
        screen.addView(statusLine(), host.size(-1f, SUBTITLE))
        showLinks()
        screen.addList()
        // After the page is there, as looking changes it.
        area.post { if (host.shows(this)) Feeds.opened() }
        return screen
    }

    override fun onReturn() = Feeds.opened()

    private fun lookWords() = if (Feeds.looking == null) "Look now" else "Stop"

    private fun showLinks() {
        add.visibility = if (tab == 1) View.VISIBLE else View.GONE
        look.visibility = if (Feeds.shelf.feeds.isEmpty()) View.GONE else View.VISIBLE
        look.update(lookWords())
    }

    override fun onFeeds() {
        if (::look.isInitialized) showLinks()
        super.onFeeds()
    }

    private fun lookNow() {
        if (online(host)) Feeds.look() else {
            say("The Nook is not connected to Wi-Fi.")
            redraw()
        }
    }

    // ---------- the lists ----------

    private fun stories() = if (tab == 0) Feeds.shelf.new else Feeds.shelf.saved

    private fun feeds() = Feeds.shelf.feeds.sortedBy { it.name.lowercase() }

    override fun count() = if (tab == 1) feeds().size else stories().size

    override val rows get() = (if (tab == 1) FEEDS else STORIES) - if (online(host)) 0 else 1

    override fun state(): String {
        val lines = if (tab == 1) feeds().map { "${it.name} ${about(it)} ${newOf(it)}" } else stories().map { "${it.key} ${it.title} ${it.kind} ${it.isRead} ${it.isWanted}" }
        // Only what is in view: articles that come on a later page draw nothing.
        return "$tab ${online(host)} ${pageCount(lines.size, rows)} " + part(lines).joinToString("\n")
    }

    override fun fill(column: LinearLayout) {
        if (Feeds.shelf.feeds.isEmpty() && Feeds.shelf.saved.isEmpty()) return welcome(column)
        if (!online(host)) column.addView(offline(), host.size(-1f, OFFLINE))
        column.addView(Tabs(host, listOf("New", "Feeds", "Saved"), tab) {
            pick(it)
            showLinks()
        }, host.size(-1f, TARGET).margins(host, top = 8f))
        column.addView(host.rule(), host.size(-1f, 1f).margins(host, top = 8f))
        if (tab == 1) part(feeds()).forEach { column.addRow(feedRow(it), FEED) }
        else stories().let { all -> part(all).forEach { column.addRow(storyRow(it, all), STORY) } }
        if (count() == 0) empty(column)
    }

    private fun empty(column: LinearLayout) {
        column.addView(host.label(if (tab == 0) "You have read everything." else if (tab == 1) "You follow no feeds." else "Nothing saved yet.", Type.ROW, bold = true), host.size(-1f, -2f).margins(host, top = 16f))
        column.addText(
            when (tab) {
                0 -> "Articles you have read stay under Feeds for ${prefs.feedsKeep} days."
                1 -> "“Add” finds the feeds of a website."
                else -> "Tap the middle of an article, then “Save”, to keep it with its pictures."
            }, Type.TEXT, 6f, lines = 2
        )
    }

    private fun welcome(column: LinearLayout) {
        column.addText("A feed is the list of new articles that a website keeps. The Nook looks through the feeds you follow and shows their articles like pages of a book.", Type.MEDIUM, 14f, lines = 5)
        column.addView(host.mainButton("Add a feed") { host.open(AddFeedScreen(host)) }, host.size(160f, ACTION).margins(host, top = 20f))
    }

    private fun newOf(feed: Feed) = Feeds.shelf.of(feed).count { !it.isRead }

    private fun about(feed: Feed): String {
        val newest = Feeds.shelf.of(feed).firstOrNull()?.title
        if (feed.problem.isNotEmpty()) return "Didn’t answer the last time. " + if (newest == null) "“Look now” tries again" else "The articles you have are still here"
        return newest ?: "No articles yet"
    }

    private fun feedRow(feed: Feed): View {
        val line = host.row()
        val names = host.column()
        names.addView(host.label(feed.name, Type.ROW, bold = true))
        names.addText(about(feed), Type.SMALL, 3f, GREY)
        line.addView(names, weight())
        val new = newOf(feed)
        if (new > 0) line.addView(host.label("$new new", Type.LABEL), host.size(-2f, -2f).margins(host, left = 14f))
        line.addView(host.chevron(), host.size(-2f, -1f).margins(host, left = 10f))
        line.setOnClickListener { host.open(FeedStoriesScreen(host, feed.address)) }
        return line
    }

    private fun offline(): View {
        val line = host.row()
        line.addView(host.text("The Nook is not connected to Wi-Fi.", Type.TEXT, 2), weight())
        if (!wifiIsOn(host)) line.addView(host.button("Turn on Wi-Fi") {
            turnOnWifi(host)
            load("Turning on Wi-Fi…", { Wikipedia.waitForWifi(host) }) {
                say(quiet())
                redraw()
                Feeds.opened()
            }
        }, host.size(-2f, TARGET).margins(host, left = 12f))
        return line
    }

    private companion object {
        const val FEED = 56f
        const val FEEDS = 8
        const val OFFLINE = 44f
    }
}

/** The articles of one feed. */
class FeedStoriesScreen(host: MainActivity, private var address: String) : StoriesPage(host) {
    private val feed get() = Feeds.shelf.feed(address)

    init {
        if (feed?.let { one -> Feeds.shelf.of(one).none { !it.isRead } } == true) tab = 1
    }

    override fun quiet(): String {
        val feed = feed ?: return ""
        if (feed.problem.isNotEmpty()) return "The last time: ${feed.problem}"
        val new = Feeds.shelf.of(feed).count { !it.isRead }
        return listOf(if (new == 0) "Nothing new" else "$new new", if (!feed.isShort) "" else if (feed.getsFull) "Gets full articles" else "Sends summaries only").filter { it.isNotEmpty() }.joinToString(" · ")
    }

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header(feed?.name.orEmpty(), { host.back() }, host.link("Change ›") { feed?.let { one -> host.open(ChangeFeedScreen(host, one) { address = it }) } }))
        screen.addView(statusLine(), host.size(-1f, SUBTITLE))
        screen.addList()
        return screen
    }

    private fun stories() = feed?.let { Feeds.shelf.of(it) }.orEmpty().filter { tab == 1 || !it.isRead }

    override fun count() = stories().size

    override val rows = STORIES

    override fun state() = "$tab ${pageCount(count(), rows)} " + part(stories()).joinToString("\n") { "${it.key} ${it.title} ${it.kind} ${it.isRead} ${it.isWanted}" }

    override fun fill(column: LinearLayout) {
        val all = stories()
        val line = host.row()
        line.addView(Tabs(host, listOf("New", "All"), tab) { pick(it) }, host.size(-2f, TARGET))
        line.addView(View(host), weight())
        if (feed?.let { one -> Feeds.shelf.of(one).any { !it.isRead } } == true) line.addView(host.link("Mark all as read") { feed?.let { Feeds.readAll(it) } }, host.size(-2f, TARGET))
        column.addView(line, host.size(-1f, TARGET).margins(host, top = 8f))
        column.addView(host.rule(), host.size(-1f, 1f).margins(host, top = 8f))
        part(all).forEach { column.addRow(storyRow(it, all, isOwn = true), STORY) }
        if (all.isEmpty()) column.addText(if (tab == 0) "You have read everything here." else "No articles yet.", Type.TEXT, 16f)
    }
}
