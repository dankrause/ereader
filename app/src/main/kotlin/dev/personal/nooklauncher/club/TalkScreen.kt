package dev.personal.nooklauncher.club

import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.PassageScreen
import dev.personal.nooklauncher.books.Theirs
import dev.personal.nooklauncher.books.Topic
import dev.personal.nooklauncher.books.passageHeight
import dev.personal.nooklauncher.books.passageRow
import dev.personal.nooklauncher.books.passages
import dev.personal.nooklauncher.books.toTalkAbout
import dev.personal.nooklauncher.catalogs.tool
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
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.size

/** What to look through: your copy, what the others wrote in it, how many of you there are, and where you want to stop next. */
class Talked(val title: String, val book: Book, val sets: List<Theirs>, val people: Int, val stop: Spotted?)

/** For a book you read together. */
class TalkScreen(host: MainActivity, private val id: String) : TalkPage(host) {
    override fun find(): Talked? {
        val circle = Together.circles.find(id) ?: return null
        return Talked(circle.book.title, Together.book(circle) ?: return null, Together.sets(circle), circle.people.size, circle.stop?.end)
    }
}

/** For when you sit together: the passages that several marked, that ask something, or that got an answer. */
abstract class TalkPage(host: MainActivity) : Screen(host) {
    protected abstract fun find(): Talked?

    override val tool = Tool.CLUB
    private var tab = 0
    private var page = 0
    private var pages: List<List<ListRow>> = emptyList()
    private lateinit var area: FrameLayout
    private lateinit var pager: PagerBar

    override fun build(): View {
        val all = find()
        val screen = host.page()
        screen.addView(host.header("To talk about", { host.back() }))
        val stop = all?.let { limit(it) }
        screen.addSubtitle("${all?.title.orEmpty()} · " + if (stop == null) "The whole book" else if (stop == 0) "Nothing yet, as you haven’t begun" else "Up to page $stop")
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
    private fun limit(all: Talked): Int? {
        val book = all.book
        val reading = store.reading(book.key)
        if (book.finished || reading.ahead) return null
        val place = reading.place ?: return 0
        val stop = all.stop?.pageOf(place.pages)
        // A stop you haven't reached would tell you what happens until there.
        return if (stop == null || stop > place.page) place.page else stop
    }

    private fun draw() {
        val all = find()
        val column = host.column()
        val some = if (all == null) emptyList() else {
            passages(store.reading(all.book.key), all.sets.filter { !it.hidden }, Club.ids, null).all.toTalkAbout(Topic.values()[tab], limit(all))
        }
        val count = all?.people ?: 0
        pages = some.map { passage ->
            ListRow(passageHeight(host, passage)) {
                val by = if (passage.voices.size > 1) "Marked by ${passage.voices.size} of $count" else null
                passageRow(host, passage, { host.open(PassageScreen(host, all!!.book, passage, null)) }, null, by)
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
