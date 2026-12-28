package dev.personal.nooklauncher.wikipedia

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.personal.nooklauncher.catalogs.Net
import dev.personal.nooklauncher.catalogs.Problem
import dev.personal.nooklauncher.system.online
import okhttp3.HttpUrl
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.Executors

/** An article: its title, what it is about in a few words, and how it begins. The last two can be empty. */
class Article(val title: String, val about: String, val summary: String)

/** An article as Wikipedia sends it. */
class WebPage(val title: String, val about: String, val html: String)

/** Where a picture is, in the size we show it, who made it and its license. */
class PictureSource(val address: String, val credit: String, val license: String)

/**
 * Asks the English Wikipedia; [Articles] keeps what it says. One question brings the best matches for some words with their
 * summaries, so that picking another one needs no connection. Wikipedia sees the words or the title, and nothing else
 * about you or the book.
 */
@SuppressLint("StaticFieldLeak") // the application context
object Wikipedia {
    private const val TAG = "Wikipedia"
    private const val API = "https://en.wikipedia.org/w/api.php"
    /** Wikipedia asks for the name of an app and where to reach whoever makes it, and turns others away sooner. */
    private const val CONTACT = "https://github.com/dankrause/ereader"
    /** Some are left out, see [read]. */
    private const val ASKED = 8
    /** More words than these never find an article. */
    private const val MOST_LETTERS = 100
    /** How long Wi-Fi that was just turned on may take. */
    private const val WIFI_MS = 25_000L
    private const val WIFI_LOOK_MS = 500L
    /** As wide as a page. Wikipedia has only some sizes ready. */
    private const val PICTURE_WIDTH = 960
    /** In one question; their names make its address long. */
    private const val MOST_PICTURES = 20
    private val MISSING = setOf("missingtitle", "invalidtitle", "pagecannotexist")
    private val SUMMARY = mapOf("prop" to "description|extracts|pageprops", "ppprop" to "disambiguation", "exintro" to "1", "explaintext" to "1", "exlimit" to "max")

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "wikipedia").apply { priority = Thread.MIN_PRIORITY + 1 } }
    private val main = Handler(Looper.getMainLooper())
    /** The question that counts. An older one stops waiting. */
    @Volatile private var latest = 0

    /**
     * Reports on the main thread: the matches, the best one first, or what went wrong. With [wait] the Wi-Fi was only
     * just turned on.
     */
    fun look(context: Context, words: String, wait: Boolean, then: (List<Article>, String?) -> Unit) =
        answer(context, wait, { search(it, words) }, then)

    /** The summary of the article a link leads to, in the same way. */
    fun summary(context: Context, title: String, wait: Boolean, then: (List<Article>, String?) -> Unit) =
        answer(context, wait, { read(ask(it, SUMMARY + mapOf("action" to "query", "titles" to title, "redirects" to "1")), all = true) }, then)

    private fun answer(context: Context, wait: Boolean, ask: (Context) -> List<Article>, then: (List<Article>, String?) -> Unit) {
        val app = context.applicationContext
        val number = ++latest
        worker.execute {
            var found = emptyList<Article>()
            val problem = try {
                if (wait) waitForWifi(app) { number == latest }
                if (number == latest) found = ask(app)
                null
            } catch (e: Throwable) {
                Log.w(TAG, "no answer: ${e.javaClass.simpleName}")
                Net.describe(e)
            }
            main.post { then(found, problem) }
        }
    }

    /** After it was turned on. Off the main thread. */
    fun waitForWifi(context: Context, isWanted: () -> Boolean = { true }) {
        var left = WIFI_MS
        while (left > 0 && isWanted() && !online(context)) {
            Thread.sleep(WIFI_LOOK_MS)
            left -= WIFI_LOOK_MS
        }
    }

    /** The matches for some words. Off the main thread, as are the next ones. */
    fun search(context: Context, words: String): List<Article> {
        val query = query(words)
        if (query.isEmpty()) return emptyList()
        return read(ask(context, SUMMARY + mapOf("action" to "query", "generator" to "search", "gsrsearch" to query, "gsrlimit" to "$ASKED")))
    }

    /** All of an article, as a web page. */
    fun page(context: Context, title: String): WebPage =
        readPage(ask(context, mapOf(
            "action" to "parse", "page" to title, "prop" to "text|properties", "redirects" to "1", "disableeditsection" to "1", "disabletoc" to "1", "disablelimitreport" to "1"
        )))

    /** Where pictures are, by [plainName]. Those Wikipedia doesn't know are missing. */
    fun pictures(context: Context, files: List<String>): Map<String, PictureSource> = files.chunked(MOST_PICTURES).map { some ->
        readPictures(ask(context, mapOf(
            "action" to "query", "prop" to "imageinfo", "iiprop" to "url|extmetadata", "iiurlwidth" to "$PICTURE_WIDTH", "iiextmetadatafilter" to "Artist|LicenseShortName",
            "titles" to some.joinToString("|") { "File:$it" }
        )))
    }.fold(emptyMap()) { all, some -> all + some }

    private fun ask(context: Context, values: Map<String, String>): String {
        val url = HttpUrl.parse(API)!!.newBuilder()
        (values + mapOf("format" to "json", "formatversion" to "2")).forEach { (name, value) -> url.addQueryParameter(name, value) }
        return Net.get(context, url.build().toString(), null, agent(context)).use {
            Net.check(it, null)
            it.body()!!.string()
        }
    }

    fun agent(context: Context): Map<String, String> {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        return mapOf("User-Agent" to "NookLauncher/$version ($CONTACT)")
    }

    // ---------- without Android ----------

    /** What to search for. Signs that mean something to Wikipedia’s search, such as quotes, colons and a minus, are left out. */
    fun query(words: String): String {
        val plain = words.replace('’', '\'').replace(Regex("[^\\p{L}\\p{M}\\p{N}'.&-]+"), " ")
            .split(' ').map { word -> word.trim('\'', '.', '-') }.filter { it.isNotEmpty() }.joinToString(" ")
        return if (plain.length <= MOST_LETTERS) plain else plain.take(MOST_LETTERS).substringBeforeLast(' ')
    }

    /** The articles in an answer, the best match first, without pages that only list what a name can mean unless [all] count. */
    fun read(json: String, all: Boolean = false): List<Article> {
        val answer = parsed(json)
        val pages = answer.optJSONObject("query")?.optJSONArray("pages") ?: return emptyList()
        return (0 until pages.length()).map { pages.getJSONObject(it) }.sortedBy { it.optInt("index") }.filter { !it.has("missing") }
            .filter { all || it.optJSONObject("pageprops")?.has("disambiguation") != true && !it.optString("extract").substringBefore('\n').endsWith("refer to:") }
            .map { Article(it.getString("title"), it.optString("description"), tidy(it.optString("extract"))) }
    }

    private fun parsed(json: String): JSONObject {
        val answer = try {
            JSONObject(json)
        } catch (e: JSONException) {
            throw Problem("Wikipedia’s answer can’t be read.")
        }
        val error = answer.optJSONObject("error") ?: return answer
        throw Problem(if (error.optString("code") in MISSING) "Wikipedia has no article with this name." else "Wikipedia can’t answer now. Try again later.")
    }

    fun readPage(json: String): WebPage {
        val page = parsed(json).optJSONObject("parse") ?: throw Problem("Wikipedia’s answer can’t be read.")
        return WebPage(page.optString("title"), page.optJSONObject("properties")?.optString("wikibase-shortdesc").orEmpty(), page.optString("text"))
    }

    fun readPictures(json: String): Map<String, PictureSource> {
        val pages = parsed(json).optJSONObject("query")?.optJSONArray("pages") ?: return emptyMap()
        return (0 until pages.length()).map { pages.getJSONObject(it) }.mapNotNull { page ->
            val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: return@mapNotNull null
            val more = info.optJSONObject("extmetadata")
            fun value(name: String) = more?.optJSONObject(name)?.optString("value").orEmpty()
            plainName(page.getString("title").substringAfter(':')) to
                PictureSource(info.optString("thumburl").ifEmpty { info.optString("url") }, PageReader.plain(value("Artist")), value("LicenseShortName"))
        }.toMap()
    }

    /** The name of a file in the form that Wikipedia answers with. */
    fun plainName(file: String) = file.replace('_', ' ').trim().replaceFirstChar { it.uppercaseChar() }

    /** Pictures come from nowhere else. */
    fun isPictureAddress(address: String) = HttpUrl.parse(address)?.let { it.isHttps && it.host().endsWith(".wikimedia.org") } == true

    /** One paragraph, without what is left of the pronunciation: Wikipedia takes the sound out, but leaves "( NAY-moh; also known as". */
    fun tidy(extract: String): String {
        val out = StringBuilder()
        var at = 0
        while (at < extract.length) {
            val end = if (extract[at] == '(' && at + 1 < extract.length && extract[at + 1] in LEFT) closing(extract, at) else -1
            if (end < 0) {
                out.append(extract[at++])
                continue
            }
            val rest = extract.substring(at + 1, end).split(';').dropWhile { it.isBlank() || SPOKEN.matches(it) }.joinToString(";").trim(' ', ',', '\u00a0')
            if (rest.isNotEmpty()) out.append("($rest)") else while (out.isNotEmpty() && out.last() == ' ') out.setLength(out.length - 1)
            at = end + 1
        }
        return out.toString().replace(Regex("[\\s\\u00a0]+"), " ").trim()
    }

    /** Where the bracket that opens here closes, or -1. */
    private fun closing(text: String, from: Int): Int {
        var depth = 0
        for (i in from until text.length) {
            if (text[i] == '(') depth++
            if (text[i] == ')' && --depth == 0) return i
        }
        return -1
    }

    /** What follows a bracket when something was taken out behind it. */
    private const val LEFT = " ;,\u00a0"
    /** Such as "NAY-moh" or "WUUST-ər-shər, -sheer". */
    private val SPOKEN = Regex("[\\s\\u00a0]*\\p{Lu}{2,}[\\p{L}\\p{M}\\u2060(),\\s\\u00a0-]*")
}
