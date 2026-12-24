package dev.personal.nooklauncher.club

import android.view.View
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.momentText
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update

/** The service through which friends exchange things without being there at the same time: on or off, and how it goes. */
class MailboxScreen(host: MainActivity) : ClubPage(host) {
    private lateinit var state: TextView

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Online mailbox", { host.back() }))
        screen.addSubtitle("For friends who are not here at the same time")
        if (!Mailbox.exists) {
            screen.addText("This launcher was built without a mailbox.", Type.TEXT, 14f)
            return screen
        }
        screen.choice("Use the online mailbox", "Without it, things only go around while two of you are on the same Wi-Fi", Mailbox.isOn, 18f) { Mailbox.turn(it) }
        state = host.label(stateText(), Type.TEXT).apply { maxLines = 2 }
        screen.addView(state, host.size(-1f, 44f).margins(host, top = 24f))
        screen.addView(host.button("Look now") { Mailbox.look() }, host.size(120f, TARGET).margins(host, top = 6f))
        screen.addText(
            "Annotations, invitations and books wait there until your friends’ Nooks look. That happens by itself while the launcher is on screen, at most every half hour.",
            Type.LABEL, 24f, GREY, 4
        )
        screen.addText("Everything is encrypted on your Nook. Only those you share it with can read it.", Type.LABEL, 10f, GREY, 3)
        screen.heading("Somebody far away", 34f)
        screen.addText("Turn on web access in Settings and open the page on a phone or computer. Under “Nook” you can write an invitation there, to send by mail or chat, or take one you got.", Type.LABEL, 6f, GREY, 4)
        return screen
    }

    private fun stateText() = when {
        !Mailbox.isOn -> "Turned off"
        Mailbox.isLooking -> "Looking…"
        Mailbox.problem.isNotEmpty() -> Mailbox.problem
        Mailbox.looked == 0L -> "Not looked yet"
        else -> "Last looked ${momentText(host, Mailbox.looked)}"
    }

    override fun onClub() {
        if (::state.isInitialized) state.update(stateText())
    }
}
