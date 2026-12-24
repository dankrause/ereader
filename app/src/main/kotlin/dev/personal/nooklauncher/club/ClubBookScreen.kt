package dev.personal.nooklauncher.club

import android.widget.LinearLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.ofPerson
import dev.personal.nooklauncher.catalogs.Catalog
import dev.personal.nooklauncher.catalogs.Entry
import dev.personal.nooklauncher.catalogs.EntryScreen
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.scriptSection
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.SwapGroup
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.textPainter
import dev.personal.nooklauncher.ui.weight

/** A book of a member. When they have annotations for it, you choose whether these come along; otherwise nothing is asked. */
class ClubBookScreen(host: MainActivity, catalog: Catalog, entry: Entry, private val member: Member, private val offered: Offered?) : EntryScreen(host, catalog, entry) {
    private var take = true

    override val extraHeight = if (offered == null) 0 else EXTRA

    override fun addExtra(page: LinearLayout) {
        if (offered == null) return
        page.addView(host.scriptSection(ofPerson(member.name, "annotations")), host.size(-1f, 36f).margins(host, top = 15f))
        val line = host.row()
        val words = host.column()
        words.addText(offered.text, Type.LABEL, 0f)
        words.addText("They stay apart from yours. You can hide or remove them later.", Type.SMALL, 3f, GREY, 2)
        line.addView(words, weight())
        line.addView(SwapGroup(host, listOf("Leave out", "Take").map { host.textPainter(it) }, listOf(1.4f, 1f), if (take) 1 else 0) { take = it == 1 }, host.size(150f, TARGET).margins(host, left = 20f))
        page.addView(line, host.size(-1f, 48f))
    }

    override fun onGet() {
        if (take && offered != null) Club.take(listOf(Pair(member, offered))) { say(it) }
    }

    private companion object {
        const val EXTRA = 99
    }
}
