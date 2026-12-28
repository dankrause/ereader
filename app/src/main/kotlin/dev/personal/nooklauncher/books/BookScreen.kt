package dev.personal.nooklauncher.books

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.catalogs.tool
import dev.personal.nooklauncher.club.CircleScreen
import dev.personal.nooklauncher.club.Club
import dev.personal.nooklauncher.club.Member
import dev.personal.nooklauncher.club.Offered
import dev.personal.nooklauncher.club.OffersScreen
import dev.personal.nooklauncher.club.ReadTogetherScreen
import dev.personal.nooklauncher.club.Together
import dev.personal.nooklauncher.online.Online
import dev.personal.nooklauncher.online.OnlineClubScreen
import dev.personal.nooklauncher.pages.FittedColumn
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.coverView
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.textSection
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.SwapToggle
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.textPainter
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight

/** Everything about one book: details, description and your note. */
class BookScreen(host: MainActivity, private val path: String) : Screen(host) {
    private val cover = CoverSize(host.dp(170f), host.dp(260f))

    override val tool = Tool.LIBRARY

    private fun book() = store.find(path)

    override fun covers() = listOfNotNull(book()).map { Pair(it, cover) }

    override fun build(): View {
        shown = state()
        val screen = host.page()
        screen.addView(host.header("Book details", { host.back() }))
        val book = book()
        if (book == null) {
            screen.addView(host.label("This book is no longer on the Nook.", Type.TEXT), host.size(-1f, -2f).margins(host, top = 12f))
            return screen
        }
        val top = host.row()
        top.gravity = Gravity.TOP
        top.addView(host.coverView(book, cover))
        top.addView(details(book), LinearLayout.LayoutParams(0, MATCH, 1f).margins(host, left = 20f))
        screen.addView(top, host.size(-1f, 260f).margins(host, top = 6f))

        val groups = host.row()
        val club = Online.clubOf(book)
        // The club's own copy isn't in the library, so it has no shelves.
        val isClubs = store.clubBooks.any { it.path == path }
        val words = host.label(if (isClubs) "The copy of ${club?.name ?: "a club"}, not in your library" else groupsLine(book), Type.LABEL, color = GREY)
        groups.addView(words, weight())
        if (club != null) groups.addView(host.link("Book club ›") { host.open(OnlineClubScreen(host, club.id)) }, host.size(-2f, TARGET).margins(host, left = 14f))
        if (isClubs) groups.addView(host.link("Add to library") {
            words.update("Copying…")
            Online.addToLibrary(book) { if (host.shows(this)) words.update(it) }
        }, host.size(-2f, TARGET).margins(host, left = 14f)) else own(groups, book, club != null)
        screen.addView(groups, host.size(-1f, TARGET).margins(host, top = 10f))

        val annotated = store.theirs[book.key].orEmpty()
        val offers = Club.offers(book)
        var noteLines = LINES
        if (addAnnotations(screen, book, annotated)) noteLines -= ROW_LINES
        if (offers.isNotEmpty()) {
            addOffers(screen, offers)
            noteLines -= ROW_LINES
        }
        val isTight = noteLines < LINES
        val notes = annotated.filter { it.note.isNotEmpty() }
        if (book.description.isNotEmpty()) {
            val lines = if (isTight || notes.isNotEmpty()) 2 else ABOUT_LINES
            host.textSection(screen, "About", book.description, lines, Tool.LIBRARY)
            noteLines -= lines + HEADING_LINES
        }
        // The same number of lines for others as for you, or one more. Without room for that, they are only in the list of annotations.
        val theirLines = if (notes.isEmpty() || noteLines < 2 * LEAST + HEADING_LINES) 0 else (noteLines - HEADING_LINES + 1) / 2
        if (theirLines > 0) noteLines -= theirLines + HEADING_LINES
        val edit = host.link(if (book.note.isEmpty()) "Add ›" else "Edit ›") { host.open(NoteScreen(host, "${book.title} · ${book.authors}", book.note) { store.setNote(book, it) }) }
        host.textSection(screen, "My note", book.note, noteLines, Tool.LIBRARY, edit)
        if (theirLines == 0) return screen
        if (notes.size == 1) host.textSection(screen, ofPerson(notes[0].who, "note"), notes[0].note, theirLines, Tool.LIBRARY)
        else host.textSection(screen, "Members’ notes", notes.joinToString("\n\n") { "${it.who}: ${it.note}" }, theirLines, Tool.LIBRARY)
        return screen
    }

    private fun own(line: LinearLayout, book: Book, inClub: Boolean) {
        val circle = Together.of(book)
        // One of the two is enough; there is no room for both.
        if (!inClub && Club.members.all.isNotEmpty()) line.addView(host.link("Read together ›") {
            host.open(if (circle == null) ReadTogetherScreen(host, book) else CircleScreen(host, circle.id))
        }, host.size(-2f, TARGET).margins(host, left = 14f))
        line.addView(host.link("Shelves and tags ›") { host.open(OrganizeScreen(host, book.path)) }, host.size(-2f, TARGET).margins(host, left = 14f))
    }

    /** A line with how many passages are marked, and by whom. */
    private fun addAnnotations(screen: LinearLayout, book: Book, theirs: List<Theirs>): Boolean {
        val mine = store.highlights(book).size
        if (mine == 0 && theirs.isEmpty()) return false
        val from = listOfNotNull(if (mine == 0) null else "$mine of yours") + theirs.filter { it.marked > 0 }.map { "${it.marked} from ${personOf(it.who)}" }
        val text = from.joinToString(", ").ifEmpty { "A note about the book from ${theirs.joinToString(", ") { personOf(it.who) }}" }
        addLine(screen, "Annotations", text, host.link("All ›") { host.open(HighlightsScreen(host, book)) })
        return true
    }

    /** Annotations members have for this book. Several have a page of their own. */
    private fun addOffers(screen: LinearLayout, offers: List<Pair<Member, Offered>>) {
        lateinit var status: TextView
        val one = offers.singleOrNull()
        val action = if (one == null) host.link("Choose ›") { host.open(OffersScreen(host, path)) } else host.link("Get") {
            status.update("Getting them…")
            Club.take(offers) { if (host.shows(this)) status.update(it) }
        }
        status = if (one != null) addLine(screen, "${one.first.person} has some too", one.second.text, action)
        else addLine(screen, "${offers.size} members have some too", offers.joinToString(", ") { it.first.person }, action)
    }

    /** Returns the grey text, for changing it. */
    private fun addLine(screen: LinearLayout, title: String, text: String, action: View): TextView {
        val line = host.row()
        line.addView(host.label(title, Type.TEXT, bold = true))
        val detail = host.label(text, Type.LABEL, color = GREY)
        line.addView(detail, weight().margins(host, left = 10f, right = 10f))
        line.addView(action, host.size(-2f, TARGET))
        screen.addView(line, host.size(-1f, ROW))
        return detail
    }

    /** Somebody's annotations arrived, or a member with some appeared. */
    private fun state() = Pair(store.theirs[book()?.key].orEmpty().map { it.copy(spots = null) }, book()?.let { Club.offers(it) }.orEmpty().map { it.first.id })

    private var shown: Any? = null

    override fun onBooks() = onClub()

    override fun onClub() {
        if (shown != state()) host.reopen(this)
    }

    private fun details(book: Book): View {
        val box = FittedColumn(host)
        val details = listOf(book.details, languageName(book.language)).filter { it.isNotEmpty() }.joinToString(" · ")
        box.addGiving(book.title, Type.BOOK, 0f, most = 4, least = 1, rank = 0, bold = true)
        box.addGiving(book.authors, Type.MEDIUM, 7f, most = 2, least = 1, rank = 1)
        box.addGiving(book.series.orEmpty(), Type.LABEL, 5f, most = 2, least = 0, rank = 4)
        box.addGiving(details, Type.SMALL, 5f, most = 1, least = 0, rank = 3, color = GREY)
        box.addGiving(book.subjects, Type.SMALL, 5f, most = 2, least = 0, rank = 6, color = GREY)
        box.addGiving(readingLine(book), Type.SMALL, 5f, most = 1, least = 0, rank = 2, color = GREY)
        box.addGiving(book.heading, Type.SMALL, 5f, most = 1, least = 0, rank = 5, color = GREY)
        box.addView(View(host), LinearLayout.LayoutParams(MATCH, 0, 1f))

        val actions = host.row()
        actions.addView(host.mainButton("Read") { host.read(book) }, weight(1f, host.dp(ACTION)))
        actions.addView(SwapToggle(host, book.finished, host.textPainter("Finished", Type.TEXT)) {
            store.setFinished(book, it)
        }, weight(1f, host.dp(ACTION)).margins(host, left = 10f))
        box.addView(actions)
        return box
    }

    private fun groupsLine(book: Book): String {
        val parts = Kind.values().filter { book.inKind(it).isNotEmpty() }.map { it.plural.replaceFirstChar { c -> c.uppercaseChar() } + ": " + book.inKind(it).joinToString(", ") }
        return if (parts.isEmpty()) "Not on a shelf, no tags" else parts.joinToString(" · ")
    }

    private companion object {
        const val ABOUT_LINES = 4
        /** Lines of text below the shelves, without the heading of your note. */
        const val LINES = 11
        /** Fewer than this isn't worth a heading. */
        const val LEAST = 2
        /** The height of a line about annotations in dp, and in lines of text. */
        const val ROW = 38f
        const val ROW_LINES = 2
        /** The space a heading takes, in lines of text. */
        const val HEADING_LINES = 3
    }
}

