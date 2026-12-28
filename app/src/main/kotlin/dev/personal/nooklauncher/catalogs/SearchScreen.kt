package dev.personal.nooklauncher.catalogs

import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.fold
import dev.personal.nooklauncher.pages.SUBTITLE
import dev.personal.nooklauncher.pages.field
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.hideKeyboard
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.showKeyboard
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.weight

/** Searches the catalog, or only the page it was opened from when the catalog has no search. */
class SearchScreen(host: MainActivity, private val catalog: Catalog, private val search: Search?, private val entries: List<Entry>) : CatalogPage(host) {
    private var words = ""
    private lateinit var field: EditText

    override val tool = catalog.tool

    override fun quiet() = if (search == null) "Looks through the titles and authors on this page" else catalog.name

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Search", { host.back() }))
        screen.addView(statusLine(), host.size(-1f, SUBTITLE))
        field = host.field(words, InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEARCH) { find() }
        val line = host.row()
        line.addView(field, weight(1f, host.dp(ACTION)))
        line.addView(host.mainButton("Search") { find() }, host.size(90f, ACTION).margins(host, left = 10f))
        screen.addView(line, host.size(-1f, ACTION).margins(host, top = 10f))
        field.showKeyboard()
        return screen
    }

    private fun find() {
        words = field.text.toString().trim()
        if (words.isEmpty()) return
        field.hideKeyboard()
        val title = "“$words”"
        if (search != null) {
            load("Searching for $title…", { Opds.search(host, search, words, catalog) }) { show(it, title) }
        } else {
            val parts = fold(words).split(' ').filter { it.isNotEmpty() }
            val found = entries.filter { e -> fold(e.title + " " + e.by).let { text -> parts.all { it in text } } }
            show(Feed("", title, found, null, null), title)
        }
    }

    /** Always the list, also for one result: it says what was searched for. */
    private fun show(feed: Feed, title: String) = if (feed.entries.isEmpty()) {
        say("Nothing found for $title.")
        Unit
    } else host.open(FeedScreen(host, catalog, Feed(feed.url, title, feed.entries, feed.next, null, newest = feed.newest), title))

    override fun onLeave() {
        super.onLeave()
        if (!::field.isInitialized) return
        words = field.text.toString()
        field.hideKeyboard()
    }
}
