package dev.personal.nooklauncher.feeds

import dev.personal.nooklauncher.reader.Markup
import dev.personal.nooklauncher.reader.escape
import dev.personal.nooklauncher.reader.Tree
import dev.personal.nooklauncher.reader.escape
import okhttp3.HttpUrl
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

/** An article as a feed sends it. [html] is all it says, [time] is 0 when it doesn't say one. */
class Item(val id: String, val title: String, val link: String, val time: Long, val html: String, val kind: StoryKind)

/** What a feed says about itself and its articles, the newest first. */
class FeedText(val title: String, val about: String, val site: String, val items: List<Item>) {
    /** Most of them are only summaries. */
    val isShort get() = items.count { it.kind == StoryKind.SUMMARY } * 2 > items.size
}

/** Reads RSS (also 1.0) and Atom. No Android here. */
object FeedReader {
    /** More than anybody pages through; some feeds send all they ever had. */
    const val MOST = 100
    /** An article with this many words is no summary, whatever the feed calls it. */
    private const val WHOLE = 300
    private val CUT = Regex("(…|\\.\\.\\.|\\[…]|\\[\\.\\.\\.])\\W*$|(read|see|view) (the )?(full|whole|entire|rest|more|original)\\b|continue reading|keep reading", RegexOption.IGNORE_CASE)
    /** What WordPress adds below every article. */
    private val ADDED = Regex("The post .{1,300} appeared first on .{1,100}$|The post .{1,300} first appeared on .{1,100}$")

    private val CHARSET = Regex("(?:encoding|charset)=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE)

    /** [charset] is the one the server names. Otherwise the text says it itself, in its first lines. */
    fun textOf(bytes: ByteArray, charset: String?): String {
        val named = charset ?: CHARSET.find(String(bytes, 0, minOf(bytes.size, BEGINNING), Charsets.ISO_8859_1))?.groupValues?.get(1)
        val found = try {
            named?.let { java.nio.charset.Charset.forName(it) }
        } catch (e: IllegalArgumentException) {
            null
        } ?: Charsets.UTF_8
        return String(bytes, found).removePrefix("\uFEFF")
    }

    /** Null when the text is something else than a feed. [address] is where it came from. */
    fun read(text: String, address: String): FeedText? {
        val parts = Parts(text)
        if (!parts.isFeed) return null
        val site = parts.links.firstOrNull()?.let { resolve(address, it) }.orEmpty()
        val items = parts.items.mapNotNull { item(it, site.ifEmpty { address }) }
        val dated = if (items.any { it.time > 0 }) items.sortedByDescending { it.time } else items
        return FeedText(line(parts.title), line(parts.about), site, dated.distinctBy { it.id }.take(MOST))
    }

    private fun item(raw: RawItem, base: String): Item? {
        val link = raw.link.trim().ifEmpty { raw.id.trim().takeIf { it.startsWith("http") } }?.let { resolve(base, it) }.orEmpty()
        val title = line(raw.title)
        val long = raw.content.ifBlank { raw.summary }
        // Some call the summary the content, and the other way around.
        val html = paragraphs(if (raw.summary.length > long.length) raw.summary else long)
        val words = line(html).replace(ADDED, "").trim()
        if (title.isEmpty() && words.isEmpty() && link.isEmpty()) return null
        val hasPicture = "<img" in html
        val count = words.split(' ').count { it.isNotEmpty() }
        val kind = when {
            words.isEmpty() && hasPicture -> StoryKind.PICTURE
            count >= WHOLE -> StoryKind.WHOLE
            link.isEmpty() -> StoryKind.WHOLE
            // Only few say outright that there is more. A text that is no longer than the summary beside it is one, too.
            CUT.containsMatchIn(words.takeLast(90)) || raw.content.isBlank() -> StoryKind.SUMMARY
            raw.summary.isNotBlank() && count <= line(raw.summary).replace(ADDED, "").split(' ').size * 3 / 2 + 5 -> StoryKind.SUMMARY
            count < SHORTEST -> StoryKind.SUMMARY
            else -> StoryKind.WHOLE
        }
        val whole = if (hasPicture || raw.picture.isEmpty()) html else "<img src=\"${escape(resolve(link.ifEmpty { base }, raw.picture).orEmpty())}\"${raw.pictureSize}/>$html"
        return Item(raw.id.trim().ifEmpty { link }.ifEmpty { title }, title.ifEmpty { words.take(MOST_TITLE).ifEmpty { link } }, link, timeOf(raw.time), whole, kind)
    }

    /** Fewer words with a link to the website are hardly all there is. */
    private const val SHORTEST = 120
    private const val MOST_TITLE = 80

    /** Its words on one line. Titles come as text, or as HTML in one or even two layers. */
    fun line(html: String) = if ('<' in html || '&' in html) Tree(html) { false }.root.text() else html.replace(Regex("[\\s\\u00a0]+"), " ").trim()

    /** Plain text with empty lines between its paragraphs. */
    private fun paragraphs(text: String) =
        if ('<' in text) text else text.trim().split(Regex("\\n\\s*\\n")).filter { it.isNotBlank() }.joinToString("") { "<p>$it</p>" }

    fun resolve(base: String, link: String): String? = (HttpUrl.parse(base)?.resolve(link.trim()) ?: HttpUrl.parse(link.trim()))?.toString()

    // ---------- the XML ----------

    private class RawItem {
        var id = ""
        var title = ""
        var link = ""
        var time = ""
        var summary = ""
        var content = ""
        var picture = ""
        var pictureSize = ""
        var pictureWidth = 0
    }

    private class Parts(source: String) : Markup(source, prefixes = true) {
        var isFeed = false
        var title = ""
        var about = ""
        val links = ArrayList<String>()
        val items = ArrayList<RawItem>()
        private val path = ArrayList<String>()
        private var item: RawItem? = null
        /** What is being read, how deep it began, and whether it holds elements of its own. */
        private var text: StringBuilder? = null
        private var depth = 0
        private var isMarkup = false
        private var isPlain = false

        init {
            // A web page can hold a feed's words too, but it doesn't begin like one.
            val start = Regex("<(rss|feed|rdf:RDF|channel)[\\s>]", RegexOption.IGNORE_CASE).find(source.take(BEGINNING))
            if (start != null && !source.take(start.range.first).contains("<html", true)) {
                isFeed = true
                run(start.range.first)
            }
        }

        override fun open(name: String, inside: String, empty: Boolean) {
            val into = text
            if (into != null) {
                if (isMarkup) into.append('<').append(name.substringAfter(':')).append(inside).append(if (empty) "/>" else ">")
                if (!empty) path.add(name)
                return
            }
            val parent = path.lastOrNull()
            if (!empty) path.add(name)
            if (name == "item" || name == "entry") item = RawItem().also { items.add(it) }
            val now = item
            if (now == null) {
                if (parent != "channel" && parent != "feed") return
                if (name == "link" || name == "atom:link") link(inside) { links.add(it) }
            } else {
                if (name == "link" && parent in ITEMS) link(inside) { if (now.link.isEmpty()) now.link = it }
                if (name in PICTURES) picture(now, name, inside)
                if (parent !in ITEMS) return
            }
            if (empty || name !in (if (now == null) OF_FEED else OF_ITEM)) return
            val type = attribute(inside, "type").orEmpty()
            isMarkup = type == "xhtml"
            // Atom says when it is text and not HTML.
            isPlain = (type.isEmpty() || type == "text") && name in listOf("content", "summary", "title") && (parent == "entry" || parent == "feed")
            text = StringBuilder()
            depth = path.size
        }

        /** Atom has the address in an attribute, and others beside it, such as that of the comments. */
        private fun link(inside: String, found: (String) -> Unit) {
            val href = attribute(inside, "href") ?: return
            val type = attribute(inside, "type").orEmpty()
            if (attribute(inside, "rel").let { it == null || it == "alternate" } && (type.isEmpty() || "html" in type)) found(href)
        }

        private fun picture(to: RawItem, name: String, inside: String) {
            val address = attribute(inside, "url") ?: return
            val type = attribute(inside, "type").orEmpty() + attribute(inside, "medium").orEmpty()
            if (name != "media:thumbnail" && "image" !in type) return
            val width = attribute(inside, "width")?.toIntOrNull() ?: 0
            if (to.picture.isNotEmpty() && width <= to.pictureWidth) return
            to.picture = address
            to.pictureWidth = width
            val height = attribute(inside, "height")?.toIntOrNull() ?: 0
            to.pictureSize = if (width > 0 && height > 0) " width=\"$width\" height=\"$height\"" else ""
        }

        override fun close(name: String) {
            val at = path.lastIndexOf(name)
            if (at < 0) return
            val into = text
            if (into != null) {
                if (at >= depth) {
                    if (isMarkup) into.append("</").append(name.substringAfter(':')).append('>')
                } else {
                    text = null
                    keep(path[depth - 1], if (isPlain) escape(into.toString()) else into.toString())
                }
            }
            while (path.size > at) path.removeAt(path.size - 1)
            if (name == "item" || name == "entry") item = null
        }

        override fun put(c: Char) {
            val into = text ?: return
            if (isMarkup) when (c) {
                '<' -> into.append("&lt;")
                '&' -> into.append("&amp;")
                else -> into.append(c)
            } else into.append(c)
        }

        private fun keep(name: String, value: String) {
            if (value.isBlank()) return
            val now = item
            if (now == null) when (name) {
                "title" -> if (title.isEmpty()) title = value
                "link" -> links.add(0, value.trim())
                "description", "subtitle" -> about = value
            } else when (name) {
                "title" -> now.title = value
                "link" -> now.link = value
                "guid", "id" -> now.id = value
                "description", "summary" -> now.summary = value
                "content:encoded", "content" -> now.content = value
                // When it came out counts, not when somebody mended a word.
                "pubdate", "published", "dc:date" -> now.time = value
                "updated" -> if (now.time.isEmpty()) now.time = value
            }
        }
    }

    private const val BEGINNING = 3000
    private val ITEMS = setOf("item", "entry")
    private val OF_FEED = setOf("title", "link", "description", "subtitle")
    private val OF_ITEM = setOf("title", "link", "guid", "id", "description", "summary", "content:encoded", "content", "pubdate", "published", "updated", "dc:date")
    private val PICTURES = setOf("media:content", "media:thumbnail", "enclosure")

    // ---------- times ----------

    private val ISO = Regex("(\\d{4})-(\\d\\d)-(\\d\\d)(?:[T ](\\d\\d):(\\d\\d)(?::(\\d\\d))?(?:\\.\\d+)?)?\\s*(\\S*)")
    private val MAIL = Regex("(\\d{1,2})[ -]([A-Za-z]{3})[a-z]*[ -](\\d{4}|\\d\\d)(?:\\s+(\\d{1,2}):(\\d\\d)(?::(\\d\\d))?)?\\s*(\\S*)")
    private const val MONTHS = "janfebmaraprmayjunjulaugsepoctnovdec"
    private val HOURS = mapOf("EST" to -5, "EDT" to -4, "CST" to -6, "CDT" to -5, "MST" to -7, "MDT" to -6, "PST" to -8, "PDT" to -7, "BST" to 1, "CET" to 1, "CEST" to 2)

    /** By hand, because Android 4.4 can't read all of the forms that feeds use. 0 when there is no telling. */
    fun timeOf(text: String): Long {
        val iso = ISO.find(text)
        val found = iso ?: MAIL.find(text) ?: return 0
        val part = found.groupValues
        fun number(i: Int) = part[i].toIntOrNull() ?: 0
        val month = if (iso != null) number(2) - 1 else MONTHS.indexOf(part[2].lowercase()).let { if (it < 0) return 0 else it / 3 }
        val year = number(if (iso != null) 1 else 3).let { if (it < 100) 2000 + it else it }
        val calendar = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { clear() }
        calendar.set(year, month, number(if (iso != null) 3 else 1), number(4), number(5), number(6))
        return calendar.apply { add(Calendar.MINUTE, -minutes(part[7])) }.timeInMillis
    }

    private fun minutes(zone: String): Int {
        val (sign, hours, minutes) = Regex("([+-])(\\d\\d):?(\\d\\d)").find(zone)?.destructured ?: return (HOURS[zone] ?: 0) * 60
        return (hours.toInt() * 60 + minutes.toInt()) * if (sign == "-") -1 else 1
    }

    // ---------- finding feeds ----------

    /** A feed that a web page names. */
    class Named(val address: String, val title: String)

    private val COMMENTS = Regex("\\bcomments?\\b", RegexOption.IGNORE_CASE)
    private val USUAL = listOf("feed/", "rss.xml", "atom.xml", "index.xml", "feed.xml", "rss")

    /** The feeds a web page names, without those of its comments. */
    fun named(html: String, address: String): List<Named> {
        val out = ArrayList<Named>()
        object : Markup(html, isWeb = true) {
            init {
                run()
            }

            override fun open(name: String, inside: String, empty: Boolean) {
                if (name != "link" || attribute(inside, "rel")?.lowercase()?.split(' ')?.contains("alternate") != true) return
                val type = attribute(inside, "type").orEmpty().lowercase()
                if ("rss" !in type && "atom" !in type && "rdf" !in type) return
                val title = attribute(inside, "title").orEmpty().trim()
                val target = resolve(address, attribute(inside, "href") ?: return) ?: return
                if (!COMMENTS.containsMatchIn(title) && !COMMENTS.containsMatchIn(target) && out.none { it.address == target }) out.add(Named(target, title))
            }

            override fun close(name: String) = Unit
            override fun put(c: Char) = Unit
        }
        return out
    }

    /** Where a website that names none often has one. */
    fun guesses(address: String): List<String> {
        val folder = address.substringBefore('?').substringBefore('#').let { if (it.endsWith("/")) it else "$it/" }
        val top = resolve(address, "/").orEmpty()
        return listOf(folder, top).distinct().flatMap { place -> USUAL.map { place + it } }
    }

    // ---------- lists of other programs ----------

    /** The feeds in an OPML file, which other feed readers write: address and name. */
    fun opml(text: String): List<Named> {
        val out = ArrayList<Named>()
        object : Markup(text, isWeb = true) {
            init {
                run()
            }

            override fun open(name: String, inside: String, empty: Boolean) {
                if (name != "outline") return
                val address = attribute(inside, "xmlUrl") ?: return
                if (HttpUrl.parse(address) != null && out.none { it.address == address }) out.add(Named(address, attribute(inside, "title") ?: attribute(inside, "text").orEmpty()))
            }

            override fun close(name: String) = Unit
            override fun put(c: Char) = Unit
        }
        return out
    }

    /** The feeds you follow, as a list that other programs read. */
    fun toOpml(feeds: List<Feed>) = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<opml version=\"2.0\">\n<head><title>Feeds from the Nook</title></head>\n<body>\n" +
        feeds.joinToString("") { "<outline type=\"rss\" text=\"${escape(it.name)}\" title=\"${escape(it.name)}\" xmlUrl=\"${escape(it.address)}\" htmlUrl=\"${escape(it.site)}\"/>\n" } + "</body>\n</opml>\n"
}
