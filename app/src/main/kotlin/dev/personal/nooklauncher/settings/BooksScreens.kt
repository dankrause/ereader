package dev.personal.nooklauncher.settings

import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.Filter
import dev.personal.nooklauncher.books.Sort
import dev.personal.nooklauncher.catalogs.CatalogEditScreen
import dev.personal.nooklauncher.catalogs.Catalogs
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.offOn
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.pageCount
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.wikipedia.Articles
import dev.personal.nooklauncher.wikipedia.KeptList

class HomeOptionsScreen(host: MainActivity, tool: Tool? = Tool.SETTINGS) : SettingsPage(host, tool) {
    private var scan: TextView? = null

    override fun build(): View = titled("Home and Library").apply { addView(columns(library(), home())) }

    private fun library() = host.column().apply {
        section("Library opens on")
        item(group(Filter.values().map { it.label }, prefs.filter.ordinal) { prefs.filter = Filter.values()[it] })
        item(group(Sort.WHOLE.map { it.label }, prefs.sort.ordinal) { prefs.sort = Sort.WHOLE[it] })
        item(group(listOf("Covers", "List"), if (prefs.grid) 0 else 1, listOf(1f, 1f)) { prefs.grid = it == 0 })
        section("Books")
        scan = note(store.status)
        item(host.button("Look for new books") { store.refresh() })
    }

    private fun home() = host.column().apply {
        section("Home page")
        choice("“Up next” shows", listOf("Started and new", "Only started"), if (prefs.startedOnly) 1 else 0, 10f) { prefs.startedOnly = it == 1 }
        item(toggle("Club books before it", prefs.clubsHome) { prefs.clubsHome = it }, 14f)
    }

    override fun onBooks() {
        scan?.update(store.status)
    }
}

class CatalogOptionsScreen(host: MainActivity, tool: Tool? = Tool.SETTINGS) : SettingsPage(host, tool) {
    private var page = 0
    private lateinit var list: FrameLayout
    private lateinit var pager: PagerBar

    override fun build(): View {
        val screen = titled("Catalogs")
        screen.addView(host.offOn("Show books you already have", "Off leaves them out of lists and searches.", prefs.showOwned) { prefs.showOwned = it }, host.size(-1f, -2f).margins(host, top = 18f))
        screen.section("Your catalogs", 30f, host.link("Add a catalog ›") { host.open(CatalogEditScreen(host, null, tool)) })
        list = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        screen.addPages(list, pager)
        draw()
        return screen
    }

    private fun draw() {
        val all = Catalogs(host).all()
        val pages = pageCount(all.size, ROWS)
        page = page.coerceIn(0, pages - 1)
        val column = host.column()
        all.drop(page * ROWS).take(ROWS).forEachIndexed { i, catalog ->
            if (i > 0) column.addView(host.rule())
            column.place(catalog.name, Catalogs.site(catalog.url), ROW, "Change ›") { host.open(CatalogEditScreen(host, catalog, tool)) }
        }
        column.note(if (all.isEmpty()) "No catalogs yet. “Add a catalog” takes the address of any OPDS catalog." else "Each catalog has its own name, address and login.", 14f)
        list.removeAllViews()
        list.addView(column)
        pager.nextUpdate { pager.show(page, pages) }
    }

    override fun turn(direction: Int) {
        if (page + direction !in 0 until pageCount(Catalogs(host).all().size, ROWS)) return
        page += direction
        host.change(list) { draw() }
    }

    private companion object {
        const val ROW = 52f
        const val ROWS = 7
    }
}

class WikipediaOptionsScreen(host: MainActivity, tool: Tool? = Tool.SETTINGS) : SettingsPage(host, tool) {
    override fun build(): View {
        val screen = titled("Wikipedia")
        screen.addView(host.offOn("Get pictures with an article", "Off brings only the text, which is quicker. A picture comes when you open its page.", prefs.wikiPictures) { prefs.wikiPictures = it }, host.size(-1f, -2f).margins(host, top = 18f))
        screen.line("Articles to keep without Wi-Fi", "The last ones you read. Those you saved always stay.", steps(KeptList.FILES, { if (it == 0) "None" else "$it" }, { prefs.wikiKeep }) {
            prefs.wikiKeep = it
            Articles.keepFewer(host)
        }, STEPPER)
        screen.section("Articles you read")
        val count = screen.note(readText())
        screen.addView(host.confirmButton("Clear the list", "Tap again to clear", stays = true) {
            Articles.clearRead(host)
            count.update(readText())
        }, host.size(180f, TARGET).margins(host, top = 8f))
        return screen
    }

    private fun readText(): String {
        val all = Articles.list(host)
        val read = KeptList.recent(all).size
        val saved = KeptList.saved(all).size
        return if (read > 0) "$read in the list" else "The list is empty." + if (saved == 0) "" else if (saved == 1) " The one you saved is still there." else " The $saved you saved are still there."
    }
}
