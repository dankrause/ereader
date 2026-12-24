package dev.personal.nooklauncher.online

import android.util.Log
import dev.personal.nooklauncher.books.toJson
import dev.personal.nooklauncher.club.objects
import java.io.File
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** What this Nook keeps about one book in one club. */
data class Reads(
    /** Whether the club gets your annotations; null until the book is here and that is decided. */
    val shares: Boolean? = null,
    /** The path of your own copy, when that is the one you read. */
    val own: String = "",
    /** You have a book like it, but want the club's file. */
    val wantsFile: Boolean = false,
    /** Up to which version of the club you have the annotations of the others. */
    val rev: Long = 0,
    /** Annotations that arrived since you last looked, as in [dev.personal.nooklauncher.books.Theirs.nameOf]. */
    val fresh: Set<String> = emptySet(),
    /** What the club has of yours: a checksum of each annotation by when it was made, that of the note about the book, and where you are. */
    val sent: Map<String, String> = emptyMap(), val about: String = "", val place: String = "",
    /** The version of your annotations all of that is from. */
    val revised: Long = 0
) {
    fun toJson(): JSONObject = JSONObject().put("own", own).put("wantsFile", wantsFile).put("rev", rev).put("fresh", JSONArray(fresh.toList())).put("sent", JSONObject(sent)).put("about", about)
        .put("place", place).put("revised", revised).apply { shares?.let { put("shares", it) } }

    companion object {
        fun of(from: JSONObject) = Reads(
            if (from.has("shares")) from.getBoolean("shares") else null, from.text("own"), from.optBoolean("wantsFile"), from.optLong("rev"), from.optJSONArray("fresh").texts().toSet(),
            from.optJSONObject("sent").map { all, made -> all.getString(made) }, from.text("about"), from.text("place"), from.optLong("revised")
        )
    }
}

/** Words for you about something that didn't go as you wanted. [club] may be empty. */
data class News(val club: String, val text: String)

/** Everything about the online clubs that has to survive a restart. Never changed, only replaced. */
data class State(
    val me: JSONObject? = null, val clubs: Map<String, JSONObject> = emptyMap(),
    /** What you did and the service hasn't heard yet, in order. */
    val queue: List<JSONObject> = emptyList(), val news: List<News> = emptyList(),
    /** By the numbers of the club and the book, see [nameOf]. */
    val reads: Map<String, Reads> = emptyMap(),
    /** Your files by their checksum, for those you put forward. */
    val files: Map<String, String> = emptyMap(),
    /** Clubs whose book the home page leaves out. */
    val hidden: Set<String> = emptySet(),
    /** How far the clock of the service is ahead of this one, and when the two last talked. */
    val ahead: Long = 0, val met: Long = 0
) {
    fun toJson(): JSONObject = JSONObject().put("me", me ?: JSONObject.NULL).put("clubs", JSONObject(clubs)).put("queue", JSONArray(queue))
        .put("news", JSONArray(news.map { JSONObject().put("club", it.club).put("text", it.text) })).put("reads", JSONObject(reads.mapValues { it.value.toJson() }))
        .put("files", JSONObject(files)).put("hidden", JSONArray(hidden.toList())).put("ahead", ahead).put("met", met)

    companion object {
        fun nameOf(club: String, book: String) = "$club/$book"

        fun of(from: JSONObject) = State(
            from.optJSONObject("me"), from.optJSONObject("clubs").map { all, id -> all.getJSONObject(id) }, from.optJSONArray("queue").objects(),
            from.optJSONArray("news").objects().map { News(it.text("club"), it.text("text")) }, from.optJSONObject("reads").map { all, name -> Reads.of(all.getJSONObject(name)) },
            from.optJSONObject("files").map { all, hash -> all.getString(hash) }, from.optJSONArray("hidden").texts().toSet(), from.optLong("ahead"), from.optLong("met")
        )

        /** Something you did must not get lost with the battery, so the old file stays until the new one is complete. */
        fun read(file: File): State {
            for (one in listOf(file, File(file.path + ".old"))) try {
                if (one.exists()) return of(JSONObject(one.readText()))
            } catch (e: JSONException) {
                Log.e("Online", "${one.name} is damaged", e)
            }
            return State()
        }

        fun write(file: File, state: State) {
            val new = File(file.path + ".new")
            new.outputStream().use {
                it.write(state.toJson().toString().toByteArray())
                it.fd.sync()
            }
            val old = File(file.path + ".old")
            old.delete()
            file.renameTo(old)
            new.renameTo(file)
        }
    }
}
