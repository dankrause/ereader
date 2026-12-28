package dev.personal.nooklauncher.wikipedia

import android.view.View
import android.widget.LinearLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.backArrow
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.reader.FindScreen
import dev.personal.nooklauncher.reader.Link
import dev.personal.nooklauncher.reader.OpenBook
import dev.personal.nooklauncher.reader.PagesScreen
import dev.personal.nooklauncher.reader.Place
import dev.personal.nooklauncher.reader.Sheet
import dev.personal.nooklauncher.system.turnOnWifi
import dev.personal.nooklauncher.system.wifiIsOn
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.SwapToggle
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.textPainter
import dev.personal.nooklauncher.ui.weight

/**
 * An article of Wikipedia, read like a book. A link shows the summary of where it leads first; an article opened from there
 * takes the place of this one, with a way back. [from] is the title of the book it was opened from, if there was one.
 */
class ArticleScreen(host: MainActivity, private var article: KeptArticle, private val from: String? = null) : PagesScreen(host) {
    override var open = bookOf(article)
    override val title get() = article.title
    override val tool = Tool.WIKIPEDIA
    override val part = "Section"
    override val hasOwn = false
    private var extras = Articles.extras(host, article.id)
    /** The titles of the articles you followed links from. */
    private val trail = ArrayList<String>()

    init {
        Articles.opened(host, article.id)
    }

    private fun bookOf(article: KeptArticle) =
        OpenBook(host, Articles.text(host, article.id).path, true, Articles.folder(host, article.id)).also { listenToFailures(it) }

    // ---------- keeping the place ----------

    /** Read to its end, it begins again. */
    override fun lastPlace() = Articles.get(host, article.id)?.takeIf { it.page < it.pages }?.let { Place(it.chapter, it.at) } ?: Place(0, 0)

    override fun keep(s: Sheet, leaving: Boolean) = Articles.setPlace(host, article.id, s.number, s.page.start, s.pageNumber, s.pages)

    // ---------- pictures ----------

    override fun build(): View = super.build().also {
        page.missing = if (prefs.wikiPictures) "" else "Tap to get the picture"
        watch()
        // One that came while you looked at the pictures.
        val now = sheet
        if (now != null && now.page.images.any { it.file !in now.pictures && Articles.hasPicture(host, article.id, it.file) }) renew()
    }

    override fun onReturn() {
        super.onReturn()
        watch()
    }

    override fun onLeave() {
        super.onLeave()
        Articles.unwatch(article.id)
    }

    private fun watch() = Articles.watch(host, article.id) { name ->
        val now = sheet ?: return@watch
        val files = now.page.images.map { it.file }
        // Once for all pictures of a page, and not under a panel.
        if (name in files && files.all { it in now.pictures || Articles.hasPicture(host, article.id, it) }) renew()
    }

    private fun renew() {
        val now = sheet ?: return
        val shown = open
        open.renew(now.place) { new -> if (sheet === now && open === shown && isUp && panel == Panel.NONE) arrived(new) }
    }

    // ---------- another article ----------

    override fun openArticle(article: KeptArticle) {
        trail.add(this.article.title)
        change(article)
    }

    private fun change(to: KeptArticle) {
        sheet?.let { keep(it, leaving = true) }
        Articles.unwatch(article.id)
        open.close()
        article = to
        Articles.opened(host, to.id)
        open = bookOf(to)
        extras = Articles.extras(host, to.id)
        startOver()
        host.reopen(this)
    }

    private var isGoingBack = false

    override fun wayBack(): View? {
        val before = trail.lastOrNull()
        if (before == null) return from?.let { host.link("‹ Back to your book") { host.back() } }
        return host.link("‹ Back to ${if (before.length > MOST_TITLE) before.take(MOST_TITLE).trimEnd() + "…" else before}") {
            if (isGoingBack) return@link
            isGoingBack = true
            Articles.open(host, before) { kept, _ ->
                isGoingBack = false
                if (kept != null && host.shows(this) && trail.lastOrNull() == before) {
                    trail.removeAt(trail.size - 1)
                    change(kept)
                }
            }
        }
    }

    // ---------- touch ----------

    /** The link turns black at once, which says that something is on its way. */
    override fun follow(link: Link, x: Float) {
        if (!link.to.startsWith(PageReader.SCHEME)) return beside(x)
        val range = link.start until link.end
        choose(range)
        panel = Panel.WIKIPEDIA
        ask(link.to.removePrefix(PageReader.SCHEME), range, wait = false)
    }

    private fun ask(title: String, range: IntRange, wait: Boolean): Unit = Wikipedia.summary(host, title, wait) { found, problem ->
        if (!host.shows(this) || panel != Panel.WIKIPEDIA || chosen != range) return@summary
        val kept = Articles.find(host, title)?.takeIf { Articles.text(host, it.id).isFile }
        when {
            found.isNotEmpty() -> showSummary(range, found)
            kept != null -> showSummary(range, listOf(Article(kept.title, kept.about, "This article is on your Nook.")))
            else -> showNear(range, LOW) {
                val head = host.row()
                head.addView(host.label(title, Type.BOOK, bold = true), weight())
                head.addView(host.link("Close") { closeOver() }, host.size(-2f, TARGET).margins(host, left = 16f))
                addView(head, host.size(-1f, TARGET))
                val line = host.row()
                line.addView(host.text(problem ?: "Wikipedia has no article with this name.", Type.TEXT, 2), weight())
                if (problem != null && !wifiIsOn(host)) line.addView(wifiButton(title, range), host.size(-2f, TARGET).margins(host, left = 12f))
                line.minimumHeight = host.dp(TARGET)
                addView(line, host.size(-1f, -2f).margins(host, top = 6f))
            }
        }
    }

    private fun wifiButton(title: String, range: IntRange) = host.button("Turn on Wi-Fi") {
        turnOnWifi(host)
        ask(title, range, wait = true)
    }

    override fun tappedOwn(s: Sheet, x: Float, y: Float, near: Int?): Boolean {
        val name = page.pictureAt(x, y)
        if (name == null || !isMiddle(x)) return false
        showPicture(name)
        return true
    }

    private fun showPicture(name: String) = host.open(PictureScreen(host, article, extras.pictures, maxOf(0, extras.pictures.indexOfFirst { it.name == name })))

    // ---------- controls ----------

    override fun choices(range: IntRange) = listOf(host.button("Find in article") { find(passage(range).take(MOST_FIND)) })

    private fun find(words: String) = host.open(FindScreen(host, this, open, title, words, "article"))

    private fun parts(tab: Int) {
        host.open(ArticlePartsScreen(host, this, open, article, extras, tab, sheet ?: return))
    }

    override fun titleStrip(s: Sheet) = strip(true, lower = 8f, upper = STATUS + 4f) {
        val top = host.row()
        top.addView(host.backArrow { host.back() }, host.size(42f, 44f).apply { setMargins(-host.dp(12f), 0, 0, 0) })
        val names = host.column()
        names.addView(host.label(article.title, Type.LARGE, bold = true))
        names.addText(article.about, Type.SMALL, 2f, GREY)
        top.addView(names, weight().margins(host, right = 12f))
        top.addView(SwapToggle(host, Articles.get(host, article.id)?.isSaved == true, host.textPainter("Save", Type.LABEL)) { on -> Articles.setSaved(host, article.id, on) }, host.size(90f, TARGET))
        addView(top, host.size(-1f, 44f))
        addView(links(), host.size(-1f, TARGET))
    }

    private fun links(): LinearLayout {
        val line = host.row()
        val all = listOf<Pair<String, () -> Unit>>(
            "Contents ›" to { parts(0) }, "Facts ›" to { parts(1) }, "Find ›" to { find("") }, "Font and size ›" to { showText() }, "Search Wikipedia ›" to { host.open(WikipediaScreen(host, isInside = true)) }
        )
        all.forEachIndexed { i, (name, action) ->
            if (i > 0) line.addView(View(host), weight())
            line.addView(host.link(name, action), host.size(-2f, TARGET))
        }
        return line
    }

    private companion object {
        const val MOST_TITLE = 20
    }
}
