package dev.personal.nooklauncher.books

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.club.Club
import dev.personal.nooklauncher.pages.ListRow
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.TextScreen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.dots
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.lineCount
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.offOn
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.PAGE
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
import dev.personal.nooklauncher.ui.weight

private const val NAME_WIDTH = 50f
private const val LINE = 17.5f

private fun LinearLayout.addVoice(voice: Voice, inset: Float, lines: Int, end: LinearLayout.() -> Unit) {
    val row = context.row()
    row.gravity = Gravity.TOP
    row.addView(context.label(voice.who, Type.LABEL, bold = true), context.size(NAME_WIDTH, -2f).margins(context, right = 8f))
    row.addView(context.text(voice.note, Type.TEXT, lines), weight())
    row.end()
    addView(row, context.size(-1f, -2f).margins(context, left = inset, top = 5f))
}

private fun isAlone(passage: Passage) = passage.voices.singleOrNull()?.isMine == true && passage.voices[0].answers.isEmpty()

/** Whether a line below the notes says how many more there are, or who only marked it. */
private fun hasRest(passage: Passage, most: Int) =
    passage.noted.sumOf { 1 + it.answers.size } > most || passage.voices.size > 1 && passage.voices.any { it.note.isEmpty() && !it.isMine }

/** What each person wrote about a passage, with the name in front when it isn't only you. */
fun LinearLayout.addVoices(passage: Passage, most: Int, lines: Int = 4) {
    val alone = isAlone(passage)
    fun one(voice: Voice, inset: Float) {
        if (alone) return addText(voice.note, Type.TEXT, 4f, lines = 8)
        addVoice(voice, inset, lines) { }
    }
    val all = passage.noted.flatMap { v -> listOf(Pair(v, 0f)) + v.answers.map { Pair(it, 20f) } }
    all.take(most).forEach { (voice, inset) -> one(voice, inset) }
    val silent = passage.voices.filter { it.note.isEmpty() && !it.isMine }.map { it.who }
    val more = all.size - most
    val rest = listOfNotNull(if (more > 0) "$more more notes" else null, if (silent.isEmpty() || passage.voices.size == 1) null else "Also marked by ${silent.joinToString(", ")}")
    addText(rest.joinToString(" · "), Type.SMALL, 6f, GREY, 2)
}

/** Whose passages a list shows. 0 is everyone, 1 is you, and then the others in turn. */
private class PassageFilter(theirs: List<Theirs>, private val chosen: Int) {
    private val shown = theirs.filter { !it.hidden && !it.isEmpty }

    /** Those of the people shown who wrote about the book as a whole. */
    fun notes() = (if (chosen == 0) shown else listOfNotNull(shown.getOrNull(chosen - 2))).filter { it.note.isNotEmpty() }

    val isNeeded get() = shown.isNotEmpty()

    fun view(host: MainActivity, onPick: (Int) -> Unit): View {
        val names = (listOf("Everyone", "Mine") + shown.map { personOf(it.who) }).take(MOST)
        return SwapGroup(host, names.map { host.textPainter(it) }, names.map { maxOf(4f, it.length.toFloat()) }, chosen, onPick)
    }

    fun of(all: List<Passage>) = when (chosen) {
        0 -> all
        1 -> all.filter { p -> p.voices.any { it.isMine } }
        else -> all.filter { p -> p.voices.any { it.member == shown.getOrNull(chosen - 2)?.member } }
    }

    private companion object {
        /** More names than this don't fit beside each other; those are still there under Everyone. */
        const val MOST = 6
    }
}

/**
 * The passages of a book for a list, with a choice of whose to show above it. [reached] is how far you have read.
 * [go] leads to the page of a passage, and gets how many screens to leave.
 */
class PassageList(
    private val host: MainActivity, private val book: Book, private val reached: () -> Reached, private val go: ((Passage, Int) -> Unit)?, private val onChange: () -> Unit
) {
    private val store = BookStore.get(host)
    private var chosen = 0
    /** Those further on, for as long as this list is open. */
    private var all = false

    private fun theirs() = store.theirs[book.key].orEmpty()

    fun rows(): List<ListRow> {
        val reading = store.reading(book.key)
        val found = passages(reading, theirs().filter { !it.hidden }, Club.ids, if (all || reading.ahead || book.finished) null else reached())
        val filter = PassageFilter(theirs(), chosen)
        val rows = filter.notes().map { one -> ListRow(AROUND + LINE * minOf(MOST_LINES, host.lineCount(one.note, Type.TEXT))) { bookNote(one) } } + filter.of(found.all).map { passage ->
            ListRow(passageHeight(host, passage)) {
                passageRow(host, passage, { host.open(PassageScreen(host, book, passage, go?.let { go -> { p -> go(p, 2) } })) }, go?.let { go -> { go(passage, 1) } })
            }
        }
        if (found.ahead == 0 || chosen == 1) return rows
        return rows + ListRow(AHEAD) {
            val line = host.row()
            line.addView(host.label("${found.ahead} more after where you are", Type.TEXT, color = GREY), weight())
            line.addView(host.link("Show them") {
                all = true
                onChange()
            }, host.size(-2f, TARGET))
            line
        }
    }

    /** What somebody wrote about the book as a whole. */
    private fun bookNote(one: Theirs): View {
        val box = host.column()
        box.addText(one.note, Type.TEXT, 11f, lines = MOST_LINES)
        val more = host.lineCount(one.note, Type.TEXT) > MOST_LINES
        if (more) box.setOnClickListener { host.open(TextScreen(host, ofPerson(one.who, "note"), one.note, Tool.LIBRARY)) }
        box.addView(host.label("${personOf(one.who)}, about the book" + if (more) " · tap for all of it" else "", Type.SMALL, color = GREY), host.size(-1f, FOOT))
        box.addView(host.rule())
        return box
    }

    /** What goes above the list, [TOP] high. Null when nobody else wrote in this book. */
    fun top(): View? {
        if (theirs().isEmpty()) return null
        val names = PassageFilter(theirs(), chosen)
        val line = host.row()
        if (names.isNeeded) line.addView(names.view(host) {
            chosen = it
            onChange()
        }, weight(1f, host.dp(TARGET))) else line.addView(View(host), weight())
        line.addView(host.link("Whose ›") { host.open(WhoseScreen(host, book)) }, host.size(-2f, TARGET).margins(host, left = 14f))
        return line
    }

    companion object {
        const val TOP = 48f
        private const val AHEAD = 50f
        private const val FOOT = 33f
    }
}

/** The height of a row in a list, in dp. */
fun passageHeight(host: MainActivity, passage: Passage): Float {
    val alone = isAlone(passage)
    val notes = passage.noted.flatMap { listOf(it) + it.answers }
    val full = host.resources.displayMetrics.widthPixels - 2 * host.dp(PAGE)
    fun lines(text: String, width: Int, most: Int) = minOf(most, host.lineCount(text, Type.TEXT, width))
    var height = AROUND + LINE * lines(passage.text, full, MOST_LINES)
    for (note in notes.take(MOST_NOTES)) height += 5f + LINE * if (alone) lines(note.note, full, 8) else lines(note.note, full - host.dp(NAME_WIDTH + 28f), 4)
    return height + if (hasRest(passage, MOST_NOTES)) 22f else 0f
}

private const val MOST_LINES = 8
/** What is around the lines of text of a passage. */
private const val AROUND = 46f
private const val MOST_NOTES = 5

/** One passage in a list, with everybody's notes. */
fun passageRow(host: MainActivity, passage: Passage, onMore: () -> Unit, onTap: (() -> Unit)?, about: String? = null): View {
    val box = host.column()
    box.addText(passage.text, Type.TEXT, 11f, lines = MOST_LINES)
    box.addVoices(passage, MOST_NOTES)
    val foot = host.row()
    val only = passage.voices.singleOrNull()
    val by = if (about != null) " · $about" else if (only == null || only.isMine || only.note.isNotEmpty()) "" else " · ${only.who}"
    foot.addView(host.label(whereText(passage) + by, Type.SMALL, color = GREY), weight())
    foot.addView(host.dots(onMore))
    box.addView(foot, host.size(-1f, TARGET))
    box.addView(host.rule())
    if (onTap != null && passage.isPlaced) box.setOnClickListener { onTap() }
    return box
}

fun whereText(passage: Passage) = when {
    passage.isPlaced -> "Page ${passage.page}" + if (passage.heading.isEmpty()) "" else " · ${passage.heading}"
    passage.mine != null -> "Page ${passage.page}"
    else -> "Not found in your copy of the book"
}

/** One passage, and what you can do with it. [go] leads to its page; without it there is no way there from here. */
class PassageScreen(host: MainActivity, private val book: Book, private var passage: Passage, private val go: ((Passage) -> Unit)?) : Screen(host) {
    override val tool = Tool.LIBRARY

    override fun build(): View {
        // It may have been changed on the page above this one.
        val first = passage.voices[0]
        passage = passages(store.reading(book.key), store.theirs[book.key].orEmpty(), Club.ids, null).all
            .firstOrNull { p -> p.voices.any { it.member == first.member && it.made == first.made } } ?: passage
        val mine = passage.mine
        val screen = host.page()
        screen.addView(host.header("Highlight", { host.back() }))
        screen.addText(whereText(passage), Type.SMALL, 0f, GREY)
        screen.addText(passage.text, Type.MEDIUM, 14f, lines = 12)
        for (voice in passage.noted) {
            screen.addVoice(voice, 0f, 6) { if (!voice.isMine) addView(host.link("Answer ›") { answer(voice) }, host.size(-2f, TARGET)) }
            for (below in voice.answers) screen.addVoice(below, 20f, 6) { if (below.isMine) addView(host.link("Change ›") { answer(voice, below) }, host.size(-2f, TARGET)) }
        }
        val silent = passage.voices.filter { it.note.isEmpty() }.map { if (it.isMine) "you" else it.who }
        if (silent.isNotEmpty()) screen.addText("Marked by ${silent.joinToString(", ")}", Type.SMALL, 8f, GREY, 2)
        val line = host.row()
        if (go != null && passage.isPlaced) line.addView(host.mainButton("Go to the page") { go.invoke(passage) }, weight(1f, host.dp(ACTION)))
        if (mine != null) {
            line.addView(host.button(if (mine.note.isEmpty()) "Add note" else "Edit note") {
                host.open(NoteScreen(host, "“${mine.text.replace('\n', ' ')}”", mine.note, null) { store.setMark(book, mine.copy(note = it)) })
            }, weight(1f, host.dp(ACTION)).margins(host, left = if (line.childCount == 0) 0f else 10f))
            line.addView(host.confirmButton("Remove", "Tap again to remove") {
                store.removeMark(book, mine)
                host.back()
            }, weight(1f, host.dp(ACTION)).margins(host, left = 10f))
        }
        screen.addView(line, host.size(-1f, ACTION).margins(host, top = 20f))
        if (mine != null) screen.addView(onlyMe(mine), host.size(-1f, -2f).margins(host, top = 20f))
        return screen
    }

    /** Empty words take it away again. */
    private fun answer(to: Voice, before: Voice? = null) = host.open(NoteScreen(host, "To ${to.who}: “${to.note.replace('\n', ' ')}”", before?.note.orEmpty(), null, "My answer") { text ->
        val made = before?.made ?: System.currentTimeMillis()
        if (text.isEmpty()) store.removeAnswer(book, made) else store.setAnswer(book, Answer(made, Theirs.nameOf(to.member, to.made), text))
    })

    private fun onlyMe(mark: Mark): View = host.offOn("Only for me", "Members of the Book club never see it.", mark.onlyMe) { on ->
        val now = store.reading(book.key).marks.firstOrNull { it.made == mark.made } ?: return@offOn
        store.setMark(book, now.copy(onlyMe = on))
    }
}

/** Whose annotations the pages of a book show, and what others see of yours. */
class WhoseScreen(host: MainActivity, private val book: Book) : Screen(host) {
    override val tool = Tool.LIBRARY

    private var page = 0

    private fun all() = store.theirs[book.key].orEmpty()

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Whose to show", { host.back() }))
        screen.addSubtitle("${book.title} · ${book.authors}")
        val reading = store.reading(book.key)
        val marks = reading.highlights
        val yours = person("Yours", if (marks.isEmpty()) "No highlights" else annotationsText(marks.size, marks.count { it.note.isNotEmpty() }))
        val others = all()
        val pages = pageCount(others.size, MOST)
        page = page.coerceIn(0, pages - 1)
        if (pages > 1) yours.addView(host.link("Page ${page + 1} of $pages ›") {
            page = (page + 1) % pages
            host.reopen(this)
        }, host.size(-2f, TARGET))
        screen.addView(yours, host.size(-1f, ROW).margins(host, top = 8f))
        for (one in others.drop(page * MOST).take(MOST)) {
            screen.addView(host.rule())
            val line = person(personOf(one.who), if (one.isEmpty) "Nothing at the moment" else annotationsText(one.marked, one.noted))
            line.addView(SwapGroup(host, listOf("Hide", "Show").map { host.textPainter(it) }, listOf(1f, 1f), if (one.hidden) 0 else 1) { store.hide(one, it == 0) }, host.size(110f, TARGET))
            line.addView(host.confirmButton("Remove", "Sure?") {
                store.forget(one.member, one.key)
                host.reopen(this)
            }, host.size(76f, TARGET).margins(host, left = 10f))
            screen.addView(line, host.size(-1f, ROW))
        }
        screen.addView(host.rule())
        screen.addView(host.offOn("Only up to where you are", "What others wrote further on stays hidden until you get there.", !reading.ahead) { store.setAhead(book, !it) },
            host.size(-1f, -2f).margins(host, top = 20f))
        screen.addView(host.offOn("Share your annotations in this book", "With members who may see your annotations. Those “only for me” stay here.", !reading.kept) { store.setKept(book, !it) },
            host.size(-1f, -2f).margins(host, top = 16f))
        screen.addText("Hiding and removing only change your own Nook.", Type.SMALL, 20f, GREY)
        return screen
    }

    private fun person(name: String, detail: String): LinearLayout {
        val line = host.row()
        val names = host.column()
        names.addView(host.label(name, Type.ROW, bold = true))
        names.addText(detail, Type.SMALL, 3f, GREY)
        line.addView(names, weight())
        return line
    }

    private companion object {
        const val ROW = 56f
        const val MOST = 6
    }
}
