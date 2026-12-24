package dev.personal.nooklauncher.online

import dev.personal.nooklauncher.books.toJson
import dev.personal.nooklauncher.catalogs.Entry
import dev.personal.nooklauncher.club.objects
import org.json.JSONArray
import org.json.JSONObject

/** The online clubs as the service shows them, see `service/functions/club.js`. Only read here. No Android. */

/** What to reach with a book: a day such as "2027-01-15", or some chapters every week. */
data class Goal(val date: String = "", val weekly: Int = 0) {
    fun toJson(): JSONObject = if (weekly > 0) JSONObject().put("weekly", weekly) else JSONObject().put("date", date)

    companion object {
        fun of(from: JSONObject?) = from?.let { Goal(it.optString("date"), it.optInt("weekly")) }
    }
}

data class Comment(val id: String, val by: String, val at: Long, val text: String)

/** A book in a club: proposed, next, current or finished. [hash] says which file it is, and [id] stands for this time the club reads it. */
class ClubBook(from: JSONObject) {
    val id: String = from.getString("id")
    val title: String = from.getString("title")
    val authors = from.text("authors")
    val details = from.text("details")
    val about = from.text("about")
    /** The key of the copy it came from, as in [dev.personal.nooklauncher.books.bookKey]. */
    val key = from.text("key")
    val isbn = from.text("isbn")
    val hash = from.text("hash")
    val size = from.optLong("size")
    val note = from.text("note")
    val by = from.text("by")
    /** The file has arrived, or is on its way from [to]; nobody is asked for it once it is gone. */
    val isThere = from.text("file") == "there"
    val isWaiting = from.text("file") == "waiting"
    val to = from.text("to")
    /** Anybody who has the book may send it. */
    val asks = from.optBoolean("asks")
    val waits = from.optLong("wait")
    val out = from.optJSONArray("out").texts().toSet()
    val isNext = from.optBoolean("isNext")
    /** When the club finished it before, and under which number. */
    val wasEnded = from.optJSONObject("was")?.optLong("ended") ?: 0
    val started = from.optLong("started")
    val ended = from.optLong("ended")
    val ratings: Map<String, Int> = from.optJSONObject("ratings").map { all, who -> all.getInt(who) }
    /** Who was in the club when it finished this. */
    val members = from.optJSONArray("members").texts().toSet()
    val marks = from.optInt("marks")
    /** There was a vote about it. */
    val wasChosen = from.optBoolean("chosen")

    /** For looking it up among the books you have. */
    val entry get() = Entry(title, listOf(authors).filter { it.isNotEmpty() }, ids = listOf(key, isbn).filter { it.isNotEmpty() })
}

/** Everything the club decides together, but for the next book: a [Round]. */
class Proposal(from: JSONObject) {
    val id: String = from.getString("id")
    val kind: String = from.getString("kind")
    val by = from.text("by")
    val until = from.optLong("until")
    /** Still waiting for somebody to say whether they would be curator. */
    val isAsked = from.text("state") == "asked"
    val who = from.text("who")
    val goal = Goal.of(from.optJSONObject("target"))
    /** For votes and comments: what they would be then. */
    val to = if (kind == "votes") from.optBoolean("to") else from.optBoolean("on")
    val isSecret = from.optBoolean("secret")
    val comments = from.optJSONArray("comments").comments()
    val voted = from.optJSONArray("voted").texts().toSet()
    val mine = if (from.isNull("mine")) null else from.getBoolean("mine")
    val votes: Map<String, Boolean> = from.optJSONObject("votes").map { all, who -> all.getBoolean(who) }
}

class Round(from: JSONObject) {
    val id: String = from.getString("id")
    val by = from.text("by")
    val isVote = from.text("stage") == "vote"
    val until = from.optLong("until")
    val isSecret = from.optBoolean("secret")
    val books = from.optJSONArray("books").objects().map { ClubBook(it) }
    /** Who added a book, and who passed. */
    val answers: Map<String, String> = from.optJSONObject("answers").map { all, who -> all.getString(who) }
    val comments = from.optJSONArray("comments").comments()
    val voted = from.optJSONArray("voted").texts().toSet()
    /** Your order; null before you voted. */
    val mine = if (from.isNull("mine")) null else from.getJSONArray("mine").texts()
}

/** One count of a ranked vote. */
class Count(val votes: Map<String, Int>, val out: List<String>)

/** Something that was decided, or came to nothing. */
class Decision(from: JSONObject) {
    val id = from.text("id")
    val kind = from.text("kind")
    val by = from.text("by")
    val at = from.optLong("at")
    val who = from.text("who")
    val goal = Goal.of(from.optJSONObject("target"))
    val to = if (kind == "votes") from.optBoolean("secret") else from.optBoolean("on")
    val yes = from.optInt("yes")
    val no = from.optInt("no")
    val voted = from.optInt("voted")
    val of = from.optInt("of")
    val passed = from.optBoolean("passed")
    val why = from.text("why")
    val isAdvice = from.optBoolean("advice")
    /** Advice the curator hasn't acted on yet. */
    val isOpen = from.optBoolean("open")
    val followed = from.optBoolean("followed")
    val winner = from.text("winner")
    val books = from.optJSONArray("books").objects().map { ClubBook(it) }
    val counts = from.optJSONArray("rounds").objects().map { round -> Count(round.optJSONObject("counts").map { all, id -> all.getInt(id) }, round.optJSONArray("out").texts()) }
    val comments = from.optJSONArray("comments").comments()
    val votes: Map<String, Boolean> = from.optJSONObject("votes").map { all, who -> all.getBoolean(who) }
}

class Where(val seen: Long, val book: String, val page: Int, val pages: Int, val heading: String, val isDone: Boolean, val marks: Int)

class Person(val id: String, val name: String, val since: Long)

class OnlineClub(val id: String, from: JSONObject) {
    /** Everything, to see whether something changed. */
    val raw: String by lazy { from.toString() }
    private val main: JSONObject = from.optJSONObject("main") ?: JSONObject()
    private val decide: JSONObject = from.optJSONObject("decide") ?: JSONObject()
    private val done: JSONObject = from.optJSONObject("done") ?: JSONObject()
    val name = main.text("name")
    /** Empty in a Round Table club. */
    val curator = main.text("curator")
    val isCurated get() = curator.isNotEmpty()
    val isSecret = main.optBoolean("secret", true)
    val hasComments = main.optBoolean("comments", true)
    val everybodyInvites = main.optBoolean("openInvite")
    val code = main.text("code")
    val offeredTo = main.optJSONObject("offer")?.text("to").orEmpty()
    /** Also of those who have left. */
    val names: Map<String, String> = main.optJSONObject("names").map { all, who -> all.getString(who) }
    val members = main.optJSONArray("members").objects().map { Person(it.getString("id"), it.getString("name"), it.optLong("since")) }
    val banned = main.optJSONObject("banned").people("at")
    val invited = main.optJSONObject("invited").people("at")
    val current = main.optJSONObject("current")?.let { ClubBook(it) }
    val next = main.optJSONObject("next")?.let { ClubBook(it) }
    val goal = Goal.of(main.optJSONObject("target"))
    val places: Map<String, Where> = from.optJSONObject("places").map { all, who ->
        all.getJSONObject(who).let { one ->
            val place = one.optJSONObject("place")
            Where(one.optLong("seen"), place?.text("book").orEmpty(), place?.optInt("page") ?: 0, place?.optInt("pages") ?: 0, place?.text("heading").orEmpty(), place?.optBoolean("done") == true, one.optInt("marks"))
        }
    }
    val round = decide.optJSONObject("round")?.let { Round(it) }
    val proposals = decide.optJSONArray("proposals").objects().map { Proposal(it) }
    /** The newest first. */
    val decided = done.optJSONArray("decided").objects().map { Decision(it) }.reversed()
    val shelf = done.optJSONArray("shelf").objects().map { ClubBook(it) }

    fun mayInvite(me: String) = !isCurated || curator == me || everybodyInvites

    fun nameOf(who: String, me: String) = if (who == me) "You" else names[who] ?: "Somebody"

    fun book(id: String) = (listOfNotNull(current, next) + shelf).firstOrNull { it.id == id }
}

/** Somebody with an account, as far as you may know. */
class Friend(val id: String, val name: String, val email: String)

/** A club you were asked into, or looked at with its code. */
class ClubInvite(from: JSONObject) {
    val club: String = from.getString("club")
    val name: String = from.getString("name")
    val curator = from.text("curator")
    val by = from.text("by")
    val from = from.text("from")
    val people = from.optJSONArray("people").texts()
    val book = from.optJSONObject("book")
    val goal = Goal.of(from.optJSONObject("target"))
}

/** You, as the service knows you. */
class Me(from: JSONObject) {
    val uid: String = from.getString("uid")
    val email: String = from.getString("email")
    val name: String = from.getString("name")
    val friends = from.optJSONObject("friends").friends()
    /** Addresses that haven't answered yet. */
    val asked = from.optJSONObject("asked").map { _, email -> email }.values.toList()
    val asking = from.optJSONObject("asking").friends()
    val blocked = from.optJSONObject("blocked").friends()
    /** The codes you gave out for new accounts, as they are written, by how the service names them. */
    val given = from.optJSONObject("given").map { all, code -> Pair(all.getJSONObject(code).text("text"), all.getJSONObject(code).getLong("at")) }
    val invites = from.optJSONObject("invites").map { all, club -> ClubInvite(all.getJSONObject(club)) }.values.toList()
}

private fun JSONObject?.friends() = map { all, id -> all.getJSONObject(id).let { Friend(id, it.text("name"), it.text("email")) } }.values.sortedBy { it.name.lowercase() }

private fun JSONObject?.people(time: String) = map { all, id -> all.getJSONObject(id).let { Person(id, it.text("name"), it.optLong(time)) } }.values.toList()

private fun JSONArray?.comments() = objects().map { Comment(it.text("id"), it.text("by"), it.optLong("at"), it.text("text")) }

/** Empty when it isn't there or null, where org.json says "null". */
fun JSONObject.text(name: String): String = if (isNull(name)) "" else optString(name)

fun JSONArray?.objects() = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

fun JSONArray?.texts(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }

fun <T> JSONObject?.map(value: (JSONObject, String) -> T): Map<String, T> = if (this == null) emptyMap() else keys().asSequence().toList().associateWith { value(this, it) }

// ---------- before the service has heard of it ----------

private fun copyOf(from: JSONObject) = JSONObject(from.toString())

/** A club as it will be once something you did has arrived, for the few things where that is certain. */
fun foresee(club: JSONObject, me: String, act: JSONObject): JSONObject {
    val all = copyOf(club)
    val main = all.optJSONObject("main") ?: return club
    val round = all.optJSONObject("decide")?.optJSONObject("round")
    fun proposal(id: String) = all.optJSONObject("decide")?.optJSONArray("proposals").objects().firstOrNull { it.text("id") == id }
    fun book(id: String) = listOfNotNull(main.optJSONObject("current"), main.optJSONObject("next")).firstOrNull { it.text("id") == id }
    fun voted(on: JSONObject) {
        val who = on.optJSONArray("voted").texts()
        if (me !in who) on.put("voted", JSONArray(who + me))
    }
    when (act.text("do")) {
        "vote" -> proposal(act.text("id"))?.let {
            it.put("mine", act.getBoolean("yes"))
            voted(it)
        }
        "rank" -> round?.let {
            it.put("mine", act.getJSONArray("books"))
            voted(it)
        }
        "pass" -> round?.optJSONObject("answers")?.let { if (!it.has(me)) it.put(me, "pass") }
        "say" -> (if (round?.text("id") == act.text("on")) round else proposal(act.text("on")))?.let {
            val said = JSONObject().put("id", "").put("by", me).put("at", act.optLong("at")).put("text", act.text("text"))
            it.put("comments", JSONArray(it.optJSONArray("comments").objects() + said))
        }
        "set" -> for (name in listOf("name", "secret", "comments", "openInvite")) if (act.has(name)) main.put(name, act.get(name))
        "sit" -> book(act.text("book"))?.let { it.put("out", JSONArray(it.optJSONArray("out").texts() - me + if (act.getBoolean("out")) listOf(me) else emptyList())) }
        "rate" -> all.optJSONObject("done")?.optJSONArray("shelf").objects().firstOrNull { it.text("id") == act.text("book") }?.optJSONObject("ratings")?.put(me, act.getInt("stars"))
        "target" -> main.put("target", act.opt("target"))
        "offer" -> main.put("offer", if (act.isNull("who")) JSONObject.NULL else JSONObject().put("to", act.getString("who")))
        "unban" -> main.optJSONObject("banned")?.remove(act.text("who"))
        else -> return club
    }
    return all
}
