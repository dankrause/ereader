package dev.personal.nooklauncher.settings

import android.provider.Settings
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.catalogs.Catalogs
import dev.personal.nooklauncher.catalogs.Follows
import dev.personal.nooklauncher.system.online
import dev.personal.nooklauncher.system.wifiIsOn
import dev.personal.nooklauncher.club.Club
import dev.personal.nooklauncher.club.ClubOptionsScreen
import dev.personal.nooklauncher.feeds.FeedOptionsScreen
import dev.personal.nooklauncher.feeds.Feeds
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.chevron
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.ON_OFF
import dev.personal.nooklauncher.ui.OnOff
import dev.personal.nooklauncher.ui.Stepper
import dev.personal.nooklauncher.ui.SwapGroup
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.lightText
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.textPainter
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight
import dev.personal.nooklauncher.updates.Updates
import dev.personal.nooklauncher.updates.words
import dev.personal.nooklauncher.web.WebAccess
import dev.personal.nooklauncher.web.WebScreen
import java.util.Date
import kotlin.concurrent.thread

/**
 * Shared pieces of the settings pages. Each opens from the overview, and some from the place they are about: [tool] is
 * where you came from, so its mark in the toolbar stays, and the arrow leads back there.
 */
abstract class SettingsPage(host: MainActivity, override val tool: Tool? = Tool.SETTINGS) : Screen(host) {
    protected fun titled(title: String): LinearLayout = host.page().apply { addView(host.header(title, { host.back() })) }

    protected fun LinearLayout.section(title: String, top: Float = if (childCount == 0) 13f else 30f, vararg links: View) {
        val line = host.row()
        line.addView(host.label(title, Type.ROW, bold = true), weight())
        links.forEach { line.addView(it, host.size(-2f, TARGET).margins(host, left = 16f)) }
        // A link is higher than the heading, but the heading keeps its place.
        val more = if (links.isEmpty()) 0f else (TARGET - HEADING) / 2
        addView(line, host.size(-1f, HEADING + 2 * more).margins(host, top = top - more))
    }

    protected fun LinearLayout.item(view: View, top: Float = 8f) = addView(view, host.size(-1f, TARGET).margins(host, top = top))

    protected fun LinearLayout.note(text: String, top: Float = 6f, lines: Int = 3): TextView {
        val view = host.label(text, Type.SMALL, color = GREY).apply { maxLines = lines }
        addView(view, host.size(-1f, -2f).margins(host, top = top))
        return view
    }

    protected fun setting(name: String, control: View, width: Float): View {
        val r = host.row()
        r.addView(host.label(name, Type.LABEL), weight())
        r.addView(control, host.size(width, TARGET))
        return r
    }

    protected fun toggle(name: String, on: Boolean, onChange: (Boolean) -> Unit): View = setting(name, OnOff(host, on, onChange), ON_OFF)

    /** A name, and below it one choice out of a few in the width of the column. */
    protected fun LinearLayout.choice(name: String, labels: List<String>, selected: Int, top: Float = 14f, weights: List<Float> = labels.map { it.length + 3f }, onPick: (Int) -> Unit) {
        addView(host.label(name, Type.LABEL), host.size(-1f, -2f).margins(host, top = top))
        item(group(labels, selected, weights, onPick), 4f)
    }

    protected fun group(labels: List<String>, selected: Int, weights: List<Float> = labels.map { it.length + 3f }, onPick: (Int) -> Unit) =
        SwapGroup(host, labels.map { host.textPainter(it) }, weights, selected, onPick)

    /** Minus and plus through a list of numbers. */
    protected fun steps(all: List<Int>, words: (Int) -> String, get: () -> Int, set: (Int) -> Unit) = Stepper(host, words(get())) { direction ->
        val before = get()
        val next = Words.step(all, before, direction)
        if (next != before) set(next)
        words(next)
    }

    /** Side by side, with the same space between them on all pages. */
    protected fun columns(left: LinearLayout, right: LinearLayout): View = host.row().apply {
        gravity = Gravity.TOP
        addView(left, weight())
        addView(right, weight().margins(host, left = 32f))
    }

    /** A line that leads somewhere. Returns its second line of text. */
    protected fun LinearLayout.place(name: String, detail: String, height: Float, action: String = "", size: Float = Type.ROW, open: () -> Unit): TextView {
        val line = host.row()
        val words = host.column()
        words.addView(host.label(name, size, bold = true))
        val below = host.label(detail, Type.SMALL, color = GREY)
        words.addView(below, host.size(-1f, -2f).margins(host, top = 3f))
        line.addView(words, weight())
        line.addView(if (action.isEmpty()) host.chevron() else host.label(action, Type.LABEL, bold = true), host.size(-2f, -2f).margins(host, left = 12f))
        line.setOnClickListener { open() }
        addView(line, host.size(-1f, height))
        return below
    }

    override fun onLeave() = store.settingsChanged()

    /** A name with a line of explanation, and a control at the right. Returns the explanation. */
    protected fun LinearLayout.line(name: String, why: String, control: View, width: Float = ON_OFF, top: Float = 14f): TextView {
        val line = host.row()
        val words = host.column()
        words.addView(host.label(name, Type.LABEL, bold = true))
        val below = host.label(why, Type.SMALL, color = GREY).apply { maxLines = 2 }
        words.addView(below, host.size(-1f, -2f).margins(host, top = 3f))
        line.addView(words, weight())
        line.addView(control, host.size(width, TARGET).margins(host, left = 20f))
        addView(line, host.size(-1f, -2f).margins(host, top = top))
        return below
    }

    protected fun TextView.tight() = apply { setPadding(0, 0, 0, 0) }

    /** Runs slow work off the main thread, then hands its result back, unless you have left the page by then. */
    protected fun <T> background(work: () -> T, done: (T) -> Unit) {
        thread(name = "settings") {
            val result = work()
            host.runOnUiThread { if (host.shows(this)) done(result) }
        }
    }

    protected companion object {
        const val STEPPER = 132f
        private const val HEADING = 20f
    }
}

/** All settings: a line for each page, with how it is set now. */
class SettingsScreen(host: MainActivity) : SettingsPage(host) {
    private val details = ArrayList<Pair<TextView, () -> String>>()

    override fun build(): View {
        details.clear()
        val screen = host.page()
        screen.addView(host.header("Settings"))
        val device = host.column().apply {
            section("The Nook")
            list(
                Line("Screen", ::screenText) { ScreenOptionsScreen(host) },
                Line("Wi-Fi and web access", { Words.wifi(wifiIsOn(host), online(host), WebAccess.on) }) { WebScreen(host) },
                Line("Date and time", ::clockText) { ClockOptionsScreen(host) },
                Line("Updates and system", ::updateText) { SystemScreen(host) }
            )
        }
        val reading = host.column().apply {
            section("Reading and more")
            list(
                Line("Reading", { Words.reading(prefs.textFont, prefs.textSize, prefs.textLines) }) { ReadingScreen(host) },
                Line("Home and Library", { Words.library(prefs.filter, prefs.sort) }) { HomeOptionsScreen(host) },
                Line("Catalogs", { Words.catalogs(Catalogs(host).all().size, Follows.all.size) }) { CatalogOptionsScreen(host) },
                Line("Wikipedia", { Words.wikipedia(prefs.wikiKeep) }) { WikipediaOptionsScreen(host) },
                Line("Feeds", { Words.feeds(Feeds.shelf.feeds.size, prefs.feedsWhen) }) { FeedOptionsScreen(host) },
                Line("Book club", { "Others see “${Club.name}”" }) { ClubOptionsScreen(host) }
            )
        }
        screen.addView(columns(device, reading))
        return screen
    }

    private class Line(val name: String, val detail: () -> String, val open: () -> Screen)

    private fun LinearLayout.list(vararg lines: Line) = lines.forEachIndexed { i, line ->
        if (i > 0) addView(host.rule())
        val below = place(line.name, line.detail(), ROW) { host.open(line.open()) }
        if (i == 0) (getChildAt(childCount - 1).layoutParams as LinearLayout.LayoutParams).topMargin = host.dp(6f)
        details.add(Pair(below, line.detail))
    }

    private fun screenText() = Words.screen(lightText(host), Settings.System.getInt(host.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 300_000))

    private fun clockText() = DateFormat.getTimeFormat(host).format(Date()) + if (Clock.isAutomatic(host)) ", from the network" else ", set by hand"

    private fun updateText() = Updates.found.let { if (it == null) "Version ${Updates.launcherName}" else "New: ${it.words()}" }

    private fun refresh() = details.forEach { (view, words) -> view.update(words()) }

    override fun onWeb() = refresh()

    override fun onUpdates() = refresh()

    override fun onFeeds() = refresh()

    override fun onReturn() = refresh()

    private companion object {
        const val ROW = 62f
    }
}
