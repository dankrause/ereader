package dev.personal.nooklauncher.settings

import android.content.Context
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.catalogs.Catalog
import dev.personal.nooklauncher.catalogs.Catalogs
import dev.personal.nooklauncher.catalogs.Following
import dev.personal.nooklauncher.catalogs.Follows
import dev.personal.nooklauncher.feeds.Feed
import dev.personal.nooklauncher.feeds.Feeds
import org.json.JSONArray
import org.json.JSONObject

/**
 * Your settings, catalogs and feeds for the backup, if you want them there. The file lies open on the storage, so only what
 * is named in [KEYS] goes in, and nothing that lets somebody in anywhere: no logins of catalogs, accounts, members or keys.
 */
object SettingsCopy {
    /** By their names in [Prefs]. */
    val KEYS = listOf(
        "filter", "sort", "grid", "startedOnly", "showOwned", "clubLooks", "clubsOnline", "clubsHome", "friendSees", "mailOff", "updateLooks",
        "wifiUpdates", "wifiClub", "wifiFollows",
        "followsWhen", "feedsWhen", "feedsPictures", "feedsFull", "feedsKeep", "wikiPictures", "wikiKeep", "webIdle", "webAddsOnly", "flashEvery", "blankMode",
        "bothForward", "textFont", "textSize", "textLines", "textMargins", "textEven", "textHyphens", "textParagraphs", "ownStyle",
        "tapSides", "swipeLight", "textFoot", "textClock", "keepWords"
    )

    /** Null while you don't want them in the backup. What a new launcher found there stays as it was. */
    fun of(context: Context): JSONObject? {
        val prefs = Prefs(context)
        if (!prefs.backupSettings) return prefs.foundSettings?.let { JSONObject(it) }
        val copy = JSONObject().put("choices", JSONObject(prefs.named(KEYS)))
        // Without a list of your own, the built-in ones show, and may be others in a later version.
        if (prefs.catalogs != null) copy.put("catalogs", encode(Catalogs(context).all()))
        val follows = JSONArray()
        for (f in Follows.all) follows.put(Following.choices(f.copy(address = plain(f.address), catalog = plain(f.catalog))))
        copy.put("follows", follows)
        val feeds = JSONArray()
        for (f in Feeds.shelf.feeds) feeds.put(JSONObject().put("name", f.name).put("address", plain(f.address)).put("site", plain(f.site)).put("full", f.getsFull).put("new", f.isOnNew))
        return copy.put("feeds", feeds)
    }

    /** Takes a copy in, only when you ask for it. Its choices count; catalogs, what you follow and feeds are only added. */
    fun take(context: Context, copy: JSONObject) {
        val prefs = Prefs(context)
        val choices = copy.optJSONObject("choices") ?: JSONObject()
        prefs.takeNamed(KEYS.filter { choices.has(it) }.associateWith { choices.get(it) })
        copy.optJSONArray("catalogs")?.let { list ->
            val theirs = decode(list)
            val catalogs = Catalogs(context)
            if (prefs.catalogs == null) catalogs.set(theirs) else missing(catalogs.all(), theirs).forEach { catalogs.replace(null, it) }
        }
        val follows = copy.optJSONArray("follows") ?: JSONArray()
        Follows.takeBack((0 until follows.length()).map { Following.decodeChoices(follows.getJSONObject(it)) })
        val feeds = copy.optJSONArray("feeds") ?: JSONArray()
        Feeds.takeBack((0 until feeds.length()).map { feeds.getJSONObject(it) }.map {
            Feed(it.getString("address"), it.getString("name"), it.optString("site"), getsFull = it.optBoolean("full"), isOnNew = it.optBoolean("new", true))
        })
        // It was on when the copy was made.
        prefs.backupSettings = true
        prefs.foundSettings = null
    }

    fun encode(all: List<Catalog>) = JSONArray().apply { for (c in all) put(JSONObject().put("name", c.name).put("url", plain(c.url))) }

    fun decode(list: JSONArray) = (0 until list.length()).map { list.getJSONObject(it) }.map { Catalog(it.getString("name"), it.getString("url")) }

    /** Those that aren't here yet. One with a login here is the same as one without in the copy. */
    fun missing(here: List<Catalog>, theirs: List<Catalog>) = theirs.filter { new -> here.none { plain(it.url) == plain(new.url) } }

    /** An address without the name and password that can be in it. */
    fun plain(url: String): String {
        val start = url.indexOf("://").let { if (it < 0) 0 else it + 3 }
        val end = url.indexOfAny(charArrayOf('/', '?', '#'), start).let { if (it < 0) url.length else it }
        val at = url.lastIndexOf('@', end - 1)
        return if (at < start) url else url.substring(0, start) + url.substring(at + 1)
    }
}
