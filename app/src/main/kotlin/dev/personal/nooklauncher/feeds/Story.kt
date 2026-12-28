package dev.personal.nooklauncher.feeds

import dev.personal.nooklauncher.system.md5
import org.json.JSONArray
import org.json.JSONObject

/** What the Nook has of an article: all its words, only a summary, only a picture, or all of it fetched from the web page. */
enum class StoryKind { WHOLE, SUMMARY, PICTURE, FETCHED }

/** A feed you follow. Times are 0 for never. [etag] and [changed] are what its server wants to hear the next time. */
data class Feed(
    val address: String, val name: String, val site: String = "",
    /** It sends mostly summaries. */
    val isShort: Boolean = false,
    /** Its articles are fetched from the web page when you open them. */
    val getsFull: Boolean = false,
    /** Its articles are on the New list. */
    val isOnNew: Boolean = true,
    val etag: String = "", val changed: String = "",
    /** What went wrong the last time, or nothing. */
    val problem: String = ""
)

/**
 * An article. [feed] is the address of the one it came from, or empty for a page opened from a link, and [source] what that
 * is called. [chapter] and [at] are the place in it. Times are 0 for never.
 */
data class Story(
    val feed: String, val id: String, val source: String, val title: String, val link: String, val kind: StoryKind, val time: Long = 0,
    /** When the Nook first saw it, and last in what the feed sent. */
    val found: Long = 0, val seen: Long = 0,
    val isRead: Boolean = false, val opened: Long = 0, val saved: Long = 0,
    /** The rest of it comes as soon as there is Wi-Fi. */
    val isWanted: Boolean = false,
    /** Its web page can't be shown as an article. */
    val isClosed: Boolean = false,
    /** How long what the feed sent was, to notice when it is another text. */
    val length: Int = 0,
    val chapter: Int = 0, val at: Int = 0
) {
    val isSaved get() = saved > 0
    /** Where it is on this Nook, and what the lists know it by. */
    val key: String by lazy { md5("$feed $id") }
    /** The time to sort by. A date in the future is a mistake of the feed. */
    val date get() = if (time in 1..found + DAY) time else found

    private companion object {
        const val DAY = 24 * 3600_000L
    }
}

/** All feeds and articles as they are written to a file, and which articles stay. No Android here. */
data class Shelf(val feeds: List<Feed> = emptyList(), val stories: List<Story> = emptyList(), val looked: Long = 0) {
    private val onNew by lazy { feeds.filter { it.isOnNew }.map { it.address }.toSet() }

    fun feed(address: String) = feeds.firstOrNull { it.address == address }

    fun story(key: String) = stories.firstOrNull { it.key == key }

    val new: List<Story> by lazy { stories.filter { !it.isRead && it.feed in onNew }.sortedByDescending { it.date } }

    val saved: List<Story> by lazy { stories.filter { it.isSaved }.sortedByDescending { it.saved } }

    fun of(feed: Feed) = stories.filter { it.feed == feed.address }.sortedByDescending { it.date }

    fun with(story: Story) = if (story(story.key) == null) copy(stories = stories + story) else change(story.key) { story }

    fun change(key: String, to: (Story) -> Story) = copy(stories = stories.map { if (it.key == key) to(it) else it })

    fun changeFeed(address: String, renamed: Boolean = false, to: (Feed) -> Feed): Shelf {
        val new = to(feed(address) ?: return this)
        return copy(
            feeds = feeds.map { if (it.address == address) new else it },
            stories = if (renamed) stories.map { if (it.feed == address) it.copy(source = new.name) else it } else stories
        )
    }

    /** The articles you saved stay. */
    fun without(feed: Feed) = copy(feeds = feeds.filter { it.address != feed.address }, stories = stories.filter { it.feed != feed.address || it.isSaved })

    /** What a feed sent at [now]. The first time only what is a few days old counts as new, and always the newest one. */
    fun merged(address: String, text: FeedText, now: Long): Shelf {
        val feed = feed(address) ?: return this
        val known = stories.filter { it.feed == address }.associateBy { it.id }
        val isFirst = known.isEmpty()
        val fresh = text.items.take(MOST).mapIndexed { i, item ->
            val old = known[item.id]
            if (old == null) Story(
                address, item.id, feed.name, item.title, item.link, item.kind, item.time, now, now, isRead = isFirst && i > 0 && (i >= FIRST_NEW || item.time < now - FIRST_AGE), length = item.html.length
            ) else old.copy(
                title = item.title, link = item.link, seen = now, length = item.html.length,
                kind = if (old.kind == StoryKind.FETCHED) old.kind else item.kind
            )
        }
        val ids = fresh.map { it.id }.toSet()
        return copy(stories = stories.filter { it.feed != address || it.id !in ids } + fresh)
            .changeFeed(address) { it.copy(site = text.site, isShort = text.isShort, problem = "") }
    }

    /** Without the articles that are old and no longer in their feed. What you saved always stays. */
    fun shortened(now: Long, days: Int = STAY): Shelf {
        val last = stories.groupBy { it.feed }.mapValues { (_, all) -> all.maxOf { it.seen } }
        return copy(stories = stories.filter { it.isSaved || it.isWanted || it.found > now - days * DAY || it.feed.isNotEmpty() && it.seen == last[it.feed] })
    }

    /** Those whose pictures can go, because you read them a while ago. They come again when you open one. */
    fun faded(): List<Story> = stories.filter { it.isRead && !it.isSaved }.sortedByDescending { it.opened }.drop(MOST_READ)

    fun encode(): String = JSONObject().put("version", 1).put("looked", looked).put("feeds", JSONArray(feeds.map {
        JSONObject().put("address", it.address).put("name", it.name).put("site", it.site).put("short", it.isShort).put("full", it.getsFull).put("new", it.isOnNew)
            .put("etag", it.etag).put("changed", it.changed).put("problem", it.problem)
    })).put("stories", JSONArray(stories.map {
        JSONObject().put("feed", it.feed).put("id", it.id).put("source", it.source).put("title", it.title).put("link", it.link).put("kind", it.kind.name).put("time", it.time)
            .put("found", it.found).put("seen", it.seen).put("read", it.isRead).put("opened", it.opened).put("saved", it.saved).put("wanted", it.isWanted).put("closed", it.isClosed)
            .put("length", it.length).put("chapter", it.chapter).put("at", it.at)
    })).toString()

    companion object {
        /** Of one feed. */
        const val MOST = 50
        private const val MOST_READ = 10
        private const val DAY = 24 * 3600_000L
        /** Days that what you haven't saved stays, and the others to choose from. */
        const val STAY = 30
        val STAYS = listOf(7, 14, 30, 90)
        private const val FIRST_AGE = 7 * DAY
        private const val FIRST_NEW = 10

        fun decode(text: String): Shelf {
            val all = JSONObject(text)
            fun list(name: String) = all.getJSONArray(name).let { list -> (0 until list.length()).map { list.getJSONObject(it) } }
            return Shelf(list("feeds").map {
                Feed(it.getString("address"), it.getString("name"), it.optString("site"), it.optBoolean("short"), it.optBoolean("full"), it.optBoolean("new", true), it.optString("etag"), it.optString("changed"), it.optString("problem"))
            }, list("stories").map { one ->
                Story(
                    one.getString("feed"), one.getString("id"), one.optString("source"), one.getString("title"), one.optString("link"),
                    StoryKind.values().firstOrNull { it.name == one.optString("kind") } ?: StoryKind.SUMMARY, one.optLong("time"), one.optLong("found"), one.optLong("seen"),
                    one.optBoolean("read"), one.optLong("opened"), one.optLong("saved"), one.optBoolean("wanted"), one.optBoolean("closed"), one.optInt("length"), one.optInt("chapter"), one.optInt("at")
                )
            }, all.optLong("looked"))
        }
    }
}

/** What is left of an address for people to read, and for a code that has to stay small. */
object Address {
    private val TRACKING = Regex("(utm_\\w+|at_medium|at_campaign|fbclid|gclid|mc_cid|mc_eid|ref|cmp|partner|ns_\\w+)=.*", RegexOption.IGNORE_CASE)

    /** Without what only tells the website where you come from. */
    fun plain(link: String): String {
        val query = link.substringAfter('?', "").substringBefore('#')
        if (query.isEmpty()) return link
        val left = query.split('&').filter { !TRACKING.matches(it) }
        return link.substringBefore('?') + (if (left.isEmpty()) "" else "?" + left.joinToString("&")) + (if ('#' in link) "#" + link.substringAfter('#') else "")
    }

    /** "quantamagazine.org/some-article" */
    fun shown(link: String) = plain(link).substringAfter("://").removePrefix("www.").trimEnd('/')

    fun site(link: String) = link.substringAfter("://").substringBefore('/').removePrefix("www.")
}
