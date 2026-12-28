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

/**
 * Looks words up in the English Wikipedia. One question brings the best matches with their summaries, so that picking
 * another one needs no connection. Wikipedia sees the words, and nothing else about you or the book.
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

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "wikipedia").apply { priority = Thread.MIN_PRIORITY + 1 } }
    private val main = Handler(Looper.getMainLooper())
    /** The question that counts. An older one stops waiting. */
    @Volatile private var latest = 0

    /**
     * Reports on the main thread: the matches, the best one first, or what went wrong. With [wait] the Wi-Fi was only
     * just turned on.
     */
    fun look(context: Context, words: String, wait: Boolean, then: (List<Article>, String?) -> Unit) {
        val app = context.applicationContext
        val number = ++latest
        worker.execute {
            var found = emptyList<Article>()
            val problem = try {
                var left = if (wait) WIFI_MS else 0
                while (left > 0 && number == latest && !online(app)) {
                    Thread.sleep(WIFI_LOOK_MS)
                    left -= WIFI_LOOK_MS
                }
                if (number == latest) found = ask(app, query(words))
                null
            } catch (e: Throwable) {
                Log.w(TAG, "no answer: ${e.javaClass.simpleName}")
                if (e is JSONException) "Wikipedia’s answer can’t be read." else Net.describe(e)
            }
            main.post { then(found, problem) }
        }
    }

    private fun ask(context: Context, query: String): List<Article> {
        if (query.isEmpty()) return emptyList()
        val url = HttpUrl.parse(API)!!.newBuilder()
        mapOf(
            "action" to "query", "format" to "json", "formatversion" to "2", "generator" to "search", "gsrsearch" to query, "gsrlimit" to "$ASKED",
            "prop" to "description|extracts|pageprops", "ppprop" to "disambiguation", "exintro" to "1", "explaintext" to "1", "exlimit" to "max"
        ).forEach { (name, value) -> url.addQueryParameter(name, value) }
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        return Net.get(context, url.build().toString(), null, mapOf("User-Agent" to "NookLauncher/$version ($CONTACT)")).use {
            Net.check(it, null)
            read(it.body()!!.string())
        }
    }

    // ---------- without Android ----------

    /** What to search for. Signs that mean something to Wikipedia’s search, such as quotes, colons and a minus, are left out. */
    fun query(words: String): String {
        val plain = words.replace('’', '\'').replace(Regex("[^\\p{L}\\p{M}\\p{N}'.&-]+"), " ")
            .split(' ').map { word -> word.trim('\'', '.', '-') }.filter { it.isNotEmpty() }.joinToString(" ")
        return if (plain.length <= MOST_LETTERS) plain else plain.take(MOST_LETTERS).substringBeforeLast(' ')
    }

    /** The articles in an answer, the best match first, without pages that only list what a name can mean. */
    fun read(json: String): List<Article> {
        val answer = JSONObject(json)
        answer.optJSONObject("error")?.let { throw Problem("Wikipedia can’t answer now. Try again later.") }
        val pages = answer.optJSONObject("query")?.optJSONArray("pages") ?: return emptyList()
        return (0 until pages.length()).map { pages.getJSONObject(it) }.sortedBy { it.optInt("index") }
            .filter { it.optJSONObject("pageprops")?.has("disambiguation") != true && !it.optString("extract").substringBefore('\n').endsWith("refer to:") }
            .map { Article(it.getString("title"), it.optString("description"), tidy(it.optString("extract"))) }
    }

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
