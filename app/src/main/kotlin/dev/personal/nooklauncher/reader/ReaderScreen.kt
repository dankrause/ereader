package dev.personal.nooklauncher.reader

import android.view.View
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.BookScreen
import dev.personal.nooklauncher.books.Mark
import dev.personal.nooklauncher.books.NoteScreen
import dev.personal.nooklauncher.books.Passage
import dev.personal.nooklauncher.books.PassageScreen
import dev.personal.nooklauncher.books.Reached
import dev.personal.nooklauncher.books.ReadingPlace
import dev.personal.nooklauncher.books.Word
import dev.personal.nooklauncher.books.addVoices
import dev.personal.nooklauncher.books.ofPerson
import dev.personal.nooklauncher.books.passages
import dev.personal.nooklauncher.books.signs
import dev.personal.nooklauncher.club.Club
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.backArrow
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.SwapToggle
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.textPainter
import dev.personal.nooklauncher.ui.weight

/** A book, with your marks and those of others. Hold a word to look it up or to mark a passage. */
class ReaderScreen(host: MainActivity, val path: String) : PagesScreen(host) {
    private val book: Book? = store.find(path)
    override val open = OpenBook(host, path, book?.language.orEmpty().let { it.isEmpty() || it.startsWith("en", true) })
    override val title get() = book?.title ?: path.substringAfterLast('/')
    override var own = book?.let { store.reading(it.key).place?.own } ?: prefs.ownStyle

    init {
        listenToFailures(open)
    }

    override fun lastPlace() = book?.let { store.reading(it.key).place }?.let { Place(it.chapter, it.at) } ?: Place(0, 0)

    override fun keep(s: Sheet, leaving: Boolean) {
        val b = book ?: return
        val place = ReadingPlace(s.number, s.page.start, s.pageNumber, s.pages, heading(s), own)
        if (leaving) store.setPlace(b, place) else store.keepPlace(b, place)
    }

    /** Your bookmarks on a page. */
    private fun bookmarks(book: Book, s: Sheet) =
        store.reading(book.key).bookmarks.filter { it.chapter == s.number && it.from in s.page.start until maxOf(s.page.end, s.page.start + 1) }

    /** In some books the chapters are only known a moment later, so the name from last time has to do until then. */
    override fun heading(s: Sheet) = s.heading.ifEmpty {
        val last = book?.let { store.reading(it.key).place }
        if (s.left == null && last != null && last.chapter == s.number && last.at == s.page.start) last.heading else ""
    }

    /** Of others, only what they wrote up to this page, unless you want to see it all. */
    override fun marked(s: Sheet): Marks {
        val b = book ?: return Marks(false, emptyList(), emptyMap())
        val reading = store.reading(b.key)
        val theirs = store.theirs[b.key].orEmpty().filter { !it.hidden }
        val here = passages(reading, theirs, Club.ids, if (reading.ahead) null else Reached(s.number, s.page.end)).all
            .filter { it.chapter == s.number && it.from < s.page.end && it.to > s.page.start }
        return Marks(bookmarks(b, s).isNotEmpty(), here, signs(store.theirs[b.key].orEmpty()))
    }

    private var locating = false

    /** Finds the passages of others in this copy of the book, once for each new set of them. */
    private fun locate() {
        val b = book ?: return
        val next = store.theirs[b.key].orEmpty().firstOrNull { it.spots == null } ?: return
        if (locating) return
        locating = true
        open.locate(next.highlights) {
            locating = false
            store.setSpots(next, it)
        }
    }

    override fun drew() = locate()

    override fun onBooks() {
        if (sheet == null || !isUp) return
        locate()
        marksChanged()
    }

    override fun tappedMark(s: Sheet, x: Float, y: Float): Boolean {
        if (book == null || !page.isOnBookmark(x, y)) return false
        removeBookmarks(book, s)
        page.nextUpdate { sheet?.let { showPage(it) } }
        return true
    }

    override fun tappedOwn(s: Sheet, x: Float, y: Float, near: Int?): Boolean {
        val mark = near?.let { passageAt(it) }
        if (mark == null || !isMiddle(x)) return false
        showMark(mark)
        return true
    }

    override fun heldOwn(at: Int): Boolean {
        showMark(passageAt(at) ?: return false)
        return true
    }

    /** Yours first, where several lie over each other. */
    private fun passageAt(at: Int) = page.passages.filter { at >= it.from && at < it.to }.minByOrNull { if (it.mine == null) 1 else 0 }

    override fun titleStrip(s: Sheet) = strip(true, lower = 8f, upper = STATUS + 4f) {
        val top = host.row()
        top.addView(host.backArrow { host.back() }, host.size(42f, 44f).apply { setMargins(-host.dp(12f), 0, 0, 0) })
        val names = host.column()
        names.addView(host.label(book?.title.orEmpty(), Type.LARGE, bold = true))
        names.addText(book?.authors.orEmpty(), Type.SMALL, 2f, GREY)
        top.addView(names, weight().margins(host, right = 12f))
        val book = book
        // Only a book of the library can keep one.
        if (book != null) top.addView(SwapToggle(host, bookmarks(book, s).isNotEmpty(), host.textPainter("Bookmark", Type.LABEL)) { on ->
            if (on) bookmark(book, s) else removeBookmarks(book, s)
            page.nextUpdate { showPage(s) }
        }, host.size(90f, TARGET))
        addView(top, host.size(-1f, 44f))
        val links = host.row()
        val all = listOf<Pair<String, () -> Unit>>(
            "Contents ›" to { parts(0) }, "Annotations ›" to { parts(2) }, "Find ›" to { find() },
            "Font and size ›" to { showText() }, "Book details ›" to { host.open(BookScreen(host, path)) }
        )
        all.forEachIndexed { i, (name, action) ->
            if (i > 0) links.addView(View(host), weight())
            links.addView(host.link(name, action), host.size(-2f, TARGET))
        }
        addView(links, host.size(-1f, TARGET))
    }

    private fun parts(tab: Int) {
        host.open(PartsScreen(host, this, open, book ?: return, tab, sheet ?: return))
    }

    private fun find() {
        host.open(FindScreen(host, this, open, (book ?: return).title, ""))
    }

    private fun bookmark(book: Book, s: Sheet) {
        val words = s.chapter.passage(s.page.start, minOf(s.page.end, s.page.start + 160)).replace('\n', ' ')
        store.setMark(book, Mark(System.currentTimeMillis(), s.number, s.page.start, s.page.start, words, "", s.pageNumber, s.heading))
    }

    private fun removeBookmarks(book: Book, s: Sheet) = bookmarks(book, s).forEach { store.removeMark(book, it) }

    // ---------- words and passages ----------

    override fun lookedUp(word: String, s: Sheet, range: IntRange) {
        if (book != null && prefs.keepWords) store.addWord(book, Word(System.currentTimeMillis(), word, s.number, range.first, s.pageNumber))
    }

    override fun choices(range: IntRange) = listOf(
        host.button("Highlight") {
            mark(range)
            closeOver()
            sheet?.let { draw(it) }
        },
        host.button("Add note") { mark(range)?.let { new -> editNote(new) } },
        host.button("Find in book") { host.open(FindScreen(host, this, open, (book ?: return@button).title, passage(range).take(MOST_FIND))) }
    )

    private fun mark(range: IntRange): Mark? {
        val s = sheet ?: return null
        val b = book ?: return null
        val new = Mark(System.currentTimeMillis(), s.number, range.first, range.last + 1, passage(range), "", s.pageNumber, s.heading)
        store.setMark(b, new)
        return new
    }

    private fun editNote(mark: Mark) {
        val b = book ?: return
        host.open(NoteScreen(host, "“${mark.text.replace('\n', ' ')}”", mark.note, null) { store.setMark(b, mark.copy(note = it)) })
    }

    private fun showMark(passage: Passage) {
        val b = book ?: return
        val mine = passage.mine
        panel = Panel.MARK
        showNear(passage.from until passage.to, LOW) {
            val head = host.row()
            val people = passage.voices.size
            head.addView(host.label(when {
                people > 1 -> "$people of you marked this"
                mine == null -> ofPerson(passage.voices[0].who, if (passage.noted.isEmpty()) "highlight" else "note")
                else -> if (mine.note.isEmpty()) "Your highlight" else "Your note"
            }, Type.LABEL, color = GREY), weight())
            head.addView(host.link("Close") { closeOver() }, host.size(-2f, TARGET))
            addView(head, host.size(-1f, TARGET))
            addVoices(passage, MOST_VOICES)
            val line = host.row()
            line.addView(host.button(if (mine == null) "Highlight too" else if (mine.note.isEmpty()) "Add note" else "Edit note") {
                if (mine != null) editNote(mine) else {
                    mark(passage.from until passage.to)
                    closeOver()
                    sheet?.let { draw(it) }
                }
            }, weight(1f, host.dp(TARGET)))
            if (mine != null) line.addView(host.confirmButton("Remove highlight", if (mine.note.isEmpty()) "Tap again to remove" else "Remove it and the note?") {
                store.removeMark(b, mine)
                closeOver()
                sheet?.let { draw(it) }
            }, weight(1f, host.dp(TARGET)).margins(host, left = 8f))
            val other = passage.noted.singleOrNull { !it.isMine }
            line.addView(host.button(if (other != null && mine == null) "Answer ›" else "More ›") { host.open(PassageScreen(host, b, passage) { goTo(Place(it.chapter, it.from), 1) }) }, host.size(80f, TARGET).margins(host, left = 8f))
            addView(line, host.size(-1f, TARGET).margins(host, top = 10f))
        }
    }

    private companion object {
        /** Notes in the panel below or above a page. */
        const val MOST_VOICES = 4
    }
}
