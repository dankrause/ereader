package dev.personal.nooklauncher.club

import android.content.Context
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.books.personOf
import org.json.JSONArray
import org.json.JSONObject

/** Someone's Nook you connected with. [key] is only known to the two, and [books] and [notes] say whether this one may see your books and your annotations. */
data class Member(
    val id: String, val name: String, val key: String, val books: Boolean, val notes: Boolean,
    /** When you connected, and when the two last talked. */
    val since: Long = 0, val last: Long = 0,
    /** Where it was then; it may have moved. */
    val address: String = "", val port: Int = 0,
    /** The number of an earlier Nook of theirs, when they may have back what they wrote on it. */
    val gives: String = "",
    /** Their address at the online service, if they have an account and told you when you connected. */
    val email: String = ""
) {
    val person get() = personOf(name)
}

/** The list, kept in the launcher's settings. Called from several threads. */
class Members(context: Context) {
    private val prefs = Prefs(context)
    @Volatile var all: List<Member> = prefs.members?.let { decode(it) }.orEmpty()
        private set

    fun find(id: String) = all.firstOrNull { it.id == id }

    /** Adds one, or replaces the one with the same id. */
    @Synchronized
    fun put(member: Member) = save(if (find(member.id) == null) all + member else all.map { if (it.id == member.id) member else it })

    @Synchronized
    fun change(id: String, change: (Member) -> Member) {
        find(id)?.let { put(change(it)) }
    }

    @Synchronized
    fun remove(id: String) = save(all.filter { it.id != id })

    private fun save(list: List<Member>) {
        if (list == all) return
        all = list
        prefs.members = encode(list)
    }

    companion object {
        fun encode(list: List<Member>) = JSONArray().apply {
            for (m in list) put(
                JSONObject().put("id", m.id).put("name", m.name).put("key", m.key).put("books", m.books).put("annotations", m.notes)
                    .put("since", m.since).put("last", m.last).put("address", m.address).put("port", m.port).apply { if (m.gives.isNotEmpty()) put("gives", m.gives) }
                    .put("email", m.email)
            )
        }.toString()

        fun decode(text: String): List<Member> = JSONArray(text).let { list ->
            (0 until list.length()).map { list.getJSONObject(it) }.map {
                Member(
                    it.getString("id"), it.getString("name"), it.getString("key"), it.getBoolean("books"),
                    // Before 0.50 there was a choice for notes and one for highlights. Nobody gets more than they were given then.
                    if (it.has("annotations")) it.getBoolean("annotations") else it.optBoolean("notes") && it.optBoolean("highlights"),
                    it.optLong("since"), it.optLong("last"), it.optString("address"), it.optInt("port"), it.optString("gives"), it.optString("email")
                )
            }
        }
    }
}
