package dev.personal.nooklauncher.books

import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.pages.ListRow
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.intoPages
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.size

/** The passages marked in a book: yours, and those of book club members. */
class HighlightsScreen(host: MainActivity, private val book: Book) : Screen(host) {
    private var page = 0
    private var pages: List<List<ListRow>> = emptyList()
    private lateinit var area: FrameLayout
    private lateinit var pager: PagerBar
    private val list = PassageList(host, book, { store.reading(book.key).place.let { Reached(it?.chapter ?: 0, it?.at ?: 0) } }, null) {
        page = 0
        host.change(area) { draw() }
    }

    override val tool = Tool.LIBRARY

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Annotations", { host.back() }))
        screen.addSubtitle("${book.title} · ${book.authors}")
        area = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        screen.addPages(area, pager)
        draw()
        return screen
    }

    private fun draw() {
        val top = list.top()
        pages = list.rows().intoPages(if (top == null) ROOM else ROOM - PassageList.TOP)
        page = page.coerceIn(0, maxOf(0, pages.size - 1))
        val column = host.column()
        top?.let { column.addView(it, host.size(-1f, PassageList.TOP)) }
        if (pages.isEmpty()) column.addText("Nothing marked in this book.", Type.TEXT, 14f, lines = 3)
        pages.getOrNull(page)?.forEach { column.addView(it.view(), LinearLayout.LayoutParams(MATCH, -2)) }
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        pager.nextUpdate { pager.show(page, maxOf(1, pages.size)) }
    }

    override fun turn(direction: Int) {
        if (page + direction !in pages.indices) return
        page += direction
        host.change(area) { draw() }
    }

    private companion object {
        /** The list, in dp. */
        const val ROOM = 500f
    }
}
