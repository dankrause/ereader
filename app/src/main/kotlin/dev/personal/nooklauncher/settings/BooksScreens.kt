package dev.personal.nooklauncher.settings

import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.Filter
import dev.personal.nooklauncher.books.Sort
import dev.personal.nooklauncher.catalogs.CatalogEditScreen
import dev.personal.nooklauncher.catalogs.Catalogs
import dev.personal.nooklauncher.catalogs.FollowScreen
import dev.personal.nooklauncher.catalogs.Follows
import dev.personal.nooklauncher.catalogs.aboutFollow
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.offOn
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Tabs
import dev.personal.nooklauncher.ui.besideTabs
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.pageCount
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight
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
    /** The lists you follow, or the catalogs. */
    private var tab = if (Follows.all.isEmpty()) 1 else 0
    private var page = 0
    private var shown = ""
    private lateinit var add: View
    private lateinit var list: FrameLayout
    private lateinit var pager: PagerBar

    override fun build(): View {
        val screen = titled("Catalogs")
        screen.addView(host.offOn("Show books you already have", "Off leaves them out of lists and searches.", prefs.showOwned) { prefs.showOwned = it }, host.size(-1f, -2f).margins(host, top = 18f))
        screen.section("When to look for new books", 24f)
        screen.item(group(listOf("When I open Catalogs", "Only when I ask"), prefs.followsWhen, listOf(1f, 1f)) { prefs.followsWhen = it })
        screen.note("For the lists you follow. Looks at most once a day, and never while the Nook sleeps. The Wi-Fi settings can also make it look each time Wi-Fi is turned on.", 8f, 2)
        val tabs = host.row()
        tabs.addView(Tabs(host, listOf("Lists you follow", "Your catalogs"), tab) {
            tab = it
            page = 0
            host.change(list) { draw() }
        }, LinearLayout.LayoutParams(-2, -1))
        tabs.addView(View(host), weight())
        add = host.link("Add a catalog ›") { host.open(CatalogEditScreen(host, null, tool)) }.besideTabs()
        tabs.addView(add, LinearLayout.LayoutParams(-2, -1))
        screen.addView(tabs, host.size(-1f, TARGET).margins(host, top = 18f))
        list = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        screen.addPages(list, pager, 6f)
        draw()
        return screen
    }

    private fun count() = if (tab == 0) Follows.all.size else Catalogs(host).all().size

    private fun state() = Follows.all.joinToString("|") { it.name + host.aboutFollow(it) }

    private fun draw() {
        shown = state()
        val pages = pageCount(count(), ROWS)
        page = page.coerceIn(0, pages - 1)
        val column = host.column()
        fun line(i: Int, name: String, about: String, open: () -> Screen) {
            if (i > 0) column.addView(host.rule())
            column.place(name, about, ROW, "Change ›") { host.open(open()) }
        }
        if (tab == 0) Follows.all.drop(page * ROWS).take(ROWS).forEachIndexed { i, it -> line(i, it.name, host.aboutFollow(it)) { FollowScreen(host, it, tool) } }
        else Catalogs(host).all().drop(page * ROWS).take(ROWS).forEachIndexed { i, it -> line(i, it.name, Catalogs.site(it.url)) { CatalogEditScreen(host, it, tool) } }
        if (count() == 0) column.note(if (tab == 0) "You follow nothing yet. “Follow” is at the top of every page of a catalog, also of a search." else "No catalogs yet. “Add a catalog” takes the address of any OPDS catalog.", 14f)
        list.removeAllViews()
        list.addView(column)
        add.nextUpdate { add.visibility = if (tab == 1) View.VISIBLE else View.INVISIBLE }
        pager.nextUpdate { pager.show(page, pages) }
    }

    override fun turn(direction: Int) {
        if (page + direction !in 0 until pageCount(count(), ROWS)) return
        page += direction
        host.change(list) { draw() }
    }

    override fun onFollows() {
        if (::list.isInitialized && tab == 0 && state() != shown) host.change(list) { draw() }
    }

    private companion object {
        const val ROW = 52f
        const val ROWS = 6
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
