package dev.personal.nooklauncher.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import dev.personal.nooklauncher.books.Highlight
import dev.personal.nooklauncher.books.Spot
import dev.personal.nooklauncher.books.Word
import dev.personal.nooklauncher.system.md5
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/** The reader's settings for text, and the size of the page in pixels. */
data class TextStyle(
    val font: String, val size: Float, val line: Float, val width: Float, val height: Float, val even: Boolean,
    /** The book's own style instead of plain text. */
    val own: Boolean,
    val hyphens: Boolean = true, val paragraphs: Paragraphs = Paragraphs.BOOK
) {
    fun shape() = Shape(width, height, size, line, even, paragraphs)
}

/** A page ready to be drawn, with everything the screen says about it. Doesn't change. */
class Sheet(
    val number: Int, val chapter: Chapter, val page: Page, val pictures: Map<String, Bitmap>,
    /** For the thread that draws. */
    val pens: Pens,
    /** The width of the text in pixels, without the margins. */
    val width: Float,
    /** From 1, as in the Nook's own reader. */
    val pageNumber: Int, val pages: Int,
    val heading: String,
    /** Pages up to the next chapter. Null while the chapters aren't known. */
    val left: Int?,
    val isFirst: Boolean, val isLast: Boolean
) {
    val place get() = Place(number, page.start)
}

/** A place where a search found something, with the words around it. */
class Hit(val place: Place, val page: Int, val before: String, val words: String, val after: String)

/**
 * The book being read, on a thread of its own: opens it, lays out pages, gets the next one ready while you read, and
 * searches. Results arrive on the main thread. Nothing runs between two taps, apart from getting the next page ready and,
 * the first time a book is open, working out its contents.
 */
class OpenBook(private val context: Context, private val path: String, private val isEnglish: Boolean, private val pictures: File? = null) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread({
            // You are waiting for a page, so this comes before work such as looking for new books, but after drawing.
            Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT)
            task.run()
        }, "reader")
    }
    @Volatile private var closed = false
    @Volatile private var resting = false
    /** Counts the searches, so that a newer one ends the one before. */
    @Volatile private var search = 0

    // Only for the worker.
    private var epub: EpubFile? = null
    private var style: TextStyle? = null
    private lateinit var layout: Layout
    private lateinit var pens: Pens
    private lateinit var drawing: Pens
    private val chapters = ArrayList<Pair<Int, Chapter>>()
    private var fonts: Map<String, Face> = emptyMap()
    private var ahead: Sheet? = null
    /** Finding where the page before begins takes several tries, so it is worth keeping. */
    private var behind: Sheet? = null
    private var contents: List<Heading> = emptyList()
    /** The contents with page numbers, once they are worked out. */
    private var lines: List<ContentsLine>? = null
    private var builder: ContentsBuilder? = null
    /** Who waits for [lines]. */
    private var asked: ((List<ContentsLine>) -> Unit)? = null
    /** The next step of [build] is on its way. */
    private var building = false
    private var broken = false
    /** A page has been shown. The contents wait for that. */
    private var shown = false
    private val saved = SavedContents(SavedContents.folder(context.cacheDir))
    /** Of the book's file as it was when it was opened. */
    private var name = ""
    /** Changes with every installation. */
    private val version by lazy { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }
    /** The patterns are for English; other languages do without. */
    private val hyphens by lazy {
        if (isEnglish) Hyphens.load(context) else Hyphens.NONE
    }

    /** What went wrong with the book, on the main thread. */
    var failed: (String) -> Unit = {}

    private fun work(task: (EpubFile) -> Unit) {
        if (closed) return
        worker.execute {
            if (closed) return@execute
            try {
                task(epub ?: open())
            } catch (t: Throwable) {
                // Throwable on purpose: a book too large for the memory must not end the launcher.
                Log.e(TAG, path, t)
                chapters.clear()
                main.post { if (!closed) failed(t.message ?: t.javaClass.simpleName) }
            }
        }
    }

    private fun open(): EpubFile {
        val file = File(path)
        name = SavedContents.name(file)
        return EpubFile(file, pictures).also {
            epub = it
            contents = it.contents
            recall(it)
        }
    }

    private fun <T> answer(value: T, to: (T) -> Unit) = main.post { if (!closed) to(value) }

    fun close() {
        closed = true
        worker.execute { epub?.close() }
        worker.shutdown()
    }

    fun faces(then: (List<Face>) -> Unit) = work { answer(Faces.all(context), then) }

    // ---------- pages ----------

    /** Uses these settings for all pages from now on. */
    fun use(new: TextStyle) = work { dress(it, new) }

    private fun dress(book: EpubFile, new: TextStyle) {
        if (new == style) return
        if (new.own != style?.own) chapters.clear()
        style = new
        ahead = null
        behind = null
        if (new.own && fonts.isEmpty()) fonts = bookFonts(book)
        val face = with(Faces) { all(context).named(new.font) }
        val theirs = if (new.own) fonts else emptyMap()
        pens = Pens(face, theirs, new.size)
        drawing = Pens(face, theirs, new.size)
        layout = Layout(pens, new.shape(), if (new.hyphens) hyphens else Hyphens.NONE)
    }

    /** The page with the line a place is in. */
    fun show(place: Place, then: (Sheet) -> Unit) = work { book ->
        val found = sheet(book, place)
        answer(found, then)
        later(book, found)
    }

    fun show(page: Int, then: (Sheet) -> Unit) = work { book ->
        val (number, part) = book.find(page)
        val ch = chapter(book, number)
        val at = book.letter(part, ch.text.length)
        val found = make(book, number, ch, layout.lineAt(ch, at, after = true))
        answer(found, then)
        later(book, found)
    }

    /** A page again, after pictures arrived. */
    fun renew(place: Place, then: (Sheet) -> Unit) {
        work {
            ahead = null
            behind = null
        }
        show(place, then)
    }

    private fun sheet(book: EpubFile, place: Place): Sheet {
        val number = place.chapter.coerceIn(book.chapters.indices)
        val ch = chapter(book, number)
        return make(book, number, ch, layout.lineAt(ch, place.at.coerceIn(0, maxOf(0, ch.text.length - 1))))
    }

    /** The page after or before one. Nothing happens at the ends of the book. */
    fun turn(from: Sheet, direction: Int, then: (Sheet) -> Unit) = work { book ->
        val found = if (direction > 0) ahead?.takeIf { it.place == after(book, from) } ?: next(book, from)
        else behind?.takeIf { after(book, it) == from.place } ?: previous(book, from)
        if (found == null) return@work
        answer(found, then)
        if (direction > 0) behind = from else ahead = from
        later(book, found, direction)
    }

    /** What can wait until you have your page. A tap that came in the meantime goes first. */
    private fun later(book: EpubFile, from: Sheet, direction: Int = 1) = worker.execute {
        if (closed) return@execute
        quietly {
            if (direction > 0) {
                if (ahead?.place != after(book, from)) ahead = next(book, from)
            } else behind = previous(book, from)
        }
        shown = true
        quietly { build() }
    }

    /** Some books only name their beginning. Their chapters are looked for while you read the first page. */
    private fun isPoor(book: EpubFile) = book.isThin && lines == null && builder?.headings == null

    private fun quietly(task: () -> Unit) = try {
        task()
    } catch (t: Throwable) {
        // Turning the page will meet it again and say so.
        Log.w(TAG, "in the background", t)
        Unit
    }

    /** Files without any text, such as an empty cover page, are passed over. */
    private fun after(book: EpubFile, from: Sheet): Place? {
        if (from.page.end < from.chapter.text.length) return Place(from.number, from.page.end)
        return (from.number + 1 until book.chapters.size).firstOrNull { chapter(book, it).text.isNotEmpty() }?.let { Place(it, 0) }
    }

    private fun next(book: EpubFile, from: Sheet) = after(book, from)?.let { make(book, it.chapter, chapter(book, it.chapter), it.at) }

    private fun previous(book: EpubFile, from: Sheet): Sheet? {
        if (from.page.start > 0) return make(book, from.number, from.chapter, layout.before(from.chapter, from.page.start))
        val number = (from.number - 1 downTo 0).firstOrNull { chapter(book, it).text.isNotEmpty() } ?: return null
        val ch = chapter(book, number)
        return make(book, number, ch, layout.before(ch, ch.text.length))
    }

    /** The one you read and the one that follows stay in memory. */
    private fun chapter(book: EpubFile, number: Int): Chapter {
        chapters.firstOrNull { it.first == number }?.let { return it.second }
        while (chapters.size > 1) chapters.removeAt(0)
        return book.chapter(number, style!!.own).also { chapters.add(Pair(number, it)) }
    }

    /** Only for its text, which is the same in both styles. */
    private fun anyChapter(book: EpubFile, number: Int) = chapters.firstOrNull { it.first == number }?.second ?: book.chapter(number, false)

    private fun make(book: EpubFile, number: Int, ch: Chapter, start: Int): Sheet {
        val page = layout.page(ch, start)
        val place = Place(number, start)
        val pictures = page.images.map { it.file }.distinct().mapNotNull { file -> picture(book, file, page.images.first { it.file == file })?.let { file to it } }.toMap()
        val end = page.end >= ch.text.length
        val isLast = end && (number + 1 until book.chapters.size).none { chapter(book, it).text.isNotEmpty() }
        val here = headingAt(ch, place, page.end)
        val shown = if (isLast) book.pages else book.pageOf(place, ch.text.length)
        val next = contents.drop(here + 1).firstOrNull { it.chapter > number || it.chapter == number && at(ch, it) >= page.end }
        val nextPage = if (next == null) book.pages + 1 else book.pageOf(Place(next.chapter, if (next.chapter == number) at(ch, next) else 0), ch.text.length)
        return Sheet(
            number, ch, page, pictures, drawing, style!!.width, shown, book.pages, if (isPoor(book)) "" else contents.getOrNull(here)?.title.orEmpty(),
            if (isPoor(book)) null else maxOf(0, nextPage - shown - 1),
            number == 0 && start == 0, isLast
        )
    }

    private fun at(ch: Chapter, heading: Heading) = heading.anchor?.let { ch.anchors[it] } ?: 0

    /** The last line of the contents that begins before the end of the page. */
    private fun headingAt(ch: Chapter, place: Place, end: Int) = contents.indexOfLast { it.chapter < place.chapter || it.chapter == place.chapter && at(ch, it) < maxOf(1, end) }

    private fun picture(book: EpubFile, file: String, image: Page.Image): Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        book.open(file)?.use { BitmapFactory.decodeStream(it, null, size) }
        val options = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (size.outWidth / (inSampleSize * 2) >= image.width) inSampleSize *= 2
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return book.open(file)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    /** The fonts inside the book, unpacked, because Android 4.4 only loads them from a file. */
    private fun bookFonts(book: EpubFile): Map<String, Face> {
        val folder = File(context.cacheDir, "fonts/" + md5(path))
        folder.mkdirs()
        fun load(font: BookFont): android.graphics.Typeface? {
            if (font.file.substringAfterLast('.').lowercase() !in listOf("ttf", "otf")) return null
            val file = File(folder, md5(font.file) + ".ttf")
            if (!file.isFile) {
                // Beside it first, so that no half font is left when the launcher ends in the middle.
                val part = File(file.path + ".part")
                book.open(font.file)?.use { input -> FileOutputStream(part).use { input.copyTo(it) } }
                part.renameTo(file)
            }
            return Faces.load(file)
        }
        return book.fonts.groupBy { it.family }.mapNotNull { (family, styles) ->
            fun style(bold: Boolean, italic: Boolean) = styles.firstOrNull { it.bold == bold && it.italic == italic }?.let { load(it) }
            val regular = style(false, false) ?: styles.firstNotNullOfOrNull { load(it) } ?: return@mapNotNull null
            family to Face(family, regular, style(true, false), style(false, true), style(true, true))
        }.toMap()
    }

    // ---------- contents and links ----------

    /** The table of contents with page numbers. When it isn't there yet, only what is missing is worked out. */
    fun contents(then: (List<ContentsLine>) -> Unit) {
        resting = false
        work {
            val known = lines
            if (known != null) answer(known, then) else {
                asked = then
                broken = false
                build()
            }
        }
    }

    /** Stops working on the contents, as you look at something else or the Nook goes to sleep. */
    fun rest() {
        resting = true
    }

    /** Goes on with the contents, once a page has been shown. */
    fun goOn() {
        resting = false
        work { if (shown) build() }
    }

    /** Works on the contents, one file of the book at a time, so that a tap in between goes first. */
    private fun build() {
        if (closed || resting || building || broken || lines != null) return
        building = true
        worker.execute {
            building = false
            val book = epub
            if (closed || resting || book == null) return@execute
            try {
                val work = builder ?: ContentsBuilder(book) { anyChapter(book, it) }.also { builder = it }
                work.step()
                work.headings?.let { contents = it }
                val all = work.lines
                if (all == null) build() else {
                    lines = all
                    builder = null
                    asked?.let { answer(all, it) }
                    asked = null
                    quietly { saved.write(name, version, all) }
                }
            } catch (t: Throwable) {
                // Not again with every page, only when you ask for the contents.
                Log.w(TAG, "contents", t)
                broken = true
                if (asked != null) main.post { if (!closed) failed(t.message ?: t.javaClass.simpleName) }
                asked = null
            }
        }
    }

    /** The contents from last time, if the book and the app are still the same. */
    private fun recall(book: EpubFile) = quietly {
        val known = saved.read(name, version)?.takeIf { all -> all.isNotEmpty() && all.all { it.place.chapter in book.chapters.indices } } ?: return@quietly
        lines = known
        if (book.isThin && known.size > 1) contents = known.map { Heading(it.title, it.depth, it.place.chapter, null) }
    }

    /** The start of the next chapter, or of this one and then the one before. */
    fun chapter(from: Sheet, direction: Int, then: (Sheet) -> Unit) = work { book ->
        val here = headingAt(from.chapter, from.place, if (direction > 0) from.page.end else from.page.start)
        val target = if (direction > 0) contents.getOrNull(here + 1) else contents.getOrNull(here)
        if (target != null) answer(jump(book, target.chapter, target.anchor), then)
    }

    private fun jump(book: EpubFile, number: Int, anchor: String?): Sheet {
        val ch = chapter(book, number)
        return make(book, number, ch, layout.lineAt(ch, anchor?.let { ch.anchors[it] } ?: 0))
    }

    /** [then] gets null for a link that leads out of the book. */
    fun follow(link: String, then: (Sheet?) -> Unit) = work { book ->
        val target = book.target(link)
        answer(target?.let { (number, anchor) -> jump(book, number, anchor) }, then)
    }

    /** The name of the chapter a page is in, for typing a page number. */
    fun headingOf(page: Int, then: (String) -> Unit) = work { book ->
        val (number, part) = book.find(page)
        // Good enough without reading the file: places inside it only count in the chapter that is open.
        val ch = chapters.firstOrNull { it.first == number }?.second
        val at = book.letter(part, ch?.text?.length ?: 0)
        answer(contents.lastOrNull { it.chapter < number || it.chapter == number && (if (ch == null) it.anchor == null || part > 0 else at(ch, it) <= at) }?.title.orEmpty(), then)
    }

    // ---------- words ----------

    /** Finds a text in the whole book. [found] is called with all hits so far, and whether that was the last time. */
    fun find(text: String, found: (List<Hit>, Boolean) -> Unit) {
        val number = ++search
        work { book ->
            val hits = ArrayList<Hit>()
            val wanted = plain(text.trim())
            var told = 0
            for (i in book.chapters.indices) {
                if (closed || search != number || wanted.isEmpty()) return@work
                val ch = anyChapter(book, i)
                val inside = plain(ch.text)
                var at = inside.indexOf(wanted)
                while (at >= 0 && hits.size < MOST_HITS) {
                    hits.add(hit(book, i, ch, at, at + wanted.length))
                    at = inside.indexOf(wanted, at + wanted.length)
                }
                if (hits.size >= MOST_HITS) break
                // The first page of results shows as soon as it is full.
                if (told == 0 && hits.size >= FIRST_HITS) {
                    told = hits.size
                    val some = ArrayList(hits)
                    main.post { if (!closed && search == number) found(some, false) }
                }
            }
            main.post { if (!closed && search == number) found(hits, true) }
        }
    }

    fun stopSearch() {
        search++
    }

    private fun hit(book: EpubFile, number: Int, ch: Chapter, from: Int, to: Int): Hit {
        val block = ch.blockAt(from)
        // Both ends at a space, unless the paragraph ends first.
        var start = maxOf(ch.blocks[block].start, from - AROUND)
        if (start > ch.blocks[block].start) ch.text.indexOf(' ', start).let { if (it in 0 until from) start = it + 1 }
        var end = minOf(ch.end(block), to + 2 * AROUND)
        if (end < ch.end(block)) ch.text.lastIndexOf(' ', end).let { if (it > to) end = it }
        return Hit(Place(number, from), book.pageOf(Place(number, from), ch.text.length), ch.line(start, from), ch.line(from, to), ch.line(to, maxOf(to, end)))
    }

    /**
     * Finds where passages others marked are in this copy. Their places are right when the words there are the same;
     * otherwise the whole book is searched for the words. One file of the book at a time, so that a tap never waits long.
     */
    fun locate(passages: List<Highlight>, then: (List<Spot>) -> Unit) {
        val spots = arrayOfNulls<Spot>(passages.size)
        // Answers have no words, and so no place.
        passages.forEachIndexed { i, one -> if (one.text.isBlank()) spots[i] = Spot(-1) }
        fun look(files: List<Int>, first: Boolean) {
            if (closed) return
            worker.execute {
                if (closed) return@execute
                val book = epub
                val open = spots.indices.filter { spots[it] == null }
                if (book == null || files.isEmpty() || open.isEmpty()) {
                    if (first && book != null && open.isNotEmpty()) look(book.chapters.indices.toList(), false)
                    else answer(spots.map { it ?: Spot(-1) }, then)
                    return@execute
                }
                val number = files[0]
                quietly {
                    if (number in book.chapters.indices) {
                        val ch = anyChapter(book, number)
                        for (i in open) if (!first || passages[i].chapter == number) place(ch, passages[i], first)?.let { (from, to) ->
                            spots[i] = Spot(number, from, to, book.pageOf(Place(number, from), ch.text.length))
                        }
                    }
                }
                look(files.drop(1), first)
            }
        }
        look(passages.map { it.chapter }.filter { it >= 0 }.distinct().sorted(), true)
    }

    /** The sentence around each looked-up word. */
    fun sentences(words: List<Word>, then: (List<Hit>) -> Unit) = work { book ->
        val open = HashMap<Int, Chapter>()
        answer(words.map { word ->
            val number = word.chapter.coerceIn(book.chapters.indices)
            val ch = open[number] ?: anyChapter(book, number).also {
                open.clear()
                open[number] = it
            }
            val from = word.at.coerceIn(0, maxOf(0, ch.text.length - word.word.length))
            hit(book, number, ch, from, minOf(ch.text.length, from + word.word.length))
        }, then)
    }

    fun look(word: String, then: (List<Entry>) -> Unit) = work { answer(dictionary(context).find(word), then) }

    companion object {
        private const val TAG = "Reader"
        const val MOST_HITS = 200
        private const val FIRST_HITS = 8
        private const val AROUND = 60

        private fun Chapter.line(from: Int, to: Int) = text.substring(from, to).replace(Chapter.TAB, ' ')

        /** Where a passage is in a chapter: at its own place, when that is still right, or wherever its words are. */
        fun place(ch: Chapter, one: Highlight, exact: Boolean): Pair<Int, Int>? {
            if (exact) {
                val fits = one.from >= 0 && one.from < one.to && one.to <= ch.text.length
                return if (fits && plain(ch.passage(one.from, one.to)) == plain(one.text)) Pair(one.from, one.to) else null
            }
            // Paragraphs are apart in the passage but not always in the text, so its first and last line have to be there in turn.
            val lines = plain(one.text).split('\n').filter { it.isNotBlank() }
            val text = plain(ch.text)
            val from = text.indexOf(lines.first())
            if (from < 0 || lines.first().length < SHORTEST && lines.size == 1) return null
            if (lines.size == 1) return Pair(from, from + lines[0].length)
            val last = text.indexOf(lines.last(), from + lines.first().length)
            return if (last in 0..from + 2 * one.text.length) Pair(from, last + lines.last().length) else null
        }

        /** Fewer letters could be anywhere in a book. */
        private const val SHORTEST = 8

        /** For comparing: small letters and typewriter quotes. As long as the text itself, so that places stay right. */
        fun plain(text: String): String {
            val chars = CharArray(text.length) { i ->
                when (val c = text[i]) {
                    '’', '‘' -> '\''
                    '“', '”' -> '"'
                    '\u00a0' -> ' '
                    else -> c.lowercaseChar()
                }
            }
            return String(chars)
        }

        private var dictionary: Dictionary? = null

        /** Stored without compression in the app, so that a part of it can be read without the rest. */
        private fun dictionary(context: Context) = dictionary ?: Dictionary { at, length ->
            context.assets.openFd("reader/words.dict").use { file ->
                file.createInputStream().use { input ->
                    var left = at.toLong()
                    while (left > 0) left -= input.skip(left)
                    ByteArray(length).also { DataInputStream(input).readFully(it) }
                }
            }
        }.also { dictionary = it }
    }
}
