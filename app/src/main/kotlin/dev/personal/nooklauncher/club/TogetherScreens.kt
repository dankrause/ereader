package dev.personal.nooklauncher.club

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.CoverSize
import dev.personal.nooklauncher.books.HighlightsScreen
import dev.personal.nooklauncher.books.NoteScreen
import dev.personal.nooklauncher.books.annotationsText
import dev.personal.nooklauncher.books.momentText
import dev.personal.nooklauncher.books.paintTick
import dev.personal.nooklauncher.books.personOf
import dev.personal.nooklauncher.catalogs.Downloads
import dev.personal.nooklauncher.catalogs.WebCovers
import dev.personal.nooklauncher.online.Goal
import dev.personal.nooklauncher.online.GoalPage
import dev.personal.nooklauncher.online.LivePage
import dev.personal.nooklauncher.online.Stars
import dev.personal.nooklauncher.online.goalText
import dev.personal.nooklauncher.online.paceText
import dev.personal.nooklauncher.online.pastDay
import dev.personal.nooklauncher.pages.TextScreen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.scriptSection
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.BLACK
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.SwapGroup
import dev.personal.nooklauncher.ui.SwapToggle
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
import java.util.Locale

/** What the pages about reading together have in common. */
abstract class TogetherPage(host: MainActivity) : ClubPage(host) {
    /** A question with two answers beside it. */
    protected fun LinearLayout.pair(name: String, why: String, no: String, yes: String, on: Boolean, top: Float, onChange: (Boolean) -> Unit) {
        val line = host.row()
        val words = host.column()
        words.addView(host.label(name, Type.LABEL, bold = true))
        words.addText(why, Type.SMALL, 3f, GREY, 2)
        line.addView(words, weight())
        val both = listOf(no, yes)
        line.addView(SwapGroup(host, both.map { host.textPainter(it) }, both.map { it.length + 3f }, if (on) 1 else 0) { onChange(it == 1) }, host.size(156f, TARGET).margins(host, left = 20f))
        addView(line, host.size(-1f, -2f).margins(host, top = top))
    }

    /** A person with a line about them, and what [end] adds at the right. */
    protected fun LinearLayout.person(name: String, detail: String, height: Float, end: LinearLayout.() -> Unit = {}) {
        val line = host.row()
        val names = host.column()
        names.addView(host.label(name, Type.ROW, bold = true))
        names.addText(detail, Type.SMALL, 2f, GREY)
        line.addView(names, weight())
        line.end()
        addView(line, host.size(-1f, height))
    }
}

/** A line to tick. */
class Choice(val id: String, val name: String, val detail: String)

fun personOfGuest(guest: Guest) = personOf(guest.name)

fun invitesText(count: Int) = if (count == 0) "Choose somebody" else if (count == 1) "Invite 1 person" else "Invite $count people"

/** People to tick, a few at a time. */
class GuestList(private val host: MainActivity, private val all: List<Choice>, private val isOn: (Choice) -> Boolean, private val onTick: (Choice, Boolean) -> Unit) {
    val view = FrameLayout(host)
    val height = 48f + ROW * minOf(ROWS, all.size)
    private var first = 0

    init {
        draw()
    }

    fun redraw() = host.change(view) { draw() }

    private fun draw() {
        val column = host.column()
        val pages = pageCount(all.size, ROWS)
        val turn = if (pages > 1) arrayOf<View>(host.link("Page ${first + 1} of $pages ›") {
            first = (first + 1) % pages
            redraw()
        }) else emptyArray()
        column.addView(host.scriptSection("With", *turn), host.size(-1f, 36f).margins(host, top = 6f))
        all.drop(first * ROWS).take(ROWS).forEachIndexed { i, choice ->
            if (i > 0) column.addView(host.rule())
            val line = host.row()
            val names = host.column()
            names.addView(host.label(choice.name, Type.ROW, bold = true))
            names.addText(choice.detail, Type.SMALL, 2f, GREY)
            line.addView(names, weight())
            val tick = SwapToggle(host, isOn(choice), ::paintTick) { onTick(choice, it) }
            line.addView(tick, host.size(28f, 28f).margins(host, left = 14f))
            line.setOnClickListener { tick.performClick() }
            column.addView(line, host.size(-1f, ROW))
        }
        view.removeAllViews()
        view.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private companion object {
        const val ROWS = 5
        const val ROW = 50f
    }
}

/** Chooses with whom to read a book, or invites more people to one you already read with others. */
class ReadTogetherScreen(host: MainActivity, private val book: Book, private val more: Circle? = null, from: Circle? = null) : TogetherPage(host) {
    /** Members, and those who read another book with you. */
    private val guests = (Club.members.all.map { Guest(it.id, it.name) } + from?.people.orEmpty().filter { it.id != Club.id }.map { Guest(it.id, it.name) })
        .distinctBy { it.id }.filter { more?.find(it.id)?.part?.let { part -> part == Part.LEFT } != false }
    private val chosen = HashSet<String>()
    private var shares = true
    private var open = false

    init {
        chosen.addAll(from?.people?.map { it.id } ?: guests.map { it.id })
        chosen.remove(Club.id)
    }

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header(if (more == null) "Read together" else "Invite more", { host.back() }))
        screen.addSubtitle("${book.title} · ${book.authors}")
        if (guests.isEmpty()) {
            screen.addText(if (more == null) "Connect with a Nook on the same Wi-Fi first, on the Book club page." else "Everybody you know is invited already.", Type.TEXT, 14f, lines = 2)
            return screen
        }
        if (book.isPrivate) {
            screen.addText("This book has the tag “private”, so it is never sent to anybody.", Type.TEXT, 14f, lines = 2)
            return screen
        }
        lateinit var go: TextView
        val list = GuestList(host, guests.map { Choice(it.id, personOf(it.name), if (Club.nook(it.id) != null) "Here now" else "Not here") }, { it.id in chosen }) { choice, on ->
            if (on) chosen.add(choice.id) else chosen.remove(choice.id)
            go.update(invitesText(chosen.size))
        }
        screen.addView(list.view, host.size(-1f, list.height))
        if (more == null) {
            val marks = store.highlights(book)
            val now = if (marks.isEmpty()) "What you mark in this book from now on" else "${annotationsText(marks.size, marks.count { it.note.isNotEmpty() })}, and what you add from now on"
            screen.pair("Your annotations", now, "Don’t share", "Share", shares, 20f) { shares = it }
            screen.pair("Others may invite more people", "Whoever joins sees what everyone here shares", "Off", "On", open, 18f) { open = it }
        }
        go = host.mainButton(invitesText(chosen.size)) { go() }
        screen.addView(go, host.size(220f, ACTION).margins(host, top = 24f))
        screen.addText("Each of them decides whether to take the book and the annotations. Who isn’t there gets the invitation next time.", Type.SMALL, 14f, GREY, 2)
        if (more == null) screen.addText("This works without an account. To read one book after another, or with friends far away, begin a club on the Book club page.", Type.SMALL, 8f, GREY, 2)
        return screen
    }

    private fun go() {
        val some = guests.filter { it.id in chosen }
        if (some.isEmpty()) return
        if (more != null) {
            Together.invite(more.id, some)
            return host.back()
        }
        val id = Together.begin(book, some, shares, open)
        host.back()
        host.open(CircleScreen(host, id))
    }
}

/** Somebody wants to read a book with you. */
class InvitationScreen(host: MainActivity, private val id: String) : TogetherPage(host) {
    private var takes = true
    private var shares = true
    private var guarded = true

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Invitation", { host.back() }))
        val circle = Together.circles.find(id)
        if (circle == null || circle.part(Club.id) != Part.INVITED) {
            screen.addText("This invitation has been answered.", Type.TEXT, 12f)
            return screen
        }
        val mine = Together.book(circle)
        val entry = Together.entry(circle)
        val from = circle.find(circle.from)?.person ?: "Somebody"
        val top = host.row()
        top.gravity = Gravity.TOP
        val box = CoverSize(host.dp(130f), host.dp(195f))
        val cover = ImageView(host)
        cover.scaleType = ImageView.ScaleType.FIT_START
        cover.setImageBitmap(WebCovers.now(entry, entry.cover, box))
        WebCovers.load(host, listOf(entry.cover!!), box, Together.catalog(circle), { true }) { any ->
            if (any && host.shows(this)) cover.setImageBitmap(WebCovers.now(entry, entry.cover, box))
        }
        top.addView(cover, LinearLayout.LayoutParams(box.width, box.height))
        val words = host.column()
        words.addView(host.text(circle.book.title, Type.BOOK, 3, bold = true))
        words.addText(circle.book.authors, Type.MEDIUM, 6f, lines = 2)
        words.addText(listOf(if (mine != null) "You have this book" else "%.1f MB".format(Locale.US, maxOf(0.1, circle.book.size / 1e6)), "From $from").joinToString(" · "), Type.SMALL, 6f, GREY)
        words.addText("With ${namesText(circle.people.filter { it.id != Club.id }.map { it.person })}", Type.TEXT, 12f, lines = 3)
        words.addView(View(host), LinearLayout.LayoutParams(MATCH, 0, 1f))
        val buttons = host.row()
        buttons.addView(host.mainButton(if (mine != null) "Join" else "Get and join") { join(circle) }, weight(1.2f, host.dp(ACTION)))
        buttons.addView(host.button("No, thanks") {
            Together.leave(id)
            host.back()
        }, weight(1f, host.dp(ACTION)).margins(host, left = 10f))
        words.addView(buttons)
        top.addView(words, LinearLayout.LayoutParams(0, MATCH, 1f).margins(host, left = 20f))
        screen.addView(top, host.size(-1f, 195f).margins(host, top = 8f))
        screen.addView(host.scriptSection("Annotations"), host.size(-1f, 36f).margins(host, top = 18f))
        screen.pair("Theirs", circle.news.ifEmpty { "None yet, and what they add from now on" }, "Leave out", "Take", takes, 10f) { takes = it }
        screen.pair("Yours", "What you mark in this book goes to all of them", "Don’t share", "Share", shares, 18f) { shares = it }
        screen.pair("Only up to where you are", "What they wrote further on stays hidden until you get there", "Off", "On", guarded, 18f) { guarded = it }
        screen.addText("You can change all of this later, or stop reading together. The book stays yours.", Type.SMALL, 22f, GREY, 2)
        return screen
    }

    private fun join(circle: Circle) {
        if (Together.book(circle) == null) Together.entry(circle).let { Downloads.get(host).start(it, it.offers[0], Together.catalog(circle)) }
        Together.join(id, shares, takes, ahead = !guarded)
        host.back()
        host.open(CircleScreen(host, id))
    }
}

/** A book you read with others: what is new, and how far everybody is. */
class CircleScreen(host: MainActivity, private val id: String) : TogetherPage(host) {
    private var shown = ""
    private var page = 0
    private var news = ""
    private lateinit var area: FrameLayout
    private lateinit var status: TextView

    private fun circle() = Together.circles.find(id)

    override fun build(): View {
        val screen = host.page()
        val circle = circle()
        screen.addView(host.header(circle?.book?.title ?: "Reading together", { host.back() }))
        if (circle == null || circle.part(Club.id) != Part.JOINED) {
            screen.addText("You don’t read this together any more.", Type.TEXT, 12f)
            return screen
        }
        // What is new stays on this page until you leave it.
        if (news.isEmpty()) news = newsText(circle)
        status = screen.addSubtitle(statusText(circle))
        area = FrameLayout(host)
        screen.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
        fill(circle)
        if (shown.isNotEmpty()) host.window.decorView.post { Together.meetAll(now = false) }
        return screen
    }

    private fun statusText(circle: Circle): String {
        val others = circle.people.size - 1
        return "You and ${if (others == 1) "1 other" else "$others others"} · " + (if (circle.ended > 0) "finished ${pastDay(circle.ended, System.currentTimeMillis())} · " else "") + if (circle.heard == 0L) "Nothing exchanged yet" else "Last exchanged ${momentText(host, circle.heard)}"
    }

    private fun newsText(circle: Circle): String {
        val new = Together.news(circle).map { (set, count) -> Pair(count, personOf(set.who)) }
        val all = new.sumOf { it.first }
        return if (all == 0) "" else (if (all == 1) "1 is new" else "$all are new") + ": " + new.joinToString(", ") { "${it.first} from ${it.second}" }
    }

    private fun state(circle: Circle) = listOf(page, circle.readers.map { it.name + detail(circle, it) }, circle.goal, circle.ended, circle.remarks.size, circle.readers.map { it.stars }, Together.sets(circle).sumOf { it.marked }, bookText(circle)).joinToString("|")

    private fun bookText(circle: Circle): String {
        val download = Downloads.get(host).of(Together.entry(circle))
        return when {
            Together.book(circle) != null -> ""
            download == null -> "You don’t have the book yet."
            download.error != null -> download.error!!
            download.running -> if (download.percent < 0) "Waiting for the book…" else "Copying the book, ${download.percent}%"
            else -> ""
        }
    }

    private fun fill(circle: Circle) {
        shown = state(circle)
        val column = host.column()
        val book = Together.book(circle)
        val actions = host.row()
        if (book != null) actions.addView(host.mainButton("Read") { host.read(book) }, host.size(120f, ACTION))
        else {
            val running = Downloads.get(host).of(Together.entry(circle))?.running == true
            if (!running) actions.addView(host.mainButton("Get the book") { get(circle) }, host.size(130f, ACTION))
        }
        actions.addView(host.button("Exchange now") {
            status.update(if (circle.people.any { it.id != Club.id && Club.nook(it.id)?.port ?: 0 > 0 }) "Exchanging…" else "Nobody is here at the moment.")
            Club.lookNow()
            Together.meetAll()
        }, host.size(130f, ACTION).margins(host, left = if (actions.childCount == 0) 0f else 10f))
        actions.addView(View(host), weight())
        actions.addView(host.link("Settings ›") { host.open(CircleSettingsScreen(host, id)) }, host.size(-2f, TARGET))
        column.addView(actions, host.size(-1f, ACTION).margins(host, top = 8f))
        column.addText(bookText(circle), Type.LABEL, 8f, lines = 2)

        if (circle.ended == 0L) goal(column, circle, book) else ratings(column, circle)
        val sets = Together.sets(circle).filter { it.marked > 0 }
        val mine = if (book != null) store.highlights(book).size else 0
        val all = mine + sets.sumOf { it.marked }
        val list = if (book != null && all > 0) arrayOf<View>(host.link("To talk about ›") { host.open(TalkScreen(host, id)) }, host.link("All $all ›") { host.open(HighlightsScreen(host, book)) }) else emptyArray()
        column.addView(host.scriptSection("Annotations", *list), host.size(-1f, 36f).margins(host, top = 10f))
        column.addText(news.ifEmpty { if (all == 0) "None yet" else "Nothing new since you last looked" }, Type.TEXT, 6f, if (news.isEmpty()) GREY else BLACK)
        remarks(column, circle)
        people(column, circle)
        val links = host.row()
        links.addView(host.link("Where everyone is ›") { host.open(WhereScreen(host, id)) }, host.size(-2f, TARGET))
        links.addView(host.link("What next? ›") { host.open(NextScreen(host, id)) }, host.size(-2f, TARGET).margins(host, left = 22f))
        val over = circle.ended > 0
        links.addView(host.confirmButton(if (over) "Read on" else "Finish it", "Tap again") { Together.end(id, !over) }, host.size(100f, TARGET).margins(host, left = 22f))
        column.addView(View(host), LinearLayout.LayoutParams(MATCH, 0, 1f))
        column.addView(links, host.size(-1f, TARGET).apply { bottomMargin = host.dp(14f) })
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun goal(column: LinearLayout, circle: Circle, book: Book?) {
        column.addView(host.scriptSection("Reading target", host.link("Change ›") { host.open(CircleGoalScreen(host, id)) }), host.size(-1f, 36f).margins(host, top = 10f))
        val place = book?.let { store.reading(it.key).place }
        val pace = paceText(circle.goal, place?.page ?: book?.page ?: 0, place?.pages ?: book?.pages ?: 0, System.currentTimeMillis())
        column.addText(goalText(circle.goal) + "." + if (pace.isEmpty()) "" else " $pace", Type.TEXT, 6f, lines = 2)
    }

    /** Once the book is finished, as on the shelf of a club. */
    private fun ratings(column: LinearLayout, circle: Circle) {
        column.addView(host.scriptSection("Ratings"), host.size(-1f, 36f).margins(host, top = 10f))
        val line = host.row()
        line.addView(host.label("Yours", Type.TEXT, bold = true), weight())
        line.addView(Stars(host, circle.find(Club.id)?.stars ?: 0) { Together.rate(id, it) }, host.size(150f, TARGET))
        column.addView(line, host.size(-1f, TARGET).margins(host, top = 4f))
        val others = circle.readers.filter { it.id != Club.id && it.stars > 0 }
        column.addText(others.joinToString(" · ") { "${it.person}: ${it.stars} of 5 stars" }, Type.SMALL, 4f, GREY, 2)
    }

    private fun remarks(column: LinearLayout, circle: Circle) {
        val all = circle.remarks
        val write = host.link("Write one ›") {
            host.open(NoteScreen(host, "Everybody who reads this with you can see it", "", Tool.CLUB, "My comment") { Together.remark(id, it) })
        }
        val text = { all.joinToString("\n\n") { (by, one) -> "${if (by.id == Club.id) "You" else by.person}, ${pastDay(one.made, System.currentTimeMillis())}: ${one.text}" } }
        val links = if (all.isEmpty()) arrayOf(write) else arrayOf(host.link(if (all.size == 1) "Read it ›" else "All ${all.size} ›") { host.open(TextScreen(host, "Comments", text(), Tool.CLUB)) }, write)
        column.addView(host.scriptSection("Comments", *links), host.size(-1f, 36f).margins(host, top = 10f))
        val last = all.lastOrNull()
        column.addText(if (last == null) "None yet" else "${if (last.first.id == Club.id) "You" else last.first.person}: ${last.second.text}", Type.TEXT, 6f, if (last == null) GREY else BLACK, 2)
    }

    private fun people(column: LinearLayout, circle: Circle) {
        val others = circle.people.filter { it.id != Club.id }
        val pages = pageCount(others.size, ROWS)
        page = page.coerceIn(0, pages - 1)
        val links = ArrayList<View>()
        if (pages > 1) links.add(host.link("Page ${page + 1} of $pages ›") { turnTo((page + 1) % pages) })
        val book = Together.book(circle)
        if (book != null && (circle.open || circle.by == Club.id)) links.add(host.link("Invite more ›") { host.open(ReadTogetherScreen(host, book, more = circle)) })
        column.addView(host.scriptSection("People", *links.toTypedArray()), host.size(-1f, 36f).margins(host, top = 10f))
        others.drop(page * ROWS).take(ROWS).forEachIndexed { i, reader ->
            if (i > 0) column.addView(host.rule())
            column.person(reader.person, detail(circle, reader), ROW)
        }
        if (others.isEmpty()) column.addText("Everybody else has left.", Type.TEXT, 6f, GREY)
    }

    private fun detail(circle: Circle, reader: Reader): String {
        val marked = Together.sets(circle).firstOrNull { it.member == reader.id }?.marked ?: 0
        return when {
            reader.part == Part.INVITED -> if (circle.by == Club.id && reader.id !in circle.told) "Has not seen the invitation yet" else "Invited, not answered yet"
            else -> listOfNotNull(
                if (Club.nook(reader.id) != null) "Here now" else null,
                if (!reader.has) "Doesn’t have the book yet" else if (reader.finished) "Has finished" else reader.place?.let { "At ${it.page * 100 / maxOf(1, it.pages)}%" },
                if (!reader.shares) "keeps annotations private" else if (marked == 0) "nothing marked yet" else if (marked == 1) "1 highlight" else "$marked highlights"
            ).joinToString(" · ").replaceFirstChar { it.uppercase() }
        }
    }

    private fun get(circle: Circle) = Together.entry(circle).let { Downloads.get(host).start(it, it.offers[0], Together.catalog(circle)) }

    private fun turnTo(to: Int) {
        page = to
        circle()?.let { host.change(area) { fill(it) } }
    }

    override fun turn(direction: Int) {
        val pages = pageCount((circle()?.people?.size ?: 1) - 1, ROWS)
        if (page + direction in 0 until pages) turnTo(page + direction)
    }

    override fun onBooks() {
        Together.arrived(id)
        onClub()
    }

    override fun onDownloads() = onClub()

    override fun onClub() {
        val circle = circle() ?: return
        if (!::area.isInitialized) return
        status.update(statusText(circle))
        if (state(circle) == shown) return
        newsText(circle).takeIf { it.isNotEmpty() }?.let { news = it }
        host.change(area) { fill(circle) }
    }

    override fun onLeave() {
        Together.looked(id)
    }

    override fun onClose() {
        Together.looked(id)
    }

    private companion object {
        const val ROW = 44f
        const val ROWS = 3
    }
}

/** What you share in one circle, and the way out. */
class CircleSettingsScreen(host: MainActivity, private val id: String) : TogetherPage(host) {
    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Settings", { host.back() }))
        val circle = Together.circles.find(id)
        val mine = circle?.find(Club.id)
        if (circle == null || mine == null) return screen
        screen.addSubtitle(circle.book.title)
        val names = namesText(circle.people.filter { it.id != Club.id }.map { it.person })
        val kept = Together.book(circle)?.let { store.reading(it.key).kept } == true
        screen.pair("Your annotations", "$names can read them. Notes marked “only for me” stay here.", "Don’t share", "Share", mine.shares && !kept, 14f) { Together.share(id, it) }
        screen.pair("Theirs", if (Mailbox.isOn) "New ones arrive on the same Wi-Fi and through the online mailbox" else "New ones arrive whenever two of you are on the same Wi-Fi", "Leave out", "Take", circle.takes, 22f) { Together.take(id, it) }
        screen.pair("Show others where you are", "Only in this book", "Off", "On", !mine.hidesPlace, 22f) { Together.hidePlace(id, !it) }
        screen.addText("When you stop, everybody keeps what they have: they your annotations, and you the book and theirs.", Type.SMALL, 30f, GREY, 2)
        screen.addView(host.confirmButton("Stop reading together", "Tap again to stop") {
            Together.leave(id)
            host.back(2)
        }, host.size(200f, TARGET).margins(host, top = 12f))
        return screen
    }
}

/** For a book you read together. There are no votes here: anybody can set it. */
class CircleGoalScreen(host: MainActivity, private val id: String) : GoalPage(host) {
    private val circle get() = Together.circles.find(id)
    override fun words() = circle?.book?.title.orEmpty()
    override val before get() = circle?.goal
    override val copy get() = circle?.let { Together.book(it) }
    override val about = "Everybody sees the same target, and anybody can change it."
    override val action = "Set this"
    override fun use(goal: Goal?) = Together.aim(id, goal)
}

/** The books you have finished together, with or without an account. */
class FinishedTogetherScreen(host: MainActivity) : LivePage(host) {
    override val title = "Finished together"
    override fun words() = "Books you read with others, outside of a club"
    private var page = 0
    override fun state() = listOf(page, Together.finished.map { it.id + it.readers.map { r -> r.stars } })

    override fun LinearLayout.fill() {
        val all = Together.finished
        val pages = pageCount(all.size, ROWS)
        page = page.coerceIn(0, pages - 1)
        rows(all.drop(page * ROWS).take(ROWS)) { circle ->
            val stars = circle.readers.filter { it.stars > 0 }.map { it.stars }
            val rating = if (stars.isEmpty()) "" else " · " + String.format(Locale.US, "%.1f", stars.average()).removeSuffix(".0") + " of 5 stars"
            person(circle.book.title, "With ${namesText(circle.readers.filter { it.id != Club.id }.map { it.person }, 3)} · ${pastDay(circle.ended, now)}$rating", 52f) {
                end(host.link("Open ›") { host.open(CircleScreen(host, circle.id)) })
            }
        }
        bottom(*turnLink(page, pages) {
            page = it
            redraw()
        })
    }

    private companion object {
        const val ROWS = 9
    }
}
