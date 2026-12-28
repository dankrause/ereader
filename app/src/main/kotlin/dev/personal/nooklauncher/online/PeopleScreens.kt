package dev.personal.nooklauncher.online

import android.text.InputType
import android.view.View
import android.widget.LinearLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.dayText
import dev.personal.nooklauncher.club.ClubFieldScreen
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.pageCount
import dev.personal.nooklauncher.ui.rule
import org.json.JSONObject

private fun InClubPage.leaveButton(host: MainActivity, clubId: String, below: Int = LEAVE) = host.confirmButton("Leave the club", "Tap again to leave") {
    Online.find(clubId)?.let { Online.act("leave", it) }
    // To the first page of the Book club, or to the settings.
    host.back(below)
}.apply { minimumWidth = host.dp(150f) }

/** Settings or people, and the club itself. */
private const val LEAVE = 2

class PeopleScreen(host: MainActivity, clubId: String) : InClubPage(host, clubId) {
    override val title = "People"
    override fun words(club: OnlineClub) = "${club.name} · ${club.members.size} of at most $MOST_MEMBERS"
    private var page = 0
    override fun more(club: OnlineClub) = page

    private class Line(val name: String, val detail: String, val action: String = "", val go: () -> Unit = {})

    override fun LinearLayout.fill(club: OnlineClub) {
        val all = club.members.sortedBy { if (it.id == club.curator) 0 else if (it.id == uid) 1 else 2 }.map { one ->
            val seen = club.places[one.id]?.seen ?: 0
            Line(club.name(one.id), listOf(
                if (one.id == club.curator) "Curator" else "", if (club.offeredTo == one.id) "Was offered the club" else "", "Since ${dayText(one.since).replace("Today", "today")}",
                if (one.id == uid || seen == 0L) "" else "last here ${pastDay(seen, now)}"
            ).filter { it.isNotEmpty() }.joinToString(" · "), if (one.id == uid) "" else "Open ›") { host.open(PersonScreen(host, clubId, one.id)) }
        } + club.invited.map { one ->
            Line(one.name, "Invited, not answered yet", if (club.mayInvite(uid)) "Take it back" else "") { Online.act("uninvite", club) { put("who", one.id) } }
        } + club.banned.map { one -> Line(one.name, "Banned ${pastDay(one.since, now)}", "Open ›") { host.open(PersonScreen(host, clubId, one.id)) } }
        val pages = pageCount(all.size, ROWS)
        page = page.coerceIn(0, pages - 1)
        rows(all.drop(page * ROWS).take(ROWS)) { one ->
            person(one.name, one.detail, 52f) {
                if (one.action.isNotEmpty()) end(host.link(one.action, one.go))
            }
        }
        val links = ArrayList<View>()
        if (club.mayInvite(uid)) links.add(host.link("Invite ›") { host.open(InviteScreen(host, clubId)) })
        links.addAll(turnLink(page, pages) {
            page = it
            redraw()
        })
        links.add(leaveButton(host, clubId))
        bottom(*links.toTypedArray())
    }

    private companion object {
        const val ROWS = 8
    }
}

/** What you can do about somebody in a club, or propose. */
class PersonScreen(host: MainActivity, clubId: String, private val who: String) : InClubPage(host, clubId) {
    override val title get() = club?.names?.get(who) ?: "Somebody"
    override fun more(club: OnlineClub) = Online.waiting(clubId, "propose", "ban", "offer", "unban").size

    override fun LinearLayout.fill(club: OnlineClub) {
        val member = club.members.any { it.id == who }
        val banned = club.banned.any { it.id == who }
        val name = club.names[who] ?: "This person"
        if (!member && !banned) return addText("$name isn’t in the club any more.", Type.TEXT, 14f)
        if (who == club.curator) return addText("$name is the curator, and decides about the books and the settings.", Type.TEXT, 14f, lines = 2)
        fun ask(kind: String, title: String, why: String, button: String, act: JSONObject.() -> Unit = { put("who", who) }) {
            heading(title, 22f)
            addText(why, Type.TEXT, 6f, lines = 3)
            val isOpen = club.proposals.any { it.kind == kind && (kind == "curator" || it.who == who) } || Online.waiting(clubId, "propose").any { it.text("kind") == kind && it.text("who") == who }
            if (isOpen && !club.isMine) grey("There is an open proposal about this.", 10f)
            else buttons(12f, Pair(host.confirmButton(button, "Tap again") {
                if (club.isMine) Online.act(if (kind == "curator") "offer" else kind, club, act) else Online.act("propose", club) { put("kind", kind).put("who", who) }
                host.back()
            }, 190f))
        }
        if (banned) return ask("unban", "Lift the ban", "$name could be invited again, or come back with a code.", if (club.isMine) "Lift the ban" else "Propose this")
        if (club.offeredTo == who) {
            heading("Make $name curator", 22f)
            addText("You offered them the club. You stay the curator until they accept.", Type.TEXT, 6f, lines = 2)
            if (club.isMine) buttons(12f, Pair(host.button("Take the offer back") {
                Online.act("offer", club) { put("who", JSONObject.NULL) }
                host.back()
            }, 190f))
        } else ask("curator", "Make $name curator", if (club.isMine) "They have to accept. Until then you stay the curator." else "They have to accept first, and then the others vote. A curator decides alone.", if (club.isMine) "Offer them the club" else "Propose $name")
        ask("ban", "Ban $name", "They have to leave, and can’t come back unless the ban is lifted." + if (club.isMine) "" else " They can’t vote on this.", if (club.isMine) "Ban $name" else "Propose a ban")
    }
}

/** [below] is how many pages go when you leave the club. */
class ClubSettingsScreen(host: MainActivity, clubId: String, private val below: Int = LEAVE) : InClubPage(host, clubId) {
    override val title = "Club settings"
    override fun words(club: OnlineClub) = club.name + " · " + if (club.isMine) "you are the curator" else kindText(club)
    override fun more(club: OnlineClub) = Online.waiting(clubId, "propose").size

    override fun LinearLayout.fill(club: OnlineClub) {
        if (club.isMine) curator(club) else member(club)
        section("For you alone", 22f)
        choice("Show its book on the home page", if (prefs.clubsHome) "In front of “Up next”" else "Off for all clubs, in Settings, “Home and Library”", Online.isAtHome(clubId), 10f) { Online.setAtHome(clubId, it) }
        bottom(leaveButton(host, clubId, below))
    }

    private fun LinearLayout.member(club: OnlineClub) {
        fun ask(name: String, why: String, kind: String, button: String, more: JSONObject.() -> Unit) {
            val isOpen = club.proposals.any { it.kind == kind } || Online.waiting(clubId, "propose").any { it.text("kind") == kind }
            person(name, if (isOpen) "There is an open proposal about this" else why, 58f) {
                if (!isOpen) end(host.confirmButton(button, "Tap again") { Online.act("propose", club) { put("kind", kind).more() } }, 170f)
            }
        }
        ask(if (club.isSecret) "Votes are secret" else "Votes are public", "Counts for later proposals only", "votes", if (club.isSecret) "Propose public votes" else "Propose secret votes") { put("secret", !club.isSecret) }
        addView(host.rule())
        ask(if (club.hasComments) "Comments are on" else "Comments are off", "Old comments can always be read", "comments", if (club.hasComments) "Propose turning off" else "Propose turning on") { put("on", !club.hasComments) }
        addView(host.rule())
        if (club.isCurated) ask("${club.name(club.curator)} is the curator", "Without one, everybody decides", "round", "Propose Round Table") { }
        else person("Nobody is curator", "A curator decides alone, and has to accept first", 58f) { end(host.button("Choose somebody") { host.open(PeopleScreen(host, clubId)) }, 170f) }
        addView(host.rule())
        addText(if (club.isCurated) "Your proposals are advice. The curator decides." else "In a Round Table club, these need a vote. In a Curated club, the curator changes them at once.", Type.LABEL, 14f, GREY, 3)
    }

    private fun LinearLayout.curator(club: OnlineClub) {
        person("Name", club.name, 54f) { end(host.link("Change ›") { host.open(ClubTitleScreen(host, clubId)) }) }
        addView(host.rule())
        fun set(name: String, value: Boolean) = Online.act("set", club) { put(name, value) }
        pair("Votes", "Counts for later proposals only", "Public", "Secret", club.isSecret, 16f) { set("secret", it) }
        choice("Comments on proposals", "Old ones can still be read", club.hasComments, 18f) { set("comments", it) }
        pair("Who can invite people", "And see the code", "Only me", "Everybody", club.everybodyInvites, 18f) { set("openInvite", it) }
        heading("Who decides", 24f)
        addText("You are the curator. If you leave, or this Nook doesn’t connect for 90 days, the club becomes a Round Table club.", Type.LABEL, 8f, GREY, 3)
        buttons(12f, Pair(host.button("Hand the club on") { host.open(PeopleScreen(host, clubId)) }, 160f), Pair(host.confirmButton("Make it a Round Table club", "Tap again") { Online.act("roundtable", club) }, 200f))
    }
}

class ClubTitleScreen(host: MainActivity, private val clubId: String) : ClubFieldScreen(host, "Name of the club", "Everybody in the club sees it.", "Name", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS) {
    override val start get() = Online.find(clubId)?.name.orEmpty()
    override val action = "Save"

    override fun use(text: String) {
        val club = Online.find(clubId)
        if (club != null && text.isNotEmpty()) Online.act("set", club) { put("name", text) }
        host.back()
    }
}
