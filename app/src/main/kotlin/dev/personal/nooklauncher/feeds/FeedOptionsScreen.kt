package dev.personal.nooklauncher.feeds

import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.settings.SettingsPage
import dev.personal.nooklauncher.ui.OnOff
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.pageCount
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.update

/** When to look for new articles, what to get ahead of time and how long to keep it, and the feeds themselves. */
class FeedOptionsScreen(host: MainActivity, tool: Tool? = Tool.SETTINGS) : SettingsPage(host, tool) {
    private var page = 0
    private lateinit var list: FrameLayout
    private lateinit var pager: PagerBar
    private var shown = ""

    override fun build(): View {
        val screen = titled("Feeds")
        screen.section("When to look for new articles", 10f)
        lateinit var why: TextView
        screen.item(group(listOf("When I open Feeds", "On every page", "Only when I ask"), prefs.feedsWhen, listOf(1f, 1f, 1f)) {
            prefs.feedsWhen = it
            why.update(words())
        })
        // The place of two lines, so that nothing below moves.
        why = screen.note(words(), 8f, 2).apply { minLines = 2 }
        screen.section("Reading without Wi-Fi", 20f)
        screen.line("Get pictures ahead of time", "Otherwise they come when you open an article.", OnOff(host, prefs.feedsPictures) { prefs.feedsPictures = it }, top = 10f)
        screen.line("Get full articles ahead of time", "Only for feeds where you turned on full articles.", OnOff(host, prefs.feedsFull) { prefs.feedsFull = it }, top = 10f)
        screen.line("Keep articles you have not saved", "After that they go by themselves.", steps(Shelf.STAYS, { "$it days" }, { prefs.feedsKeep }) { prefs.feedsKeep = it }, STEPPER, 10f)
        screen.section("Your feeds", 20f, host.link("Add a feed ›") { host.open(AddFeedScreen(host, tool)) })
        list = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        screen.addPages(list, pager)
        draw()
        return screen
    }

    private fun feeds() = Feeds.shelf.feeds.sortedBy { it.name.lowercase() }

    private fun about(feed: Feed) = (if (feed.isOnNew) "New list" else "Only under Feeds") + if (feed.getsFull) " · always full articles" else ""

    private fun state() = feeds().joinToString("|") { it.name + about(it) } + page

    private fun draw() {
        shown = state()
        val all = feeds()
        val pages = pageCount(all.size, ROWS)
        page = page.coerceIn(0, pages - 1)
        val column = host.column()
        all.drop(page * ROWS).take(ROWS).forEachIndexed { i, feed ->
            if (i > 0) column.addView(host.rule())
            column.place(feed.name, about(feed), ROW, "Change ›", Type.MEDIUM) { host.open(ChangeFeedScreen(host, feed, tool, below = 1) { }) }
        }
        if (all.isEmpty()) column.note("You follow no websites yet.")
        list.removeAllViews()
        list.addView(column)
        pager.nextUpdate { pager.show(page, pages) }
    }

    override fun turn(direction: Int) {
        if (page + direction !in 0 until pageCount(feeds().size, ROWS)) return
        page += direction
        host.change(list) { draw() }
    }

    override fun onFeeds() {
        if (::list.isInitialized && state() != shown) host.change(list) { draw() }
    }

    private fun words() = when (prefs.feedsWhen) {
        Feeds.WHEN_OPENED -> "Looks when you open Feeds, if the last time was more than an hour ago. Never while the Nook sleeps."
        Feeds.EVERY_PAGE -> "Looks at most every 3 hours, while Wi-Fi is on and you use the Nook, but not while you read. A dot on the icon says that something new is there."
        else -> "Looks only when you tap “Look now”."
    }

    private companion object {
        const val ROW = 43f
        const val ROWS = 5
    }
}
