package dev.personal.nooklauncher.club

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.system.hex
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/**
 * One of the book clubs somebody is in: a name and the people. You can be in several. Each has a [secret] of its own, so
 * one never hears of another, not even when some of the people are the same. What a club reads are circles that carry
 * its number. As in those, everybody only speaks for themselves, and the newest word counts. The name belongs to all.
 */
data class Group(
    val id: String, val secret: String, val name: String, val named: Long, val people: List<Reader>,
    /** From here on it is only about this Nook: who invited you, and whose invitations have arrived. */
    val from: String = "", val told: Set<String> = emptySet()
) {
    fun find(who: String) = people.firstOrNull { it.id == who }

    fun part(me: String) = find(me)?.part ?: Part.LEFT

    /** Those who are in, or may still come. */
    val present get() = people.filter { it.part != Part.LEFT }

    fun with(one: Reader) = copy(people = people.with(one))

    fun merge(other: Group, me: String): Group {
        val now = copy(people = people.merge(other.people, me))
        return if (other.named > named) now.copy(name = other.name, named = other.named) else now
    }

    /** What the others may know. */
    fun shared(): JSONObject = JSONObject().put("id", id).put("secret", secret).put("name", name).put("named", named).put("people", JSONArray(people.map { it.toJson() }))

    fun toJson(): JSONObject = shared().put("from", from).put("told", JSONArray(told.sorted()))

    companion object {
        const val MOST_LETTERS = 30

        fun cleanName(name: String) = Notice.cleanName(name).take(MOST_LETTERS).trim().ifEmpty { "Book club" }

        fun of(from: JSONObject) = Group(
            from.getString("id"), from.getString("secret"), cleanName(from.getString("name")), from.getLong("named"), from.getJSONArray("people").objects().map { Reader.of(it) }.filter { Notice.isId(it.id) },
            from.optString("from"), from.optJSONArray("told")?.let { all -> (0 until all.length()).map { all.getString(it) } }.orEmpty().toSet()
        )
    }
}

/** The clubs you are in or invited to, and what goes between their Nooks. Kept in the launcher's settings because of their keys. Called from several threads. */
@SuppressLint("StaticFieldLeak") // the application context
object Groups {
    private const val TAG = "Groups"
    private const val PAUSE_MS = 10 * 60_000L
    /** What you left is remembered for this long, so that the others hear about it. */
    private const val LEFT_MS = 60 * 86_400_000L

    private lateinit var prefs: Prefs
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "clubs").apply { priority = Thread.MIN_PRIORITY } }
    /** When each Nook was last asked about each club. The main thread's. */
    private val asked = HashMap<String, Long>()
    private val me get() = Club.id

    @Volatile var all: List<Group> = emptyList()
        private set

    fun prepare(from: Context) {
        prefs = Prefs(from)
        val now = System.currentTimeMillis()
        all = prefs.groups?.let { JSONArray(it).objects().map { one -> Group.of(one) } }.orEmpty()
            .filter { it.part(me) != Part.LEFT || now - (it.find(me)?.stamp ?: 0) < LEFT_MS }
    }

    fun find(id: String) = all.firstOrNull { it.id == id }

    val mine get() = all.filter { it.part(me) == Part.JOINED }.sortedBy { it.name.lowercase() }

    val invitations get() = all.filter { it.part(me) == Part.INVITED }

    /** What a club reads, the newest first, with those you haven't answered yet. */
    fun readings(id: String) = Together.circles.all.filter { it.club == id && it.part(me) != Part.LEFT }.sortedByDescending { it.made }

    @Synchronized
    private fun put(group: Group) {
        val before = find(group.id)
        if (before == group) return
        all = if (before == null) all + group else all.map { if (it.id == group.id) group else it }
        prefs.groups = JSONArray(all.map { it.toJson() }).toString()
        Club.changed()
    }

    @Synchronized
    private fun change(id: String, change: (Group) -> Group) {
        find(id)?.let { put(change(it)) }
    }

    private fun say(id: String, part: Part) = change(id) { group ->
        group.with(Reader(me, Club.name, maxOf(System.currentTimeMillis(), (group.find(me)?.stamp ?: 0) + 1), part))
    }

    // ---------- what you decide ----------

    fun begin(name: String): String {
        val now = System.currentTimeMillis()
        val id = Secret.random(16).hex()
        put(Group(id, Secret.random(32).hex(), Group.cleanName(name), now, listOf(Reader(me, Club.name, now, Part.JOINED))))
        return id
    }

    fun rename(id: String, name: String) {
        change(id) { it.copy(name = Group.cleanName(name), named = maxOf(System.currentTimeMillis(), it.named + 1)) }
        Together.meetAll()
    }

    fun invite(id: String, guests: List<Guest>) {
        change(id) { group ->
            guests.filter { group.part(it.id) == Part.LEFT }.fold(group) { all, guest ->
                all.with(Reader(guest.id, guest.name, (all.find(guest.id)?.stamp ?: 0) + 1, Part.INVITED)).let { it.copy(told = it.told - guest.id) }
            }
        }
        Together.meetAll()
    }

    fun join(id: String) {
        say(id, Part.JOINED)
        Together.meetAll()
    }

    /** Also for "No, thanks". What the club reads goes with it; books and annotations stay. */
    fun leave(id: String) {
        readings(id).forEach { Together.leave(it.id) }
        say(id, Part.LEFT)
        Together.meetAll()
    }

    // ---------- with other Nooks ----------

    /** Somebody asks you into a club, over the Wi-Fi, through the mailbox or with a text. */
    @Synchronized
    fun invited(who: String, from: JSONObject) {
        val new = Group.of(from).copy(from = who, told = emptySet())
        if (!Circle.isId(new.id)) return
        val before = find(new.id)
        if (before != null && before.part(me) != Part.LEFT) return put(before.merge(new, me))
        // Without your name in it, it came as a text for whoever gets it.
        val mine = new.find(me) ?: Reader(me, Club.name, 1, Part.INVITED)
        if (mine.part != Part.INVITED || before != null && mine.stamp <= (before.find(me)?.stamp ?: 0)) return
        put(new.with(mine))
    }

    /** Clubs a member hasn't answered about. */
    fun invitedMember(id: String) = mine.filter { it.part(id) == Part.INVITED }

    fun told(id: String, who: String) = change(id) { it.copy(told = it.told + who) }

    /** All you know about a club, for the others in it. */
    fun page(id: String): JSONObject? {
        // Your name may have changed.
        find(id)?.find(me)?.let { if (it.part == Part.JOINED && it.name != Club.name) say(id, Part.JOINED) }
        val group = find(id) ?: return null
        val reads = if (group.part(me) != Part.JOINED) emptyList() else Together.circles.all.filter { it.club == id && it.part(me) == Part.JOINED }
        return JSONObject().put("from", me).put("group", group.shared()).put("reads", JSONArray(reads.map { Together.notice(it) }))
    }

    fun learn(id: String, page: JSONObject, who: String) {
        val other = Group.of(page.getJSONObject("group"))
        if (other.id != id) return
        change(id) { it.merge(other, me) }
        if (find(id)?.part(me) != Part.JOINED) return
        page.optJSONArray("reads").objects().forEach { Together.offered(id, who, it) }
    }

    /** On the main thread. [now] when something is new. */
    fun meet(nooks: List<Nook>, now: Boolean) {
        if (now) asked.clear()
        val time = System.currentTimeMillis()
        for (nook in nooks) for (group in all) {
            val other = group.find(nook.id) ?: continue
            val mine = group.part(me)
            val asks = other.part == Part.INVITED && nook.id !in group.told
            val member = Club.members.find(nook.id)
            if (nook.port <= 0 || mine == Part.INVITED || asks && (mine == Part.LEFT || member == null)) continue
            val name = group.id + nook.id
            if (time - (asked[name] ?: 0) < PAUSE_MS) continue
            asked[name] = time
            worker.execute {
                try {
                    if (asks) {
                        Link.ask(nook.address, nook.port, "/club", member!!.key.unhex(), me, nook.id, JSONObject().put("do", "club").put("group", group.shared()).put("quiet", true)).file.close()
                        told(group.id, nook.id)
                    } else {
                        val question = page(group.id)!!.put("quiet", true)
                        val answer = Link.ask(nook.address, nook.port, "/group/${group.id}", group.secret.unhex(), me, nook.id, question).run {
                            file.close()
                            text
                        }
                        if (answer.has("group")) learn(group.id, answer, nook.id)
                    }
                } catch (e: Exception) {
                    Log.i(TAG, "${nook.id}: $e")
                    main.post { asked.remove(name) }
                }
            }
        }
    }
}
