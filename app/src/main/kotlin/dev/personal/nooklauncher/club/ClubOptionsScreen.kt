package dev.personal.nooklauncher.club

import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.momentText
import dev.personal.nooklauncher.online.AccountScreen
import dev.personal.nooklauncher.online.ClubSettingsScreen
import dev.personal.nooklauncher.online.FriendScreen
import dev.personal.nooklauncher.online.Online
import dev.personal.nooklauncher.online.SignInScreen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.settings.SettingsPage
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.OnOff
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.pageCount
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.update

/** Everything to choose about the Book club, and the way to the settings of each club and friend. */
class ClubOptionsScreen(host: MainActivity, tool: Tool? = Tool.SETTINGS) : SettingsPage(host, tool) {
    private var page = 0
    private var mail: TextView? = null
    private lateinit var list: FrameLayout
    private lateinit var pager: PagerBar
    private var shown = ""

    private class Row(val name: String, val detail: String, val open: () -> Unit)

    override fun build(): View {
        val screen = titled("Book club")
        screen.place("Name of this Nook", Club.name, ROW, "Change ›", Type.MEDIUM) { host.open(ClubNameScreen(host)) }
        screen.addView(host.rule())
        if (Online.exists) {
            if (Online.isIn) screen.place("Account", "${Online.account.email} · name, password, codes, blocked people", ROW, "Open ›", Type.MEDIUM) { host.open(AccountScreen(host)) }
            else screen.place("Account", "For clubs with friends anywhere", ROW, "Sign in ›", Type.MEDIUM) { host.open(SignInScreen(host)) }
            screen.addView(host.rule())
        }
        screen.line("Look for Nooks nearby", "On the same Wi-Fi. Others can notice yours too.", OnOff(host, Club.looks) { Club.looks = it })
        if (Online.exists) screen.line("Exchange with clubs online", "When Wi-Fi is on, also while you read.", OnOff(host, Online.isOn) { Online.isOn = it })
        mail = if (!Mailbox.exists) null else screen.line("Use the online mailbox", mailText(), OnOff(host, Mailbox.isOn) {
            Mailbox.turn(it)
            mail?.update(mailText())
        })
        screen.line("A new friend may see", "You can change it for each friend.", group(listOf("Nothing", "Books", "Notes too"), prefs.friendSees, listOf(1f, 1f, 1f)) { prefs.friendSees = it }, 220f)
        screen.section("Your clubs and friends", 24f)
        list = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        screen.addPages(list, pager)
        draw()
        return screen
    }

    private fun mailText() = when {
        !Mailbox.isOn -> "Off: things only go around on the same Wi-Fi."
        Mailbox.problem.isNotEmpty() -> Mailbox.problem
        else -> "For friends who are not here at the same time. " + if (Mailbox.looked == 0L) "Not looked yet." else "Last looked ${momentText(host, Mailbox.looked)}."
    }

    private fun rows(): List<Row> {
        val clubs = Online.clubs.map { club ->
            Row(club.name, "Club · " + if (club.curator == Online.uid) "you are the curator" else if (club.isCurated) "Curated" else "Round Table") { host.open(ClubSettingsScreen(host, club.id, 1)) }
        }
        val members = Club.members.all.map { member ->
            Row(member.person, "Friend · sees " + if (member.books && member.notes) "your books and annotations" else if (member.books) "your books" else if (member.notes) "your annotations" else "nothing of yours") {
                host.open(MemberScreen(host, member.id))
            }
        }
        val known = Club.members.all.map { it.email }
        val far = Online.me?.friends.orEmpty().filter { it.email !in known }.map { friend -> Row(friend.name, "Friend · ${friend.email}") { host.open(FriendScreen(host, friend.id)) } }
        return clubs + members + far
    }

    private fun state() = rows().joinToString("|") { it.name + it.detail } + page

    private fun draw() {
        shown = state()
        val all = rows()
        val pages = pageCount(all.size, ROWS)
        page = page.coerceIn(0, pages - 1)
        val column: LinearLayout = host.column()
        all.drop(page * ROWS).take(ROWS).forEachIndexed { i, row ->
            if (i > 0) column.addView(host.rule())
            column.place(row.name, row.detail, ROW, "Settings ›", Type.MEDIUM, row.open)
        }
        if (all.isEmpty()) column.note("Nobody yet. The Book club page is where you begin.").setTextColor(GREY)
        list.removeAllViews()
        list.addView(column)
        pager.nextUpdate { pager.show(page, pages) }
    }

    override fun turn(direction: Int) {
        if (page + direction !in 0 until pageCount(rows().size, ROWS)) return
        page += direction
        host.change(list) { draw() }
    }

    override fun onClub() {
        if (!::list.isInitialized) return
        mail?.update(mailText())
        if (state() != shown) host.change(list) { draw() }
    }

    private companion object {
        const val ROW = 44f
        const val ROWS = 4
    }
}
