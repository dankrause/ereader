package dev.personal.nooklauncher.reader

import dev.personal.nooklauncher.system.md5
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

/** A line of the table of contents, with its page. */
data class ContentsLine(val title: String, val depth: Int, val place: Place, val page: Int)

/**
 * Works out the table of contents with page numbers, a little at a time, so that a tap never waits long. When a step
 * fails, nothing of it is kept, and the next one tries the same again. [chapter] gives the text of a file of the book.
 */
class ContentsBuilder(private val book: EpubFile, private val chapter: (Int) -> Chapter) {
    /** The chapters without their pages. Null while they are still looked for, in a book that only names its beginning. */
    var headings: List<Heading>? = if (book.isThin) null else book.contents
        private set
    private val found = ArrayList<Heading>()
    private var file = 0
    private val done = ArrayList<ContentsLine>()
    /** The file the last lines were in the middle of, as the next ones often are too. */
    private var inside: Pair<Int, Chapter>? = null

    /** Null until all of it is there. */
    val lines: List<ContentsLine>? get() = done.takeIf { it.size == headings?.size }

    /** Reads one file of the book at most, or nothing when that isn't needed. */
    fun step() {
        val all = headings
        if (all == null) {
            book.headingOf(file)?.let { found.add(it) }
            if (++file == book.chapters.size) headings = if (found.size < 2) book.contents else found
            return
        }
        while (done.size < all.size) if (add(all[done.size])) break
        if (done.size == all.size) inside = null
    }

    /** Whether that needed a file. */
    private fun add(heading: Heading): Boolean {
        val number = heading.chapter
        val known = inside?.takeIf { it.first == number }?.second
        // Only places in the middle of a file need its text, and then once for all of them.
        val reads = heading.anchor != null && known == null
        val ch = when {
            heading.anchor == null -> null
            known != null -> known
            book.isAtStart(number, heading.anchor) -> null
            else -> chapter(number).also { inside = Pair(number, it) }
        }
        val place = Place(number, ch?.anchors?.get(heading.anchor) ?: 0)
        done.add(ContentsLine(heading.title, heading.depth, place, book.pageOf(place, ch?.text?.length ?: 1)))
        return reads
    }
}

/**
 * The tables of contents worked out before, a small file for each book. They can always be made again. A book that
 * changed gets a new name here, and [version] is that of the app, as another one may work them out in another way.
 */
class SavedContents(private val folder: File) {
    fun read(name: String, version: Long): List<ContentsLine>? = try {
        DataInputStream(File(folder, name).inputStream().buffered()).use { input ->
            if (input.readLong() != version) null else List(input.readInt()) {
                ContentsLine(input.readUTF(), input.readInt(), Place(input.readInt(), input.readInt()), input.readInt())
            }.takeIf { input.readInt() == END }
        }
    } catch (e: IOException) {
        // Not there yet, or cut off when the battery ran out.
        null
    } catch (e: IllegalArgumentException) {
        // A damaged number of lines.
        null
    }

    fun write(name: String, version: Long, lines: List<ContentsLine>) {
        folder.mkdirs()
        // Beside it first, so that there is never half of one.
        val part = File.createTempFile("new", null, folder)
        try {
            DataOutputStream(part.outputStream().buffered()).use { out ->
                out.writeLong(version)
                out.writeInt(lines.size)
                for (line in lines) {
                    out.writeUTF(line.title)
                    for (n in listOf(line.depth, line.place.chapter, line.place.at, line.page)) out.writeInt(n)
                }
                out.writeInt(END)
            }
            part.renameTo(File(folder, name))
        } finally {
            part.delete()
        }
    }

    /** The book has a new path, but is the same. */
    fun moved(old: String, new: String) {
        File(folder, old).renameTo(File(folder, new))
    }

    /** Removes those of books that are gone or have changed. */
    fun keepOnly(names: Set<String>) {
        folder.listFiles()?.filter { it.name !in names }?.forEach { it.delete() }
    }

    companion object {
        private const val END = 0x456E64

        fun name(path: String, size: Long, modified: Long) = "%s-%x-%x".format(md5(path), size, modified)

        fun name(file: File) = name(file.path, file.length(), file.lastModified())

        fun folder(cache: File) = File(cache, "contents")
    }
}
