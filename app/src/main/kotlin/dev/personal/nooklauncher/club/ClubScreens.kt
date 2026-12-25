package dev.personal.nooklauncher.club

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.annotationsText
import dev.personal.nooklauncher.books.booksText
import dev.personal.nooklauncher.books.dayText
import dev.personal.nooklauncher.books.momentText
import dev.personal.nooklauncher.books.ofPerson
import dev.personal.nooklauncher.catalogs.Owned
import dev.personal.nooklauncher.catalogs.tool
import dev.personal.nooklauncher.online.AccountScreen
import dev.personal.nooklauncher.online.AddFriendScreen
import dev.personal.nooklauncher.online.CheckMailScreen
import dev.personal.nooklauncher.online.ClubInviteScreen
import dev.personal.nooklauncher.online.CodeScreen
import dev.personal.nooklauncher.online.FriendScreen
import dev.personal.nooklauncher.online.NewClubScreen
import dev.personal.nooklauncher.online.Online
import dev.personal.nooklauncher.online.OnlineClub
import dev.personal.nooklauncher.online.OnlineClubScreen
import dev.personal.nooklauncher.online.OnlinePage
import dev.personal.nooklauncher.online.SignInScreen
import dev.personal.nooklauncher.pages.SUBTITLE
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.dots
import dev.personal.nooklauncher.pages.field
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.hideKeyboard
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.offOn
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.scriptSection
import dev.personal.nooklauncher.pages.showKeyboard
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.system.online
import dev.personal.nooklauncher.system.ownAddress
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.pageCount
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight

/** What the pages of the Book club share. */
abstract class ClubPage(host: MainActivity) : Screen(host) {
    override val tool = Tool.CLUB

    protected fun LinearLayout.choice(name: String, why: String, on: Boolean, top: Float = 14f, onChange: (Boolean) -> Unit) =
        addView(host.offOn(name, why, on, onChange), host.size(-1f, -2f).margins(host, top = top))

    protected fun LinearLayout.heading(text: String, top: Float) = addView(host.label(text, Type.ROW, bold = true), host.size(-1f, -2f).margins(host, top = top))
}

/** What the pages have in common where somebody new can knock, and be asked to connect. */
abstract class NearbyPage(host: MainActivity) : OnlinePage(host) {
    private var asking = false
    private lateinit var status: TextView

    protected fun strangers() = Club.nooks.filter { Club.members.find(it.id) == null }.sortedByDescending { it.isOpen }.take(MOST_NEW)

    protected fun nearbyState() = online(host).toString() + strangers().joinToString { it.id + it.name + it.isOpen } + Club.members.all.none { Club.nook(it.id) != null }

    /** Nooks on the same Wi-Fi that you aren't connected with. [status] is where it says how that goes. */
    protected fun LinearLayout.nearby(status: TextView, top: Float) {
        this@NearbyPage.status = status
        addView(host.scriptSection("On this Wi-Fi", host.link("Look again") { Club.lookNow() }), host.size(-1f, 36f).margins(host, top = top))
        val new = strangers()
        if (!online(host)) return addText("The Nook is not connected to Wi-Fi. You can turn it on in Settings.", Type.TEXT, 10f, lines = 2)
        new.forEachIndexed { i, nook ->
            if (i > 0) addView(host.rule())
            person(nook.name.ifEmpty { "Another Nook" }, if (nook.isOpen) "Not connected before" else "To connect, open the Book club there too", 54f) {
                if (nook.isOpen) addView(host.mainButton("Connect") { connect(nook) }, host.size(92f, TARGET))
            }
        }
        if (new.isNotEmpty()) return
        addText(if (Club.members.all.none { Club.nook(it.id) != null }) "Looking for other Nooks…" else "Nobody new", Type.TEXT, 10f)
        addText("Open “Add a friend” on the other Nook too. Both have to be on the same Wi-Fi.", Type.SMALL, 6f, GREY, 2)
    }

    private fun connect(nook: Nook) {
        if (asking) return
        asking = true
        Club.connect(nook) {
            asking = false
            if (host.shows(this)) status.update(it)
        }
        status.update("Asking ${nook.name}…")
    }

    /** Both Nooks know the number to compare. */
    protected fun meetIfReady(): Boolean {
        Club.openDoor()
        if (Club.encounter?.ready != true) return false
        asking = false
        host.open(ConnectScreen(host))
        return true
    }

    override fun onLeave() {
        Club.door = false
    }

    private companion object {
        const val MOST_NEW = 2
    }
}

/** The first page: your clubs, the books you read with somebody, and your friends. */
class ClubScreen(host: MainActivity) : NearbyPage(host) {
    private lateinit var area: FrameLayout
    private lateinit var status: TextView
    private var shown = ""
    private var clubPage = 0
    private var circlePage = 0
    private var friendPage = 0
    private var asking = false
    private var problem = ""

    override fun build(): View {
        Club.openDoor()
        Online.freshen()
        val screen = host.page()
        screen.addView(host.header("Book club"))
        status = screen.addSubtitle(statusText())
        area = FrameLayout(host)
        screen.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val links = host.row()
        links.addView(host.link("Nooks nearby ›") { host.open(NearbyScreen(host)) }, host.size(-2f, TARGET))
        if (Online.isIn) {
            links.addView(host.link("Account and settings ›") { host.open(AccountScreen(host)) }, host.size(-2f, TARGET).margins(host, left = 22f))
            links.addView(host.link("Exchange now") { if (!Online.isBusy) Online.sync() }, host.size(-2f, TARGET).margins(host, left = 22f))
        }
        screen.addView(links, host.size(-1f, TARGET).apply { bottomMargin = host.dp(14f) })
        fill()
        return screen
    }

    private fun statusText() = when {
        asking -> status.text.toString()
        problem.isNotEmpty() -> problem
        !Online.isIn -> "Others see this Nook as “${Club.name}”"
        else -> "Signed in as ${Online.account.email} · " + when {
            Online.isBusy -> "exchanging…"
            !Online.isOn -> "exchanging online is off"
            Online.problem.isNotEmpty() -> Online.problem
            Online.met == 0L -> "nothing exchanged yet"
            else -> "up to date ${momentText(host, Online.met).replace("today, ", "at ")}"
        }
    }

    /** A line of the lists below. */
    private class Line(val name: String, val detail: String, val action: String, val isMain: Boolean, val open: (() -> Unit)?, val dots: (() -> Unit)? = null) {
        val words get() = name + detail + action
    }

    private fun clubLines(): List<Line> {
        val invited = Online.me?.invites.orEmpty().filter { !Online.waitsFor("reply", "club", it.club) }
        return Online.news.map { news -> Line(news.club.ifEmpty { "The online service" }, news.text, "Got it", false, { Online.forgetNews(news) }) } +
            invited.map { Line(it.name, "${it.by.ifEmpty { "Somebody" }} invites you to this ${if (it.curator.isEmpty()) "Round Table" else "Curated"} club", "Look", true, { host.open(ClubInviteScreen(host, it)) }) } +
            Online.clubs.map { club -> Line(club.name, clubText(club), "Open ›", false, { host.open(OnlineClubScreen(host, club.id)) }) }
    }

    private fun clubText(club: OnlineClub): String {
        val new = club.current?.let { Online.fresh(club, it).values.sum() } ?: 0
        val ideas = if (club.curator == Online.uid) club.decided.count { it.isOpen } else 0
        return listOf(
            if (club.curator == Online.uid) "You are the curator" else if (club.isCurated) "Curated club" else "Round Table club",
            when {
                Online.waitsForYou(club) -> "waits for your answer"
                ideas > 0 -> if (ideas == 1) "1 suggestion to look at" else "$ideas suggestions to look at"
                else -> club.current?.title.orEmpty()
            },
            if (new == 0) "" else if (new == 1) "1 new annotation" else "$new new annotations"
        ).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    private fun circleLines() = (Together.invitations + Together.reading.sortedByDescending { it.made }).map { circle ->
        val invited = circle.part(Club.id) == Part.INVITED
        Line(circle.book.title, circleText(circle), if (invited) "Look" else "Open ›", invited, { host.open(if (invited) InvitationScreen(host, circle.id) else CircleScreen(host, circle.id)) })
    }

    private fun circleText(circle: Circle): String {
        if (circle.part(Club.id) == Part.INVITED) {
            val names = listOf("you") + circle.people.filter { it.id != Club.id && it.id != circle.from }.map { it.person }
            return "${circle.find(circle.from)?.person ?: "Somebody"} wants to read this with ${namesText(names, 4)}"
        }
        val new = Together.news(circle).values.sum()
        val all = namesText(circle.people.filter { it.id != Club.id }.map { it.person }, 4)
        return (if (all.isEmpty()) "Everybody else has left" else "With $all") + if (new == 0) "" else if (new == 1) " · 1 new annotation" else " · $new new annotations"
    }

    /** Those who ask, friends of your account, and Nooks you connected with. Somebody who is both has one line. */
    private fun friendLines(): List<Line> {
        val members = Club.members.all
        val me = Online.me
        val asking = me?.asking.orEmpty().filter { !Online.waitsFor("answer", "who", it.id) }.map { Line(it.name, "Asks to be your friend", "Look", true, { host.open(AddFriendScreen(host)) }) }
        val far = me?.friends.orEmpty().filter { friend -> members.none { it.email == friend.email } }.map { friend -> Line(friend.name, friend.email, "", false, null, { host.open(FriendScreen(host, friend.id)) }) }
        val asked = me?.asked.orEmpty().filter { !Online.waitsFor("unask", "email", it) }.map { email -> Line(email, "Asked, not answered yet", "Take it back", false, { Online.act("unask") { put("email", email) } }) }
        return asking + members.map { member ->
            val open = if (reachable(member)) ({ openBooks(member) }) else null
            Line(member.person, detail(member), if (open == null) "" else "Books ›", false, open, { host.open(MemberScreen(host, member.id)) })
        } + far + asked
    }

    private fun state() = listOf(clubLines(), circleLines(), friendLines()).joinToString("|") { all -> all.joinToString { it.words } } + "$clubPage$circlePage$friendPage${Online.isIn}${Online.account.exists}"

    private fun fill() {
        shown = state()
        val column = host.column()
        val clubs = clubLines()
        val circles = circleLines()
        val friends = friendLines()
        var room = ROWS
        // Each list gets some of the page, and what one doesn't need goes to the next.
        val clubRows = if (clubs.isEmpty()) 1 else minOf(clubs.size, maxOf(MOST_CLUBS, room - minOf(MOST_CIRCLES, circles.size) - maxOf(1, friends.size)))
        room -= clubRows
        val circleRows = minOf(circles.size, maxOf(1, minOf(MOST_CIRCLES, room - minOf(2, maxOf(1, friends.size)))))
        room -= circleRows
        if (Online.exists) {
            val links = if (Online.isIn) arrayOf<View>(host.link("Enter a code ›") { host.open(CodeScreen(host)) }, host.link("New club ›") { host.open(NewClubScreen(host)) }) else emptyArray()
            clubPage = column.list("Clubs", 4f, clubs, clubRows, clubPage, links) { clubPage = it }
            if (!Online.isIn) {
                val waits = Online.account.exists
                val line = host.row()
                line.addView(host.text(if (waits) "Confirm your email address, to read in clubs." else "In a club you read one book after another, with friends anywhere. For that, sign in with your email address.", Type.TEXT, 3), weight())
                line.addView(host.mainButton(if (waits) "Go on" else "Sign in") { host.open(if (waits) CheckMailScreen(host) else SignInScreen(host)) }, host.size(92f, TARGET).margins(host, left = 16f))
                column.addView(line, host.size(-1f, ROW + 6f))
            } else if (clubs.isEmpty()) column.addText("In a club you read one book after another with the same people. Begin one, or ask a friend for the code of theirs.", Type.TEXT, 8f, GREY, 2)
        }
        val shelf = if (Together.finished.isEmpty()) emptyArray() else arrayOf<View>(host.link("Finished ›") { host.open(FinishedTogetherScreen(host)) })
        if (circles.isNotEmpty() || shelf.isNotEmpty()) circlePage = column.list("Reading together", 12f, circles, maxOf(1, circleRows), circlePage, shelf) { circlePage = it }
        friendPage = column.list("Friends", 12f, friends, maxOf(1, room), friendPage, arrayOf(host.link("Add a friend ›") { host.open(AddFriendScreen(host)) })) { friendPage = it }
        if (friends.isEmpty()) column.addText(if (Online.isIn) "Nobody yet. Ask somebody by their email address, or connect with a Nook on the same Wi-Fi." else "Nobody yet. You connect once, on the same Wi-Fi, and the two Nooks remember each other.", Type.TEXT, 10f, GREY, 2)
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    /** Returns which page of it shows. */
    private fun LinearLayout.list(title: String, top: Float, all: List<Line>, rows: Int, page: Int, links: Array<View>, turn: (Int) -> Unit): Int {
        val pages = pageCount(all.size, rows)
        val at = page.coerceIn(0, pages - 1)
        val turning = if (pages <= 1) emptyArray() else arrayOf<View>(host.link("Page ${at + 1} of $pages ›") {
            turn((at + 1) % pages)
            host.change(area) { fill() }
        })
        addView(host.scriptSection(title, *turning, *links), host.size(-1f, 36f).margins(host, top = top))
        all.drop(at * rows).take(rows).forEachIndexed { i, one ->
            if (i > 0) addView(host.rule())
            person(one.name, one.detail, ROW) {
                one.open?.let { open ->
                    addView(if (one.isMain) host.mainButton(one.action, open) else host.link(one.action, open), host.size(if (one.isMain) 80f else -2f, TARGET).margins(host, left = 10f))
                    // The whole line only leads somewhere; what changes something needs its own button.
                    if (one.isMain || one.action.endsWith("›")) setOnClickListener { open() }
                }
                one.dots?.let { addView(host.dots(it).apply { (layoutParams as LinearLayout.LayoutParams).leftMargin = host.dp(8f) }) }
            }
        }
        return at
    }

    private fun isHere(member: Member) = Club.nook(member.id)?.isOpen == true

    private fun reachable(member: Member) = isHere(member) || Mailbox.isOn && Club.shelves[member.id]?.books != null

    private fun detail(member: Member) = when {
        isHere(member) -> listOf("Here now", booksText(member)).filter { it.isNotEmpty() }.joinToString(" · ")
        reachable(member) -> booksText(member).replaceFirstChar { it.uppercase() }
        Club.nook(member.id) != null -> "Nearby. Open the Book club there too, to see the books"
        Mailbox.isOn && member.last == 0L -> "Not online yet since you connected"
        else -> "Not here. Last connected " + dayText(member.last).replace("Today", "today")
    }

    private var owned = Owned(store.books)

    private fun booksText(member: Member): String {
        val shelf = Club.shelves[member.id] ?: return ""
        val books = shelf.books ?: return "shares no books"
        if (!owned.isFor(store.books)) owned = Owned(store.books)
        val new = shelf.new { owned.find(it) != null }.size
        return when {
            new == 0 && books.isNotEmpty() -> "${booksText(books.size)}, you have them all"
            new == books.size -> booksText(new)
            else -> "${booksText(books.size)}, $new you don’t have"
        }
    }

    private fun openBooks(member: Member) {
        if (asking) return
        asking = true
        problem = ""
        status.update("Opening ${ofPerson(member.name, "books")}…")
        Club.look(member) { shelf, why ->
            asking = false
            problem = why
            if (!host.shows(this)) return@look
            status.update(statusText())
            if (shelf != null) ClubBooksScreen.open(host, member, shelf, Owned(store.books))
        }
    }

    override fun onBooks() = onClub()

    override fun onClub() {
        if (meetIfReady() || !::area.isInitialized) return
        status.update(statusText())
        if (state() != shown) host.change(area) { fill() }
    }

    private companion object {
        const val ROW = 52f
        const val MOST_CLUBS = 2
        const val MOST_CIRCLES = 2
        /** In all lists together. */
        const val ROWS = 7
    }
}

/** Other Nooks on the same Wi-Fi, which need no account. */
class NearbyScreen(host: MainActivity) : NearbyPage(host) {
    private lateinit var area: FrameLayout
    private lateinit var status: TextView
    private var shown = ""

    override fun build(): View {
        Club.openDoor()
        val screen = host.page()
        screen.addView(host.header("Nooks nearby", { host.back() }))
        status = screen.addSubtitle("Others see this Nook as “${Club.name}”")
        area = FrameLayout(host)
        screen.addView(area, host.size(-1f, 200f))
        screen.addText("Connect once, and the two Nooks remember each other. Then you can look at each other’s books and read together, without an account.", Type.TEXT, 0f, lines = 3)
        screen.choice("Look for Nooks nearby", "Others can notice yours too. Also works while you read, but not while the Nook sleeps.", Club.looks, 26f) { Club.looks = it }
        val more = host.row()
        more.addView(host.link("Change its name ›") { host.open(ClubNameScreen(host)) })
        more.addView(host.link("Connect via IP address ›") { host.open(ClubAddressScreen(host)) }, host.size(-2f, TARGET).margins(host, left = 20f))
        if (Mailbox.exists) more.addView(host.link("Online mailbox ›") { host.open(MailboxScreen(host)) }, host.size(-2f, TARGET).margins(host, left = 20f))
        screen.addView(more, host.size(-1f, TARGET).margins(host, top = 20f))
        fill()
        return screen
    }

    private fun fill() {
        shown = nearbyState()
        val column = host.column()
        column.nearby(status, 12f)
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    override fun onClub() {
        if (meetIfReady() || !::area.isInitialized) return
        if (nearbyState() != shown) host.change(area) { fill() }
    }
}

/** The number to compare, on both Nooks, and what the other person may see. Leaving in any way but Yes is a no. */
class ConnectScreen(host: MainActivity) : ClubPage(host) {
    private val encounter = Club.encounter
    private var books = true
    private var notes = false
    private var agreed = false
    private lateinit var state: TextView
    private lateinit var yes: TextView

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Connect", { host.back() }))
        val e = encounter
        if (e == null) return screen
        screen.addSubtitle(e.name)
        screen.heading("Do both Nooks show this number?", 16f)
        screen.addView(host.label(e.meeting.number.toList().joinToString(" "), Type.TITLE, bold = true), host.size(-1f, -2f).margins(host, top = 10f))
        screen.addText("${e.person} sees this page too and has to agree. If the numbers differ, tap No.", Type.LABEL, 10f, GREY, 2)
        screen.heading("${e.person} may see", 34f)
        screen.choice("Your books", "${e.person} can look through them and take copies", books) { books = it }
        screen.choice("Your annotations", "Highlights, and what you wrote about a book or a passage", notes) { notes = it }
        screen.addText("Books with the tag “private” are never shown. You can change all of this later.", Type.SMALL, 20f, GREY, 2)
        val buttons = host.row()
        yes = host.mainButton("Yes, connect") { agree() }
        buttons.addView(yes, host.size(220f, ACTION))
        buttons.addView(host.button("No") { host.back() }, host.size(110f, ACTION).margins(host, left = 10f))
        screen.addView(buttons, host.size(-1f, ACTION).margins(host, top = 30f))
        state = host.label(stateText(), Type.TEXT).apply { maxLines = 2 }
        screen.addView(state, host.size(-1f, -2f).margins(host, top = 16f))
        yes.visibility = if (agreed || e.failed != null) View.INVISIBLE else View.VISIBLE
        return screen
    }

    private fun stateText() = when {
        encounter == null -> ""
        encounter.failed != null -> "${encounter.failed} Go back to try again."
        Club.encounter !== encounter && !encounter.done -> "This has ended. Go back to try again."
        agreed -> "Waiting for ${encounter.person} to agree…"
        encounter.theirs -> "${encounter.person} has agreed."
        else -> ""
    }

    private fun agree() {
        if (agreed || encounter == null || Club.encounter !== encounter || encounter.failed != null) return
        agreed = true
        yes.visibility = View.INVISIBLE
        Club.agree(books, notes)
        state.update(stateText())
    }

    override fun onClub() {
        if (encounter == null || encounter.done) return host.back()
        if (!::state.isInitialized) return
        state.update(stateText())
        if (encounter.failed != null || Club.encounter !== encounter) yes.visibility = View.INVISIBLE
    }

    override fun onLeave() = Club.endMeeting()
}

/** What one member may see, the connection, and the way out. */
class MemberScreen(host: MainActivity, private val id: String) : ClubPage(host) {
    private lateinit var status: TextView
    private lateinit var disconnect: TextView

    private fun member() = Club.members.find(id)

    override fun build(): View {
        val screen = host.page()
        val member = member()
        screen.addView(host.header(member?.name ?: "Member", { host.back() }))
        if (member == null) {
            screen.addText("This Nook isn’t a member any more.", Type.TEXT, 12f)
            return screen
        }
        val person = member.person
        status = screen.addSubtitle(statusText(member))
        screen.heading("$person may see", 16f)
        val hidden = store.books.count { it.isPrivate }
        screen.choice("Your books", if (hidden == 0) "All of them. A book with the tag “private” would be left out" else "All but the $hidden with the tag “private”", member.books) { on ->
            Club.members.change(id) { it.copy(books = on) }
        }
        screen.choice("Your annotations", "Highlights and notes, but not those only for you", member.notes) { on ->
            Club.members.change(id) { it.copy(notes = on) }
        }
        screen.addText("What $person has already copied stays there.", Type.SMALL, 18f, GREY)
        screen.heading("From $person", 34f)
        val theirs = store.theirs.values.flatten().filter { it.member == id }
        val from = if (theirs.size == 1) "Annotations in 1 book" else "Annotations in ${theirs.size} books"
        screen.addText(if (theirs.isEmpty()) "You haven’t taken any annotations." else "$from. Removing this Nook removes them too.", Type.LABEL, 6f, GREY, 2)
        val earlier = store.theirs.values.flatten().filter { it.who == member.name && it.member != id }
        when {
            member.gives.isNotEmpty() -> screen.addText("$person can get back now what they wrote on their earlier Nook. That’s done there, on the page of your Nook.", Type.LABEL, 12f, lines = 2)
            earlier.isNotEmpty() -> {
                screen.addText("You also have what $person wrote on an earlier Nook: ${annotationsText(earlier.sumOf { it.marked }, earlier.sumOf { it.noted })}.", Type.LABEL, 12f, lines = 2)
                screen.addView(host.button("Give it back") {
                    Club.members.change(id) { it.copy(gives = earlier.first().member) }
                    host.reopen(this)
                }, host.size(130f, TARGET).margins(host, top = 8f))
            }
            else -> {
                val words = host.label("", Type.LABEL, color = GREY).apply { maxLines = 2 }
                screen.addView(host.link("Get back what I wrote on an earlier Nook ›") {
                    words.update("Asking…")
                    Club.getBack(member) { if (host.shows(this)) words.update(it) }
                }, host.size(-2f, TARGET).margins(host, top = 4f))
                screen.addView(words, host.size(-1f, 34f))
            }
        }
        screen.heading("Connection", 20f)
        screen.addText("Stays on for ${Club.IDLE_MINUTES} minutes after either of you last used it. Until then it keeps the Nook awake.", Type.LABEL, 6f, GREY, 2)
        val buttons = host.row()
        buttons.gravity = Gravity.START
        disconnect = host.button("Disconnect now") { member()?.let { Club.disconnect(it) } }
        buttons.addView(host.confirmButton("Remove this Nook", "Tap again to remove") {
            member()?.let { Club.remove(it) }
            host.back()
        }, host.size(180f, TARGET))
        // Second, because it is only there now and then.
        buttons.addView(disconnect, host.size(180f, TARGET).margins(host, left = 10f))
        screen.addView(buttons, host.size(-1f, TARGET).margins(host, top = 12f))
        disconnect.visibility = if (id in Club.active) View.VISIBLE else View.INVISIBLE
        return screen
    }

    private fun statusText(member: Member) = "Member since " + dayText(member.since).replace("Today", "today") + when {
        id in Club.active -> " · connected"
        Club.nook(id) != null -> " · nearby"
        else -> ""
    }

    override fun onClub() {
        val member = member() ?: return
        if (!::status.isInitialized) return
        status.update(statusText(member))
        val seen = if (id in Club.active) View.VISIBLE else View.INVISIBLE
        if (disconnect.visibility != seen) disconnect.visibility = seen
    }
}

/** One line of text with a button. */
abstract class ClubFieldScreen(host: MainActivity, private val title: String, private val hint: String, private val label: String, private val type: Int) : ClubPage(host) {
    private lateinit var field: EditText
    protected lateinit var status: TextView
        private set

    protected abstract val start: String
    protected abstract val action: String
    protected abstract fun use(text: String)

    protected fun say(text: String) = status.update(text)

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header(title, { host.back() }))
        status = host.label(hint, Type.SMALL, color = GREY)
        screen.addView(status, host.size(-1f, SUBTITLE))
        field = host.field(start, type, EditorInfo.IME_ACTION_DONE) { use(field.text.toString().trim()) }
        val line = host.row()
        line.addView(host.label(label, Type.LABEL), host.size(70f, -2f))
        line.addView(field, weight(1f, host.dp(ACTION)))
        line.addView(host.mainButton(action) { use(field.text.toString().trim()) }, host.size(90f, ACTION).margins(host, left = 10f))
        screen.addView(line, host.size(-1f, ACTION).margins(host, top = 9f))
        field.showKeyboard()
        return screen
    }

    override fun onLeave() {
        if (::field.isInitialized) field.hideKeyboard()
    }
}

class ClubNameScreen(host: MainActivity) :
    ClubFieldScreen(host, "Name of this Nook", "What Nooks on the same Wi-Fi see, such as “Kim’s Nook”.", "Name", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS) {
    override val start get() = Club.name
    override val action = "Save"

    override fun use(text: String) {
        Club.name = text
        host.back()
    }
}

/** For networks that keep the Nooks from finding each other. */
class ClubAddressScreen(host: MainActivity) :
    ClubFieldScreen(host, "Connect via IP address", "Type the IP address of the other Nook. It is shown on this same page there.", "IP address", InputType.TYPE_CLASS_PHONE) {
    override val start = ""
    override val action = "Look"
    private var before = emptySet<String>()
    private var asked = false
    private val noAnswer = Runnable {
        if (host.shows(this)) say("No answer. Is the Book club open on the other Nook?")
    }

    override fun build() = (super.build() as LinearLayout).apply {
        addText(ownAddress()?.let { "This Nook’s own IP address is $it." } ?: "This Nook is not connected to Wi-Fi.", Type.MEDIUM, 18f)
    }

    override fun use(text: String) {
        // Only numbers, so that nothing has to be looked up on the internet.
        if (!Regex("(\\d{1,3}\\.){3}\\d{1,3}").matches(text)) {
            say("An IP address looks like 192.168.1.20.")
            return
        }
        before = heard()
        asked = true
        say("Asking $text… Both Nooks need the Book club open.")
        status.removeCallbacks(noAnswer)
        status.postDelayed(noAnswer, ANSWER_MS)
        Club.askAddress(text) {
            status.removeCallbacks(noAnswer)
            if (host.shows(this)) say("That IP address can’t be reached.")
        }
    }

    private fun heard() = Club.nooks.map { it.id + it.heard }.toSet()

    override fun onClub() {
        if (asked && heard() != before) host.back()
    }

    private companion object {
        const val ANSWER_MS = 6000L
    }
}
