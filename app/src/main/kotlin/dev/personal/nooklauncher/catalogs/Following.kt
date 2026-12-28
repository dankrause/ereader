package dev.personal.nooklauncher.catalogs

import dev.personal.nooklauncher.online.pastDay
import dev.personal.nooklauncher.system.md5
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

/** Something that is new on a page you follow. Times are 0 for never. */
data class Found(
    val title: String, val authors: List<String>, val text: String, val page: String?, val offers: List<Offer>, val cover: String?,
    /** When the Nook found it. */
    val time: Long,
    /** It is to be downloaded, and hasn't arrived yet. [tries] is how often that was begun. */
    val isWanted: Boolean = false, val tries: Int = 0,
    val isGot: Boolean = false
) {
    val key by lazy { keyOf(entry) }
    /** As it stood in the catalog. */
    val entry by lazy { Entry(title, authors, text, page, offers, thumbnail = cover) }
    val by get() = authors.joinToString(", ").ifEmpty { text }

    companion object {
        private const val MOST_TEXT = 200

        fun of(entry: Entry, time: Long, isWanted: Boolean) =
            Found(entry.title, entry.authors, entry.text.replace('\n', ' ').take(MOST_TEXT), entry.page, entry.offers, entry.thumbnail, time, isWanted)

        /** By what it leads to: the numbers some catalogs give their books change. */
        fun keyOf(entry: Entry): String {
            val url = entry.page ?: entry.offers.firstOrNull()?.url
            // Without the server, which may get another address.
            return md5(url?.substringAfter("://")?.substringAfter('/') ?: entry.ids.firstOrNull() ?: entry.title).take(KEY)
        }

        private const val KEY = 12
    }
}

/** A page of a catalog that you follow: what you chose, and what the Nook knows of it. Times are 0 for never. */
data class Follow(
    val address: String,
    /** The address of the catalog it belongs to, for its name and login. */
    val catalog: String,
    val name: String,
    /** New books are downloaded, up to [most] each time. The others wait in the list. */
    val gets: Boolean = true, val most: Int = 3,
    val onlyEnglish: Boolean = false,
    /** New books go on a shelf with the name of the list. */
    val onShelf: Boolean = true,
    /** It has the newest books first. */
    val isSorted: Boolean = false,
    /** It has no books, only ways to other pages. */
    val isLinks: Boolean = false,
    /** It says when a book is in another language. */
    val saysLanguage: Boolean = false,
    /** The first look takes the newest books for new. Otherwise it only remembers what is there. */
    val begins: Boolean = false,
    /** Everything it had, by key. */
    val seen: List<String> = emptyList(),
    val found: List<Found> = emptyList(),
    /** The last look that worked, the last one at all, when something new came last, and when you saw it. */
    val looked: Long = 0, val tried: Long = 0, val changed: Long = 0, val visited: Long = 0,
    /** What went wrong the last time, or nothing. */
    val problem: String = ""
) {
    val news get() = found.count { it.time > visited }

    fun isDue(now: Long) = !isSameDay(tried, now)

    /** What of these lines is of interest: books, or on a page without any, the ways to other pages. */
    private fun listed(entries: List<Entry>) = entries.filter { if (isLinks) it.page != null else Following.isBook(it) }.distinctBy { Found.keyOf(it) }

    /** Whether more pages would tell nothing new, or too many were read already. */
    fun isEnough(entries: List<Entry>, pages: Int): Boolean {
        val all = listed(entries)
        return all.size >= MOST_READ || pages >= MOST_PAGES || isSorted && all.isNotEmpty() && (looked == 0L || all.any { Found.keyOf(it) in seen })
    }

    /** After a look that found these lines. */
    fun after(entries: List<Entry>, now: Long, isOwned: (Entry) -> Boolean): Follow {
        val known = seen.toHashSet()
        val all = listed(entries)
        val new = when {
            looked == 0L -> if (begins) all.filter { fits(it) }.take(most) else emptyList()
            // Below a book from the last time everything is older, also what only moved up because something above it went.
            isSorted -> all.indexOfLast { Found.keyOf(it) in known }.let { if (it < 0) all else all.take(it) }.filter { Found.keyOf(it) !in known && fits(it) }
            else -> all.filter { Found.keyOf(it) !in known && fits(it) }
        }.filter { isLinks || !isOwned(it) }
        val came = new.mapIndexed { i, entry -> Found.of(entry, now, isWanted = gets && !isLinks && i < most) }
        return copy(
            seen = (all.map { Found.keyOf(it) } + seen).distinct().take(MOST_SEEN), found = (came + found).distinctBy { it.key }.take(MOST_FOUND),
            looked = now, tried = now, changed = if (came.isNotEmpty() || looked == 0L) now else changed, begins = false, problem = ""
        )
    }

    private fun fits(entry: Entry) = !onlyEnglish || Following.isEnglish(entry)

    fun change(key: String, to: (Found) -> Found) = copy(found = found.map { if (it.key == key) to(it) else it })

    /** Its catalog has another address. One on the same server moves with it. */
    fun moved(from: String, to: String): Follow {
        if (catalog != from) return this
        val (old, new) = listOf(from, to).map { url -> url.substringBefore("://") + "://" + url.substringAfter("://").substringBefore('/') }
        return copy(catalog = to, address = if (address.startsWith("$old/")) new + address.removePrefix(old) else address)
    }

    private companion object {
        const val MOST_READ = 100
        /** Some catalogs have few EPUBs among many other books. */
        const val MOST_PAGES = 10
        const val MOST_SEEN = 10_000
        const val MOST_FOUND = 60

        fun isSameDay(a: Long, b: Long): Boolean {
            fun day(ms: Long) = Calendar.getInstance().run { timeInMillis = ms; Pair(get(Calendar.YEAR), get(Calendar.DAY_OF_YEAR)) }
            return day(a) == day(b)
        }
    }
}

/** What can be followed and how, and the file with all of it. No Android here. */
object Following {
    /** How many books come at a time. */
    val AMOUNTS = listOf(1, 2, 3, 5, 10, 20)

    fun isBook(entry: Entry) = entry.offers.isNotEmpty() || entry.behind != null

    /** The page to follow in place of this one, and whether it has the newest books first. */
    fun newest(feed: Feed): Pair<String, Boolean> {
        val url = feed.url
        feed.newest?.let { return Pair(it, true) }
        if (Catalogs.host(url).endsWith("gutenberg.org") && GUTENBERG_LIST.containsMatchIn(url)) {
            // It sorts by popularity, but every list of books takes this. Its answers don't mention it.
            val rest = url.substringAfter('?', "").split('&').filter { it.isNotEmpty() && !it.startsWith("sort_order=") && !it.startsWith("start_index=") }
            return Pair(url.substringBefore('?') + "?" + (rest + "sort_order=release_date").joinToString("&"), true)
        }
        return Pair(url, NEWEST_ADDRESS.containsMatchIn(url.substringAfter("://").lowercase(Locale.US)))
    }

    /** Whether a choice to sort by has this name. */
    fun isNewest(name: String) = NEWEST_NAME.containsMatchIn(name)

    fun saysLanguage(entries: List<Entry>) = entries.any { it.language.isNotEmpty() || GUTENBERG_BOOK.containsMatchIn(it.page.orEmpty()) }

    /** Also when nothing is said. Gutenberg puts any other language behind the title. */
    fun isEnglish(entry: Entry): Boolean {
        if (entry.language.isNotEmpty()) return "English" in entry.language
        if (!GUTENBERG_BOOK.containsMatchIn(entry.page.orEmpty())) return true
        val last = Regex("\\(([^()]+)\\)$").find(entry.title)?.groupValues?.get(1) ?: return true
        return last.split(", ").none { it in LANGUAGES } || "English" in last
    }

    /** What to begin with when you follow this page. */
    fun begin(feed: Feed, title: String, catalog: Catalog): Follow {
        val isLinks = feed.entries.none { isBook(it) }
        val (address, isSorted) = if (isLinks) Pair(feed.url, false) else newest(feed)
        return Follow(address, catalog.url, name(title), isSorted = isSorted, isLinks = isLinks, saysLanguage = saysLanguage(feed.entries))
    }

    /** The line below its name. [time] is that of the last look. */
    fun about(f: Follow, catalog: String, now: Long, time: String): String = when {
        f.problem.isNotEmpty() -> f.problem
        f.looked == 0L -> "$catalog · not looked at yet"
        f.news == 0 && pastDay(f.changed, now) != "today" -> "$catalog · nothing new since " + pastDay(f.changed, now).removePrefix("on ").removePrefix("in ")
        else -> "$catalog · looked ${pastDay(f.looked, now)}, $time"
    }

    /** A heading: "New today" or "New on March 3". */
    fun newOn(ms: Long, now: Long) = "New " + pastDay(ms, now)

    /** A name for a list, from the title of its page: a search stands in quotes. */
    fun name(title: String) = title.trim('“', '”', ' ').replaceFirstChar { it.uppercase() }

    fun encode(all: List<Follow>): String = JSONObject().put("version", 1).put("follows", JSONArray().apply { for (f in all) put(encode(f)) }).toString()

    private fun encode(f: Follow) = choices(f).put("seen", JSONArray(f.seen)).put("begins", f.begins)
        .put("looked", f.looked).put("tried", f.tried).put("changed", f.changed).put("visited", f.visited).put("problem", f.problem)
        .put("found", JSONArray().apply {
            for (it in f.found) put(JSONObject().put("title", it.title).put("authors", JSONArray(it.authors)).put("text", it.text).put("page", it.page).put("cover", it.cover)
                .put("offers", JSONArray().apply { for (o in it.offers) put(JSONObject().put("url", o.url).put("title", o.title).put("size", o.size)) })
                .put("time", it.time).put("wanted", it.isWanted).put("tries", it.tries).put("got", it.isGot))
        })

    /** Only what you chose, for the backup too. */
    fun choices(f: Follow): JSONObject = JSONObject().put("address", f.address).put("catalog", f.catalog).put("name", f.name).put("gets", f.gets).put("most", f.most)
        .put("english", f.onlyEnglish).put("shelf", f.onShelf).put("sorted", f.isSorted).put("links", f.isLinks).put("languages", f.saysLanguage)

    fun decode(text: String): List<Follow> = JSONObject(text).getJSONArray("follows").objects().map { o ->
        decodeChoices(o).copy(
            seen = o.getJSONArray("seen").let { all -> (0 until all.length()).map { all.getString(it) } }, begins = o.optBoolean("begins"),
            looked = o.optLong("looked"), tried = o.optLong("tried"), changed = o.optLong("changed"), visited = o.optLong("visited"), problem = o.optString("problem"),
            found = o.getJSONArray("found").objects().map { one ->
                Found(
                    one.getString("title"), one.getJSONArray("authors").let { all -> (0 until all.length()).map { all.getString(it) } }, one.optString("text"),
                    one.optString("page").ifEmpty { null }, one.getJSONArray("offers").objects().map { Offer(it.getString("url"), it.optString("title"), it.optLong("size")) },
                    one.optString("cover").ifEmpty { null }, one.optLong("time"), one.optBoolean("wanted"), one.optInt("tries"), one.optBoolean("got")
                )
            }
        )
    }

    fun decodeChoices(o: JSONObject) = Follow(
        o.getString("address"), o.optString("catalog"), o.getString("name"), o.optBoolean("gets", true), o.optInt("most", 3),
        o.optBoolean("english"), o.optBoolean("shelf", true), o.optBoolean("sorted"), o.optBoolean("links"), o.optBoolean("languages")
    )

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

    private val GUTENBERG_LIST = Regex("/ebooks/(search|bookshelf|author|subject)[./]")
    private val GUTENBERG_BOOK = Regex("gutenberg\\.org/ebooks/\\d+\\.opds")
    /** A part of the path that is one of these words, or a choice in the query. */
    private val NEWEST_ADDRESS = Regex("(/|(sort|order|by)=)(new|newest|latest|recent|new[_-](titles|releases|books)|recently[_-]added|release_date)(?=$|[/?&#])")
    private val NEWEST_NAME = Regex("\\b(newest|latest|most recent|recently added|date added)\\b", RegexOption.IGNORE_CASE)
    private val LANGUAGES by lazy { Locale.getISOLanguages().map { Locale(it).getDisplayLanguage(Locale.US) }.toSet() }
}
