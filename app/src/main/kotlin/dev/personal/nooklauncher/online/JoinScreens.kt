package dev.personal.nooklauncher.online

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.paintTick
import dev.personal.nooklauncher.catalogs.Entry
import dev.personal.nooklauncher.club.ClubFieldScreen
import dev.personal.nooklauncher.club.invitesText
import dev.personal.nooklauncher.club.namesText
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.field
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.SwapToggle
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.outline
import dev.personal.nooklauncher.ui.pageCount
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight
import org.json.JSONObject

/** As the service has it. */
const val MOST_MEMBERS = 25

class NewClubScreen(host: MainActivity) : FormPage(host) {
    private var curated = false
    private var secret = true
    private var comments = true
    private var name = ""
    private var busy = false

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("New club", { host.back() }))
        screen.addSubtitle("You can change all of this later")
        lateinit var field: EditText
        val go = {
            name = field.text.toString().trim()
            hideKeys()
            if (name.isEmpty()) status.update("Give the club a name first.") else create()
        }
        field = screen.field("Name", name, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS, 9f, isLast = true) { hideKeys() }
        screen.heading("Who decides?", 20f)
        val words = host.label(decides(), Type.LABEL, color = GREY).apply { maxLines = 2 }
        screen.options(listOf("Round Table club", "Curated club"), if (curated) 1 else 0, 300f, 10f) {
            curated = it == 1
            words.update(decides())
        }
        screen.addView(words, host.size(-1f, 36f).margins(host, top = 8f))
        screen.heading("Proposals", 14f)
        screen.pair("Votes", "Secret: only the result is shown, and the votes are deleted afterwards.", "Public", "Secret", secret, 10f) { secret = it }
        screen.choice("Comments on proposals", "A short list below each one", comments, 16f) { comments = it }
        screen.buttons(26f, Pair(host.mainButton("Create the club", go), 170f))
        screen.status(12f)
        return screen
    }

    private fun decides() = if (curated) "You decide. Others can suggest things, and you see how many agree." else "Everybody proposes and votes. What wins, happens."

    private fun create() {
        if (busy) return
        busy = true
        status.update("One moment…")
        Online.ask("new", { put("name", name).put("curated", curated).put("secret", secret).put("comments", comments) }) { id, why ->
            busy = false
            if (!host.shows(this)) return@ask
            if (id == null) return@ask status.update(why)
            host.back()
            host.open(OnlineClubScreen(host, id as String))
            host.open(InviteScreen(host, id))
        }
    }
}

/** Friends to tick, and a code for everybody else. */
class InviteScreen(host: MainActivity, clubId: String) : InClubPage(host, clubId) {
    override val title = "Invite people"
    private val chosen = LinkedHashSet<String>()
    private var page = 0
    private var busy = false
    private var problem = ""

    override fun words(club: OnlineClub) = "${club.name} · ${club.members.size} of at most $MOST_MEMBERS people"
    override fun more(club: OnlineClub) = listOf(Online.me?.friends?.map { it.id + it.name }, Online.waiting(clubId, "invite").size, page, busy, problem)

    override fun LinearLayout.fill(club: OnlineClub) {
        if (!club.mayInvite(uid)) return addText("Only the curator can invite people to this club.", Type.TEXT, 14f, lines = 2)
        val friends = Online.me?.friends.orEmpty()
        val pages = pageCount(friends.size, ROWS)
        page = page.coerceIn(0, pages - 1)
        section("Friends", 6f, *turnLink(page, pages) {
            page = it
            redraw()
        })
        if (friends.isEmpty()) addText("Nobody yet. You can add friends on the Book club page.", Type.TEXT, 8f, GREY, 2)
        val waits = Online.waiting(clubId, "invite").map { it.text("who") }
        lateinit var go: TextView
        rows(friends.drop(page * ROWS).take(ROWS)) { one ->
            val why = when {
                club.members.any { it.id == one.id } -> "In the club already"
                club.banned.any { it.id == one.id } -> "Banned"
                club.invited.any { it.id == one.id } || one.id in waits -> "Invited, not answered yet"
                else -> ""
            }
            person(one.name, why.ifEmpty { one.email }, ROW) {
                if (why.isNotEmpty()) return@person
                val tick = SwapToggle(host, one.id in chosen, ::paintTick) {
                    if (it) chosen.add(one.id) else chosen.remove(one.id)
                    go.update(invitesText(chosen.size))
                }
                addView(tick, host.size(28f, 28f).margins(host, left = 14f))
                setOnClickListener { tick.performClick() }
            }
        }
        go = host.mainButton(invitesText(chosen.size)) {
            val club = this@InviteScreen.club
            if (club == null || chosen.isEmpty()) return@mainButton
            for (who in chosen) Online.act("invite", club) { put("who", who) }
            chosen.clear()
            host.back()
        }
        if (friends.isNotEmpty()) buttons(12f, Pair(go, 170f))
        section("Or with a code", 24f)
        if (club.code.isEmpty()) {
            addText("For people who aren’t your friends yet. They type it under “Enter a code”.", Type.TEXT, 10f, lines = 2)
            buttons(14f, Pair(host.button("Make a code") { code(true) }, 150f))
        } else {
            val line = host.row()
            line.addView(host.label(club.code, Type.BOOK, bold = true).apply {
                gravity = Gravity.CENTER
                background = host.outline()
            }, host.size(190f, 52f))
            line.addView(host.text("For people who aren’t your friends yet. They type it under “Enter a code”. It works until you change it.", Type.LABEL, 3), weight().margins(host, left = 18f))
            addView(line, host.size(-1f, 56f).margins(host, top = 10f))
            buttons(14f, Pair(host.button("Make a new code") { code(true) }, 150f), Pair(host.button("Turn the code off") { code(false) }, 150f))
            grey("With a new code, the old one stops working.", 10f)
        }
        addText(if (busy) "One moment…" else problem, Type.LABEL, 10f, lines = 2)
    }

    /** The service makes it up, so this can't wait. */
    private fun code(on: Boolean) {
        if (busy) return
        busy = true
        problem = ""
        Online.ask("code", { put("club", clubId).put("on", on) }) { _, why ->
            busy = false
            problem = why
            if (host.shows(this)) look()
        }
        look()
    }

    private companion object {
        const val ROWS = 5
        const val ROW = 48f
    }
}

class CodeScreen(host: MainActivity) :
    ClubFieldScreen(host, "Enter a code", "Somebody in the club can tell you the code. Capitals and spaces don’t matter.", "Invite code", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) {
    override val start = ""
    override val action = "Look"
    private var busy = false

    override fun use(text: String) {
        if (busy || text.isEmpty()) return
        busy = true
        say("Looking…")
        Online.ask("look", { put("code", text) }) { found, why ->
            busy = false
            if (!host.shows(this)) return@ask
            if (found !is JSONObject) return@ask say(why.ifEmpty { "There is no club with this code." })
            host.back()
            host.open(ClubInviteScreen(host, ClubInvite(found), text))
        }
    }
}

/** What to know before you join: from a friend, or found with a [code]. */
class ClubInviteScreen(host: MainActivity, private val invite: ClubInvite, private val code: String = "") : OnlinePage(host) {
    private lateinit var status: TextView
    private var busy = false

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header(invite.name, { host.back() }))
        val by = invite.by.ifEmpty { "Somebody" }
        screen.addSubtitle(if (code.isEmpty()) "$by invites you" else "Found with the code ${code.uppercase()}")
        screen.heading(if (invite.curator.isEmpty()) "Round Table club" else "Curated club", 14f)
        screen.grey(if (invite.curator.isEmpty()) "Everybody proposes and votes. What wins, happens." else "${invite.curator} chooses the books. You can propose things and vote, as advice.", 5f)
        screen.section("Reading now", 20f)
        val book = invite.book
        if (book == null) screen.addText("No book at the moment", Type.TEXT, 8f) else {
            val title = book.text("title")
            val authors = book.text("authors")
            val line = host.row()
            line.addView(coverOf(invite.club, book.getString("id"), Entry(title, listOf(authors)), null, box(52f, 76f), code))
            val names = host.column()
            names.addView(host.text(title, Type.ROW, 2, bold = true))
            names.addText(authors, Type.LABEL, 3f)
            if (invite.goal != null) names.grey(goalText(invite.goal), 4f)
            line.addView(names, weight().margins(host, left = 16f))
            screen.addView(line, host.size(-1f, 78f).margins(host, top = 8f))
        }
        screen.section("People", 16f)
        screen.addText(namesText(invite.people.map { if (it == invite.curator) "$it (curator)" else it }, 12), Type.TEXT, 8f, lines = 3)
        screen.addText("When you join, they see your name and your progress. You choose for each book whether to share your annotations.", Type.LABEL, 22f, GREY, 3)
        val more = if (code.isNotEmpty() || invite.from.isEmpty()) emptyArray() else arrayOf<Pair<View, Float>>(Pair(host.confirmButton("Block $by", "Sure?") {
            Online.act("block") { put("who", invite.from) }
            host.back()
        }, 130f))
        screen.buttons(22f, Pair(host.mainButton("Join") { join() }, 110f), Pair(host.button("No, thanks") {
            if (code.isEmpty()) Online.act("reply") { put("club", invite.club).put("yes", false) }
            host.back()
        }, 110f), *more)
        status = host.label("", Type.LABEL).apply { maxLines = 2 }
        screen.addView(status, host.size(-1f, 36f).margins(host, top = 14f))
        return screen
    }

    private fun join() {
        if (busy) return
        busy = true
        status.update("One moment…")
        Online.ask(if (code.isEmpty()) "reply" else "join", { if (code.isEmpty()) put("club", invite.club).put("yes", true) else put("code", code) }) { id, why ->
            busy = false
            if (!host.shows(this)) return@ask
            if (id == null) return@ask status.update(why)
            host.back()
            host.open(OnlineClubScreen(host, invite.club))
        }
    }
}
