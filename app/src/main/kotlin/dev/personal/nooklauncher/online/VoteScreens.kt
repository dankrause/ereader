package dev.personal.nooklauncher.online

import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.NoteScreen
import dev.personal.nooklauncher.books.ofPerson
import dev.personal.nooklauncher.catalogs.Owned
import dev.personal.nooklauncher.club.PickScreen
import dev.personal.nooklauncher.club.namesText
import dev.personal.nooklauncher.pages.Blurb
import dev.personal.nooklauncher.pages.TextScreen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.coverView
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.pages.textSection
import dev.personal.nooklauncher.ui.BLACK
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.Stepper
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.outline
import dev.personal.nooklauncher.ui.pageCount
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.weight
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/** Comments as one text, to read page by page. */
private fun InClubPage.commentsText(club: OnlineClub, all: List<Comment>) =
    all.joinToString("\n\n") { "${club.nameOf(it.by, Online.uid)}, ${pastDay(it.at, Online.now)}: ${it.text}" }

/** What a page about something to decide needs. */
abstract class DecidePage(host: MainActivity, clubId: String) : InClubPage(host, clubId) {
    /** The newest comments, and a way to add one. [on] is empty when the vote is over. */
    protected fun LinearLayout.comments(club: OnlineClub, all: List<Comment>, on: String, top: Float, most: Int) {
        val canSay = club.hasComments && on.isNotEmpty()
        if (all.isEmpty() && !canSay) return
        val links = ArrayList<View>()
        if (all.isNotEmpty()) links.add(host.link(if (all.size == 1) "Read it ›" else "All ${all.size} ›") { host.open(TextScreen(host, "Comments", commentsText(club, all), Tool.CLUB)) })
        if (canSay) links.add(host.link("Add yours ›") {
            host.open(NoteScreen(host, "Everybody in ${club.name} can read it", "", Tool.CLUB, "My comment") { text -> Online.act("say", club) { put("on", on).put("text", text) } })
        })
        section("Comments", top, *links.toTypedArray())
        if (all.isEmpty()) addText("None yet", Type.TEXT, 6f, GREY)
        rows(all.takeLast(most)) { one ->
            val box = host.column()
            box.gravity = Gravity.CENTER_VERTICAL
            box.addView(host.label(club.name(one.by), Type.LABEL, bold = true))
            box.addText(one.text, Type.LABEL, 2f, lines = 2)
            addView(box, host.size(-1f, 58f))
        }
    }

    protected fun days(count: Int) = if (count == 1) "1 day" else "$count days"

    protected fun LinearLayout.days(name: String, value: () -> Int, top: Float, step: (Int) -> Unit) {
        val line = host.row()
        line.addView(host.label(name, Type.LABEL), weight())
        line.addView(Stepper(host, days(value())) {
            step(it)
            days(value())
        }, host.size(160f, TARGET))
        addView(line, host.size(-1f, TARGET).margins(host, top = top))
    }

    protected fun LinearLayout.nominee(club: OnlineClub, b: ClubBook, detail: String, height: Float = 76f) {
        val more = host.link("More ›") { host.open(NomineeScreen(host, clubId, b)) }
        book(club, b, 48f, height - 8f, 8f, end = more) { grey(detail, 4f, 1) }
    }

    /** Where a nominee comes from. */
    protected fun from(club: OnlineClub, b: ClubBook) = when {
        b.isNext -> "Next at the moment"
        b.wasEnded > 0 -> "From ${club.name(b.by).you()} · read ${pastDay(b.wasEnded, now)}, on the club shelf"
        b.note.isNotEmpty() -> "From ${club.name(b.by).you()}: “${b.note.replace('\n', ' ')}”"
        else -> "From ${club.name(b.by).you()}"
    }
}

/** Puts one of your books forward ("round" begins a round, "add" joins one), or as a curator makes it the next one ("next"). */
class NominateScreen(host: MainActivity, clubId: String, private val what: String, private val mine: Book) : DecidePage(host, clubId) {
    override val title = if (what == "next") "The next book" else if (what == "round") "Propose a book" else "Add a book"
    override fun words(club: OnlineClub) = club.name + if (what == "round") " · everybody can add one, then you vote" else ""
    /** Your own note about the book as it is, new words, or none. */
    private var mode = if (mine.note.isEmpty()) 2 else 0
    private var text = mine.note
    private var add = 7
    private var vote = 7
    private var refused: String? = null
    private var busy = false

    override fun state(): Any? = listOf(mode, text, refused, busy)

    override fun build(): View {
        // So that you hear at once when it can't be shared, and not after writing about it.
        if (refused == null) Online.check(mine) {
            refused = it
            if (it.isNotEmpty() && host.shows(this)) redraw()
        }
        return super.build()
    }

    override fun LinearLayout.fill(club: OnlineClub) {
        val line = host.row()
        line.addView(host.coverView(mine, box(60f, 86f)))
        val words = host.column()
        words.addView(host.text(mine.title, Type.ROW, 2, bold = true))
        words.addText(mine.authors, Type.LABEL, 3f)
        words.grey(mine.details, 4f, 1)
        line.addView(words, weight().margins(host, left = 16f))
        addView(line, host.size(-1f, 88f).margins(host, top = 10f))
        val refused = refused.orEmpty()
        if (refused.isNotEmpty()) return addText(refused, Type.MEDIUM, 18f, lines = 3)
        heading("A note for the others", 16f)
        options(listOf("My note", "Write a new one", "No note"), mode, 360f, 10f) { pick(it) }
        if (mode == 2) addText("The others see the title, the cover and the description.", Type.TEXT, 12f, GREY, 2) else {
            val box = host.column()
            box.background = host.outline()
            box.setPadding(host.dp(14f), host.dp(10f), host.dp(14f), host.dp(10f))
            box.addView(Blurb(host, text.ifEmpty { "Nothing written yet" }, Type.TEXT, 1.2f), LinearLayout.LayoutParams(MATCH, MATCH))
            box.setOnClickListener { write() }
            addView(box, host.size(-1f, 116f).margins(host, top = 12f))
            val under = host.row()
            under.addView(host.text("This is what the others will read. Your own note stays as it is.", Type.SMALL, 2, color = GREY), weight())
            under.end(host.link("Edit ›") { write() })
            addView(under, host.size(-1f, TARGET).margins(host, top = 4f))
        }
        if (what == "round") {
            heading("Time to answer", 14f)
            days("For adding books", { add }, 8f) { add = (add + it).coerceIn(1, 60) }
            days("For the vote", { vote }, 8f) { vote = (vote + it).coerceIn(1, 60) }
        }
        val go = if (busy) "One moment…" else if (what == "next") "Make it the next book" else if (what == "round") "Propose this book" else "Add this book"
        buttons(22f, Pair(host.mainButton(go) { go(club) }, 190f))
        if (what == "next") grey(if (club.current == null) "It begins at once, as there is no current book." else club.next?.let { "It takes the place of “${it.title}”." }.orEmpty(), 10f)
        else grey("The file goes to the club only if this book is chosen.", 10f)
    }

    private fun pick(to: Int) {
        mode = to
        if (to == 0) text = mine.note
        if (to == 1) {
            text = ""
            return write()
        }
        redraw()
    }

    private fun write() = host.open(NoteScreen(host, "For everybody in ${club?.name.orEmpty()}", text, Tool.CLUB, "A note for the others") {
        text = it
        mode = if (it.isEmpty()) 2 else if (it == mine.note) 0 else 1
    })

    private fun go(club: OnlineClub) {
        if (busy) return
        busy = true
        redraw()
        Online.nominate(club, what, mine, if (mode == 2) "" else text, Pair(add, vote)) { why ->
            busy = false
            if (!host.shows(this)) return@nominate
            if (why.isEmpty()) host.back(2) else {
                refused = why
                redraw()
            }
        }
    }
}

/** A book somebody put forward. */
class NomineeScreen(host: MainActivity, clubId: String, private val b: ClubBook) : DecidePage(host, clubId) {
    override val title = "A book for the club"
    override fun words(club: OnlineClub) = if (b.isNext) "The next book at the moment" else "Put forward by ${club.name(b.by).you()}"

    override fun LinearLayout.fill(club: OnlineClub) {
        book(club, b, 120f, 176f, 8f, big = true) {
            grey(b.details, 6f, 1)
            if (b.wasEnded > 0) grey("The club read it ${pastDay(b.wasEnded, now)}.", 6f, 2)
            Owned(store.books).find(b.entry)?.let { grey("You have this book.", 6f, 1) }
        }
        if (b.note.isNotEmpty()) host.textSection(this, if (b.by == uid) "Your note" else ofPerson(club.name(b.by), "note"), b.note, 7, Tool.CLUB)
        if (b.about.isNotEmpty()) host.textSection(this, "About", b.about, 8, Tool.CLUB)
    }
}

/** The round for the next book: first everybody adds one or passes, then all rank them. */
class RoundScreen(host: MainActivity, clubId: String) : DecidePage(host, clubId) {
    override val title = "Next book"
    private var page = 0
    /** Your order while you tap, until it is sent. */
    private var order: List<String>? = null
    private var changesTime = false

    override fun words(club: OnlineClub): String {
        val r = club.round ?: return club.name
        return if (r.isVote) "Step 2 of 2: the vote · " + if (r.mine != null && Online.waiting(clubId, "rank").isEmpty()) "until ${dayName(r.until, now)}" else deadline(r.until, now, "to count your vote") else "Step 1 of 2: adding books · " + if (uid in r.answers) "until ${dayName(r.until, now)}" else deadline(r.until, now, "to take part")
    }

    override fun more(club: OnlineClub) = listOf(page, order, changesTime, Online.waiting(clubId, "add").size)

    override fun LinearLayout.fill(club: OnlineClub) {
        val r = club.round
        if (r == null) {
            addText("This round is over.", Type.TEXT, 14f)
            club.decided.firstOrNull { it.kind == "next" }?.let { d -> buttons(14f, Pair(host.mainButton("See the result") { host.open(DecisionScreen(host, clubId, d.id)) }, 150f)) }
            return
        }
        if (changesTime) return time(club, r)
        if (r.isVote) vote(club, r) else add(club, r)
    }

    private fun mayChangeTime(club: OnlineClub, r: Round) = r.by == uid || club.isMine

    private fun timeLink(club: OnlineClub, r: Round): Array<View> = if (!mayChangeTime(club, r)) emptyArray() else arrayOf(host.link("Change the time ›") {
        changesTime = true
        redraw()
    })

    private fun LinearLayout.time(club: OnlineClub, r: Round) {
        var left = ((r.until - now) / 86_400_000.0).roundToInt().coerceIn(1, 60)
        var vote = 7
        heading("How much time from today?", 14f)
        days(if (r.isVote) "For the vote" else "For adding books", { left }, 10f) { left = (left + it).coerceIn(1, 60) }
        if (!r.isVote) days("Then for the vote", { vote }, 8f) { vote = (vote + it).coerceIn(1, 60) }
        buttons(20f, Pair(host.mainButton("Save") {
            Online.act("until", club) {
                put("days", left)
                if (!r.isVote) put("voteDays", vote)
            }
            changesTime = false
            redraw()
        }, 110f), Pair(host.button("Cancel") {
            changesTime = false
            redraw()
        }, 110f))
    }

    private fun LinearLayout.add(club: OnlineClub, r: Round) {
        val mine = r.answers[uid]
        val waits = Online.waiting(clubId, "add").isNotEmpty()
        addText(when {
            waits -> "Your book goes out with the next connection."
            mine == "book" -> "You have added a book. You can still put another one in its place."
            mine == "pass" -> "You passed. You can still add a book."
            else -> "${club.name(r.by)} began this round. Add a book, or pass."
        }, Type.TEXT, 10f, lines = 2)
        val add = Pair<View, Float>(if (mine == null) host.mainButton("Add a book") { choose() } else host.button(if (mine == "book") "Another book" else "Add a book") { choose() }, 130f)
        if (mine == null && !waits) buttons(10f, add, Pair(host.button("Pass") { Online.act("pass", club) }, 100f)) else buttons(10f, add)
        val books = r.books + listOfNotNull(club.next)
        val pages = pageCount(books.size, ADDED)
        page = page.coerceIn(0, pages - 1)
        section("Put forward so far", 12f, *turnLink(page, pages) {
            page = it
            redraw()
        })
        rows(books.drop(page * ADDED).take(ADDED)) { b -> nominee(club, b, if (b === club.next) "Next at the moment, so it is in the vote by itself" else from(club, b)) }
        section("Answers", 10f)
        fun names(all: List<String>) = namesText(all.map { club.name(it) }, 4)
        val added = r.answers.filterValues { it == "book" }.keys.toList()
        val passed = (r.answers.keys - added).toList()
        val open = club.members.map { it.id } - r.answers.keys
        addText(listOf(
            "${names(added)} added a book.", if (passed.isEmpty()) "" else "${names(passed)} passed.",
            if (open.isEmpty()) "" else if (open.size == 1) "${names(open)} ${if (open[0] == uid) "haven’t" else "hasn’t"} answered." else "${names(open)} haven’t answered."
        ).filter { it.isNotEmpty() }.joinToString(" "), Type.TEXT, 6f, lines = 2)
        grey("The vote begins once everybody has answered, or the time is up.", 5f, 1)
        bottom(comments(club, r), *timeLink(club, r))
    }

    private fun comments(club: OnlineClub, r: Round): View = host.link(if (r.comments.isEmpty()) "Comments ›" else "Comments (${r.comments.size}) ›") { host.open(CommentsScreen(host, clubId, r.id)) }

    private fun choose() = host.open(PickScreen(host, "Add a book") { host.open(NominateScreen(host, clubId, "add", it)) })

    private fun LinearLayout.vote(club: OnlineClub, r: Round) {
        val count = "${r.voted.size} of ${club.members.size} have voted."
        if (r.books.size == 1) {
            val b = r.books[0]
            addText("Only one book was put forward. Should it be the next one?", Type.TEXT, 12f, lines = 2)
            nominee(club, b, from(club, b))
            options(listOf("Yes", "No"), r.mine?.let { if (it.isEmpty()) 1 else 0 } ?: -1, 200f, 16f) { no -> send(club, if (no == 1) emptyList() else listOf(b.id)) }
            grey((if (r.isSecret) "Secret vote: only the result is shown. " else "Everybody can see how you vote. ") + "You can change it until the vote ends. $count", 12f)
            return bottom(comments(club, r), *timeLink(club, r))
        }
        val now = order ?: r.mine ?: emptyList()
        addText("Tap the books in the order you like them. Leave out those you don’t want. Tap a number to take it back.", Type.TEXT, 8f, lines = 2)
        val pages = pageCount(r.books.size, RANKED)
        page = page.coerceIn(0, pages - 1)
        rows(r.books.drop(page * RANKED).take(RANKED)) { b ->
            val at = now.indexOf(b.id)
            val line = host.row()
            val number = host.label(if (at < 0) "" else "${at + 1}", Type.ROW, bold = true).apply {
                gravity = Gravity.CENTER
                background = host.outline(stroke = if (at < 0) 1f else 2.5f)
            }
            line.addView(number, host.size(34f, 34f))
            val words = host.column()
            words.nominee(club, b, from(club, b), 74f)
            line.addView(words, weight().margins(host, left = 14f))
            val tap = {
                order = if (at < 0) now + b.id else now - b.id
                redraw()
            }
            line.setOnClickListener { tap() }
            addView(line, host.size(-1f, 78f))
        }
        val isNew = now != r.mine
        val buttons = ArrayList<Pair<View, Float>>()
        if (isNew) buttons.add(Pair(host.mainButton(if (now.isEmpty()) "I like none of them" else "Send my vote") { send(club, now) }, 160f))
        if (now.isNotEmpty()) buttons.add(Pair(host.button("Start again") {
            order = emptyList()
            redraw()
        }, 110f))
        if (pages > 1) buttons.add(Pair(host.link("Page ${page + 1} of $pages ›") {
            page = (page + 1) % pages
            redraw()
        }, 110f))
        if (buttons.isNotEmpty()) buttons(10f, *buttons.toTypedArray())
        grey((if (isNew) "" else if (Online.waiting(clubId, "rank").isEmpty()) "Your vote is in. " else "Your vote is saved, and goes out with the next connection. ") +
            (if (r.isSecret) "Secret vote: nobody sees it, and it is deleted when the vote ends. " else "Everybody can see how you vote. ") + "You can change it until then. $count", 8f)
        bottom(comments(club, r), *timeLink(club, r))
    }

    private fun send(club: OnlineClub, books: List<String>) {
        order = null
        Online.act("rank", club) { put("books", JSONArray(books)) }
    }

    override fun turn(direction: Int) {
        val r = club?.round ?: return
        val pages = if (r.isVote) pageCount(r.books.size, RANKED) else pageCount(r.books.size + if (club?.next == null) 0 else 1, ADDED)
        if (page + direction !in 0 until pages) return
        page += direction
        redraw()
    }

    private companion object {
        const val ADDED = 3
        const val RANKED = 4
    }
}

/** The comments on a round. Those on other proposals are on their page. */
class CommentsScreen(host: MainActivity, clubId: String, private val round: String) : DecidePage(host, clubId) {
    override val title = "Comments"
    override fun words(club: OnlineClub) = "The next book · ${club.name}"

    override fun LinearLayout.fill(club: OnlineClub) {
        val r = club.round?.takeIf { it.id == round }
        val all = r?.comments ?: club.decided.firstOrNull { it.id == round }?.comments.orEmpty()
        if (!club.hasComments) grey("Comments are turned off in this club now.", 8f)
        comments(club, all, if (r == null) "" else round, 4f, 6)
        if (r == null && all.isEmpty()) addText("There were none.", Type.TEXT, 12f)
    }
}

/** What is open, and what you can propose. */
class ProposalsScreen(host: MainActivity, clubId: String) : DecidePage(host, clubId) {
    override val title = "Proposals"
    override fun words(club: OnlineClub) = club.name + " · " + if (!club.isCurated) "what passes, happens" else if (club.isMine) "advice for you" else "advice for ${club.name(club.curator)}"
    private var page = 0

    override fun more(club: OnlineClub) = listOf(page, Online.waiting(clubId, "propose", "round").size)

    private fun LinearLayout.small(name: String, why: String, action: View?) {
        val line = host.row()
        val words = host.column()
        words.addView(host.label(name, Type.TEXT, bold = true))
        words.addText(why, Type.SMALL, 1f, GREY)
        line.addView(words, weight())
        if (action != null) line.end(action) else line.end(host.label("Open now", Type.SMALL, color = GREY).apply { gravity = Gravity.CENTER_VERTICAL })
        addView(line, host.size(-1f, 41f))
    }

    override fun LinearLayout.fill(club: OnlineClub) {
        val lines = listOfNotNull(club.round?.let { r -> Triple("The next book", if (r.isVote) "${r.voted.size} of ${club.members.size} have voted · until ${dayName(r.until, now)}" else "Books can be added until ${dayName(r.until, now)}") { host.open(RoundScreen(host, clubId)) } }) +
            club.proposals.sortedByDescending { it.isAsked && it.who == uid }.map { p ->
                Triple(club.change(p), "From ${club.name(p.by).you()} · " + if (p.isAsked) "waits for ${club.name(p.who).you()}" else "${p.voted.size} of ${club.members.size} have voted · until ${dayName(p.until, now)}") {
                    host.open(if (p.isAsked && p.who == uid) OfferScreen(host, clubId, p.id) else ProposalScreen(host, clubId, p.id))
                }
            }
        val pages = pageCount(lines.size, ROWS)
        page = page.coerceIn(0, pages - 1)
        section("Open", 4f, *turnLink(page, pages) {
            page = it
            redraw()
        })
        if (lines.isEmpty()) addText("Nothing at the moment", Type.TEXT, 6f, GREY)
        rows(lines.drop(page * ROWS).take(ROWS)) { (name, detail, go) -> person(name, detail, 46f) { end(host.link("Open ›") { go() }) } }
        section(if (club.isMine) "Ask everybody" else "Make a proposal", 10f)
        val current = club.current
        fun isOpen(kind: String) = club.proposals.any { it.kind == kind } || Online.waiting(clubId, "propose").any { it.text("kind") == kind }
        fun propose(kind: String, more: JSONObject.() -> Unit = {}): View? = if (isOpen(kind)) null else host.confirmButton("Propose", "Sure?") { Online.act("propose", club) { put("kind", kind).more() } }.apply { minimumWidth = host.dp(80f) }
        val all = ArrayList<Triple<String, String, View?>>()
        all.add(Triple("The next book", "Everybody can add one, then you vote", if (club.round != null || Online.waiting(clubId, "round").isNotEmpty()) null else host.link("Propose ›") {
            host.open(PickScreen(host, "Propose a book") { host.open(NominateScreen(host, clubId, "round", it)) })
        }))
        if (!club.isMine) {
            if (current != null) {
                all.add(Triple("Finish the current book", "${current.title} goes on the club shelf", propose("finish")))
                all.add(Triple("Set a reading target", goalText(club.goal) + " now", if (isOpen("target")) null else host.link("Propose ›") { host.open(GoalScreen(host, clubId)) }))
            }
            all.add(Triple(if (club.isSecret) "Public votes" else "Secret votes", if (club.isSecret) "They are secret now" else "They are public now", propose("votes") { put("secret", !club.isSecret) }))
            all.add(Triple(if (club.hasComments) "Turn comments off" else "Turn comments on", if (club.hasComments) "They are on now" else "They are off now", propose("comments") { put("on", !club.hasComments) }))
            all.add(Triple("Make somebody curator", "Then that person decides", if (isOpen("curator")) null else host.link("Choose ›") { host.open(PeopleScreen(host, clubId)) }))
            all.add(Triple(if (club.banned.isEmpty()) "Ban somebody" else "Ban somebody, or lift a ban", "Banned people can’t come back", host.link("Choose ›") { host.open(PeopleScreen(host, clubId)) }))
            if (club.isCurated) all.add(Triple("Become a Round Table club", "Then everybody decides", propose("round")))
        }
        rows(all) { (name, why, action) -> small(name, why, action) }
        bottom(host.link("Decided earlier ›") { host.open(DecidedScreen(host, clubId)) })
    }

    private companion object {
        const val ROWS = 2
    }
}

/** One proposal, with your vote and the comments. */
class ProposalScreen(host: MainActivity, clubId: String, private val proposal: String) : DecidePage(host, clubId) {
    override val title = "Proposal"
    private fun OnlineClub.find() = proposals.firstOrNull { it.id == proposal }

    override fun words(club: OnlineClub): String {
        val p = club.find() ?: return club.name
        return "From ${club.name(p.by).you()} · " + if (p.isAsked) "waits for ${club.name(p.who).you()}" else if (p.mine != null && !Online.waitsFor("vote", "id", p.id)) "until ${dayName(p.until, now)}" else deadline(p.until, now, "to count your vote")
    }

    override fun LinearLayout.fill(club: OnlineClub) {
        val p = club.find()
        if (p == null) {
            val d = club.decided.firstOrNull { it.id == proposal }
            addText(if (d == null) "This vote is over." else "This vote is over. ${outcomeText(d)}.", Type.TEXT, 14f, lines = 2)
            return
        }
        addView(host.text(club.change(p), Type.LARGE, 3, bold = true), host.size(-1f, -2f).margins(host, top = 12f))
        val now = when (p.kind) {
            "finish" -> "It goes on the club shelf, and the next book begins."
            "target" -> "For ${club.current?.title.orEmpty()}. Now: ${goalText(club.goal).replaceFirstChar { it.lowercase() }}."
            "votes" -> if (p.to) "Then only the results show. This counts for later proposals." else "Then everybody sees who voted for what. This counts for later proposals."
            "comments" -> if (p.to) "" else "Old comments can still be read."
            "curator" -> "It becomes a Curated club, where ${club.name(p.who).you()} decide${if (p.who == uid) "" else "s"} alone."
            "ban" -> "${club.name(p.who)} would have to leave, and can’t come back unless the ban is lifted."
            "unban" -> "They could be invited again."
            "round" -> "There is no curator then, and what passes, happens."
            else -> ""
        }
        addText(now, Type.TEXT, 8f, lines = 3)
        val rule = if (club.isCurated) "Advisory: ${club.name(club.curator).you()} see${if (club.isMine) "" else "s"} the result and decide${if (club.isMine) "" else "s"}." else "At least half of the club has to vote, and more than half of the votes decide. A tie changes nothing."
        grey(rule, 8f)
        when {
            p.isAsked -> addText("The vote begins once ${club.name(p.who).you()} say${if (p.who == uid) "" else "s"} yes to being the curator.", Type.TEXT, 16f, lines = 2)
            p.kind == "ban" && p.who == uid -> addText("You can’t vote on this one.", Type.TEXT, 16f)
            else -> {
                options(listOf("For", "Against"), p.mine?.let { if (it) 0 else 1 } ?: -1, 240f, 16f) { no -> Online.act("vote", club) { put("id", p.id).put("yes", no == 0) } }
                grey((if (Online.waitsFor("vote", "id", p.id)) "Your vote is saved, and goes out with the next connection. " else if (p.mine != null) "Your vote is in. " else "") +
                    "${p.voted.size} of ${club.members.size} have voted. " + if (p.isSecret) "Only the result is shown." else "Everybody can see who voted for what.", 8f)
            }
        }
        if (!p.isSecret && p.votes.isNotEmpty()) grey(votesText(club, p.votes), 6f)
        val buttons = ArrayList<Pair<View, Float>>()
        if (club.isMine) buttons.add(Pair(host.confirmButton(if (p.isAsked) "Offer it now" else "Do it now", "Tap again") { Online.act("follow", club) { put("id", p.id).put("yes", true) } }, 120f))
        if (p.by == uid) buttons.add(Pair(host.confirmButton("Take it back", "Tap again") { Online.act("withdraw", club) { put("id", p.id) } }, 120f))
        if (buttons.isNotEmpty()) buttons(14f, *buttons.toTypedArray())
        comments(club, p.comments, p.id, 16f, 3)
    }
}

private fun votesText(club: OnlineClub, votes: Map<String, Boolean>): String {
    fun names(yes: Boolean) = votes.filterValues { it == yes }.keys.map { club.nameOf(it, Online.uid) }
    return listOf(Pair("For", names(true)), Pair("Against", names(false))).filter { it.second.isNotEmpty() }.joinToString(". ") { "${it.first}: ${namesText(it.second, 8)}" }
}

/** Somebody wants you as curator: for a [proposal], or the curator offers it. */
class OfferScreen(host: MainActivity, clubId: String, private val proposal: String?) : DecidePage(host, clubId) {
    override val title = "Be the curator?"

    override fun LinearLayout.fill(club: OnlineClub) {
        val p = club.proposals.firstOrNull { it.id == proposal && it.isAsked && it.who == uid }
        if (p == null && (proposal != null || club.offeredTo != uid)) return addText("This has been answered.", Type.TEXT, 14f)
        addText(if (p != null) "${club.name(p.by)} proposes that you become the curator. If you say yes, the others vote on it." else "${club.name(club.curator)} offers you the club. If you say yes, you are the curator from then on.", Type.MEDIUM, 14f, lines = 3)
        addText("A curator chooses the books, sets the target, and can invite and ban people. The proposals of the others are advice. If a curator leaves or doesn’t connect for 90 days, everybody decides again.", Type.TEXT, 14f, lines = 5)
        fun answer(yes: Boolean) {
            Online.act("accept", club) {
                if (p != null) put("id", p.id)
                put("yes", yes)
            }
            host.back()
        }
        buttons(22f, Pair(host.mainButton("Yes, I would") { answer(true) }, 140f), Pair(host.button("No, thanks") { answer(false) }, 120f))
    }
}

class DecidedScreen(host: MainActivity, clubId: String) : DecidePage(host, clubId) {
    override val title = "Decided earlier"
    private var page = 0
    override fun more(club: OnlineClub) = page

    override fun LinearLayout.fill(club: OnlineClub) {
        val all = club.decided
        if (all.isEmpty()) return addText("Nothing yet", Type.TEXT, 14f, GREY)
        val pages = pageCount(all.size, ROWS)
        page = page.coerceIn(0, pages - 1)
        rows(all.drop(page * ROWS).take(ROWS)) { d ->
            person(club.title(d), "${outcomeText(d)} · ${pastDay(d.at, now)}", 52f) { if (d.kind != "left" && d.kind != "absent") end(host.link("Open ›") { host.open(DecisionScreen(host, clubId, d.id)) }) }
        }
        bottom(*turnLink(page, pages) {
            page = it
            redraw()
        })
    }

    override fun turn(direction: Int) {
        if (page + direction !in 0 until pageCount(club?.decided?.size ?: 0, ROWS)) return
        page += direction
        redraw()
    }

    private companion object {
        const val ROWS = 9
    }
}

/** How a vote ended. For the curator, also what to do about it. [from] is there for something that is over for long. */
class DecisionScreen(host: MainActivity, clubId: String, private val decision: String, private val from: Decision? = null) : DecidePage(host, clubId) {
    override val title get() = if (find()?.kind == "next") "Next book" else "Result"
    private fun find() = club?.decided?.firstOrNull { it.id == decision } ?: from

    override fun words(club: OnlineClub): String {
        val d = find() ?: return club.name
        return "${club.name} · the vote ended ${pastDay(d.at, now)}" + if (d.voted > 0) " · ${d.voted} of ${d.of} voted" else ""
    }

    override fun LinearLayout.fill(club: OnlineClub) {
        val d = find() ?: return addText("This isn’t known any more.", Type.TEXT, 14f)
        if (d.kind == "next") next(club, d) else {
            addView(host.text(club.title(d), Type.LARGE, 3, bold = true), host.size(-1f, -2f).margins(host, top = 12f))
            addText(outcomeText(d) + ".", Type.TEXT, 8f, lines = 2)
            if (d.votes.isNotEmpty()) grey(votesText(club, d.votes), 6f)
        }
        if (club.isMine && d.isOpen) {
            fun follow(yes: Boolean) = Online.act("follow", club) { put("id", d.id).put("yes", yes) }
            if (Online.waitsFor("follow", "id", d.id)) addText("Goes out with the next connection.", Type.TEXT, 16f) else {
                buttons(18f, Pair(host.mainButton("Do it") { follow(true) }, 120f), Pair(host.button("Put it aside") { follow(false) }, 120f))
                grey("This is advice. You decide.", 8f)
            }
        }
        comments(club, d.comments, "", 14f, if (d.kind == "next") 1 else 4)
    }

    private fun LinearLayout.next(club: OnlineClub, d: Decision) {
        val winner = d.books.firstOrNull { it.id == d.winner }
        section(if (winner == null) "No book won" else if (d.isAdvice) "The club’s advice" else "It’s decided", 4f)
        if (winner == null) addText(if (d.voted == 0) "Nobody voted." else "None of them got enough votes.", Type.TEXT, 8f)
        else book(club, winner, 84f, 120f, 8f, big = true) {
            grey(if (winner.isNext) "It stays the next book." else "Put forward by ${club.name(winner.by).you()}.", 6f, 1)
            (listOfNotNull(club.next, club.current).firstOrNull { it.id == winner.id })?.let { grey(fileLine(club, it), 4f, 2) }
        }
        section("How it went", 12f)
        val names = d.books.associate { it.id to it.title }
        if (d.books.size == 1) addText("${d.yes} for, ${d.no} against", Type.TEXT, 8f)
        // The first counts, and the last one that decided it.
        val shown = if (d.counts.size <= MOST_COUNTS) d.counts else d.counts.take(MOST_COUNTS - 1) + d.counts.last()
        val rows = maxOf(2, MOST_BARS / maxOf(1, shown.size))
        for (count in shown) {
            val number = d.counts.indexOf(count) + 1
            if (d.counts.size > 1) addText("Count $number", Type.LABEL, 10f)
            val all = count.votes.entries.sortedByDescending { it.value }
            val most = maxOf(1, all.sumOf { it.value })
            for ((book, votes) in all.take(rows)) {
                val line = host.row()
                line.addView(host.label(names[book].orEmpty(), Type.TEXT), weight())
                line.addView(Bar(host, votes.toFloat() / most), host.size(150f, 12f).margins(host, left = 12f))
                line.addView(host.label("$votes", Type.TEXT, bold = true).apply { gravity = Gravity.END }, host.size(28f, -2f))
                addView(line, host.size(-1f, 25f))
            }
            if (count.out.isNotEmpty() && count !== d.counts.last()) grey(namesText(count.out.map { names[it].orEmpty() }, 3) + if (count.out.size == 1) " drops out." else " drop out.", 3f, 1)
        }
        if (d.counts.size > 1) grey("After each count, the books with the fewest votes drop out, and their votes go to the next choice.", 6f, 2)
    }

    /** A share of the votes. */
    private class Bar(host: MainActivity, private val share: Float) : View(host) {
        private val paint = Paint().apply { color = BLACK }
        private val line = host.dp(1f).toFloat()

        override fun onDraw(canvas: Canvas) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = line
            canvas.drawRect(line / 2, line / 2, width - line / 2, height - line / 2, paint)
            paint.style = Paint.Style.FILL
            canvas.drawRect(0f, 0f, width * share, height.toFloat(), paint)
        }
    }

    private companion object {
        const val MOST_COUNTS = 3
        const val MOST_BARS = 9
    }
}
