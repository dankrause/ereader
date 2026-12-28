package dev.personal.nooklauncher.feeds

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.catalogs.CatalogPage
import dev.personal.nooklauncher.catalogs.Catalogs
import dev.personal.nooklauncher.catalogs.Net
import dev.personal.nooklauncher.catalogs.Problem
import dev.personal.nooklauncher.pages.SUBTITLE
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.field
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.hideKeyboard
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.offOn
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.scriptSection
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.SwapGroup
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.textPainter
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight
import okhttp3.HttpUrl

/** Finds the feeds of a website, and has a few to start with. */
class AddFeedScreen(host: MainActivity) : CatalogPage(host) {
    override val tool = Tool.FEEDS
    private var typed = ""
    /** The feeds at the last address, in place of the suggestions. */
    private var found: List<FoundFeed>? = null
    private lateinit var field: EditText
    private lateinit var area: FrameLayout

    private class Tip(val name: String, val about: String, val address: String)

    /** All looked at on 2026-12-28. */
    private val tips = listOf(
        Tip("NASA", "Space and Earth science, full articles", "https://www.nasa.gov/feed/"),
        Tip("Quanta Magazine", "Mathematics and science, summaries", "https://www.quantamagazine.org/feed/"),
        Tip("Global Voices", "Stories from around the world, full articles", "https://globalvoices.org/feed/"),
        Tip("Low-tech Magazine", "Old and simple technology, full articles", "https://solar.lowtechmagazine.com/posts/index.xml"),
        Tip("xkcd", "A comic three times a week", "https://xkcd.com/atom.xml")
    )

    override fun quiet() = found?.let { "${if (it.size == 1) "1 feed" else "${it.size} feeds"} at ${Address.site(it[0].address)}" } ?: "The address of a website is enough"

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Add a feed", { host.back() }))
        screen.addView(statusLine(), host.size(-1f, SUBTITLE))
        val line = host.row()
        field = host.field(typed, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_SEARCH) { find() }
        line.addView(field, weight(1f, host.dp(ACTION)))
        line.addView(host.mainButton("Find feeds") { find() }, host.size(110f, ACTION).margins(host, left = 10f))
        screen.addView(line, host.size(-1f, ACTION).margins(host, top = 8f))
        area = FrameLayout(host)
        screen.addView(area, host.size(-1f, -2f).margins(host, top = 16f))
        fill()
        return screen
    }

    private fun fill() {
        val column = host.column()
        val all = found
        if (all == null) {
            column.addView(host.scriptSection("A few to start with"), host.size(-1f, 38f))
            column.addView(host.rule(), host.size(-1f, 1f).margins(host, top = 6f))
            for (tip in tips) row(column, tip.name, tip.about, tip.address) { Web.one(host, tip.address) }
            column.addText("Feeds can also be added on the web page, from a phone or computer: Settings, “Web access”.", Type.SMALL, 14f, GREY, 2)
        } else {
            val now = System.currentTimeMillis()
            column.addView(host.rule())
            for (one in all) row(column, one.name, Lines.about(one, now), one.address) { one }
            val first = all[0]
            column.addView(host.scriptSection(if (all.size == 1) "Newest articles" else "Newest in ${first.name}"), host.size(-1f, 38f).margins(host, top = 16f))
            column.addView(host.rule(), host.size(-1f, 1f).margins(host, top = 6f))
            for (item in first.text.items.take(NEWEST)) {
                val box = host.column()
                box.gravity = Gravity.CENTER_VERTICAL
                box.addView(host.label(item.title, Type.ROW))
                box.addText(if (item.time > 0) Lines.day(item.time, now) else "", Type.SMALL, 3f, GREY)
                column.addView(box, host.size(-1f, ROW))
                column.addView(host.rule())
            }
        }
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun row(column: LinearLayout, name: String, about: String, address: String, get: () -> FoundFeed) {
        val line = host.row()
        val names = host.column()
        names.addView(host.label(name, Type.ROW, bold = true))
        names.addText(about, Type.SMALL, 3f, GREY)
        line.addView(names, weight())
        lateinit var button: TextView
        button = host.button(if (Feeds.shelf.feed(address) == null) FOLLOW else FOLLOWING) {
            if (button.text != FOLLOW) return@button
            button.update("Adding…")
            load("Adding $name…", { Feeds.follow(get(), name) }, {
                button.update(FOLLOW)
                say(Net.describe(it))
            }) {
                button.update(FOLLOWING)
                say("You follow $name now. Its articles are under Feeds.")
            }
        }
        line.addView(button, host.size(96f, TARGET).margins(host, left = 14f))
        column.addView(line, host.size(-1f, ROW))
        column.addView(host.rule())
    }

    private fun find() {
        val address = Catalogs.address(field.text.toString())
        if (HttpUrl.parse(address) == null) {
            say(if (address.isEmpty()) "The address is missing." else "This address isn’t complete.")
            return
        }
        typed = field.text.toString()
        field.hideKeyboard()
        load("Looking for feeds at ${Address.site(address)}…", {
            Web.find(host, address).ifEmpty { throw Problem("No feed found there. If the website shows an address for its feed, type that one.") }
        }) {
            found = it
            say(quiet())
            host.change(area) { fill() }
        }
    }

    override fun onLeave() {
        super.onLeave()
        if (::field.isInitialized) {
            typed = field.text.toString()
            field.hideKeyboard()
        }
    }

    private companion object {
        const val ROW = 57f
        const val NEWEST = 3
        const val FOLLOW = "Follow"
        const val FOLLOWING = "Following"
    }
}

/** Changes a feed, or removes it. [onMoved] gets its new address. */
class ChangeFeedScreen(host: MainActivity, private val old: Feed, private val onMoved: (String) -> Unit) : CatalogPage(host) {
    override val tool = Tool.FEEDS
    private lateinit var name: EditText
    private lateinit var address: EditText
    private var getsFull = old.getsFull
    private var isOnNew = old.isOnNew

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Change feed", { host.back() }))
        screen.addView(statusLine(), host.size(-1f, SUBTITLE))
        val plain = InputType.TYPE_CLASS_TEXT
        name = host.field(old.name, plain or InputType.TYPE_TEXT_FLAG_CAP_WORDS, EditorInfo.IME_ACTION_NEXT)
        address = host.field(old.address, plain or InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_DONE) { save() }
        for ((label, field) in listOf("Name" to name, "Address" to address)) {
            val line = host.row()
            line.addView(host.label(label, Type.LABEL), host.size(90f, -2f))
            line.addView(field, weight(1f, host.dp(ACTION)))
            screen.addView(line, host.size(-1f, ACTION).margins(host, top = 9f))
        }
        val why = if (old.isShort) "This feed sends only summaries." else "Only for articles that come as a summary."
        screen.addView(host.offOn("Always get full articles", why, getsFull) { getsFull = it }, host.size(-1f, -2f).margins(host, top = 18f))
        screen.addView(host.offOn("Show on the New list", "Turn it off for a feed that sends a lot.", isOnNew) { isOnNew = it }, host.size(-1f, -2f).margins(host, top = 14f))
        val actions = host.row()
        actions.addView(host.mainButton("Save") { save() }, host.size(120f, ACTION))
        actions.addView(View(host), weight())
        actions.addView(host.confirmButton("Remove", "Tap again to remove") {
            Feeds.remove(old)
            // Past the page with its articles.
            host.back(2)
        }, host.size(170f, ACTION))
        screen.addView(actions, host.size(-1f, ACTION).margins(host, top = 22f))
        screen.addText("Removing a feed also removes its articles. The ones you saved stay.", Type.SMALL, 12f, GREY, 2)
        return screen
    }

    private fun save() {
        val to = Catalogs.address(address.text.toString())
        if (HttpUrl.parse(to) == null) {
            say(if (to.isEmpty()) "The address is missing." else "This address isn’t complete.")
            return
        }
        if (to != old.address && Feeds.shelf.feed(to) != null) {
            say("You already follow the feed at this address.")
            return
        }
        Feeds.edit(old, old.copy(name = name.text.toString().trim().ifEmpty { old.name }, address = to, getsFull = getsFull, isOnNew = isOnNew))
        onMoved(to)
        host.back()
    }

    override fun onLeave() {
        super.onLeave()
        if (::name.isInitialized) name.hideKeyboard()
    }
}

/** When to look for new articles, and what to get ahead of time. */
class FeedOptionsScreen(host: MainActivity) : Screen(host) {
    override val tool = Tool.FEEDS
    private lateinit var why: TextView

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Feed options", { host.back() }))
        screen.addView(host.label("When to look for new articles", Type.ROW, bold = true), host.size(-1f, -2f).margins(host, top = 24f))
        screen.addView(SwapGroup(host, listOf("When I open Feeds", "On every page", "Only when I ask").map { host.textPainter(it) }, listOf(1f, 1f, 1f), prefs.feedsWhen) {
            prefs.feedsWhen = it
            why.update(words())
        }, host.size(-1f, TARGET).margins(host, top = 10f))
        // The place of two lines, so that nothing below moves.
        why = host.text(words(), Type.SMALL, 2, color = GREY)
        screen.addView(why, host.size(-1f, 34f).margins(host, top = 8f))
        screen.addView(host.label("Reading without Wi-Fi", Type.ROW, bold = true), host.size(-1f, -2f).margins(host, top = 20f))
        screen.addView(host.offOn("Get pictures ahead of time", "Otherwise they come when you open an article.", prefs.feedsPictures) { prefs.feedsPictures = it }, host.size(-1f, -2f).margins(host, top = 12f))
        screen.addView(host.offOn("Get full articles ahead of time", "Only for feeds where you turned on full articles.", prefs.feedsFull) { prefs.feedsFull = it }, host.size(-1f, -2f).margins(host, top = 16f))
        return screen
    }

    private fun words() = when (prefs.feedsWhen) {
        Feeds.WHEN_OPENED -> "Looks when you open Feeds, if the last time was more than an hour ago. Never while the Nook sleeps."
        Feeds.EVERY_PAGE -> "Looks at most every 3 hours, while Wi-Fi is on and you use the Nook, but not while you read. A dot on the icon says that something new is there."
        else -> "Looks only when you tap “Look now”."
    }
}
