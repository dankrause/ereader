package dev.personal.nooklauncher.reader

import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlin.math.ceil

/** A place in a book: a file of it, and a letter in the text of that file. */
data class Place(val chapter: Int, val at: Int) : Comparable<Place> {
    override fun compareTo(other: Place) = compareValuesBy(this, other, { it.chapter }, { it.at })
}

/** A line of the table of contents. [depth] is 0 for the outermost. */
class Heading(val title: String, val depth: Int, val chapter: Int, val anchor: String?)

/**
 * An open EPUB, only ever read. Not for several threads at once. [beside] is a folder with pictures that aren't in the
 * file, and may still be on their way; the end of their names says how large they are. No Android here.
 */
class EpubFile(file: File, private val beside: File? = null) : Closeable {
    private val zip = ZipFile(file)
    /** The files with the text, in the order of reading. */
    val chapters: List<String>
    /** Never empty. See [isThin]. */
    val contents: List<Heading>
    /** The book's own table of contents only says where it starts, or isn't there; [ContentsBuilder] makes a better one. */
    val isThin get() = contents.size < 2 && chapters.size > 1
    private val css = Css()
    val fonts get() = css.fonts

    /** The number of pages before each chapter, and at the end that of the whole book. */
    private val pagesBefore: IntArray
    val pages get() = pagesBefore.last()

    init {
        try {
            val opfName = rootFile()
            val opf = Tags(read(opfName))
            fun name(href: String) = resolve(opfName, href)
            val items = opf.all.filter { it.name == "item" }
            val files = items.mapNotNull { item -> item["id"]?.let { id -> item["href"]?.let { id to name(it) } } }.toMap()
            chapters = opf.all.filter { it.name == "itemref" }.mapNotNull { files[it["idref"]] }.filter { zip.getEntry(it) != null }
            require(chapters.isNotEmpty()) { "no text in this book" }

            val hidden = zip.getEntry("META-INF/encryption.xml")?.let { entry -> Tags(read(entry)).all.mapNotNull { it["URI"] }.toSet() }.orEmpty()
            for (sheet in files.values.filter { it.endsWith(".css", true) }) zip.getEntry(sheet)?.let { css.add(read(it)) { link -> resolve(sheet, link) } }
            css.fonts.removeAll { it.file in hidden || zip.getEntry(it.file) == null }

            // The Nook's own reader counts one page for each 1024 bytes a file takes in the EPUB, so the numbers are the same here.
            // Articles have more tags and pictures than words, so there a page is about what fits on the screen.
            val pageBytes = if (beside == null) PAGE_BYTES else ARTICLE_BYTES
            pagesBefore = IntArray(chapters.size + 1)
            chapters.forEachIndexed { i, chapter -> pagesBefore[i + 1] = pagesBefore[i] + ((zip.getEntry(chapter).compressedSize + pageBytes - 1) / pageBytes).toInt() }

            contents = readContents(items, opf, files, ::name)
        } catch (t: Throwable) {
            zip.close()
            throw t
        }
    }

    override fun close() = zip.close()

    // ---------- pages ----------

    private fun pagesIn(chapter: Int) = pagesBefore[chapter + 1] - pagesBefore[chapter]

    /** The number of the page a place is on, from 1. [length] is that of the chapter's text. */
    fun pageOf(place: Place, length: Int): Int {
        val inside = if (length <= 0) 0 else (place.at.toLong() * pagesIn(place.chapter) / length).toInt()
        return (pagesBefore[place.chapter] + minOf(inside, pagesIn(place.chapter) - 1) + 1).coerceIn(1, maxOf(1, pages))
    }

    /** The chapter with a page, and how far into it the page begins, from 0 to 1. */
    fun find(page: Int): Pair<Int, Double> {
        val n = page.coerceIn(1, maxOf(1, pages)) - 1
        val chapter = chapters.indices.lastOrNull { pagesBefore[it] <= n && pagesIn(it) > 0 } ?: 0
        return Pair(chapter, if (pagesIn(chapter) == 0) 0.0 else (n - pagesBefore[chapter]).toDouble() / pagesIn(chapter))
    }

    /** The first letter from there on. Rounded up, or it would still count to the page before. */
    fun letter(part: Double, length: Int) = ceil(part * length - TINY).toInt()

    // ---------- text ----------

    fun chapter(number: Int, own: Boolean): Chapter {
        val name = chapters[number]
        val html = read(name)
        return ChapterReader(html, withStylesOf(html, name), own, { resolve(name, it) }, ::picture).read()
    }

    /** Some chapters have styles in their own file. The fonts of those are left out, as they are loaded with the book. */
    private fun withStylesOf(html: String, name: String): Css {
        val head = html.substringBefore("<body", "")
        if ("<style" !in head) return css
        return Css(css).apply { STYLES.findAll(head).forEach { add(it.groupValues[1]) { link -> resolve(name, link) } } }
    }

    /** The chapter a link leads to, and the name of a place in it. Null when it leads out of the book. */
    fun target(link: String): Pair<Int, String?>? {
        val chapter = chapters.indexOf(link.substringBefore('#'))
        return if (chapter < 0) null else Pair(chapter, link.substringAfter('#', "").ifEmpty { null })
    }

    /**
     * Whether a place in a chapter, as the contents name it, is before all of its text. Much faster than reading the
     * chapter with its styles. When it isn't quite clear, the answer is no.
     */
    fun isAtStart(number: Int, anchor: String): Boolean {
        val html = read(chapters[number])
        val named = Regex("\\s(?:id|name)\\s*=\\s*[\"']" + Regex.escape(anchor) + "[\"']").findAll(html).toList().singleOrNull() ?: return false
        val body = maxOf(0, html.indexOf("<body"))
        val tag = html.lastIndexOf('<', named.range.first)
        return tag >= body && Beginning(html.substring(body, tag)).isEmpty
    }

    fun open(name: String): InputStream? = zip.getEntry(name)?.let { zip.getInputStream(it) } ?: beside?.let { File(it, name) }?.takeIf { it.isFile }?.inputStream()

    private val sizes = HashMap<String, Picture?>()

    private fun picture(name: String): Picture? = sizes.getOrPut(name) {
        if (beside != null) SIZED.find(name)?.let { return@getOrPut Picture(name, it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
        open(name)?.use { PictureSize.of(it) }?.let { (width, height) -> Picture(name, width, height) }
    }

    private fun read(name: String) = read(zip.getEntry(name) ?: throw IllegalArgumentException("$name is missing"))

    private fun read(entry: ZipEntry): String {
        val bytes = zip.getInputStream(entry).use { it.readBytes() }
        fun byte(i: Int) = if (i < bytes.size) bytes[i].toInt() and 0xFF else -1
        val named = Regex("(?:encoding|charset)=[\"']?([\\w-]+)").find(String(bytes, 0, minOf(200, bytes.size), Charsets.ISO_8859_1))?.groupValues?.get(1)
        val alphabet = when {
            byte(0) == 0xFE && byte(1) == 0xFF || byte(0) == 0xFF && byte(1) == 0xFE -> Charsets.UTF_16
            named == null || named.startsWith("utf-16", true) -> Charsets.UTF_8
            else -> try {
                charset(named)
            } catch (e: IllegalArgumentException) {
                Charsets.UTF_8
            }
        }
        return String(bytes, alphabet)
    }

    private fun rootFile() = Tags(read("META-INF/container.xml")).all.firstOrNull { it.name == "rootfile" }?.get("full-path") ?: throw IllegalArgumentException("no contents")

    // ---------- table of contents ----------

    /** The name of a file of the book, made from the headings its text begins with. Reads that file. */
    fun headingOf(number: Int): Heading? {
        val ch = chapter(number, false)
        val first = ch.blocks.indexOfFirst { it.kind == Kind.HEADING }
        // Further down it is something else, such as a letter in the story.
        if (first < 0 || ch.blocks[first].start > FIRST_WORDS) return null
        val words = (first until ch.blocks.size).takeWhile { ch.blocks[it].kind == Kind.HEADING }.take(2).map { ch.text.substring(ch.blocks[it].start, ch.end(it)) }
        return Heading(words.joinToString(if (words[0].endsWith('.')) " " else " · "), 0, number, null)
    }

    private fun readContents(items: List<Tag>, opf: Tags, files: Map<String, String>, name: (String) -> String): List<Heading> {
        val old = files[opf.all.firstOrNull { it.name == "spine" }?.get("toc")] ?: items.firstOrNull { it["media-type"] == "application/x-dtbncx+xml" }?.get("href")?.let(name)
        val new = items.firstOrNull { "nav" in it["properties"].orEmpty().split(' ') }?.get("href")?.let(name)
        for ((file, isNew) in listOf(old to false, new to true)) {
            val entry = zip.getEntry(file ?: continue) ?: continue
            val found = ContentsReader(read(entry), isNew).found.mapNotNull { (title, depth, link) ->
                target(resolve(file, link))?.let { (chapter, anchor) -> Heading(title, depth, chapter, anchor) }
            }
            if (found.isNotEmpty()) return found
        }
        return chapters.indices.map { Heading("Part ${it + 1}", 0, it, null) }
    }

    private class ContentsReader(source: String, private val isNew: Boolean) : Markup(source) {
        val found = ArrayList<Triple<String, Int, String>>()
        private var depth = -1
        private var inList = !isNew
        private var link: String? = null
        private var title: StringBuilder? = null

        init {
            run()
        }

        override fun open(name: String, inside: String, empty: Boolean) {
            when (name) {
                "nav" -> inList = attribute(inside, "epub:type").let { it == null || it == "toc" }
                "navpoint", "ol" -> if ((name == "ol") == isNew) depth++
                "a" -> if (isNew && inList) {
                    link = attribute(inside, "href")
                    title = StringBuilder()
                }
                "text" -> if (!isNew && depth >= 0) title = StringBuilder()
                "content" -> if (!isNew && depth >= 0) attribute(inside, "src")?.let { add(it) }
            }
        }

        override fun close(name: String) {
            when (name) {
                "nav" -> inList = false
                "navpoint", "ol" -> if ((name == "ol") == isNew) depth--
                "a" -> if (isNew) link?.let { add(it) }
            }
        }

        private fun add(link: String) {
            val words = title?.toString()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            title = null
            this.link = null
            if (words.isNotEmpty()) found.add(Triple(words, maxOf(0, depth), link))
        }

        override fun put(c: Char) {
            title?.append(c)
        }
    }

    /** Whether there is any text or picture in a piece of a chapter. */
    private class Beginning(source: String) : Markup(source) {
        var isEmpty = true
            private set

        init {
            run()
        }

        override fun open(name: String, inside: String, empty: Boolean) {
            if (name == "img" || name == "image") isEmpty = false
        }

        override fun close(name: String) = Unit

        override fun put(c: Char) {
            if (!c.isWhitespace()) isEmpty = false
        }
    }

    private class Tag(val name: String, private val inside: String) {
        operator fun get(attribute: String) = Markup.attribute(inside, attribute)
    }

    private class Tags(source: String) : Markup(source) {
        val all = ArrayList<Tag>()

        init {
            run()
        }

        override fun open(name: String, inside: String, empty: Boolean) {
            all.add(Tag(name, inside))
        }

        override fun close(name: String) = Unit
        override fun put(c: Char) = Unit
    }

    companion object {
        const val TINY = 1e-6
        private const val PAGE_BYTES = 1024L
        private const val ARTICLE_BYTES = 512L
        private const val FIRST_WORDS = 300
        /** Such as "p3-488x325". */
        private val SIZED = Regex("-(\\d{1,4})x(\\d{1,4})$")
        private val STYLES = Regex("(?s)<style[^>]*>(.*?)</style>")

        /** Turns a link in a file into the name of an entry, keeping what follows a "#". */
        fun resolve(from: String, link: String): String {
            val path = link.substringBefore('#')
            val place = if ('#' in link) "#" + link.substringAfter('#') else ""
            if (path.isEmpty()) return from + place
            val name = try {
                URLDecoder.decode(path.replace("+", "%2B"), "UTF-8")
            } catch (e: IllegalArgumentException) {
                path
            }
            val parts = ArrayList(from.split('/').dropLast(1))
            for (part in name.split('/')) when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(part)
            }
            return parts.joinToString("/") + place
        }
    }
}

/** Reads the size of a picture from its first bytes. */
object PictureSize {
    /** Width and height, or null when it isn't a picture Android can draw. */
    fun of(input: InputStream): Pair<Int, Int>? {
        fun byte() = input.read().also { if (it < 0) throw EOFException() }
        fun two() = byte() * 256 + byte()
        fun skip(n: Int) = repeat(n) { byte() }
        return try {
            when (two()) {
                0x8950 -> {
                    skip(14)
                    Pair(two() * 65536 + two(), two() * 65536 + two())
                }
                0x4749 -> {
                    skip(4)
                    Pair(byte() + 256 * byte(), byte() + 256 * byte())
                }
                0xFFD8 -> {
                    while (true) {
                        while (byte() != 0xFF) Unit
                        var kind = byte()
                        while (kind == 0xFF) kind = byte()
                        if (kind in 0xD0..0xD9 || kind == 1) continue
                        val length = two()
                        if (kind in 0xC0..0xCF && kind != 0xC4 && kind != 0xC8 && kind != 0xCC) {
                            skip(1)
                            val height = two()
                            return Pair(two(), height)
                        }
                        skip(length - 2)
                    }
                    @Suppress("UNREACHABLE_CODE") null
                }
                else -> null
            }
        } catch (e: IOException) {
            null
        }?.takeIf { it.first > 0 && it.second > 0 }
    }
}
