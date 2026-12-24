package dev.personal.nooklauncher.online

import android.view.View
import android.widget.LinearLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.HighlightsScreen
import dev.personal.nooklauncher.books.annotations
import dev.personal.nooklauncher.books.current
import dev.personal.nooklauncher.books.toJson
import dev.personal.nooklauncher.club.PickScreen
import dev.personal.nooklauncher.club.TalkPage
import dev.personal.nooklauncher.club.Talked
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.BLACK
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.Stepper
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.pageCount
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import kotlin.math.ceil
import org.json.JSONObject

/** One club: its books, and what there is to decide. */
class OnlineClubScreen(host: MainActivity, clubId: String) : InClubPage(host, clubId) {
    override val title get() = club?.name ?: "Club"

    override fun build() = super.build().also { Online.freshen() }

    override fun words(club: OnlineClub) =
        kindText(club) + (if (club.isMine) " · you are the curator" else if (club.isCurated) " · ${club.name(club.curator)} decides" else "") + " · ${peopleText(club.members.size)} · ${metText().replaceFirstChar { it.lowercase() }}"

    private fun peopleText(count: Int) = if (count == 1) "only you" else "$count people"

    override fun more(club: OnlineClub) = listOf(
        listOfNotNull(club.current, club.next).map { b -> listOf(Online.loading[b.hash], Online.copy(club, b)?.let { it.path + it.percent }, Online.similar(club, b)?.path, Online.fresh(club, b).values.sum()) },
        Online.waiting(clubId, "round", "add", "propose", "next", "finish", "pass").size
    )

    override fun LinearLayout.fill(club: OnlineClub) {
        val current = club.current
        section("Current", 2f, *if (current == null) emptyArray() else arrayOf<View>(host.link("About this book ›") { host.open(ClubBookScreen(host, clubId, current.id)) }))
        if (current == null) addText("No book at the moment. The next one begins as soon as it is chosen.", Type.TEXT, 10f, GREY, 2)
        else book(club, current, 84f, 120f, 6f, big = true) { current(club, current) }
        val next = club.next
        val change = if (club.isMine) arrayOf<View>(host.link(if (next == null) "Choose ›" else "Change ›") { choose("next") }) else emptyArray()
        val about = if (next == null) emptyArray() else arrayOf<View>(host.link("About ›") { host.open(ClubBookScreen(host, clubId, next.id)) })
        section("Next", 8f, *change, *about)
        if (next == null) addText(if (club.round != null) "Being chosen, see below." else "Not chosen yet", Type.TEXT, 6f, GREY)
        else book(club, next, 44f, 64f, 6f) { grey(fileLine(club, next).let { if (it == "On this Nook." && club.current != null) "On this Nook. Opens here when the current book is finished." else it }, 4f, 1) }
        decide(club)
        val links = ArrayList<View>()
        links.add(host.link("Club shelf ›") { host.open(ShelfScreen(host, clubId)) })
        links.add(host.link("People ›") { host.open(PeopleScreen(host, clubId)) })
        if (club.mayInvite(uid)) links.add(host.link("Invite ›") { host.open(InviteScreen(host, clubId)) })
        links.add(host.link("Settings ›") { host.open(ClubSettingsScreen(host, clubId)) })
        bottom(*links.toTypedArray())
    }

    private fun LinearLayout.current(club: OnlineClub, b: ClubBook) {
        val copy = Online.copy(club, b)
        grey(if (copy == null || Online.loading[b.hash] != null) fileLine(club, b) else goalLine(club, b), 6f, 1)
        val line = host.row()
        if (copy != null) line.addView(host.mainButton("Read") { host.read(copy) }, host.size(96f, ACTION))
        else if (Online.similar(club, b) != null || b.isWaiting && b.asks) line.addView(host.mainButton("Look") { host.open(ClubBookScreen(host, clubId, b.id)) }, host.size(96f, ACTION))
        if (club.isMine) line.addView(host.confirmButton("Finish it", "Tap again") { Online.act("finish", club) { put("book", b.id) } }, host.size(100f, ACTION).margins(host, left = if (line.childCount == 0) 0f else 12f))
        val new = Online.fresh(club, b).values.sum()
        if (new > 0) line.addView(host.label(if (new == 1) "1 new annotation" else "$new new annotations", Type.LABEL, bold = true), host.size(-2f, -2f).margins(host, left = if (line.childCount == 0) 0f else 16f))
        if (line.childCount > 0) addView(line, host.size(-1f, ACTION).margins(host, top = 8f))
    }

    /** Something to decide, for the list: [first] is what waits for you. */
    private class Item(val name: String, val detail: String, val first: Boolean, val action: String, val go: () -> Unit)

    private fun LinearLayout.decide(club: OnlineClub) {
        val items = ArrayList<Item>()
        if (club.offeredTo == uid) items.add(Item("Would you be the curator?", "${club.name(club.curator)} offers you the club", true, "Look") { host.open(OfferScreen(host, clubId, null)) })
        club.round?.let { r ->
            val open = Online.undecided(r, club)
            items.add(Item(
                "The next book", when {
                    !r.isVote && uid !in r.answers -> deadline(r.until, now, "to take part")
                    !r.isVote -> "Books can be added until ${dayName(r.until, now)}"
                    r.mine == null -> deadline(r.until, now, "to count your vote")
                    else -> "${r.voted.size} of ${club.members.size} have voted · until ${dayName(r.until, now)}"
                }, open, if (r.isVote && open) "Vote" else if (open) "Answer" else "Open ›"
            ) { host.open(RoundScreen(host, clubId)) })
        }
        // What only you can answer comes first.
        for (p in club.proposals.sortedByDescending { it.isAsked && it.who == uid }) {
            val open = Online.undecided(p)
            val by = "From ${club.name(p.by).you()}"
            items.add(when {
                p.isAsked && p.who == uid -> Item("Would you be the curator?", "${club.name(p.by)} proposes you", true, "Look") { host.open(OfferScreen(host, clubId, p.id)) }
                p.isAsked -> Item(club.change(p), "Waits until ${club.name(p.who).you()} says yes", false, "Open ›") { host.open(ProposalScreen(host, clubId, p.id)) }
                else -> Item(club.change(p), (if (club.isCurated) "$by · advisory" else by) + " · " + if (open) deadline(p.until, now, "to count your vote").replaceFirstChar { it.lowercase() } else "until ${dayName(p.until, now)}", open, if (open) "Vote" else "Open ›") {
                    host.open(ProposalScreen(host, clubId, p.id))
                }
            })
        }
        if (club.isMine) for (d in club.decided.filter { it.isOpen }) items.add(Item(club.title(d), outcomeText(d), true, "Look") { host.open(DecisionScreen(host, clubId, d.id)) })
        items.sortByDescending { it.first }
        section(if (club.isMine) "Suggestions" else "To decide", 8f, host.link(if (items.size > ROWS) "All ${items.size} ›" else "All proposals ›") { host.open(ProposalsScreen(host, clubId)) })
        rows(items.take(ROWS)) { one ->
            person(one.name, one.detail, 50f) {
                end(if (one.first) host.mainButton(one.action, one.go) else host.link(one.action, one.go), if (one.first) 80f else -2f)
                setOnClickListener { one.go() }
            }
        }
        val waits = Online.waiting(clubId, "round").isNotEmpty()
        if (items.isEmpty()) addText(if (waits) "Your proposal goes out with the next connection." else "Nothing at the moment", Type.TEXT, 6f, GREY)
        if (club.round == null && !waits && items.size < ROWS) buttons(8f, Pair(host.button(if (club.isMine) "Ask everybody for books" else "Propose the next book") { choose("round") }, 200f))
    }

    private fun choose(what: String) = host.open(PickScreen(host, if (what == "next") "The next book" else "Propose a book") { host.open(NominateScreen(host, clubId, what, it)) })

    private companion object {
        const val ROWS = 2
    }
}

fun OnlineClub.title(d: Decision) = changeText(d.kind, d.goal, d.to, d.who, current?.title.orEmpty()) { nameOf(it, Online.uid) }

/** The current or the next book of a club: the file, the target, and who reads it. */
class ClubBookScreen(host: MainActivity, clubId: String, private val book: String) : InClubPage(host, clubId) {
    override val title get() = club?.book(book)?.title ?: "A club book"
    private var page = 0
    private var news = ""
    private var said = ""

    override fun words(club: OnlineClub): String {
        val b = club.book(book) ?: return club.name
        return listOf(club.name, if (b === club.current) "current book" else if (b === club.next) "next book" else "finished", b.details).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    override fun more(club: OnlineClub) = club.book(book)?.let { b ->
        val copy = Online.copy(club, b)
        listOf(Online.loading[b.hash], copy?.let { listOf(it.path, it.percent, store.reading(it.key).kept) }, Online.similar(club, b)?.path, Online.reads(clubId, book).shares, Online.sets(club, b).sumOf { it.marked }, page, said)
    }

    override fun LinearLayout.fill(club: OnlineClub) {
        val b = club.book(book)
        if (b == null || b !== club.current && b !== club.next) return addText("The club has finished this book. It is on the club shelf.", Type.TEXT, 14f, lines = 2)
        val copy = Online.copy(club, b)
        val isCurrent = b === club.current
        file(club, b, copy, isCurrent)
        if (isCurrent) {
            section("Reading target", 10f, host.link(if (club.isMine) "Change ›" else "Propose a change ›") { host.open(GoalScreen(host, clubId)) })
            val place = copy?.let { store.reading(it.key).place }
            val pace = paceText(club.goal, place?.page ?: copy?.page ?: 0, place?.pages ?: copy?.pages ?: 0, now)
            addText(goalText(club.goal) + if (pace.isEmpty()) "." else if (pace.startsWith("About")) ": about${pace.removePrefix("About")}" else ". $pace", Type.TEXT, 6f, lines = 2)
            annotations(club, b, copy)
            people(club, b)
        }
        if (copy != null && isCurrent) {
            val shares = Online.reads(clubId, book).shares == true && !store.reading(copy.key).kept
            choice("Share my annotations", if (copy.isPrivate) "Not while the book has the tag “private”" else "With this club, for this book", shares, 10f) { Online.share(club, b, it) }
        }
        val out = uid in b.out
        pair("This book", "You can come back in at any time, and still vote.", "Sit it out", "Read along", !out, 14f) { on -> Online.act("sit", club) { put("book", b.id).put("out", !on) } }
        if (isCurrent && copy != null) bottom(host.link("To talk about ›") { host.open(ClubTalkScreen(host, clubId, book)) }, *drop(club, b)) else bottom(*drop(club, b))
    }

    private fun drop(club: OnlineClub, b: ClubBook): Array<View> =
        if (!club.isMine && (club.isCurated || !b.asks)) emptyArray() else arrayOf(host.confirmButton("Take the book out of the club", "Tap again to take it out") {
            Online.act("drop", club) { put("book", b.id) }
            host.back()
        }.apply { minimumWidth = host.dp(220f) })

    private fun LinearLayout.file(club: OnlineClub, b: ClubBook, copy: Book?, isCurrent: Boolean) {
        val similar = Online.similar(club, b)
        when {
            copy != null -> {
                val isClubs = Online.clubCopy(b)?.path == copy.path
                val all = ArrayList<Pair<View, Float>>()
                if (isCurrent) all.add(Pair(host.mainButton("Read") { host.read(copy) }, 110f))
                if (isClubs && isCurrent) all.add(Pair(host.button("Add to library") {
                    said = "Copying…"
                    look()
                    Online.addToLibrary(copy) {
                        said = it
                        if (host.shows(this@ClubBookScreen)) look()
                    }
                }, 130f))
                if (all.isNotEmpty()) buttons(8f, *all.toTypedArray())
                val words = when {
                    said.isNotEmpty() -> said
                    !isClubs -> "You read the copy in your library." + if (b.isWaiting && b.to == uid) " It goes to the club with the next connection." else ""
                    isCurrent -> "You read the club’s copy. Add it to your library to keep a copy of your own."
                    else -> "The club’s copy is on this Nook, and opens here when the current book is finished."
                }
                grey(words, 8f, 2)
            }
            similar != null && uid !in b.out -> {
                addText("You have “${similar.title}” by ${similar.authors}. Is it the same book?", Type.TEXT, 10f, lines = 2)
                buttons(10f, Pair(host.mainButton("Yes, use mine") { if (b.isWaiting && b.asks) supply(club, b, similar) else Online.useOwn(club, b, similar) }, 140f),
                    Pair(host.button("No, get the club’s") { Online.useOwn(club, b, null) }, 160f))
                grey(said.ifEmpty { "Pages and annotations fit best when all of you have the same file." }, 8f, 2)
            }
            b.isWaiting && b.asks -> {
                addText("Nobody has been able to send the file yet. Do you have the book?", Type.TEXT, 10f, lines = 2)
                buttons(10f, Pair(host.mainButton("Choose my copy") {
                    host.open(PickScreen(host, "Which one is it?") {
                        host.back()
                        supply(club, b, it)
                    })
                }, 150f))
                grey(said, 8f, 2)
            }
            else -> addText(fileLine(club, b), Type.TEXT, 10f, lines = 2)
        }
    }

    private fun supply(club: OnlineClub, b: ClubBook, mine: Book) = Online.supply(club, b, mine) {
        said = it
        if (host.shows(this)) look()
    }

    private fun LinearLayout.annotations(club: OnlineClub, b: ClubBook, copy: Book?) {
        // What is new stays on this page until you leave it.
        val new = Online.fresh(club, b)
        if (new.isNotEmpty()) news = new.values.sum().let { if (it == 1) "1 is new" else "$it are new" } + ": " + new.entries.joinToString(", ") { "${it.value} from ${it.key.who}" }
        val all = Online.sets(club, b).sumOf { it.marked } + if (copy == null) 0 else store.highlights(copy).size
        section("Annotations", 10f, *if (copy == null || all == 0) emptyArray() else arrayOf<View>(host.link("All $all ›") { host.open(HighlightsScreen(host, copy)) }))
        addText(news.ifEmpty { if (all == 0) "None yet" else "Nothing new since you last looked" }, Type.TEXT, 6f, if (news.isEmpty()) GREY else BLACK)
    }

    private fun LinearLayout.people(club: OnlineClub, b: ClubBook) {
        val others = club.members.filter { it.id != uid }.sortedByDescending { club.places[it.id]?.let { p -> if (p.isDone) 2f else p.page.toFloat() / maxOf(1, p.pages) } ?: 0f }
        val pages = pageCount(others.size, ROWS)
        page = page.coerceIn(0, pages - 1)
        section("People", 10f, *turnLink(page, pages) {
            page = it
            redraw()
        })
        if (others.isEmpty()) addText("Only you so far", Type.TEXT, 6f, GREY)
        rows(others.drop(page * ROWS).take(ROWS)) { one ->
            val where = club.places[one.id]
            person(one.name, listOf(
                if (one.id in b.out) "Sits this one out" else if (where == null || where.book != b.id || where.page == 0 && !where.isDone) "Hasn’t begun" else if (where.isDone) "Has finished" else "At ${where.page * 100 / maxOf(1, where.pages)}%",
                if (where == null || where.marks == 0) "" else if (where.marks == 1) "1 annotation" else "${where.marks} annotations", if (where == null || where.isDone) "" else where.heading
            ).filter { it.isNotEmpty() }.joinToString(" · "), 44f)
        }
    }

    override fun onLeave() = Online.looked(clubId, book)

    override fun onClose() = Online.looked(clubId, book)

    private companion object {
        const val ROWS = 3
    }
}

/** A finish date or chapters a week. */
abstract class GoalPage(host: MainActivity) : LivePage(host) {
    override val title = "Reading target"
    private var kind = -1
    private var days = 28
    private var weekly = 3

    protected abstract val before: Goal?
    /** The copy you read, for how much that is a day. */
    protected abstract val copy: Book?
    /** What happens with it. */
    protected abstract val about: String
    protected abstract val action: String
    protected abstract fun use(goal: Goal?)

    override fun state(): Any? = listOf(kind, before)

    override fun LinearLayout.fill() {
        val goal = before
        if (kind < 0) {
            kind = if (goal != null && goal.weekly > 0) 1 else 0
            if (goal != null && goal.weekly > 0) weekly = goal.weekly
            if (goal != null && goal.date.isNotEmpty()) days = Math.ceil((goalDay(goal.date) - now) / 86_400_000.0).toInt().coerceIn(1, 365)
        }
        options(listOf("Finish date", "Chapters a week", "None"), kind, 360f, 14f) {
            kind = it
            redraw()
        }
        val copy = copy
        val place = copy?.let { store.reading(it.key).place }
        fun pace() = paceText(goal(), place?.page ?: copy?.page ?: 0, place?.pages ?: copy?.pages ?: 0, now)
        val words = host.label(pace(), Type.TEXT)
        fun stepper(value: () -> String, step: (Int) -> Unit) = Stepper(host, value()) {
            step(it)
            words.update(pace())
            value()
        }
        when (kind) {
            0 -> {
                heading("Finish by", 24f)
                val line = host.row()
                line.addView(stepper({ longDay(goalDate(days, now)) }) { days = (days + it).coerceIn(1, 365) }, host.size(290f, TARGET))
                line.addView(host.button("A week later") {
                    days = minOf(365, days + 7)
                    redraw()
                }, host.size(120f, TARGET).margins(host, left = 14f))
                addView(line, host.size(-1f, TARGET).margins(host, top = 10f))
            }
            1 -> {
                heading("Chapters a week", 24f)
                addView(stepper({ "$weekly" }) { weekly = (weekly + it).coerceIn(1, 50) }, host.size(150f, TARGET).margins(host, top = 10f))
            }
            else -> addText("Everybody reads as fast as they like.", Type.TEXT, 24f)
        }
        addView(words, host.size(-1f, 24f).margins(host, top = 16f))
        grey("Now: ${goalText(goal).replaceFirstChar { it.lowercase() }}. $about", 4f)
        if (action.isNotEmpty()) buttons(24f, Pair(host.mainButton(action) {
            use(goal())
            host.back()
        }, 150f))
    }

    private fun goal() = when (kind) {
        0 -> Goal(date = goalDate(days, now))
        1 -> Goal(weekly = weekly)
        else -> null
    }
}

class GoalScreen(host: MainActivity, private val clubId: String) : GoalPage(host) {
    private val club get() = Online.find(clubId)
    private val isMine get() = club?.curator == uid
    private val isOpen get() = club?.proposals.orEmpty().any { it.kind == "target" }
    override fun words() = "${club?.current?.title.orEmpty()} · ${club?.name.orEmpty()}"
    override val before get() = club?.goal
    override val copy get() = club?.let { club -> club.current?.let { Online.copy(club, it) } }
    override val about get() = if (isMine) "" else if (isOpen) "There is an open proposal for this already." else if (club?.isCurated == true) "The curator sees how many agree." else "The others vote on this."
    override val action get() = if (club?.current == null || isOpen && !isMine) "" else if (isMine) "Set this" else "Propose this"

    override fun use(goal: Goal?) {
        val club = club ?: return
        val to = goal?.toJson() ?: JSONObject.NULL
        if (isMine) Online.act("target", club) { put("target", to) } else Online.act("propose", club) { put("kind", "target").put("target", to) }
    }
}

/** Passages of a club's book to talk about. */
class ClubTalkScreen(host: MainActivity, private val club: String, private val book: String) : TalkPage(host) {
    override fun find(): Talked? {
        val club = Online.find(club) ?: return null
        val b = club.book(book) ?: return null
        val copy = Online.copy(club, b) ?: return null
        return Talked(b.title, copy, Online.sets(club, b), club.members.size, null)
    }
}
