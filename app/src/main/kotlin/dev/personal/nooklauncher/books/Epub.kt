package dev.personal.nooklauncher.books

import android.net.Uri
import android.text.Html
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipFile

/** Finds EPUBs and reads their metadata straight from the OPF inside the zip. Read-only, never modifies files. */
object Epub {
    private const val MAX_COVER_PAGE = 200_000L
    private val PICTURE_LINK = Regex("(?:src|href)\\s*=\\s*[\"']([^\"']+)[\"']")

    class Info(val path: String) {
        var title: String? = null
        var series: String? = null
        var seriesIndex: String? = null
        var language: String? = null
        var publisher: String? = null
        var date: String? = null
        var identifier: String? = null
        var coverHref: String? = null
        var description: String? = null

        /** Name of the cover picture inside the zip, when there is one. */
        var coverEntry: String? = null
        var error: String? = null
        val authors = ArrayList<String>()

        /** The first author's "file-as" form, such as "Herbert, Frank", when the book has one. */
        var authorSort: String? = null
        val subjects = ArrayList<String>()
        var size = 0L
        var mtime = 0L
    }

    /** Scans several roots (for example the reported external storage and /sdcard), listing each real file once. */
    fun findAll(roots: Array<File>): List<File> {
        val out = ArrayList<File>()
        val seenRoots = LinkedHashSet<String>()
        val seenFiles = HashSet<String>()
        for (root in roots) {
            try {
                if (!root.exists() || !seenRoots.add(root.canonicalPath)) continue
                for (f in find(root)) {
                    // The device mounts one storage at several unrelated paths, so canonical paths don't expose
                    // duplicates. The same place under the root with the same size and date is the same file.
                    val identity = "${f.toRelativeString(root)}|${f.length()}|${f.lastModified()}"
                    if (seenFiles.add(identity)) out.add(f)
                }
            } catch (e: IOException) {
                // skip an unreadable root
            }
        }
        return out
    }

    /** All .epub files under root, skipping hidden folders and Android/. */
    private fun find(root: File): List<File> {
        val out = ArrayList<File>()
        val stack = arrayListOf(root)
        while (stack.isNotEmpty()) {
            // Not removeLast(): compiled against a recent SDK it can bind to a Java 21 method KitKat lacks.
            val dir = stack.removeAt(stack.size - 1)
            for (f in dir.listFiles() ?: continue) {
                val name = f.name
                if (f.isDirectory) {
                    if (!name.startsWith(".") && name != "Android" && name != "LOST.DIR") stack.add(f)
                } else if (name.lowercase(Locale.US).endsWith(".epub")) {
                    out.add(f)
                }
            }
        }
        return out
    }

    /** Fonts may be disguised in any book. Anything else that is encrypted opens for one buyer only. */
    private val HARMLESS = listOf("http://www.idpf.org/2008/embedding", "http://ns.adobe.com/pdf/enc#RC")

    /** Whether a book has copy protection, so that nobody else could read this file. */
    fun isLocked(file: File): Boolean {
        val zip = ZipFile(file)
        try {
            if (listOf("META-INF/rights.xml", "META-INF/sinf.xml", "META-INF/license.lcpl").any { zip.getEntry(it) != null }) return true
            val list = zip.getEntry("META-INF/encryption.xml") ?: return false
            val text = zip.getInputStream(list).use { it.reader().readText() }
            return Regex("EncryptionMethod[^>]*Algorithm\\s*=\\s*[\"']([^\"']+)").findAll(text).any { it.groupValues[1] !in HARMLESS }
        } finally {
            zip.close()
        }
    }

    fun parse(file: File): Info {
        val book = Info(file.absolutePath)
        book.size = file.length()
        book.mtime = file.lastModified()
        try {
            // Closed by hand: ZipFile is not Closeable on every KitKat build.
            val zip = ZipFile(file)
            try {
                val opfPath = readRootfile(zip) ?: throw IOException("no rootfile")
                val opf = zip.getEntry(opfPath) ?: throw IOException("OPF missing: $opfPath")
                zip.getInputStream(opf).use { readOpf(it, book) }
                book.coverEntry = findCover(zip, opfPath, book.coverHref)
            } finally {
                zip.close()
            }
        } catch (t: Throwable) {
            // Throwable on purpose: one broken book (even an out-of-memory one) must not end the scan.
            book.error = "${t.javaClass.simpleName}: ${t.message}"
        }
        if (book.title.isNullOrEmpty()) book.title = file.name
        return book
    }

    /** The cover named in the book. Some name a page instead of a picture; then the picture on that page counts. */
    private fun findCover(zip: ZipFile, opfPath: String, href: String?): String? {
        if (href == null) return null
        val entry = zip.getEntry(resolve(opfPath, href)) ?: return null
        if (isPicture(entry.name)) return entry.name
        if (entry.size > MAX_COVER_PAGE) return null
        val page = zip.getInputStream(entry).use { it.reader().readText() }
        val picture = PICTURE_LINK.findAll(page).map { it.groupValues[1] }.firstOrNull { isPicture(it) } ?: return null
        return zip.getEntry(resolve(entry.name, picture))?.name
    }

    private fun isPicture(name: String) =
        name.substringBefore('#').substringAfterLast('.').lowercase(Locale.US) in setOf("jpg", "jpeg", "png", "gif", "webp")

    /** Turns a link inside a book into the name of a zip entry. */
    private fun resolve(from: String, link: String): String {
        val parts = ArrayList(from.split('/').dropLast(1))
        for (part in Uri.decode(link.substringBefore('#')).split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(part)
            }
        }
        return parts.joinToString("/")
    }

    /** Descriptions are often HTML. Paragraphs stay, everything else becomes plain text. */
    fun plainText(text: String): String {
        val plain = if ('<' in text || '&' in text) Html.fromHtml(text).toString() else text
        return plain.replace("\uFFFC", "").split('\n').map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotEmpty() }.joinToString("\n\n")
    }

    private fun readRootfile(zip: ZipFile): String? {
        val entry = zip.getEntry("META-INF/container.xml") ?: return null
        zip.getInputStream(entry).use { input ->
            val p = Xml.newPullParser()
            p.setInput(input, null)
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.START_TAG && p.localName() == "rootfile") return p.attr("full-path")
            }
        }
        return null
    }

    private fun XmlPullParser.localName(): String = name.substringAfter(':')

    private fun XmlPullParser.attr(name: String): String? = getAttributeValue(null, name)

    private fun XmlPullParser.textOrEmpty(): String = try {
        nextText().trim()
    } catch (e: Exception) {
        ""
    }

    private fun readOpf(input: InputStream, book: Info) {
        val p = Xml.newPullParser()
        p.setInput(input, null)
        val collName = LinkedHashMap<String, String>()
        val collType = HashMap<String, String>()
        val collPos = HashMap<String, String>()
        val hrefById = HashMap<String, String>()
        var coverId: String? = null
        var calibreSeries: String? = null
        var calibreIndex: String? = null

        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType != XmlPullParser.START_TAG) continue
            when (p.localName()) {
                "title" -> p.textOrEmpty().let { if (book.title == null && it.isNotEmpty()) book.title = it }
                "creator" -> {
                    val fileAs = (0 until p.attributeCount).firstOrNull { p.getAttributeName(it).endsWith("file-as") }
                        ?.let { p.getAttributeValue(it) }
                    val name = p.textOrEmpty()
                    if (name.isNotEmpty()) {
                        if (book.authors.isEmpty()) book.authorSort = fileAs
                        book.authors.add(name)
                    }
                }
                "subject" -> p.textOrEmpty().let { if (it.isNotEmpty()) book.subjects.add(it) }
                "language" -> p.textOrEmpty().let { if (book.language == null) book.language = it }
                "publisher" -> p.textOrEmpty().let { if (book.publisher == null) book.publisher = it }
                "description" -> p.textOrEmpty().let { if (book.description == null) book.description = plainText(it) }
                "date" -> p.textOrEmpty().let { if (book.date == null) book.date = it }
                "identifier" -> p.textOrEmpty().let { if (book.identifier == null) book.identifier = it }
                "meta" -> {
                    // Read every attribute before the text: nextText() moves the parser on.
                    val content = p.attr("content")
                    val property = p.attr("property")
                    val refines = p.attr("refines")
                    val id = p.attr("id")
                    when (p.attr("name")) {
                        "calibre:series" -> calibreSeries = content
                        "calibre:series_index" -> calibreIndex = content
                        "cover" -> coverId = content
                        else -> if (property != null) {
                            val text = p.textOrEmpty()
                            if (property == "belongs-to-collection" && id != null) {
                                collName[id] = text
                            } else if (refines != null && refines.startsWith("#")) {
                                val key = refines.substring(1)
                                if (property == "collection-type") collType[key] = text
                                else if (property == "group-position") collPos[key] = text
                            }
                        }
                    }
                }
                "item" -> {
                    val id = p.attr("id")
                    val href = p.attr("href")
                    if (id != null && href != null) hrefById[id] = href
                    if (href != null && p.attr("properties")?.contains("cover-image") == true) book.coverHref = href
                }
            }
        }

        // EPUB 3 series wins, as planned; fall back to the Calibre form.
        for ((id, name) in collName) {
            val type = collType[id]
            if (type == null || type == "series") {
                book.series = name
                book.seriesIndex = collPos[id]
                break
            }
        }
        if (!calibreSeries.isNullOrEmpty()) {
            if (book.series == null) {
                book.series = calibreSeries
                book.seriesIndex = calibreIndex
            }
        }
        // Some books put the file name where the item id belongs.
        if (book.coverHref == null) book.coverHref = coverId?.let { hrefById[it] ?: it }
    }
}
