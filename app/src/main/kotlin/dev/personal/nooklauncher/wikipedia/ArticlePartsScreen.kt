package dev.personal.nooklauncher.wikipedia

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.pages.ListRow
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.intoPages
import dev.personal.nooklauncher.pages.lineCount
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.reader.CONTENTS_ROW
import dev.personal.nooklauncher.reader.ContentsLine
import dev.personal.nooklauncher.reader.OpenBook
import dev.personal.nooklauncher.reader.PagesScreen
import dev.personal.nooklauncher.reader.Sheet
import dev.personal.nooklauncher.reader.contentsRows
import dev.personal.nooklauncher.reader.currentLine
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.PAGE
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Tabs
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight

/** What an article has beside its text: its contents, the facts from the box at its side, and its pictures. */
class ArticlePartsScreen(
    host: MainActivity, private val reader: PagesScreen, private val open: OpenBook, private val article: KeptArticle, private val extras: ArticleExtras, private var tab: Int, private val here: Sheet
) : Screen(host) {
    override val tool = Tool.WIKIPEDIA
    private var contents: List<ContentsLine>? = null
    private var page = -1
    private var pages: List<List<ListRow>> = emptyList()
    private lateinit var area: FrameLayout
    private lateinit var pager: PagerBar

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header(article.title, { host.back() }))
        screen.addView(Tabs(host, listOf("Contents", "Facts", "Pictures"), tab) {
            if (it != tab) {
                tab = it
                page = -1
                load()
                host.change(area) { draw() }
            }
        }, host.size(-1f, TARGET).margins(host, top = 4f))
        area = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        screen.addPages(area, pager)
        load()
        draw()
        return screen
    }

    private fun load() {
        if (tab == 0 && contents == null) open.contents {
            contents = it
            if (tab == 0 && host.shows(this)) host.change(area) { draw() }
        }
    }

    override fun onLeave() = open.rest()

    override fun onReturn() = load()

    // ---------- rows ----------

    private fun rows(): List<ListRow>? = when (tab) {
        0 -> contents?.let { all -> contentsRows(host, all, here) { reader.goTo(it) } }
        1 -> extras.facts.map { fact(it) }
        else -> extras.pictures.map { picture(it.name, it.caption) }
    }

    private fun fact(fact: Fact): ListRow {
        if (fact.picture != null) return picture(fact.picture, fact.value)
        if (fact.value.isEmpty()) return ListRow(HEADING) {
            val box = host.column()
            box.addView(host.label(fact.name, Type.MEDIUM, bold = true).apply { gravity = Gravity.BOTTOM }, host.size(-1f, HEADING - 7f))
            box.addView(host.rule(), host.size(-1f, 1f).margins(host, top = 5f))
            box
        }
        val whole = host.resources.displayMetrics.widthPixels - 2 * host.dp(PAGE)
        val width = if (fact.name.isEmpty()) whole else whole - host.dp(NAME + GAP)
        val lines = maxOf(host.lineCount(fact.value, Type.TEXT, width).coerceAtMost(MOST_LINES), if (fact.name.isEmpty()) 1 else host.lineCount(fact.name, Type.TEXT, host.dp(NAME)).coerceAtMost(NAME_LINES))
        val height = lines * LINE + AROUND
        return ListRow(height) {
            val box = host.column()
            val row = host.row()
            row.gravity = Gravity.TOP
            if (fact.name.isNotEmpty()) row.addView(host.text(fact.name, Type.TEXT, NAME_LINES, color = GREY), host.size(NAME, -2f))
            row.addView(host.text(fact.value, Type.TEXT, MOST_LINES), weight().margins(host, left = if (fact.name.isEmpty()) 0f else GAP))
            box.addView(row, host.size(-1f, height - 1f - TOP).margins(host, top = TOP))
            box.addView(host.rule())
            box
        }
    }

    private fun picture(name: String, caption: String) = ListRow(PICTURE) {
        val box = host.column()
        val row = host.row()
        val view = ImageView(host).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        row.addView(view, host.size(PICTURE_WIDTH, PICTURE - 15f))
        row.addView(host.text(caption, Type.TEXT, 5), weight().margins(host, left = 16f))
        box.addView(row, host.size(-1f, PICTURE - 1f))
        box.addView(host.rule())
        box.setOnClickListener { host.open(PictureScreen(host, article, extras.pictures, maxOf(0, extras.pictures.indexOfFirst { it.name == name }))) }
        views.add(Pair(name, view))
        box
    }

    // ---------- the list ----------

    /** Those of the page in view. They are decoded before it is drawn, so that it comes in one e-ink update. */
    private val views = ArrayList<Pair<String, ImageView>>()

    private fun draw() {
        val rows = rows()
        pages = rows.orEmpty().intoPages(ROOM)
        // The contents open where you are.
        if (page < 0) page = if (tab == 0) contents?.let { maxOf(0, currentLine(it, here)) / (ROOM / CONTENTS_ROW).toInt() } ?: -1 else 0
        if (rows != null) page = page.coerceIn(0, maxOf(0, pages.size - 1))
        val column = host.column()
        if (rows == null) column.addText("Looking through the article…", Type.TEXT, 14f)
        else if (rows.isEmpty()) column.addText(if (tab == 1) "This article has no box with facts." else "This article has no pictures.", Type.TEXT, 14f)
        views.clear()
        pages.getOrNull(page)?.forEach { column.addView(it.view(), LinearLayout.LayoutParams(MATCH, -2)) }
        val waiting = ArrayList(views)
        var left = waiting.size
        fun show() {
            area.removeAllViews()
            area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        if (left == 0) show() else area.removeAllViews()
        for ((name, view) in waiting) Articles.picture(host, article.id, name, host.dp(PICTURE_WIDTH)) { found ->
            view.setImageBitmap(found)
            if (--left == 0 && views == waiting) show()
        }
        pager.nextUpdate { pager.show(maxOf(0, page), maxOf(1, pages.size)) }
    }

    override fun turn(direction: Int) {
        if (page + direction !in pages.indices) return
        page += direction
        host.change(area) { draw() }
    }

    private companion object {
        // In dp.
        const val ROOM = 484f
        const val LINE = 17.5f
        const val AROUND = 15f
        const val TOP = 7f
        const val HEADING = 44f
        const val NAME = 140f
        const val GAP = 14f
        const val PICTURE = 120f
        const val PICTURE_WIDTH = 150f
        const val NAME_LINES = 3
        const val MOST_LINES = 24
    }
}

/** One picture of an article as large as it fits, with who made it. */
class PictureScreen(host: MainActivity, private val article: KeptArticle, private val pictures: List<KeptPicture>, private var number: Int) : Screen(host) {
    override val tool = Tool.WIKIPEDIA
    private lateinit var area: LinearLayout
    private lateinit var pager: PagerBar

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header(article.title, { host.back() }))
        area = host.column()
        pager = PagerBar(host, "Picture") { turn(it) }
        screen.addPages(area, pager, top = 8f)
        fetch { draw(it) }
        watch()
        return screen
    }

    private fun fetch(then: (android.graphics.Bitmap?) -> Unit) {
        val wanted = number
        val name = pictures.getOrNull(number)?.name ?: return then(null)
        Articles.picture(host, article.id, name, host.resources.displayMetrics.widthPixels) { if (wanted == number && host.shows(this)) then(it) }
    }

    /** The one in view may still be on its way. */
    private fun watch() = Articles.watch(host, article.id, isAsked = true) { if (it == pictures.getOrNull(number)?.name) fetch { found -> host.change(area) { draw(found) } } }

    override fun onReturn() = watch()

    override fun onLeave() = Articles.unwatch(article.id)

    private fun draw(found: android.graphics.Bitmap?) {
        val picture = pictures.getOrNull(number) ?: return
        area.removeAllViews()
        if (found == null) area.addView(host.label("This picture isn’t on the Nook yet.", Type.TEXT, color = GREY).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        else area.addView(ImageView(host).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(found)
        }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        area.addText(picture.caption, Type.MEDIUM, 12f, lines = 5)
        area.addText(listOf(picture.credit, picture.license).filter { it.isNotEmpty() }.joinToString(" · "), Type.SMALL, 6f, GREY, 2)
        area.addView(View(host), host.size(-1f, 10f))
        pager.nextUpdate { pager.show(number, pictures.size) }
    }

    override fun turn(direction: Int) {
        if (number + direction !in pictures.indices) return
        number += direction
        fetch { host.change(area) { draw(it) } }
    }
}
