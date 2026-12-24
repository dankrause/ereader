package dev.personal.nooklauncher.club

import android.content.Context
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.books.Theirs
import dev.personal.nooklauncher.books.personOf
import dev.personal.nooklauncher.books.toJson
import dev.personal.nooklauncher.catalogs.Entry
import dev.personal.nooklauncher.online.Goal
import dev.personal.nooklauncher.online.objects
import org.json.JSONArray
import org.json.JSONObject

/** A book as members talk about it, whoever's copy it is. */
data class Title(val key: String, val title: String, val authors: String, val details: String = "", val size: Long = 0) {
    /** For looking it up among the books you have. */
    val entry get() = Entry(title, listOf(authors).filter { it.isNotEmpty() }, ids = listOf(key))

    fun toJson(): JSONObject = JSONObject().put("key", key).put("title", title).put("authors", authors).put("details", details).put("size", size)

    companion object {
        fun of(from: JSONObject) = Title(from.getString("key"), from.getString("title"), from.optString("authors"), from.optString("details"), from.optLong("size"))
    }
}

/** A place in a copy of the book, which another copy counts in other pages. */
data class Spotted(val page: Int, val pages: Int, val heading: String) {
    /** The same place in a copy with this many pages. */
    fun pageOf(total: Int) = if (pages <= 0 || total == pages || total <= 0) page else Math.round(page.toFloat() * total / pages).coerceIn(1, total)

    fun toJson(): JSONObject = JSONObject().put("page", page).put("pages", pages).put("heading", heading)

    companion object {
        fun of(from: JSONObject?) = from?.let { Spotted(it.getInt("page"), it.getInt("pages"), it.optString("heading")) }
    }
}

/** Until where everybody reads before you talk about it. The one [made] last counts. */
data class Stop(val made: Long, val end: Spotted)

/** What somebody set for all of you: a goal, or none. The one [made] last counts. */
data class Aim(val made: Long, val goal: Goal?)

/** Whether the book is finished for all of you. The one [made] last counts. */
data class Ending(val made: Long, val on: Boolean)

/** Something said about the book as a whole. */
data class Remark(val made: Long, val text: String)

enum class Part { INVITED, JOINED, LEFT }

/**
 * One of those who read a book together, as they last said themselves. Only they change it, except for the
 * invitation, and [stamp] goes up each time, so that the newest wins whoever brings it.
 */
data class Reader(
    val id: String, val name: String, val stamp: Long, val part: Part,
    /** Whether the others may have their annotations. */
    val shares: Boolean = false,
    /** Whether they have the book. */
    val has: Boolean = false,
    /** Null when they don't want to show it, or haven't begun. */
    val place: Spotted? = null, val hidesPlace: Boolean = false, val finished: Boolean = false,
    val stop: Stop? = null,
    /** Books they would like to read next with the others, and those of others they like, by key. */
    val picks: List<Title> = emptyList(), val likes: Set<String> = emptySet(),
    val aim: Aim? = null, val ending: Ending? = null, val remarks: List<Remark> = emptyList(),
    /** Out of five, or none. */
    val stars: Int = 0
) {
    val person get() = personOf(name)

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("stamp", stamp).put("part", part.name).put("shares", shares).put("has", has)
        .put("hidesPlace", hidesPlace).put("finished", finished).apply {
            place?.let { put("place", it.toJson()) }
            stop?.let { put("stop", it.end.toJson().put("made", it.made)) }
            if (picks.isNotEmpty()) put("picks", JSONArray(picks.map { it.toJson() }))
            if (likes.isNotEmpty()) put("likes", JSONArray(likes.toList()))
            aim?.let { put("aim", JSONObject().put("made", it.made).put("goal", it.goal?.toJson())) }
            ending?.let { put("ending", JSONObject().put("made", it.made).put("on", it.on)) }
            if (remarks.isNotEmpty()) put("remarks", JSONArray(remarks.map { JSONObject().put("made", it.made).put("text", it.text) }))
            if (stars > 0) put("stars", stars)
        }

    companion object {
        fun of(from: JSONObject) = Reader(
            from.getString("id"), Notice.cleanName(from.getString("name")), from.getLong("stamp"), Part.values().firstOrNull { it.name == from.getString("part") } ?: Part.LEFT,
            from.optBoolean("shares"), from.optBoolean("has"), Spotted.of(from.optJSONObject("place")), from.optBoolean("hidesPlace"), from.optBoolean("finished"),
            from.optJSONObject("stop")?.let { Stop(it.getLong("made"), Spotted.of(it)!!) },
            from.optJSONArray("picks").objects().map { Title.of(it) }, from.optJSONArray("likes")?.let { all -> (0 until all.length()).map { all.getString(it) } }.orEmpty().toSet(),
            from.optJSONObject("aim")?.let { Aim(it.getLong("made"), Goal.of(it.optJSONObject("goal"))) }, from.optJSONObject("ending")?.let { Ending(it.getLong("made"), it.optBoolean("on")) },
            from.optJSONArray("remarks").objects().map { Remark(it.getLong("made"), it.optString("text")) }, from.optInt("stars").coerceIn(0, 5)
        )
    }
}

/**
 * Some people who read one book together. Each of them has the [secret], and passes on what all of them wrote, so not
 * everybody has to be connected with everybody, or be there at the same time.
 */
data class Circle(
    val id: String, val secret: String, val book: Title,
    /** Who began it. */
    val by: String, val open: Boolean, val made: Long, val readers: List<Reader>,
    /** From here on it is only about this Nook. Whether you want the annotations of the others. */
    val takes: Boolean = true,
    /** Who invited you, and what there was to read then. */
    val from: String = "", val news: String = "",
    /** Whose invitations have arrived. */
    val told: Set<String> = emptySet(),
    /** When you last heard from somebody, and when you last looked at the page of this circle. */
    val heard: Long = 0,
    /** Annotations that arrived since you last looked, as in [Theirs.nameOf]. */
    val fresh: Set<String> = emptySet()
) {
    fun find(reader: String) = readers.firstOrNull { it.id == reader }

    /** Those who are in, or may still come. */
    val people get() = readers.filter { it.part != Part.LEFT }

    val stop get() = people.mapNotNull { it.stop }.maxByOrNull { it.made }

    val goal get() = readers.mapNotNull { it.aim }.maxByOrNull { it.made }?.goal

    /** When you finished it together, or 0. */
    val ended get() = readers.mapNotNull { it.ending }.maxByOrNull { it.made }?.takeIf { it.on }?.made ?: 0

    /** What everybody said, the oldest first. */
    val remarks get() = readers.flatMap { by -> by.remarks.map { Pair(by, it) } }.sortedBy { it.second.made }

    fun part(me: String) = find(me)?.part ?: Part.LEFT

    fun with(reader: Reader) = copy(readers = readers.with(reader))

    /** What another one knows about everybody. You alone decide about yourself, but can be invited again. */
    fun merge(others: List<Reader>, me: String) = copy(readers = readers.merge(others, me))

    /** For somebody who is invited. */
    fun invitation(news: String): JSONObject = shared().put("news", news)

    private fun shared(): JSONObject = JSONObject().put("id", id).put("secret", secret).put("book", book.toJson()).put("by", by).put("open", open).put("made", made)
        .put("readers", JSONArray(readers.map { it.toJson() }))

    fun toJson(): JSONObject = shared().put("news", news).put("takes", takes).put("from", from).put("told", JSONArray(told.toList())).put("heard", heard).put("fresh", JSONArray(fresh.toList()))

    companion object {
        fun of(from: JSONObject) = Circle(
            from.getString("id"), from.getString("secret"), Title.of(from.getJSONObject("book")), from.getString("by"), from.optBoolean("open"), from.getLong("made"),
            from.getJSONArray("readers").objects().map { Reader.of(it) }, from.optBoolean("takes", true), from.optString("from"), from.optString("news"),
            from.optJSONArray("told")?.let { all -> (0 until all.length()).map { all.getString(it) } }.orEmpty().toSet(), from.optLong("heard"), from.optJSONArray("fresh")?.let { all -> (0 until all.length()).map { all.getString(it) } }.orEmpty().toSet()
        )

        fun isId(text: String) = Regex("[0-9a-f]{32}").matches(text)
    }
}

private const val MOST_READERS = 60

fun List<Reader>.with(one: Reader) = if (none { it.id == one.id }) this + one else map { if (it.id == one.id) one else it }

/** The newest word about each. You alone decide about yourself, but can be invited again. */
fun List<Reader>.merge(others: List<Reader>, me: String): List<Reader> = others.fold(this) { now, other ->
    val before = now.firstOrNull { it.id == other.id }
    when {
        before == null && now.size >= MOST_READERS || before != null && other.stamp <= before.stamp -> now
        other.id == me && !(before?.part == Part.LEFT && other.part == Part.INVITED) -> now
        else -> now.with(other)
    }
}

fun JSONArray?.objects() = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

/** Of [sets], what the others in the circle may have and don't have yet. [have] is the stamp of each one they know. */
fun Circle.toPass(sets: List<Theirs>, have: Map<String, Long>) = sets.filter { set ->
    val owner = find(set.member)
    owner != null && owner.shares && owner.part == Part.JOINED && set.stamp > (have[set.member] ?: 0)
}

/** "Kim", "Kim and Sam", "Kim, Sam and Alex". */
fun namesText(names: List<String>, most: Int = 6): String {
    val some = names.mapIndexed { i, name -> if (i > 0 && name == "You") "you" else name }
    val all = if (some.size <= most) some else some.take(most - 1) + "${some.size - most + 1} others"
    return if (all.size < 2) all.joinToString() else all.dropLast(1).joinToString(", ") + " and " + all.last()
}

/** The circles you are in or invited to, kept in the launcher's settings because of their keys. Called from several threads. */
class Circles(context: Context) {
    private val prefs = Prefs(context)
    @Volatile var all: List<Circle> = prefs.circles?.let { text -> JSONArray(text).objects().map { Circle.of(it) } }.orEmpty()
        private set

    fun find(id: String) = all.firstOrNull { it.id == id }

    @Synchronized
    fun put(circle: Circle) = save(if (find(circle.id) == null) all + circle else all.map { if (it.id == circle.id) circle else it })

    /** Returns whether anything changed. */
    @Synchronized
    fun change(id: String, change: (Circle) -> Circle): Boolean {
        val before = find(id) ?: return false
        val now = change(before)
        if (now == before) return false
        put(now)
        return true
    }

    @Synchronized
    fun remove(id: String) = save(all.filter { it.id != id })

    private fun save(list: List<Circle>) {
        all = list
        prefs.circles = JSONArray(list.map { it.toJson() }).toString()
    }
}
