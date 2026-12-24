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
import dev.personal.nooklauncher.books.dayText
import dev.personal.nooklauncher.books.ofPerson
import dev.personal.nooklauncher.catalogs.Owned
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
import dev.personal.nooklauncher.system.online
import dev.personal.nooklauncher.system.ownAddress
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.SwapGroup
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
import dev.personal.nooklauncher.ui.textPainter
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight

/** What the pages of the Book club share. */
abstract class ClubPage(host: MainActivity) : Screen(host) {
    override val tool = Tool.CLUB

    protected fun LinearLayout.choice(name: String, why: String, on: Boolean, top: Float = 14f, onChange: (Boolean) -> Unit) =
        addView(host.offOn(name, why, on, onChange), host.size(-1f, -2f).margins(host, top = top))

    protected fun LinearLayout.heading(text: String, top: Float) = addView(host.label(text, Type.ROW, bold = true), host.size(-1f, -2f).margins(host, top = top))
}

/** The first page: who is nearby, and your members. */
class ClubScreen(host: MainActivity, private val connects: Boolean = false) : ClubPage(host) {
    private lateinit var area: FrameLayout
    private lateinit var status: TextView
    private var shown = ""
    private var page = 0
    /** Why the last try to connect failed. */
    private var problem = ""
    private var asking = false

    override fun build(): View {
        Club.openDoor()
        val screen = host.page()
        screen.addView(if (connects) host.header("Connect a Nook", { host.back() }) else host.header("Book club"))
        status = screen.addSubtitle(statusText())
        area = FrameLayout(host)
        screen.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
        if (isShort) {
            screen.addView(host.link("Connect a Nook, and settings ›") { host.open(ClubScreen(host, connects = true)) }, host.size(-2f, TARGET).apply { bottomMargin = host.dp(14f) })
            fill()
            return screen
        }
        screen.choice("Look for Nooks while the launcher is open", "Others can notice yours too. Stops while the Nook sleeps.", Club.looks, 0f) { Club.looks = it }
        val more = host.row()
        more.addView(host.link("Change your name ›") { host.open(ClubNameScreen(host)) })
        more.addView(host.link("Connect via IP address ›") { host.open(ClubAddressScreen(host)) }, host.size(-2f, TARGET).margins(host, left = 20f))
        more.addView(host.link("Online mailbox ›") { host.open(MailboxScreen(host)) }, host.size(-2f, TARGET).margins(host, left = 20f))
        // The round button of the toolbar rises above it.
        screen.addView(more, host.size(-1f, TARGET).margins(host, top = 6f).apply { bottomMargin = host.dp(12f) })
        fill()
        return screen
    }

    private fun statusText() = when {
        asking -> status.text.toString()
        problem.isNotEmpty() -> problem
        else -> "Others see this Nook as “${Club.name}”"
    }

    private fun strangers() = Club.nooks.filter { Club.members.find(it.id) == null }.sortedByDescending { it.isOpen }.take(MOST_NEW)

    private val circles get() = Together.invitations + Together.reading.sortedByDescending { it.made }

    /** With books you read together there is less room, so how to connect has a page of its own. */
    private val isShort get() = !connects && (circles.isNotEmpty() || groups.isNotEmpty())

    /** Invitations first. */
    private val groups get() = Groups.invitations + Groups.mine

    /** The words in the place of new Nooks are higher than a row. */
    private fun rows() = if (isShort) ROWS - minOf(circles.size, MOST_CIRCLES) - minOf(maxOf(1, groups.size), MOST_CIRCLES) else ROWS - maxOf(1, strangers().size)

    private fun state() = listOf(online(host), page, circlePage, groupPage, isShort, groups.map { it.id + it.name + it.part(Club.id) + it.othersText() }, circles.map { it.id + it.part(Club.id) + circleText(it) }, strangers().map { it.id + it.name + it.isOpen }, Club.members.all.map { it.id + it.name + detail(it) + reachable(it) }).joinToString("|")

    private fun fill() {
        shown = state()
        wasShort = isShort
        val column = host.column()
        if (isShort) {
            clubs(column)
            if (circles.isNotEmpty()) together(column)
            members(column)
            area.removeAllViews()
            area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
            return
        }
        column.addView(host.scriptSection("Nearby"), host.size(-1f, 36f).margins(host, top = 12f))
        val new = strangers()
        when {
            !online(host) -> column.addText("The Nook is not connected to Wi-Fi. You can turn it on in Settings.", Type.MEDIUM, 10f, lines = 2)
            new.isNotEmpty() -> new.forEachIndexed { i, nook -> column.nook(i, nook.name.ifEmpty { "Another Nook" }, knock(nook)) {
                if (nook.isOpen) addView(host.mainButton("Connect") { connect(nook) }, host.size(92f, ACTION))
            } }
            else -> {
                val looking = Club.members.all.none { Club.nook(it.id) != null }
                column.addText(if (looking) "Looking for other Nooks…" else "Nobody new", Type.MEDIUM, 10f)
                column.addText("Open this page on the other Nook too. Both have to be on the same Wi-Fi.", Type.LABEL, 8f, GREY, 2)
                column.addView(host.button("Look again") { Club.lookNow() }, host.size(110f, TARGET).margins(host, top = 14f))
            }
        }
        members(column)
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private var circlePage = 0
    private var groupPage = 0

    private fun clubs(column: LinearLayout) {
        val all = groups
        val pages = pageCount(all.size, MOST_CIRCLES)
        groupPage = groupPage.coerceIn(0, pages - 1)
        val links = ArrayList<View>()
        if (pages > 1) links.add(host.link("Page ${groupPage + 1} of $pages ›") {
            groupPage = (groupPage + 1) % pages
            host.change(area) { fill() }
        })
        links.add(newClub())
        column.addView(host.scriptSection("Clubs", *links.toTypedArray()), host.size(-1f, 36f).margins(host, top = 6f))
        if (all.isEmpty()) column.addText("With a club, you read one book after another with the same people. You can be in several.", Type.TEXT, 8f, GREY, 2)
        all.drop(groupPage * MOST_CIRCLES).take(MOST_CIRCLES).forEachIndexed { i, group ->
            val invited = group.part(Club.id) == Part.INVITED
            val open = { host.open(if (invited) GroupInvitationScreen(host, group.id) else GroupScreen(host, group.id)) }
            val others = group.othersText()
            column.nook(i, group.name, if (invited) "${group.find(group.from)?.person ?: "Somebody"} asks you to join" else if (others.isEmpty()) "Only you so far" else "With $others") {
                if (invited) addView(host.mainButton("Look") { open() }, host.size(92f, TARGET)) else {
                    addView(host.link("Open ›") { open() }, host.size(-2f, TARGET))
                    setOnClickListener { open() }
                }
            }
        }
    }

    private fun newClub() = host.link("New club ›") { host.open(GroupNameScreen(host)) }

    /** Invitations first. */
    private fun together(column: LinearLayout) {
        val all = circles
        val pages = pageCount(all.size, MOST_CIRCLES)
        circlePage = circlePage.coerceIn(0, pages - 1)
        val turn = if (pages > 1) arrayOf<View>(host.link("Page ${circlePage + 1} of $pages ›") {
            circlePage = (circlePage + 1) % pages
            host.change(area) { fill() }
        }) else emptyArray()
        column.addView(host.scriptSection("Reading together", *turn), host.size(-1f, 36f).margins(host, top = 12f))
        all.drop(circlePage * MOST_CIRCLES).take(MOST_CIRCLES).forEachIndexed { i, circle ->
            val invited = circle.part(Club.id) == Part.INVITED
            val open = { host.open(if (invited) InvitationScreen(host, circle.id) else CircleScreen(host, circle.id)) }
            column.nook(i, circle.book.title, circleText(circle)) {
                if (invited) addView(host.mainButton("Look") { open() }, host.size(92f, TARGET)) else {
                    addView(host.link("Open ›") { open() }, host.size(-2f, TARGET))
                    setOnClickListener { open() }
                }
            }
        }
    }

    private fun circleText(circle: Circle): String {
        val club = Groups.find(circle.club)?.name
        if (club != null && circle.part(Club.id) == Part.INVITED) return "$club reads this"
        if (circle.part(Club.id) == Part.INVITED) {
            val names = listOf("you") + circle.people.filter { it.id != Club.id && it.id != circle.from }.map { it.person }
            return "${circle.find(circle.from)?.person ?: "Somebody"} wants to read this with ${namesText(names, 4)}"
        }
        val new = Together.news(circle).values.sum()
        val all = namesText(circle.people.filter { it.id != Club.id }.map { it.person }, 4)
        return (club ?: if (all.isEmpty()) "Everybody else has left" else "With $all") + if (new == 0) "" else if (new == 1) " · 1 new annotation" else " · $new new annotations"
    }

    private fun members(column: LinearLayout) {
        val all = Club.members.all
        val pages = pageCount(all.size, rows())
        page = page.coerceIn(0, pages - 1)
        val links = ArrayList<View>()
        if (pages > 1) links.add(host.link("Page ${page + 1} of $pages ›") { show((page + 1) % pages) })
        if (!isShort && !connects) links.add(newClub())
        column.addView(host.scriptSection("Members", *links.toTypedArray()), host.size(-1f, 36f).margins(host, top = if (isShort) 10f else if (all.isEmpty()) 30f else 20f))
        if (all.isEmpty()) column.addText("Nobody yet. You connect once, and the two Nooks remember each other.", Type.TEXT, 10f, GREY, 2)
        all.drop(page * rows()).take(rows()).forEachIndexed { i, member ->
            column.nook(i, member.name, detail(member)) {
                if (reachable(member)) {
                    addView(host.link("Books ›") { openBooks(member) }, host.size(-2f, TARGET).margins(host, right = 12f))
                    setOnClickListener { openBooks(member) }
                }
                addView(host.dots { host.open(MemberScreen(host, member.id)) })
            }
        }
    }

    private fun LinearLayout.nook(index: Int, name: String, detail: String, end: LinearLayout.() -> Unit) {
        if (index > 0) addView(host.rule())
        val line = host.row()
        val names = host.column()
        names.addView(host.label(name, Type.ROW, bold = true))
        names.addText(detail, Type.SMALL, 3f, GREY)
        line.addView(names, weight())
        line.end()
        addView(line, host.size(-1f, ROW))
    }

    private fun knock(nook: Nook) = if (nook.isOpen) "Not connected before" else "To connect, open the Book club there too"

    private fun isHere(member: Member) = Club.nook(member.id)?.isOpen == true

    private fun reachable(member: Member) = isHere(member) || Mailbox.isOn && Club.shelves[member.id]?.books != null

    private fun detail(member: Member) = when {
        isHere(member) -> listOf("Here now", booksText(member)).filter { it.isNotEmpty() }.joinToString(" · ")
        reachable(member) -> "Through the mailbox · " + booksText(member)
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
            new == 0 && books.isNotEmpty() -> "${count(books.size)}, you have them all"
            new == books.size -> count(new)
            else -> "${count(books.size)}, $new you don’t have"
        }
    }

    private fun count(books: Int) = if (books == 1) "1 book" else "$books books"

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

    private fun connect(nook: Nook) {
        if (asking) return
        asking = true
        problem = ""
        Club.connect(nook) {
            asking = false
            problem = it
            if (host.shows(this)) status.update(statusText())
        }
        status.update("Asking ${nook.name}…")
    }

    override fun onBooks() = onClub()

    override fun onClub() {
        Club.openDoor()
        if (Club.encounter?.ready == true) {
            asking = false
            problem = ""
            host.open(ConnectScreen(host))
            return
        }
        status.update(statusText())
        // The first invitation changes the whole page.
        if (wasShort != isShort) host.reopen(this) else if (state() != shown) host.change(area) { fill() }
    }

    private var wasShort = false

    private fun show(to: Int) {
        page = to
        host.change(area) { fill() }
    }

    override fun turn(direction: Int) {
        if (page + direction in 0 until pageCount(Club.members.all.size, rows())) show(page + direction)
    }

    override fun onLeave() {
        Club.door = false
    }

    private companion object {
        const val ROW = 64f
        const val MOST_NEW = 2
        const val MOST_CIRCLES = 2
        /** New Nooks and members together. */
        const val ROWS = 5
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
    ClubFieldScreen(host, "Your name", "What others see, such as “Kim’s Nook”.", "Name", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS) {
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
