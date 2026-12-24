package dev.personal.nooklauncher.online

import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.personOf
import dev.personal.nooklauncher.club.Club
import dev.personal.nooklauncher.club.ClubFieldScreen
import dev.personal.nooklauncher.club.NearbyPage
import dev.personal.nooklauncher.club.namesText
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.field
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.hideKeyboard
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight

private const val EMAIL = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
private const val PASSWORD = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
private const val CODE = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
private const val NAME = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS

/** A page with fields to fill in, all in the upper half, as the keyboard covers the rest. */
abstract class FormPage(host: MainActivity) : OnlinePage(host) {
    private val fields = ArrayList<EditText>()
    protected lateinit var status: TextView
        private set
    private var busy = false

    protected fun LinearLayout.field(name: String, value: String, type: Int, top: Float = 10f, isLast: Boolean = false, go: () -> Unit = {}): EditText {
        val line = host.row()
        val field = host.field(value, type, if (isLast) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT, if (isLast) go else null)
        line.addView(host.label(name, Type.LABEL), host.size(90f, -2f))
        line.addView(field, weight(1f, host.dp(ACTION)))
        addView(line, host.size(-1f, ACTION).margins(host, top = top))
        fields.add(field)
        return field
    }

    /** Two lines that say how it goes. */
    protected fun LinearLayout.status(top: Float, text: String = "") {
        status = host.label(text, Type.LABEL).apply { maxLines = 2 }
        addView(status, host.size(-1f, 36f).margins(host, top = top))
    }

    protected fun EditText.words() = text.toString().trim()

    /** Something that needs the service. Only one at a time. */
    protected fun work(what: String, task: Account.() -> Unit, done: () -> Unit) {
        if (busy) return
        busy = true
        status.update(what)
        Online.signIn(task) { why ->
            busy = false
            if (!host.shows(this)) return@signIn
            if (why.isEmpty()) done() else status.update(why)
        }
    }

    protected fun hideKeys() = fields.lastOrNull()?.hideKeyboard()

    override fun onLeave() {
        hideKeys()
    }
}

class SignInScreen(host: MainActivity, private var isNew: Boolean = true, private val email: String = "", private val code: String = "") : FormPage(host) {
    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Sign in", { host.back() }))
        screen.addSubtitle("For clubs, and for friends who aren’t on your Wi-Fi")
        screen.options(listOf("I’m new here", "I have an account"), if (isNew) 0 else 1, 300f, 8f) {
            isNew = it == 0
            host.reopen(this)
        }
        val name = if (isNew) screen.field("Your name", personOf(Club.name).takeIf { it != "Nook" }.orEmpty(), NAME, 14f) else null
        val mail = screen.field("Email", email, EMAIL, if (isNew) 10f else 14f)
        lateinit var password: EditText
        var invitation: EditText? = null
        val go = {
            hideKeys()
            when {
                name != null && name.words().isEmpty() -> status.update("Type the name others should see.")
                invitation?.words()?.isEmpty() == true -> status.update("Type the code you got from a member.")
                mail.words().isEmpty() || password.text.isEmpty() -> status.update("Type your email address and a password.")
                else -> work("One moment…", { if (name != null) create(name.words(), mail.words(), password.text.toString(), invitation!!.words()) else signIn(mail.words(), password.text.toString()) }) {
                    host.back()
                    if (!Online.isIn) host.open(CheckMailScreen(host))
                }
            }
        }
        password = screen.field("Password", "", PASSWORD, isLast = !isNew, go = go)
        if (isNew) invitation = screen.field("Code", code, CODE, isLast = true, go = go)
        val main = Pair<View, Float>(host.mainButton(if (isNew) "Create account" else "Sign in", go), 150f)
        if (isNew) screen.buttons(14f, main) else screen.buttons(14f, main, Pair(host.button("New password") {
            if (mail.words().isEmpty()) status.update("Type your email address first.")
            else work("One moment…", { resetPassword(mail.words()) }) { status.update("If there is an account with this address, a mail is on its way. The link in it asks for a new password.") }
        }, 150f))
        screen.status(12f, if (isNew) "The code comes from a member. Each lets one person in." else "")
        screen.section("What others can see", 14f)
        screen.addText(
            "Your clubs see your name, your progress, and the annotations you share. The person who runs the online service could read them too. Notes marked “Only for me” never leave the Nook.",
            Type.TEXT, 8f, lines = 5
        )
        screen.addText("Friends find you by your email address, and a new Nook gets your friends and clubs back.", Type.TEXT, 10f, lines = 3)
        screen.bottom(host.link("Go on without an account ›") { host.back() })
        return screen
    }
}

class CheckMailScreen(host: MainActivity) : FormPage(host) {
    override fun build(): View {
        val screen = host.page()
        val email = Online.account.email
        screen.addView(host.header("One more step", { host.back() }))
        screen.addSubtitle(email)
        screen.addText("We sent you a mail. Tap the link in it, on your phone or computer, and then come back here.", Type.MEDIUM, 18f, lines = 3)
        screen.buttons(22f, Pair(host.mainButton("I’ve done that") { check() }, 150f), Pair(host.button("Send it again") {
            work("One moment…", { sendMail() }) { status.update("Another mail is on its way.") }
        }, 140f))
        screen.status(16f)
        screen.grey("No mail after a few minutes? Look in the spam folder, or check the address.", 6f)
        screen.bottom(host.link("Change the address ›") {
            val code = Online.account.code
            work("One moment…", { discard() }) {
                host.back()
                host.open(SignInScreen(host, code = code))
            }
        }, host.link("Sign out ›") {
            Online.signOut()
            host.back()
        })
        return screen
    }

    private fun check() {
        var confirmed = false
        work("Looking…", { confirmed = check() }) { if (confirmed) host.back() else status.update("Not yet. Tap the link in the mail first.") }
    }
}

/** Your account, and what this Nook does with it. */
class AccountScreen(host: MainActivity) : LivePage(host) {
    override val title = "Account"
    override fun words() = Online.account.email + if (Online.isIn) " · confirmed" else ""
    override fun state() = listOf(Online.account.name, Online.isIn, Online.me?.blocked?.size, Online.me?.given)
    private var said = ""

    override fun LinearLayout.fill() {
        if (!Online.isIn) return addText("You are signed out.", Type.TEXT, 14f)
        person("Your name", Online.account.name, ROW) { end(host.link("Change ›") { host.open(AccountNameScreen(host)) }) }
        addView(host.rule())
        val password = host.label(said.ifEmpty { "A mail with a link lets you choose a new one" }, Type.SMALL, color = GREY)
        val line = host.row()
        val words = host.column()
        words.addView(host.label("Password", Type.ROW, bold = true))
        words.addView(password, host.size(-1f, -2f).margins(host, top = 2f))
        line.addView(words, weight())
        line.end(host.link("Send the mail") {
            val email = Online.account.email
            password.update("One moment…")
            Online.signIn({ resetPassword(email) }) { why ->
                said = why.ifEmpty { "Sent. After that, sign in here again." }
                if (host.shows(this@AccountScreen)) password.update(said)
            }
        })
        addView(line, host.size(-1f, ROW))
        addView(host.rule())
        val given = Online.me?.given.orEmpty().size
        person("Codes for new people", if (given == 0) "Each lets one person make an account" else if (given == 1) "One waits to be used" else "$given wait to be used", ROW) { end(host.link("Open ›") { host.open(CodesScreen(host)) }) }
        addView(host.rule())
        val blocked = Online.me?.blocked.orEmpty()
        person("Blocked people", if (blocked.isEmpty()) "Nobody" else namesText(blocked.map { it.name }, 4), ROW) { if (blocked.isNotEmpty()) end(host.link("Open ›") { host.open(BlockedScreen(host)) }) }
        addView(host.rule())
        choice("Exchange online", "When Wi-Fi is on and the launcher is on screen", Online.isOn, 20f) { Online.isOn = it }
        choice("Club books on the home page", "In front of “Up next”", prefs.clubsHome, 18f) { prefs.clubsHome = it }
        grey("What your clubs have stays there when you sign out: your annotations, votes and progress.", 28f)
        bottom(host.confirmButton("Sign out on this Nook", "Tap again to sign out") {
            Online.signOut()
            host.back()
        }.apply { minimumWidth = host.dp(200f) })
    }

    private companion object {
        const val ROW = 54f
    }
}

/** Nobody can make an account without a code from somebody who has one. */
class CodesScreen(host: MainActivity) : LivePage(host) {
    override val title = "New people"
    override fun words() = "Everybody new needs a code from somebody in here"
    private fun given() = Online.me?.given.orEmpty().filterKeys { !Online.waitsFor("unvouch", "code", it) }
    override fun state() = listOf(given(), said)
    private var said = ""

    override fun LinearLayout.fill() {
        val given = given()
        addText("Give a code to a friend. It lets one person make an account, within 14 days.", Type.TEXT, 14f, lines = 2)
        rows(given.entries.sortedBy { it.value.second }) { (code, one) ->
            person(one.first, "Not used yet · given out ${pastDay(one.second, now)}", 54f) { end(host.link("Take it back") { Online.act("unvouch") { put("code", code) } }) }
        }
        if (given.size < MOST) buttons(18f, Pair(host.mainButton("New code") { make() }, 150f))
        if (said.isNotEmpty()) grey(said, 12f)
    }

    private fun make() {
        if (said == WAIT) return
        said = WAIT
        Online.ask("vouch", {}) { _, why ->
            said = why
            if (host.shows(this)) redraw()
        }
        redraw()
    }

    private companion object {
        const val MOST = 5
        const val WAIT = "One moment…"
    }
}

class AccountNameScreen(host: MainActivity) : ClubFieldScreen(host, "Your name", "What friends and clubs see.", "Name", NAME) {
    override val start get() = Online.account.name
    override val action = "Save"

    override fun use(text: String) {
        if (text.isEmpty()) return
        Online.account.learnName(text)
        Online.act("name") { put("name", text) }
        host.back()
    }
}

class BlockedScreen(host: MainActivity) : LivePage(host) {
    override val title = "Blocked people"
    override fun words() = "They can’t ask to be your friend, or invite you"
    override fun state() = blocked().map { it.id }
    private fun blocked() = Online.me?.blocked.orEmpty().filter { !Online.waitsFor("unblock", "who", it.id) }

    override fun LinearLayout.fill() {
        val all = blocked()
        if (all.isEmpty()) addText("Nobody.", Type.TEXT, 14f)
        rows(all.take(MOST)) { one -> person(one.name, one.email, 50f) { end(host.link("Unblock") { Online.act("unblock") { put("who", one.id) } }) } }
    }

    private companion object {
        const val MOST = 10
    }
}

/** By email, or on the same Wi-Fi; and those who ask you. */
class AddFriendScreen(host: MainActivity) : NearbyPage(host) {
    private lateinit var area: FrameLayout
    private lateinit var status: TextView
    private lateinit var field: EditText
    private var shown = ""

    override fun build(): View {
        Club.openDoor()
        val screen = host.page()
        screen.addView(host.header("Add a friend", { host.back() }))
        status = screen.addSubtitle("You both have to agree")
        if (Online.isIn) {
            val line = host.row()
            field = host.field("", EMAIL, EditorInfo.IME_ACTION_DONE) { ask() }
            line.addView(host.label("Their email", Type.LABEL), host.size(90f, -2f))
            line.addView(field, weight(1f, host.dp(ACTION)))
            line.addView(host.mainButton("Ask") { ask() }, host.size(80f, ACTION).margins(host, left = 10f))
            screen.addView(line, host.size(-1f, ACTION).margins(host, top = 9f))
            screen.grey("They see your name and address, and can accept, decline or block you. No mail is sent: it shows on their Nook.", 10f)
            screen.buttons(8f, Pair(host.link("They have no account yet ›") { host.open(CodesScreen(host)) }, 220f))
        }
        area = FrameLayout(host)
        screen.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
        fill()
        return screen
    }

    private fun asking() = Online.me?.asking.orEmpty().filter { !Online.waitsFor("answer", "who", it.id) }

    private fun state() = nearbyState() + asking().joinToString { it.id }

    private fun fill() {
        shown = state()
        val column = host.column()
        val asking = asking()
        if (asking.isNotEmpty()) {
            column.section("Asking you", 16f)
            column.rows(asking.take(MOST)) { one ->
                fun answer(how: String) = Online.act("answer") { put("who", one.id).put("how", how) }
                column.person(one.name, one.email, 54f) {
                    end(host.mainButton("Accept") { answer("yes") }, 80f)
                    end(host.link("Decline") { answer("no") })
                    end(host.link("Block") { answer("block") })
                }
            }
        }
        column.nearby(status, if (Online.isIn) 24f else 12f)
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun ask() {
        val email = field.words()
        if (!email.contains('@')) return status.update("This isn’t an email address.")
        field.hideKeyboard()
        Online.act("ask") { put("email", email) }
        host.back()
    }

    private fun EditText.words() = text.toString().trim()

    override fun onClub() {
        if (meetIfReady() || !::area.isInitialized) return
        if (state() != shown) host.change(area) { fill() }
    }

    override fun onLeave() {
        super.onLeave()
        if (::field.isInitialized) field.hideKeyboard()
    }

    private companion object {
        const val MOST = 3
    }
}

/** A friend you know through your account only. */
class FriendScreen(host: MainActivity, private val friendId: String) : LivePage(host) {
    private fun friend() = Online.me?.friends?.firstOrNull { it.id == friendId }
    override val title get() = friend()?.name ?: "Friend"
    override fun words() = friend()?.email.orEmpty()
    override fun state() = listOf(friend()?.name, Online.clubs.map { it.raw })

    override fun LinearLayout.fill() {
        val friend = friend() ?: return addText("You aren’t friends any more.", Type.TEXT, 14f)
        val both = Online.clubs.filter { club -> club.members.any { it.id == friendId } }
        addText(if (both.isEmpty()) "You aren’t in a club together." else "In a club with you: " + namesText(both.map { it.name }, 4), Type.TEXT, 14f, lines = 2)
        grey("Once you connect your Nooks on the same Wi-Fi, you can also look at each other’s books.", 10f)
        val clubs = Online.clubs.filter { club -> club !in both && club.mayInvite(uid) && friendId !in club.banned.map { it.id } }
        if (clubs.isNotEmpty()) {
            section("Invite ${friend.name}", 24f)
            rows(clubs.take(MOST)) { club ->
                val isAsked = club.invited.any { it.id == friendId } || Online.waiting(club.id, "invite").any { it.text("who") == friendId }
                person(club.name, if (isAsked) "Invited, not answered yet" else "${club.members.size} of at most $MOST_MEMBERS people", 52f) {
                    if (!isAsked) end(host.button("Invite") { Online.act("invite", club) { put("who", friendId) } }, 80f)
                }
            }
        }
        bottom(host.confirmButton("Remove this friend", "Tap again to remove") { act("unfriend") }.apply { minimumWidth = host.dp(170f) },
            host.confirmButton("Block", "Tap again to block") { act("block") }.apply { minimumWidth = host.dp(150f) })
    }

    private fun act(what: String) {
        Online.act(what) { put("who", friendId) }
        host.back()
    }

    private companion object {
        const val MOST = 5
    }
}
