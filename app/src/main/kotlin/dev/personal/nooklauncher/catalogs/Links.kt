package dev.personal.nooklauncher.catalogs

import android.content.Context
import android.util.Log
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Leaves out the lines of a catalog that lead nowhere we can go. Project Gutenberg, for one, calls its pages on Facebook a
 * catalog, so links to other websites are asked what they are, several at once, before the page shows. Those to the
 * catalog's own server are believed: asking would mean a request for every book.
 */
object Links {
    private const val AT_ONCE = 6
    /** What was found out, by address, until the launcher ends. */
    private val known = ConcurrentHashMap<String, Boolean>()
    private val askers = Executors.newFixedThreadPool(AT_ONCE) { Thread(it, "links of catalogs") }

    /** Waits for the network. */
    fun usable(context: Context, feed: Feed, catalog: Catalog): Feed {
        if (Net.isInside(catalog.url)) return feed
        val away = feed.entries.mapNotNull { it.page }.distinct().filter { isElsewhere(it, feed.url, catalog.url) }
        val unknown = away.filter { known[it] == null }
        val answers = askers.invokeAll(unknown.map { Callable { ask(context, it) } }).map { it.get() }
        val bad = away.filter { known[it] == false } + unknown.filterIndexed { i, _ -> answers[i] == false }
        val left = feed.entries.filter { leadsSomewhere(it) && it.page !in bad }
        if (left.size == feed.entries.size) return feed
        Log.i("Links", "${feed.entries.size - left.size} lines left out")
        return feed.with(left)
    }

    /** False also when nobody answers. Null when the server doesn't tell, and then the line stays. */
    private fun ask(context: Context, url: String): Boolean? = try {
        var (code, type) = Net.kind(context, url, "HEAD")
        // Some servers know no HEAD.
        if (code == 405 || code == 501) Net.kind(context, url, "GET").let { code = it.first; type = it.second }
        isCatalog(code, type)?.also { known[url] = it }
    } catch (e: IOException) {
        // Not kept: the next time it may answer.
        Log.i("Links", "no answer: ${e.javaClass.simpleName}")
        false
    }

    /** Neither the server of this page nor that of the catalog. */
    fun isElsewhere(link: String, vararg homes: String) = homes.none { Catalogs.host(it) == Catalogs.host(link) }

    /** Whether an answer with this code and MIME type is a page of a catalog; null when it doesn't say. */
    fun isCatalog(code: Int, type: String?): Boolean? {
        val kind = type.orEmpty().substringBefore(';').trim().lowercase(Locale.US)
        return when {
            // A login it asks for, too many questions, or trouble of its own.
            code == 401 || code == 429 || code >= 500 -> null
            code !in 200..299 -> false
            kind.isEmpty() -> null
            else -> "atom+xml" in kind || "opds" in kind || kind in listOf("application/xml", "text/xml", "application/json")
        }
    }

    /** A line without a page or a file, such as "See also" with a link to Wikipedia. A book stays, also one you can't get. */
    fun leadsSomewhere(entry: Entry) = entry.page != null || entry.isBook || entry.authors.isNotEmpty() || entry.thumbnail != null
}
