package dev.personal.nooklauncher.club

import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.PassageScreen
import dev.personal.nooklauncher.books.passages
import dev.personal.nooklauncher.books.passageHeight
import dev.personal.nooklauncher.books.passageRow
import dev.personal.nooklauncher.books.toTalkAbout
import dev.personal.nooklauncher.books.Topic
import dev.personal.nooklauncher.pages.ListRow
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.intoPages
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Tabs
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.size

/** For when you sit together: the passages that several marked, that ask something, or that got an answer. */
class TalkScreen(host: MainActivity, private val id: String) : Screen(host) {
    override val tool = Tool.CLUB
    private var tab = 0
    private var page = 0
    private var pages: List<List<ListRow>> = emptyList()
    private lateinit var area: FrameLayout
    private lateinit var pager: PagerBar

    override fun build(): View {
        val circle = Together.circles.find(id)
        val screen = host.page()
        screen.addView(host.header("To talk about", { host.back() }))
        val stop = circle?.let { limit(it) }
        screen.addSubtitle("${circle?.book?.title.orEmpty()} · " + if (stop == null) "The whole book" else if (stop == 0) "Nothing yet, as you haven’t begun" else "Up to page $stop")
        screen.addView(Tabs(host, listOf("Marked by most", "Questions", "Answered"), tab) {
            tab = it
            page = 0
            host.change(area) { draw() }
        }, host.size(-1f, TARGET))
        area = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        screen.addPages(area, pager)
        draw()
        return screen
    }

    /** The next stop, or how far you are. After the last page everything counts. */
    private fun limit(circle: Circle): Int? {
        val book = Together.book(circle) ?: return null
        val reading = store.reading(book.key)
        if (book.finished || reading.ahead) return null
        val place = reading.place ?: return 0
        val stop = circle.stop?.end?.pageOf(place.pages)
        // A stop you haven't reached would tell you what happens until there.
        return if (stop == null || stop > place.page) place.page else stop
    }

    private fun draw() {
        val circle = Together.circles.find(id)
        val book = circle?.let { Together.book(it) }
        val column = host.column()
        val some = if (book == null) emptyList() else {
            val people = Together.sets(circle).filter { !it.hidden }
            passages(store.reading(book.key), people, Club.ids, null).all.toTalkAbout(Topic.values()[tab], limit(circle))
        }
        val count = circle?.people?.size ?: 0
        pages = some.map { passage ->
            ListRow(passageHeight(host, passage)) {
                val by = if (passage.voices.size > 1) "Marked by ${passage.voices.size} of $count" else null
                passageRow(host, passage, { host.open(PassageScreen(host, book!!, passage, null)) }, null, by)
            }
        }.intoPages(ROOM)
        page = page.coerceIn(0, maxOf(0, pages.size - 1))
        if (pages.isEmpty()) column.addText(
            listOf("No passage has been marked by two of you yet.", "Nobody has asked anything yet. A note with a question mark appears here.", "No note has an answer yet.")[tab], Type.TEXT, 14f, GREY, 2
        )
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
        const val ROOM = 480f
    }
}
