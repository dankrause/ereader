package dev.personal.nooklauncher.wikipedia

import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.catalogs.CatalogPage
import dev.personal.nooklauncher.pages.SUBTITLE
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.field
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.hideKeyboard
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.system.online
import dev.personal.nooklauncher.system.turnOnWifi
import dev.personal.nooklauncher.system.wifiIsOn
import dev.personal.nooklauncher.settings.WikipediaOptionsScreen
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Tabs
import dev.personal.nooklauncher.ui.Type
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
import dev.personal.nooklauncher.ui.weight

/** Where Wikipedia begins: a search, and the articles you read or saved. [isInside]: opened from an article, with a way back to it. */
class WikipediaScreen(host: MainActivity, val isInside: Boolean = false) : CatalogPage(host) {
    override val tool = Tool.WIKIPEDIA
    private var words = ""
    /** The matches of the last search, in place of the lists. */
    private var found: List<Article>? = null
    private var tab = if (online(host)) 0 else 1
    private var page = 0
    private lateinit var field: EditText
    private lateinit var area: FrameLayout
    private lateinit var pager: PagerBar

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Wikipedia", if (isInside) ({ host.back() }) else null, host.link("Settings ›") { host.open(WikipediaOptionsScreen(host, tool)) }))
        val line = host.row()
        field = host.field(words, InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEARCH) { search() }
        line.addView(field, weight(1f, host.dp(ACTION)))
        line.addView(host.mainButton("Search") { search() }, host.size(90f, ACTION).margins(host, left = 10f))
        screen.addView(line, host.size(-1f, ACTION).margins(host, top = 4f))
        screen.addView(statusLine(), host.size(-1f, SUBTITLE).margins(host, top = 6f))
        area = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        screen.addPages(area, pager)
        draw()
        Articles.finish(host)
        return screen
    }

    private fun redraw() = host.change(area) { draw() }

    // ---------- what is listed ----------

    private class Item(val title: String, val about: String, val more: String)

    private fun items(): List<Item> {
        found?.let { all -> return all.map { Item(it.title, it.about, "") } }
        val all = Articles.list(host)
        return if (tab == 0) KeptList.recent(all).map { Item(it.title, it.about, if (it.pages > 0) "page ${it.page} of ${it.pages}" else "") }
        else KeptList.saved(all).map { Item(it.title, it.about, if (it.size > 0) sizeOf(it.size) else "pictures still to come") }
    }

    private fun sizeOf(bytes: Long) = if (bytes < 1_000_000) "${maxOf(1, bytes / 1000)} KB" else "%.1f MB".format(java.util.Locale.US, bytes / 1e6)

    private fun draw() {
        val items = items()
        val isOffline = !online(host)
        val rows = if (isOffline) ROWS_OFFLINE else ROWS
        val pages = pageCount(items.size, rows)
        page = page.coerceIn(0, pages - 1)
        val column = host.column()
        if (isOffline) column.addView(offline(), host.size(-1f, OFFLINE))
        column.addView(if (found == null) tabs() else results(), host.size(-1f, TARGET))
        items.drop(page * rows).take(rows).forEach { item ->
            column.addView(row(item), host.size(-1f, ROW - 1))
            column.addView(host.rule())
        }
        if (items.isEmpty()) column.addText(
            when {
                found != null -> "Wikipedia has nothing for these words. Try fewer or other ones."
                tab == 0 -> "Nothing read yet. Search for something, or hold a word in a book and tap “Wikipedia”."
                else -> "Nothing saved yet. Tap the middle of an article, then “Save”, to read it without Wi-Fi."
            }, Type.TEXT, 14f, lines = 3
        )
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        pager.nextUpdate { pager.show(page, pages) }
    }

    private fun tabs() = Tabs(host, listOf("Recent", "Saved"), tab) {
        if (it != tab) {
            tab = it
            page = 0
            redraw()
        }
    }

    private fun results(): View {
        val line = host.row()
        line.addView(host.label("Articles that match “$words”", Type.SMALL, color = GREY), weight())
        line.addView(host.link("Recent and saved ›") {
            found = null
            page = 0
            redraw()
        }, host.size(-2f, TARGET).margins(host, left = 12f))
        return line
    }

    private fun row(item: Item): View {
        val box = host.column()
        box.gravity = android.view.Gravity.CENTER_VERTICAL
        box.addView(host.label(item.title, Type.ROW, bold = true))
        val below = host.row()
        // What it is about gives way, not where you are in it.
        below.addView(host.label(item.about, Type.SMALL, color = GREY), LinearLayout.LayoutParams(-2, -2, 1f).apply { width = if (item.more.isEmpty()) MATCH else 0 })
        if (item.more.isNotEmpty()) below.addView(host.label(item.more, Type.SMALL, color = GREY), host.size(-2f, -2f).margins(host, left = 12f))
        box.addView(below, host.size(-1f, -2f).margins(host, top = 3f))
        box.setOnClickListener { enter(item.title) }
        return box
    }

    // ---------- without Wi-Fi ----------

    private fun offline(): View {
        val line = host.row()
        line.addView(host.text("The Nook is not connected to Wi-Fi. Saved articles still open.", Type.TEXT, 2), weight())
        if (!wifiIsOn(host)) line.addView(host.button("Turn on Wi-Fi") {
            turnOnWifi(host)
            load("Turning on Wi-Fi…", { Wikipedia.waitForWifi(host) }) {
                say(quiet())
                redraw()
            }
        }, host.size(-2f, TARGET).margins(host, left = 12f))
        return line
    }

    // ---------- what you can do ----------

    private fun search() {
        val wanted = field.text.toString().trim()
        if (wanted.isEmpty()) return
        field.hideKeyboard()
        // The list says it, with a button for the Wi-Fi.
        if (!online(host)) {
            say(quiet())
            return redraw()
        }
        load("Searching for “$wanted”…", { Wikipedia.search(host, wanted) }) {
            say(quiet())
            words = wanted
            found = it
            page = 0
            redraw()
        }
    }

    private fun enter(title: String) {
        field.hideKeyboard()
        load("Opening “$title”…", { Articles.load(host, title) }) { host.open(ArticleScreen(host, it)) }
    }

    override fun turn(direction: Int) {
        if (page + direction !in 0 until pageCount(items().size, if (online(host)) ROWS else ROWS_OFFLINE)) return
        page += direction
        redraw()
    }

    override fun onLeave() {
        super.onLeave()
        if (::field.isInitialized) field.hideKeyboard()
    }

    private companion object {
        const val ROW = 55f
        const val ROWS = 7
        const val ROWS_OFFLINE = 6
        const val OFFLINE = 44f
    }
}
