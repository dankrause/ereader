package dev.personal.nooklauncher.catalogs

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.CoverSize
import dev.personal.nooklauncher.pages.FittedColumn
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.scriptSection
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.pages.textSection
import dev.personal.nooklauncher.system.online
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.SwapFace
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.outline
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight
import java.util.Locale

/** A book in a catalog, laid out like the details of a book you have. */
open class EntryScreen(host: MainActivity, private val catalog: Catalog, private var entry: Entry) : CatalogPage(host) {
    private val coverSize = CoverSize(host.dp(170f), host.dp(260f))
    private var chosen = if (entry.offers.isEmpty()) null else bestOffer(entry)
    private var asked = entry.full == null || (entry.text.isNotEmpty() && entry.offers.isNotEmpty())
    private lateinit var area: FrameLayout
    private lateinit var main: TextView
    private lateinit var second: TextView
    private lateinit var state: TextView

    override val tool = catalog.tool

    /** Something between the details and the texts, and its height in dp. */
    protected open val extraHeight = 0

    protected open fun addExtra(page: LinearLayout) = Unit

    /** You asked for the book. */
    protected open fun onGet() = Unit

    override fun quiet() = catalog.name

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Book details", { host.back() }))
        area = FrameLayout(host)
        screen.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
        draw()
        if (!asked) {
            // The list had only part of what the catalog knows. Asked again next time if you leave before the answer.
            load("Looking for more…", { Opds.open(host, entry.full!!, catalog).entries.firstOrNull() }, {
                asked = true
                // What the list had is enough to get the book, so then this doesn't matter.
                say(if (entry.offers.isEmpty()) Net.describe(it) else quiet())
            }) { full ->
                asked = true
                say(quiet())
                if (full != null && full.isBook) {
                    entry = full
                    if (full.offers.none { it.url == chosen?.url }) chosen = if (full.offers.isEmpty()) null else bestOffer(full)
                    host.change(area) { draw() }
                }
            }
        }
        return screen
    }

    private fun draw() {
        val page = host.column()
        val top = host.row()
        top.gravity = Gravity.TOP
        val cover = ImageView(host)
        val url = entry.cover ?: entry.thumbnail
        cover.setImageBitmap(WebCovers.now(entry, url, coverSize))
        cover.scaleType = ImageView.ScaleType.FIT_START
        top.addView(cover, LinearLayout.LayoutParams(coverSize.width, coverSize.height))
        top.addView(details(), LinearLayout.LayoutParams(0, MATCH, 1f).margins(host, left = 20f))
        page.addView(top, host.size(-1f, 260f).margins(host, top = 6f))
        if (url != null) WebCovers.load(host, listOf(url), coverSize, catalog, { true }) { any ->
            if (any && host.shows(this)) cover.setImageBitmap(WebCovers.now(entry, url, coverSize))
        }
        if (entry.offers.size > 1) versions(page)
        addExtra(page)
        if (entry.note.isNotEmpty()) {
            if (entry.text.isNotEmpty()) host.textSection(page, "About", entry.text, if (extraHeight > 0) 2 else 5, tool)
            host.textSection(page, entry.noteTitle, entry.note, if (extraHeight > 0) 3 else if (entry.text.isEmpty()) 12 else 4, tool)
        } else if (entry.text.isNotEmpty()) {
            // Whole lines that fit above the round button of the toolbar.
            val shown = minOf(entry.offers.size, MAX_VERSIONS)
            val room = if (shown > 1) 234 - 48 - TARGET.toInt() * shown else 234
            host.textSection(page, "About", entry.text, (room - extraHeight) / 19, tool)
        }
        area.removeAllViews()
        area.addView(page)
        showState()
    }

    private fun details(): View {
        val box = FittedColumn(host)
        box.addGiving(entry.title, Type.BOOK, 0f, most = 4, least = 1, rank = 0, bold = true)
        box.addGiving(entry.by, Type.MEDIUM, 7f, most = 2, least = 1, rank = 1)
        box.addGiving(entry.series, Type.LABEL, 5f, most = 2, least = 0, rank = 3)
        box.addGiving(entry.details, Type.SMALL, 5f, most = 1, least = 0, rank = 2, color = GREY)
        box.addGiving(entry.subjects, Type.SMALL, 5f, most = 2, least = 0, rank = 4, color = GREY)
        box.addView(statusLine(2), host.size(-1f, -2f).margins(host, top = 5f))
        box.addView(View(host), LinearLayout.LayoutParams(MATCH, 0, 1f))
        state = host.text("", Type.SMALL, 3)
        box.addView(state, host.size(-1f, -2f).apply { bottomMargin = host.dp(8f) })
        val actions = host.row()
        main = host.mainButton("") { act() }
        second = host.button("") { actSecond() }
        actions.addView(main, weight(1f, host.dp(ACTION)))
        actions.addView(second, weight(1f, host.dp(ACTION)).margins(host, left = 10f))
        box.addView(actions)
        return box
    }

    /** One line for each EPUB; the black square marks the one you get. */
    private fun versions(page: LinearLayout) {
        page.addView(host.scriptSection("Versions"), host.size(-1f, 36f).margins(host, top = 12f))
        val marks = ArrayList<Pair<Offer, SwapFace>>()
        for (offer in entry.offers.take(MAX_VERSIONS)) {
            val line = host.row()
            val box = FrameLayout(host)
            box.background = host.outline(radius = 3f, stroke = 1.5f)
            val mark = SwapFace(host, offer === chosen) { _, _, _, _ -> }
            marks.add(Pair(offer, mark))
            val inset = host.dp(4f)
            box.addView(mark, FrameLayout.LayoutParams(MATCH, MATCH).apply { setMargins(inset, inset, inset, inset) })
            line.addView(box, host.size(18f, 18f))
            val text = listOf(offer.title.ifEmpty { "EPUB" }, sizeText(offer.size)).filter { it.isNotEmpty() }.joinToString(" · ")
            line.addView(host.label(text, Type.TEXT), weight().margins(host, left = 10f))
            line.setOnClickListener {
                chosen = offer
                marks.forEach { (other, face) -> face.set(other === offer) }
            }
            page.addView(line, host.size(-1f, TARGET))
        }
    }

    private fun sizeText(bytes: Long) = when {
        bytes <= 0 -> ""
        bytes < 1_000_000 -> "${maxOf(1, bytes / 1000)} KB"
        else -> "%.1f MB".format(Locale.US, bytes / 1_000_000.0)
    }

    private fun mine(): Book? {
        val download = downloads.of(entry)
        return if (download != null) bookFor(download, store.books) else Owned(store.books).find(entry)
    }

    private fun showState() {
        val download = downloads.of(entry)
        val book = mine()
        second.visibility = View.INVISIBLE
        main.visibility = if (entry.offers.isEmpty()) View.INVISIBLE else View.VISIBLE
        when {
            entry.offers.isEmpty() -> state.update(
                if (entry.others == listOf(Opds.NOT_FREE)) "This catalog has no free file of this book."
                else "This catalog has no EPUB of this book, only ${entry.others.joinToString(", ")}."
            )
            download != null && download.running -> {
                state.update(if (!online(host)) Downloads.WAITING else if (download.percent < 0) "Waiting to download…" else "Downloading, ${download.percent}%")
                main.visibility = View.INVISIBLE
                second.update("Cancel")
                second.visibility = View.VISIBLE
            }
            download?.path != null -> {
                state.update(if (download.already) "Already in your library." else "Saved in My Files.")
                main.update("Read")
                main.visibility = if (book == null) View.INVISIBLE else View.VISIBLE
            }
            download?.error != null -> {
                state.update(download.error!!)
                main.update("Try again")
            }
            book != null -> {
                state.update("Already in your library.")
                main.update("Read")
                second.update("Get again")
                second.visibility = View.VISIBLE
            }
            else -> {
                state.update("")
                main.update("Get")
            }
        }
    }

    private fun act() {
        val book = mine()
        if (book != null) host.read(book) else get()
    }

    private fun actSecond() {
        val download = downloads.of(entry)
        if (download != null && download.running) downloads.cancel(download) else get()
    }

    private fun get() {
        chosen?.let { downloads.start(entry, it, catalog) }
        onGet()
    }

    override fun onBooks() = showState()

    override fun onDownloads() = showState()

    private companion object {
        const val MAX_VERSIONS = 4
    }
}
