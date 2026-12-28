package dev.personal.nooklauncher.catalogs

import android.text.InputType
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.pages.SUBTITLE
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.dots
import dev.personal.nooklauncher.pages.field
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.hideKeyboard
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.showKeyboard
import dev.personal.nooklauncher.settings.CatalogOptionsScreen
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.Type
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
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight
import okhttp3.HttpUrl
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * What the catalog pages and that of Wikipedia share. A page stays as it is while the next one loads, with a line of text saying so; that
 * costs far fewer e-ink updates than an empty page that fills up.
 */
abstract class CatalogPage(host: MainActivity) : Screen(host) {
    protected val downloads = Downloads.get(host)
    private var status: TextView? = null
    @Volatile private var ticket = 0
    private var busy = false

    override val tool: Tool? = Tool.CATALOGS

    /** The status line when nothing is loading. */
    protected open fun quiet() = ""

    protected fun statusLine(lines: Int = 1): View = host.label(quiet(), Type.SMALL, color = GREY).apply {
        maxLines = lines
        status = this
    }

    protected fun say(text: String) = status?.update(text)

    protected fun quietAgain() {
        if (!busy) say(quiet())
    }

    /** Loads in the background. A newer request, or leaving the page, makes the result unwanted. */
    protected fun <T> load(message: String, work: () -> T, failed: (Throwable) -> Unit = { say(Net.describe(it)) }, done: (T) -> Unit) {
        val mine = ++ticket
        busy = true
        say(message)
        loader.execute {
            if (mine != ticket) return@execute
            val result = try {
                Result.success(work())
            } catch (t: Throwable) {
                // Throwable on purpose: a page can be too large for the memory.
                Log.w("Catalogs", "load failed", t)
                Result.failure(t)
            }
            host.runOnUiThread {
                if (mine == ticket) {
                    busy = false
                    if (host.shows(this)) result.fold(done, failed)
                }
            }
        }
    }

    protected fun openPage(catalog: Catalog, title: String, url: String) =
        load("Opening “$title”…", { Opds.open(host, url, catalog) }) { show(catalog, it, title) }

    protected fun show(catalog: Catalog, feed: Feed, title: String) {
        val book = feed.singleBook()
        if (book != null) host.open(EntryScreen(host, catalog, book)) else host.open(FeedScreen(host, catalog, feed, title))
    }

    override fun onLeave() {
        ticket++
        busy = false
        say(quiet())
    }

    override fun onDownloads() = quietAgain()

    private companion object {
        // Two, so that a server that doesn't answer can't hold up the next request.
        val loader = Executors.newFixedThreadPool(2) { Thread(it, "catalogs") }
    }
}

/** Which button of the toolbar its pages belong to. */
val Catalog.tool get() = if (Net.isInside(url)) Tool.CLUB else Tool.CATALOGS

/** Your catalogs. Tap one to open it, "•••" to change it. */
class CatalogsScreen(host: MainActivity) : CatalogPage(host) {
    private var page = 0
    private lateinit var list: FrameLayout
    private lateinit var pager: PagerBar

    override fun quiet() = downloads.summary()

    init {
        // Reading the root certificates takes a while; done now, the first catalog opens sooner.
        thread(name = "root certificates") { Net.warmUp(host) }
    }

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Catalogs", null, host.link("Settings ›") { host.open(CatalogOptionsScreen(host, tool)) }, host.link("Add ›") { host.open(CatalogEditScreen(host, null)) }))
        screen.addView(statusLine(), host.size(-1f, SUBTITLE))
        list = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        screen.addPages(list, pager)
        draw()
        return screen
    }

    private fun draw() {
        val catalogs = Catalogs(host)
        val all = catalogs.all()
        val pages = pageCount(all.size, ROWS)
        page = page.coerceIn(0, pages - 1)
        val column = host.column()
        all.drop(page * ROWS).take(ROWS).forEachIndexed { i, catalog ->
            if (i > 0) column.addView(host.rule())
            val line = host.row()
            val names = host.column()
            names.addView(host.label(catalog.name, Type.ROW, bold = true))
            names.addText(catalogs.about(catalog), Type.SMALL, 4f, GREY)
            line.addView(names, weight())
            line.addView(host.dots { host.open(CatalogEditScreen(host, catalog)) })
            line.setOnClickListener { enter(catalog) }
            column.addView(line, host.size(-1f, 58f))
        }
        if (all.isEmpty()) column.addView(host.label("No catalogs yet. “Add” takes the address of any OPDS catalog.", Type.TEXT), host.size(-1f, 40f))
        list.removeAllViews()
        list.addView(column)
        pager.nextUpdate { pager.show(page, pages) }
    }

    private fun enter(catalog: Catalog) =
        load("Opening ${catalog.name}…", { Opds.open(host, catalog.url, catalog, discover = true) }) {
            Catalogs(host).remember(catalog, it.about)
            show(catalog, it, catalog.name)
        }

    override fun turn(direction: Int) {
        if (page + direction !in 0 until pageCount(Catalogs(host).all().size, ROWS)) return
        page += direction
        host.change(list) { draw() }
    }

    private companion object {
        const val ROWS = 8
    }
}

/** Adds or changes a catalog. */
class CatalogEditScreen(host: MainActivity, private val old: Catalog?, override val tool: Tool? = Tool.CATALOGS) : CatalogPage(host) {
    private lateinit var name: EditText
    private lateinit var url: EditText
    private lateinit var user: EditText
    private lateinit var password: EditText

    override fun quiet() = "The login is only needed if the catalog asks for one."

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header(if (old == null) "Add a catalog" else "Edit catalog", { host.back() }))
        screen.addView(statusLine(), host.size(-1f, SUBTITLE))
        val plain = InputType.TYPE_CLASS_TEXT
        name = host.field(old?.name.orEmpty(), plain or InputType.TYPE_TEXT_FLAG_CAP_WORDS, EditorInfo.IME_ACTION_NEXT)
        url = host.field(old?.url.orEmpty(), plain or InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_NEXT)
        user = host.field(old?.user.orEmpty(), plain or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, EditorInfo.IME_ACTION_NEXT)
        // Shown as typed: hiding each letter after a moment would be an e-ink update every time.
        password = host.field(old?.password.orEmpty(), plain or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, EditorInfo.IME_ACTION_DONE) { save() }
        for ((label, field) in listOf("Name" to name, "Address" to url, "User name" to user, "Password" to password)) {
            val line = host.row()
            line.addView(host.label(label, Type.LABEL), host.size(90f, -2f))
            line.addView(field, weight(1f, host.dp(ACTION)))
            screen.addView(line, host.size(-1f, ACTION).margins(host, top = 9f))
        }
        val actions = host.row()
        actions.addView(host.mainButton("Save") { save() }, host.size(120f, ACTION))
        if (old != null) {
            val remove = host.confirmButton("Remove", "Tap again to remove") {
                Catalogs(host).replace(old, null)
                host.back()
            }
            actions.addView(View(host), weight())
            actions.addView(remove, host.size(170f, ACTION))
        }
        screen.addView(actions, host.size(-1f, ACTION).margins(host, top = 14f).apply { leftMargin = host.dp(90f) })
        if (old == null) name.showKeyboard()
        return screen
    }

    private fun save() {
        val address = Catalogs.address(url.text.toString())
        val server = HttpUrl.parse(address)?.host()
        if (server == null) {
            say(if (address.isEmpty()) "The address is missing." else "This address isn’t complete.")
            return
        }
        val title = name.text.toString().trim().ifEmpty { server }
        // Not trimmed: a password may end in a space.
        Catalogs(host).replace(old, Catalog(title, address, user.text.toString().trim(), password.text.toString()))
        host.back()
    }

    override fun onLeave() {
        super.onLeave()
        if (::name.isInitialized) name.hideKeyboard()
    }
}
