package dev.personal.nooklauncher.catalogs

import android.content.Context
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.fold
import dev.personal.nooklauncher.books.foldTitle
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** A catalog on the list. The password is stored as it is, readable only by this app and root. */
data class Catalog(val name: String, val url: String, val user: String = "", val password: String = "")

/** Your list of catalogs, kept in the launcher's settings. */
class Catalogs(context: Context) {
    private val prefs = Prefs(context)

    /** Free ones without a login, all checked on 2026-12-22. */
    private val builtIn = listOf(
        Catalog("Project Gutenberg", "https://www.gutenberg.org/ebooks.opds/"),
        Catalog("ManyBooks", "https://manybooks.net/opds"),
        Catalog("Wikisource", "https://ws-export.wmcloud.org/opds/en/Ready_for_export.xml"),
        Catalog("Unglue.it", "https://unglue.it/api/opds/")
    )

    fun all(): List<Catalog> {
        val saved = prefs.catalogs ?: return builtIn
        val list = JSONArray(saved)
        return (0 until list.length()).map { list.getJSONObject(it) }
            .map { Catalog(it.getString("name"), it.getString("url"), it.optString("user"), it.optString("password")) }
    }

    /** Puts [new] in the place of [old]; without an old one it is added, without a new one the old is removed. */
    fun replace(old: Catalog?, new: Catalog?) {
        val list = ArrayList(all())
        val at = list.indexOf(old)
        if (at >= 0) list.removeAt(at)
        if (new != null) list.add(if (at >= 0) at else list.size, new)
        set(list)
    }

    fun set(list: List<Catalog>) {
        val out = JSONArray()
        for (c in list) out.put(JSONObject().put("name", c.name).put("url", c.url).put("user", c.user).put("password", c.password))
        prefs.catalogs = out.toString()
    }

    /** The line below its name: what it says about itself, once it was opened, or else its site. */
    fun about(catalog: Catalog) = abouts().optString(catalog.url).ifEmpty { site(catalog.url) }

    /** Keeps what the first page of a catalog says about it. */
    fun remember(catalog: Catalog, about: String) {
        val old = abouts()
        if (old.optString(catalog.url) == about) return
        val new = JSONObject()
        for (c in all()) old.optString(c.url).let { if (it.isNotEmpty()) new.put(c.url, it) }
        if (about.isEmpty()) new.remove(catalog.url) else new.put(catalog.url, about)
        prefs.catalogsAbout = new.toString()
    }

    private fun abouts() = prefs.catalogsAbout?.let { JSONObject(it) } ?: JSONObject()

    companion object {
        /** The server of an address, without a port or "www". */
        fun host(url: String) = HttpUrl.parse(url)?.host().orEmpty().removePrefix("www.")

        /** "manybooks.net" for "https://www.manybooks.net/opds". */
        fun site(url: String) = url.substringAfter("://").substringBefore('/').substringAfterLast('@').removePrefix("www.")

        /** Fills in what people leave out. Servers at home rarely have a certificate, sites on the internet always do. */
        fun address(typed: String): String {
            val text = typed.trim()
            if (text.isEmpty() || "://" in text) return text
            val host = text.substringBefore('/').substringBefore(':')
            val home = Regex("[\\d.]+").matches(host) || '.' !in host || host.endsWith(".local") || host.endsWith(".lan")
            return (if (home) "http://" else "https://") + text
        }
    }
}

/**
 * Finds catalog books you already have. Worked out from the library itself, so files copied or removed over USB count.
 */
class Owned(private val books: List<Book>) {
    private val byId = HashMap<String, Book>()
    private val byTitle = HashMap<String, MutableList<Book>>()

    init {
        for (book in books) {
            byId[id(book.key)] = book
            byTitle.getOrPut(title(book.title)) { ArrayList() }.add(book)
        }
    }

    fun isFor(list: List<Book>) = list === books

    fun find(entry: Entry): Book? {
        entry.ids.map { id(it) }.filter { it.length >= 8 }.forEach { key -> byId[key]?.let { return it } }
        // Gutenberg's lists have the author only as text.
        val author = names(entry.authors.firstOrNull() ?: entry.text.takeIf { entry.behind != null } ?: return null)
        if (author.isEmpty()) return null
        // "Austen, Jane" and "Jane Austen" are the same; a second author may be missing on either side.
        return byTitle[title(entry.title)]?.firstOrNull { book -> names(book.authors).let { it.isNotEmpty() && (it.containsAll(author) || author.containsAll(it)) } }
    }

    private fun title(s: String) = foldTitle(s).replace(" ", "")

    private fun names(s: String) = fold(s).split(Regex("[^\\p{L}]+")).filter { it.length > 1 }.toSet()

    private fun id(s: String): String {
        val short = s.lowercase(Locale.US).replace(Regex("^(urn:)?(uuid|isbn|calibre):"), "")
        return if (Regex("[\\d-]{9,17}x?").matches(short)) short.replace("-", "") else short
    }
}

