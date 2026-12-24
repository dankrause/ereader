package dev.personal.nooklauncher.club

import android.view.View
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight

/** Annotations several members have for a book of yours, to take one by one or all at once. */
class OffersScreen(host: MainActivity, private val path: String) : Screen(host) {
    override val tool = Tool.LIBRARY
    private var shown: List<String>? = null
    private lateinit var status: TextView

    private fun book(): Book? = store.books.firstOrNull { it.path == path }

    private fun offers() = book()?.let { Club.offers(it) }.orEmpty()

    override fun build(): View {
        val offers = offers()
        shown = offers.map { it.first.id }
        val screen = host.page()
        val all = if (offers.size > 1) arrayOf<View>(host.link("Get all ${offers.size}") { take(offers) }) else emptyArray()
        screen.addView(host.header("From the club", { host.back() }, *all))
        screen.addSubtitle(book()?.let { "${it.title} · ${it.authors}" } ?: "This book is no longer on the Nook.")
        offers.take(MOST).forEachIndexed { i, one ->
            if (i > 0) screen.addView(host.rule())
            val line = host.row()
            val names = host.column()
            names.addView(host.label(one.first.person, Type.ROW, bold = true))
            names.addText(one.second.text, Type.SMALL, 3f, GREY)
            line.addView(names, weight())
            line.addView(host.button("Get") { take(listOf(one)) }, host.size(80f, TARGET))
            screen.addView(line, host.size(-1f, ROW))
        }
        status = host.label(if (offers.isEmpty()) "You have them all." else "They stay apart from yours, and you can hide or remove them.", Type.SMALL, color = GREY)
        screen.addView(status, host.size(-1f, ROW))
        return screen
    }

    private fun take(some: List<Pair<Member, Offered>>) {
        status.update("Getting them…")
        Club.take(some) { if (host.shows(this)) status.update(it) }
    }

    override fun onBooks() = onClub()

    override fun onClub() {
        if (shown != offers().map { it.first.id }) host.reopen(this)
    }

    private companion object {
        const val ROW = 56f
        /** The others follow once some of these are taken. */
        const val MOST = 9
    }
}
