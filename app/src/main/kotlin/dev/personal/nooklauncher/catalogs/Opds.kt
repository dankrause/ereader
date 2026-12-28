package dev.personal.nooklauncher.catalogs

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.text.Html
import android.util.Log
import android.util.Xml
import dev.personal.nooklauncher.books.Epub
import dev.personal.nooklauncher.books.languageName
import java.util.Locale
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

/** One EPUB offered for a book. */
class Offer(val url: String, val title: String, val size: Long)

/** The one an old reader handles best: with pictures, and in the older format if there is a choice. */
fun bestOffer(entry: Entry): Offer = entry.offers.minByOrNull {
    val name = (it.title + " " + it.url).lowercase()
    (if ("kepub" in name) 8 else 0) + (if ("noimages" in name || "no images" in name) 4 else 0) + (if ("epub3" in name || "advanced" in name) 1 else 0)
}!!

private val GUTENBERG_BOOK = Regex("gutenberg\\.org/ebooks/\\d+\\.opds")

/** A line in a catalog: a book when it has files to get, otherwise a way to another page. */
class Entry(
    val title: String,
    val authors: List<String> = emptyList(),
    val text: String = "",
    /** The page behind this line. */
    val page: String? = null,
    val offers: List<Offer> = emptyList(),
    /** Kinds of files other than EPUB, such as "PDF". */
    val others: List<String> = emptyList(),
    val cover: String? = null,
    val thumbnail: String? = null,
    val series: String = "",
    /** Publisher, year and language. */
    val details: String = "",
    val subjects: String = "",
    val ids: List<String> = emptyList(),
    /** A page with more about this one book. */
    val full: String? = null,
    /** What a list says below the authors, instead of the series or [details]. */
    val inList: String = "",
    /** What the member of the book club who has this book wrote about it, and the heading for that. */
    val note: String = "",
    val noteTitle: String = "",
    /** By its English name, or empty. */
    val language: String = ""
) {
    val isBook get() = offers.isNotEmpty() || others.isNotEmpty()

    /** Shown with a cover, also when the files are one page further on. */
    val looksLikeBook get() = isBook || thumbnail != null || (authors.isNotEmpty() && page != null)
    /** The page with the files, for a book in a list that only leads to it. Gutenberg's lists don't say what is a book. */
    val behind get() = page?.takeIf { !isBook && (looksLikeBook || GUTENBERG_BOOK.containsMatchIn(it)) }
    val by get() = authors.joinToString(", ")
}

class Feed(
    val url: String, val title: String, val entries: List<Entry>, val next: String?, val search: Search?,
    /** What it says about itself, on one line. Few do. */
    val about: String = "",
    /** The same list with the newest books first, when the catalog offers that. */
    val newest: String? = null
) {
    fun with(entries: List<Entry>) = Feed(url, title, entries, next, search, about, newest)

    /** Some catalogs give each book a page of its own, with an entry for each edition. */
    fun singleBook(): Entry? {
        val first = entries.firstOrNull() ?: return null
        if (next != null || entries.any { !it.isBook || it.title != first.title || it.authors != first.authors }) return null
        val best = entries.maxByOrNull { it.text.length } ?: first
        return Entry(
            first.title, first.authors, best.text, url, entries.flatMap { it.offers }.distinctBy { it.url },
            entries.flatMap { it.others }.distinct(), entries.firstNotNullOfOrNull { it.cover },
            entries.firstNotNullOfOrNull { it.thumbnail }, best.series, best.details, best.subjects, entries.flatMap { it.ids }
        )
    }
}

/** Either the search address itself, or the address of a description that holds it. */
class Search(val template: String?, val description: String?)

/** Reads OPDS 1.2 (Atom) and 2.0 (JSON) catalogs. Everything here waits for the network, so not on the main thread. */
object Opds {
    private const val MAX_PAGE = 12_000_000L
    private const val SORT_NEW = "http://opds-spec.org/sort/new"
    private const val FACET = "http://opds-spec.org/facet"
    private const val EPUB = "application/epub+zip"
    /** More letters than one line can show. */
    private const val MOST_ABOUT = 200

    /** [discover]: the address was typed by hand, so when it is a web page, look for the catalog behind it. */
    fun open(context: Context, url: String, catalog: Catalog, discover: Boolean = false): Feed {
        val (at, body) = fetch(context, url, catalog)
        parse(at, body)?.let { return Links.usable(context, it, catalog) }
        if (discover) {
            val linked = Regex("<link[^>]+>").findAll(body).map { it.value }
                .firstOrNull { "opds" in it && ("atom+xml" in it || "opds+json" in it) }
                ?.let { Regex("href=[\"']([^\"']+)").find(it)?.groupValues?.get(1) }
            for (guess in listOfNotNull(linked?.let { resolve(at, unescape(it)) }, at.substringBefore('?').trimEnd('/') + "/opds")) {
                try {
                    val (there, page) = fetch(context, guess, catalog)
                    parse(there, page)?.let { return Links.usable(context, it, catalog) }
                } catch (e: Problem) {
                    // not there either
                }
            }
        }
        throw Problem("There is no OPDS catalog at this address.")
    }

    fun search(context: Context, search: Search, words: String, catalog: Catalog): Feed {
        val template = search.template ?: findTemplate(context, search.description.orEmpty(), catalog)
        return open(context, fill(template, words), catalog)
    }

    fun fill(template: String, words: String): String {
        val term = Uri.encode(words)
        return template
            .replace(Regex("\\{searchTerms\\??\\}"), term)
            // OPDS 2: "{?query,language}" stands for "?query=…"
            .replace(Regex("\\{([?&])([^}]*)\\}")) { m ->
                val names = m.groupValues[2].split(',')
                m.groupValues[1] + (names.firstOrNull { it == "query" } ?: names.first()) + "=" + term
            }
            .replace(Regex("\\{query\\}"), term)
            .replace(Regex("\\{startPage\\??\\}"), "1")
            // Optional parts nobody filled in.
            .replace(Regex("[?&][^?&={}]+=\\{[^}]*\\}")) { if (it.value.startsWith("?")) "?" else "" }
            .replace(Regex("\\{[^}]*\\}"), "")
    }

    private fun findTemplate(context: Context, url: String, catalog: Catalog): String {
        // Gutenberg names a description that no longer exists; its search itself works.
        if (HttpUrl.parse(url)?.host()?.endsWith("gutenberg.org") == true) {
            return "https://www.gutenberg.org/ebooks/search.opds/?query={searchTerms}"
        }
        val (at, body) = fetch(context, url, catalog)
        val p = parser(body)
        var best: String? = null
        try {
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType != XmlPullParser.START_TAG || p.tag() != "Url") continue
                val type = p.attribute("type").orEmpty()
                if ("atom+xml" !in type && "opds+json" !in type) continue
                if (best == null || "opds" in type) best = p.attribute("template")
            }
        } catch (e: XmlPullParserException) {
            // use what was found so far
        }
        // Not HttpUrl: it would escape the braces.
        val found = best ?: throw Problem("The search of this catalog doesn’t work.")
        return if ("://" in found) found else origin(at) + "/" + found.trimStart('/')
    }

    private fun origin(url: String) = HttpUrl.parse(url)!!.let { it.scheme() + "://" + it.host() + ":" + it.port() }

    private fun fetch(context: Context, url: String, catalog: Catalog): Pair<String, String> =
        Net.get(context, url, catalog, mapOf("Accept" to Net.FEEDS)).use { response ->
            Net.check(response, catalog)
            val source = response.body()!!.source()
            if (source.request(MAX_PAGE)) throw Problem("This page is too large for the Nook.")
            val type = response.body()!!.contentType()
            Pair(response.request().url().toString(), source.readString(type?.charset(Charsets.UTF_8) ?: Charsets.UTF_8))
        }

    /** Null when the text is something else than a catalog. */
    fun parse(url: String, body: String): Feed? {
        val start = body.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        val began = SystemClock.uptimeMillis()
        return try {
            (if (start.startsWith("{")) json(url, JSONObject(start)) else atom(url, start)).also {
                Log.i("Opds", "${body.length} characters, ${it?.entries?.size} entries, ${SystemClock.uptimeMillis() - began} ms")
            }
        } catch (e: JSONException) {
            null
        } catch (e: XmlPullParserException) {
            null
        }
    }

    fun resolve(base: String, link: String): String? {
        if (link.startsWith("data:")) return link
        return HttpUrl.parse(base)?.resolve(link.trim())?.toString()
    }

    // ---------- OPDS 1.2 ----------

    private fun parser(text: String) = Xml.newPullParser().apply {
        // Forgives small mistakes, such as HTML's names for special characters.
        try {
            setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true)
        } catch (e: XmlPullParserException) {
            // strict then
        }
        setInput(text.reader())
    }

    private fun XmlPullParser.tag(): String = name.substringAfter(':')

    private fun XmlPullParser.attribute(name: String): String? =
        (0 until attributeCount).firstOrNull { getAttributeName(it).substringAfter(':') == name }?.let { getAttributeValue(it) }

    /** All text inside the current element, also when it is wrapped in HTML. Ends at its end tag. */
    private fun XmlPullParser.inside(): String {
        val out = StringBuilder()
        val depth = depth
        while (true) {
            when (next()) {
                XmlPullParser.TEXT -> out.squeeze(text)
                XmlPullParser.START_TAG -> if (tag() == "br") out.append('\n')
                XmlPullParser.END_TAG -> {
                    if (this.depth <= depth) break
                    if (tag() in BLOCKS) out.append('\n')
                }
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        var all = out.trim().toString()
        // HTML's own names for characters, such as "&nbsp;" and "&eacute;", mean nothing to an XML parser.
        if ('&' in all) all = all.replace(ENTITY) { Html.fromHtml(it.value).toString().replace('\u00A0', ' ') }
        return if ('\n' !in all) all else all.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
    }

    /** Adds text with every run of spaces and line ends as one space. By hand, because a regex takes seconds on a long page. */
    private fun StringBuilder.squeeze(value: String) {
        for (c in value) if (c > ' ' && c != '\u00A0') append(c) else if (isNotEmpty() && this[length - 1] != ' ') append(' ')
    }

    private fun XmlPullParser.words() = inside().let { if ('\n' in it) it.replace(Regex("\\s+"), " ") else it }

    private class Link(val rel: String, val type: String, val url: String, val title: String, val size: Long)

    private fun XmlPullParser.link(base: String): Link? {
        val url = attribute("href")?.let { resolve(base, it) } ?: return null
        return Link(
            attribute("rel").orEmpty(), attribute("type").orEmpty().lowercase(Locale.US), url,
            attribute("title").orEmpty(), attribute("length")?.toLongOrNull() ?: 0
        )
    }

    private fun atom(url: String, body: String): Feed? {
        val p = parser(body)
        while (p.next() != XmlPullParser.START_TAG) if (p.eventType == XmlPullParser.END_DOCUMENT) return null
        if (p.tag() == "entry") return entry(p, url).let { Feed(url, it.title, listOf(it), null, null) }
        if (p.tag() != "feed") return null
        var title = ""
        var about = ""
        var next: String? = null
        var newest: String? = null
        var template: String? = null
        var description: String? = null
        val entries = ArrayList<Entry>()
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType != XmlPullParser.START_TAG) continue
            when (p.tag()) {
                "title" -> title = p.words()
                "entry" -> entries.add(entry(p, url))
                "subtitle" -> about = line(text(p))
                // The feed's own author.
                "author" -> p.inside()
                "link" -> when (p.attribute("rel")) {
                    "next" -> next = p.link(url)?.url
                    SORT_NEW -> newest = p.link(url)?.url
                    FACET -> p.link(url)?.let { if (Following.isNewest(it.title)) newest = it.url }
                    "search" -> {
                        val href = p.attribute("href").orEmpty()
                        // Not resolved the usual way, which would escape the braces.
                        if ("{" in href) template = if ("://" in href) href else origin(url) + "/" + href.trimStart('/')
                        else if ("opensearchdescription" in p.attribute("type").orEmpty()) description = resolve(url, href)
                    }
                }
            }
        }
        val search = if (template != null || description != null) Search(template, description) else null
        return Feed(url, title, entries, next.takeIf { it != url }, search, about, newest)
    }

    private fun entry(p: XmlPullParser, base: String): Entry {
        var title = ""
        var content = ""
        var summary = ""
        var publisher = ""
        var year = ""
        var language = ""
        var series = ""
        val authors = ArrayList<String>()
        val subjects = ArrayList<String>()
        val ids = ArrayList<String>()
        val links = ArrayList<Link>()
        val depth = p.depth
        while (true) {
            val event = p.next()
            if (event == XmlPullParser.END_DOCUMENT || event == XmlPullParser.END_TAG && p.depth <= depth) break
            if (event != XmlPullParser.START_TAG) continue
            when (p.tag()) {
                "title" -> title = p.words()
                "id", "identifier" -> p.words().let { if (it.isNotEmpty()) ids.add(it) }
                "author", "creator" -> plainName(author(p)).let { if (it.isNotEmpty() && it !in authors) authors.add(it) }
                "content" -> content = text(p)
                "summary" -> summary = text(p)
                "publisher" -> publisher = p.words()
                "issued", "date" -> year = Regex("\\d{4}").find(p.words())?.value.orEmpty()
                "language" -> language = p.words()
                "category" -> (p.attribute("label") ?: p.attribute("term"))?.let { if (it.isNotBlank()) subjects.add(it.trim()) }
                "Series" -> series = (p.attribute("name").orEmpty() + (p.attribute("position")?.let { " #$it" } ?: "")).trim()
                "link" -> p.link(base)?.let { links.add(it) }
            }
        }
        var text = if (content.length >= summary.length) content else summary
        // Calibre and Gutenberg put the details in the text, one per line.
        val lines = text.split("\n\n")
        fun named(name: String) = lines.firstOrNull { it.startsWith("$name:") }?.substringAfter(':')?.trim().orEmpty()
        val about = named("Summary")
        if (about.isNotEmpty()) text = about
        else if (lines.any { CALIBRE.matches(it) }) {
            if (series.isEmpty()) series = named("SERIES").replace(Regex(" \\[([\\d.]+)\\]$"), " #$1").removeSuffix(".00")
            if (subjects.isEmpty()) subjects.addAll(named("TAGS").split(", ").filter { it.isNotBlank() })
            text = lines.filterNot { CALIBRE.matches(it) }.joinToString("\n\n")
        }

        val files = links.filter { offered(it.rel) && !isPage(it.type) || it.rel.isEmpty() && it.type.startsWith(EPUB) }
        val pictures = links.filter { "/image" in it.rel || it.rel.endsWith("/cover") || it.rel.endsWith("/thumbnail") }
        val inner = links.filter { isPage(it.type) && !it.rel.startsWith("http://opds-spec.org/acquisition") }
        val full = inner.firstOrNull { "type=entry" in it.type }?.url
        val page = inner.filter { "type=entry" !in it.type }.let { all ->
            all.firstOrNull { it.rel == "subsection" || it.rel.isEmpty() } ?: all.firstOrNull { it.rel != "related" && it.rel != "self" }
        }
            // ManyBooks calls its own catalog pages text/html.
            ?: links.firstOrNull { it.rel.isEmpty() && it.type == "text/html" }
        return Entry(
            title.ifEmpty { "Untitled" }, authors, text, if (files.isEmpty()) page?.url ?: full else null,
            offers(files), others(files), picture(pictures, false), picture(pictures, true), series,
            details(publisher, year, language), subjects.distinct().joinToString(", "), ids, full, language = languages(language.split(","))
        )
    }

    private fun author(p: XmlPullParser): String {
        val depth = p.depth
        var name = ""
        while (true) {
            when (p.next()) {
                XmlPullParser.START_TAG -> if (p.tag() == "name") name = p.words() else p.inside()
                XmlPullParser.TEXT -> if (p.text.isNotBlank()) name = p.text.trim()
                XmlPullParser.END_TAG -> if (p.depth <= depth) return name
                XmlPullParser.END_DOCUMENT -> return name
            }
        }
    }

    private fun text(p: XmlPullParser): String {
        val html = p.attribute("type").orEmpty().let { it == "html" || it == "text/html" }
        val value = p.inside()
        return if (html || '<' in value && HTML.containsMatchIn(value)) Epub.plainText(value) else value
    }

    private fun isPage(type: String) = type.startsWith("application/atom+xml") || type.startsWith("application/opds+json")

    /** Free files only: no shops, loans or samples. */
    private fun offered(rel: String) = rel == "http://opds-spec.org/acquisition" || rel == "http://opds-spec.org/acquisition/open-access"

    private fun offers(files: List<Link>) =
        files.filter { it.type.startsWith(EPUB) }.distinctBy { it.url }.map { Offer(it.url, it.title, it.size) }

    private fun others(files: List<Link>) = files.filter { !it.type.startsWith(EPUB) }.map { file ->
        val type = file.type.substringBefore(';')
        when {
            "mobi" in type || "amazon" in type -> "Kindle"
            "audiobook" in type || type.startsWith("audio") -> "audio"
            "cbz" in type || "comic" in type -> "comic"
            else -> type.substringAfterLast('/').substringAfterLast('+').uppercase(Locale.US)
        }
    }.distinct()

    /** Pictures inside the page itself are only icons, so they are left out. */
    private fun picture(all: List<Link>, small: Boolean): String? {
        val usable = all.filter { !it.url.startsWith("data:") && "svg" !in it.type }
        return (usable.firstOrNull { ("thumbnail" in it.rel) == small } ?: usable.firstOrNull())?.url
    }

    private fun details(publisher: String, year: String, language: String) =
        listOf(publisher, year, languages(language.split(","))).filter { it.isNotBlank() }.joinToString(" · ")

    private fun languages(codes: List<String>) = codes.map { languageName(it.trim()) }.filter { it.isNotBlank() }.joinToString(", ")

    /** "Carroll, Lewis" becomes "Lewis Carroll". Anything less clear stays as it is. */
    private fun plainName(name: String): String {
        val parts = name.split(',').map { it.trim() }
        if (parts.size != 2 || parts.any { it.isEmpty() } || parts[1].trimEnd('.').lowercase(Locale.US) in listOf("jr", "sr", "inc", "ltd", "phd", "md")) return name
        return parts[1] + " " + parts[0]
    }

    private fun unescape(s: String) = s.replace("&amp;", "&")

    private val ENTITY = Regex("&[a-zA-Z]{2,8};")
    private val CALIBRE = Regex("(RATING|TAGS|SERIES):.*")
    private val HTML = Regex("<(p|br|div|i|b|em)\\b")
    private val BLOCKS = setOf("p", "div", "li", "h1", "h2", "h3", "h4", "tr", "blockquote")

    // ---------- OPDS 2.0 ----------

    private fun JSONObject.text(name: String): String = if (isNull(name)) "" else when (val v = opt(name)) {
        // Titles may come in several languages.
        is JSONObject -> v.keys().asSequence().firstOrNull()?.toString()?.let { v.optString(it) }.orEmpty()
        else -> v?.toString().orEmpty()
    }

    private fun JSONObject.objects(name: String): List<JSONObject> =
        optJSONArray(name)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()

    /** Names given as text, an object with a name, or a list of either. */
    private fun names(value: Any?): List<String> = when (value) {
        is JSONArray -> (0 until value.length()).flatMap { names(value.opt(it)) }
        is JSONObject -> listOf(value.text("name"))
        null, JSONObject.NULL -> emptyList()
        else -> listOf(value.toString())
    }.filter { it.isNotBlank() }

    private fun links(o: JSONObject, base: String, name: String = "links") = o.objects(name).flatMap { link ->
        val rels = names(link.opt("rel")).ifEmpty { listOf("") }
        val href = link.text("href")
        val url = (if (link.optBoolean("templated")) href else resolve(base, href)) ?: return@flatMap emptyList<Link>()
        rels.map { Link(it, link.text("type").lowercase(Locale.US), url, link.text("title"), 0) }
    }

    private fun json(url: String, o: JSONObject): Feed? {
        if (!o.has("metadata") && !o.has("links")) return null
        // One book on its own.
        val info = o.optJSONObject("metadata")
        val own = links(o, url)
        if (!o.has("publications") && !o.has("navigation") && !o.has("groups")) {
            if (info == null || own.none { offered(it.rel) }) return Feed(url, info?.text("title").orEmpty(), emptyList(), null, null)
            return publication(o, url).let { Feed(url, it.title, listOf(it), null, null) }
        }
        val entries = ArrayList<Entry>()
        o.objects("navigation").mapNotNullTo(entries) { navigation(it, url) }
        for (group in o.objects("groups")) {
            val name = group.optJSONObject("metadata")?.text("title").orEmpty()
            val self = links(group, url).firstOrNull { it.rel == "self" }?.url
            // A group with a page of its own becomes a line; one without shows what it holds.
            if (self != null && name.isNotEmpty()) {
                entries.add(Entry(name, text = group.optJSONObject("metadata")?.text("description").orEmpty(), page = self))
            } else {
                group.objects("navigation").mapNotNullTo(entries) { navigation(it, url) }
                group.objects("publications").mapTo(entries) { publication(it, url) }
            }
        }
        o.objects("publications").mapTo(entries) { publication(it, url) }
        val search = own.firstOrNull { it.rel == "search" && "{" in it.url }?.let {
            Search(if ("://" in it.url) it.url else origin(url) + "/" + it.url.trimStart('/'), null)
        }
        return Feed(url, info?.text("title").orEmpty(), entries, own.firstOrNull { it.rel == "next" }?.url.takeIf { it != url }, search, about(info), newest(o, url))
    }

    private fun newest(o: JSONObject, base: String) = (links(o, base).filter { it.rel == SORT_NEW } + o.objects("facets").flatMap { links(it, base) }.filter { Following.isNewest(it.title) }).firstOrNull()?.url

    private fun about(info: JSONObject?) = info?.let { line(Epub.plainText(it.text("description").ifBlank { it.text("subtitle") })) }.orEmpty()

    private fun line(text: String) = text.replace(Regex("\\s+"), " ").trim().take(MOST_ABOUT)

    private fun navigation(o: JSONObject, base: String): Entry? {
        val page = resolve(base, o.text("href")) ?: return null
        return Entry(o.text("title").ifEmpty { "Untitled" }, page = page)
    }

    private fun publication(o: JSONObject, base: String): Entry {
        val info = o.optJSONObject("metadata") ?: JSONObject()
        val links = links(o, base)
        val files = links.filter { offered(it.rel) && !isPage(it.type) && "publication+json" !in it.type }
        val images = links(o, base, "images").filter { "svg" !in it.type }.map { it.url }
        val series = info.optJSONObject("belongsTo")?.opt("series").let { if (it is JSONArray) it.opt(0) else it }
        val place = (series as? JSONObject)?.text("position")?.removeSuffix(".0").orEmpty()
        val full = links.firstOrNull { it.type.startsWith("application/opds-publication+json") && (it.rel == "self" || it.rel == "alternate") }?.url
        return Entry(
            info.text("title").ifEmpty { "Untitled" }, names(info.opt("author")).map { plainName(it) }, Epub.plainText(info.text("description")),
            null, offers(files), others(files).ifEmpty { if (files.isEmpty()) listOf(NOT_FREE) else emptyList() },
            images.firstOrNull(), images.lastOrNull(),
            names(series).firstOrNull()?.let { if (place.isEmpty()) it else "$it #$place" }.orEmpty(),
            details(names(info.opt("publisher")).firstOrNull().orEmpty(), info.text("published").take(4), names(info.opt("language")).joinToString(", ")),
            names(info.opt("subject")).distinct().joinToString(", "), listOf(info.text("identifier")).filter { it.isNotEmpty() }, full,
            language = languages(names(info.opt("language")))
        )
    }

    const val NOT_FREE = "loan or purchase"
}
