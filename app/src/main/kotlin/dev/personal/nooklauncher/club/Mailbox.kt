package dev.personal.nooklauncher.club

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.R
import dev.personal.nooklauncher.books.BookStore
import dev.personal.nooklauncher.catalogs.Catalog
import dev.personal.nooklauncher.catalogs.Downloads
import dev.personal.nooklauncher.catalogs.Net
import dev.personal.nooklauncher.catalogs.Problem
import dev.personal.nooklauncher.system.hex
import dev.personal.nooklauncher.system.md5
import dev.personal.nooklauncher.system.online
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Lets Nooks that are never there at the same time exchange the same things as those on one Wi-Fi. Each leaves one
 * sealed page for every member, every club and every circle in the [Depot], and reads those of the others when they are
 * new. Books only go there when somebody needs one. It looks while the launcher is on screen, at most every half hour,
 * or soon after you did something the others wait for. Where the mailbox is, is built into the launcher, or remembered
 * from an earlier version that had it.
 */
@SuppressLint("StaticFieldLeak") // the application context
object Mailbox {
    private const val TAG = "Mailbox"
    private const val PAUSE_MS = 30 * 60_000L
    private const val SOON_MS = 60_000L
    /** An invitation nobody answers. */
    private const val LETTER_MS = 14 * 86_400_000L

    private lateinit var context: Context
    private lateinit var prefs: Prefs
    private lateinit var store: BookStore
    private lateinit var api: ClubApi
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "mailbox").apply { priority = Thread.MIN_PRIORITY } }
    private lateinit var home: String

    /** Whether this launcher knows a mailbox at all. */
    val exists get() = home.isNotEmpty()
    @Volatile var isOn = false
        private set

    /** Why the last look came to nothing. */
    @Volatile var problem = ""
        private set
    @Volatile var isLooking = false
        private set
    /** On the clock of the wall, for people. */
    @Volatile var looked = 0L
        private set
    private var last = -PAUSE_MS
    private var wanted = false

    fun prepare(from: Context) {
        context = from
        prefs = Prefs(from)
        store = BookStore.get(from)
        api = ClubApi(from)
        prefs.forgetOldMailbox()
        val built = from.getString(R.string.mailbox)
        if (built.isNotEmpty()) {
            prefs.mailAddress = built
            prefs.mailPass = from.getString(R.string.mailbox_pass)
        }
        home = prefs.mailHome ?: prefs.mailAddress
        isOn = exists && !prefs.mailOff
        looked = prefs.mailLooked
    }

    fun turn(on: Boolean) {
        prefs.mailOff = !on
        isOn = exists && on
        problem = ""
        if (on) look() else Club.changed()
    }

    private fun depot() = Depot(context, home, prefs.mailPass)

    // ---------- when to look ----------

    /** From the clock of the status bar, and when the launcher appears. On the main thread. */
    fun minute() {
        val passed = SystemClock.elapsedRealtime() - last
        if (isOn && !isLooking && Club.inFront && online(context) && passed > if (wanted) SOON_MS else PAUSE_MS) look()
    }

    /** Something is new for the others. */
    fun soon() = main.post { wanted = true }

    fun look() {
        if (!isOn || isLooking) return
        isLooking = true
        wanted = false
        last = SystemClock.elapsedRealtime()
        Club.changed()
        worker.execute {
            try {
                exchange(depot())
                looked = System.currentTimeMillis()
                prefs.mailLooked = looked
                problem = ""
            } catch (t: Throwable) {
                Log.w(TAG, "no exchange", t)
                problem = Net.describe(t)
            } finally {
                isLooking = false
                Club.changed()
            }
        }
    }

    // ---------- the exchange ----------

    /** What was read and written last, so that nothing goes over the network twice. */
    private class State(from: String?) {
        private val all = from?.let { JSONObject(it) } ?: JSONObject()
        /** The version of each page of others that has been read. */
        val seen: JSONObject = all.optJSONObject("seen") ?: JSONObject()
        /** A checksum of each page written. */
        val sent: JSONObject = all.optJSONObject("sent") ?: JSONObject()

        fun keepOnly(names: Set<String>) = listOf(seen, sent).forEach { map -> map.keys().asSequence().toList().filter { it !in names }.forEach { map.remove(it) } }

        override fun toString() = JSONObject().put("seen", seen).put("sent", sent).toString()
    }

    /** Every room this Nook has a say in. */
    private fun rooms() = Club.members.all.map { it.key } + Groups.all.map { it.secret } + Together.circles.all.map { it.secret } + letters()

    private fun exchange(depot: Depot) {
        val rooms = rooms()
        // Alone, there is nothing to ask for.
        if (rooms.isEmpty()) return
        val there = depot.look(rooms.map { room(it).room }).associateBy { it.name }
        val state = State(prefs.mailState)
        val written = HashSet<String>()
        try {
            for (letter in letters()) taken(depot, there.values, letter)
            for (member in Club.members.all) read(depot, there.values, state, room(member.key)) { fromMember(depot, there, member, it) }
            for (group in Groups.all) if (group.part(Club.id) != Part.INVITED) read(depot, there.values, state, room(group.secret)) { Groups.learn(group.id, it, it.getString("from")) }
            for (circle in Together.circles.all) {
                // Read once more after you join or decide to take annotations: until then they were left out.
                val how = if (circle.takes && circle.part(Club.id) == Part.JOINED) "" else "-"
                read(depot, there.values, state, room(circle.secret), how) { fromCircle(circle.id, it) }
            }
            for (member in Club.members.all) {
                val invited = Together.invitedMember(member.id)
                val clubs = Groups.invitedMember(member.id)
                write(depot, there, state, room(member.key), toMember(member, invited, clubs), written)
                invited.forEach { Together.told(it.id, member.id) }
                clubs.forEach { Groups.told(it.id, member.id) }
            }
            for (group in Groups.all) if (group.part(Club.id) != Part.INVITED) Groups.page(group.id)?.let { write(depot, there, state, room(group.secret), it, written) }
            for (circle in Together.circles.all) {
                if (circle.part(Club.id) == Part.INVITED) continue
                val room = room(circle.secret)
                val page = Together.page(circle.id) { room.page(it) in there } ?: continue
                write(depot, there, state, room, page, written)
                Together.lacking(circle.id)?.let { put(depot, there, room, room.book(BOOK), it) }
            }
            state.keepOnly(there.keys + written)
        } finally {
            prefs.mailState = state.toString()
        }
        getWanted(there)
    }

    private fun room(secret: String) = Room(secret.unhex())

    /** Reads what is new in one room. A page nobody can open is skipped, and must not stop the others. */
    private fun read(depot: Depot, there: Collection<Stored>, state: State, room: Room, how: String = "", use: (JSONObject) -> Unit) {
        for (file in there) {
            if (!room.isPage(file.name) || file.name == room.page(Club.id) || state.seen.optString(file.name) == file.id + how || file.size > ClubApi.MOST) continue
            try {
                use(page(depot, room, file.name) ?: continue)
            } catch (e: Missing) {
                // Replaced just now.
                continue
            } catch (e: JSONException) {
                Log.i(TAG, "a page that makes no sense")
            }
            state.seen.put(file.name, file.id + how)
        }
    }

    /** Null when nobody with the secret wrote it. */
    private fun page(depot: Depot, room: Room, name: String): JSONObject? {
        // All of it first, so that a broken connection isn't taken for a damaged page.
        val sealed = depot.read(name).use { it.readBytes() }
        return try {
            JSONObject(room.open(name, sealed.inputStream()).reader().readText())
        } catch (e: IOException) {
            Log.w(TAG, "a damaged page: $e")
            null
        }
    }

    private fun write(depot: Depot, there: Map<String, Stored>, state: State, room: Room, page: JSONObject, written: MutableSet<String>) {
        val name = room.page(Club.id)
        written.add(name)
        val text = page.toString()
        val sum = md5(text)
        val before = there[name]
        if (before != null && state.sent.optString(name) == sum && depot.now - before.time < Room.RENEW_MS) return
        send(depot, room, name) { it.write(text.toByteArray()) }
        state.sent.put(name, sum)
    }

    /** A sealed file first, because the length and the checksum have to be known. */
    private fun send(depot: Depot, room: Room, name: String, write: (OutputStream) -> Unit) {
        val file = File(context.externalCacheDir ?: context.cacheDir, "mailbox.part")
        try {
            FileOutputStream(file).use { room.seal(name, it, write) }
            depot.write(name, file)
        } finally {
            file.delete()
        }
    }

    // ---------- books ----------

    private const val BOOK = "book"

    private fun put(depot: Depot, there: Map<String, Stored>, room: Room, name: String, path: String) {
        val file = File(path)
        if (name in there || !file.isFile) return
        send(depot, room, name) { out ->
            out.write((JSONObject().put("size", file.length()).toString() + "\n").toByteArray())
            file.inputStream().use { it.copyTo(out) }
        }
    }

    /**
     * A book out of the mailbox, from any thread but the main one. If it isn't there, it is asked for, and comes by
     * itself once somebody has put it in.
     */
    fun fetch(circle: Circle?, member: Member?, book: String, url: String): Talk.Answer {
        if (!isOn) throw Problem("${member?.name ?: "Nobody who has this book"} can’t be reached at the moment.")
        val room = room(circle?.secret ?: member!!.key)
        val name = room.book(if (circle != null) BOOK else book)
        val file: InputStream = try {
            room.open(name, depot().read(name))
        } catch (e: Missing) {
            changeWants { it + url }
            soon()
            throw Problem("Asked for. The book comes by itself, once ${member?.person ?: "somebody who has it"} has been online.")
        }
        val head = StringBuilder()
        while (true) file.read().let { if (it < 0) throw Problem("The book in the mailbox is damaged.") else it.toChar() }.let { if (it == '\n') null else it }?.let { head.append(it) } ?: break
        changeWants { it - url }
        // Always from the start: a sealed file can't be opened in the middle.
        return Talk.Answer(JSONObject().put("from", 0).put("size", JSONObject(head.toString()).getLong("size")).put("version", "mail"), file)
    }

    /** Books you asked for that have arrived. */
    private fun getWanted(there: Map<String, Stored>) {
        for (url in prefs.mailWants) {
            val (host, _, book) = url.removePrefix("http://${Shelf.HOST}/").split('/')
            val circle = Together.circles.find(host)
            val member = Club.members.find(host)
            val name = if (circle != null) room(circle.secret).book(BOOK) else if (member != null) room(member.key).book(book) else null
            val entry = circle?.let { Together.entry(it) } ?: Club.shelves[host]?.books?.firstOrNull { it.offers.firstOrNull()?.url == url }
            if (name == null) changeWants { it - url }
            if (name == null || name !in there || entry == null) continue
            changeWants { it - url }
            main.post { Downloads.get(context).start(entry, entry.offers[0], if (circle != null) Together.catalog(circle) else Catalog(member!!.name, Shelf.home(member.id))) }
        }
    }

    // ---------- pages ----------

    private fun toMember(member: Member, invited: List<Circle>, clubs: List<Group>) = JSONObject().put("from", Club.id).put("name", Club.name).put("clubs", JSONArray(clubs.map { it.shared() }))
        .put("circles", JSONArray(invited.map { Together.invitation(it) })).put("library", api.wholeLibrary(member))
        .put("mine", api.former(member)?.takeIf { it.toString().length < ClubApi.MOST / 3 }).put("had", JSONArray(prefs.clubFormer.sorted()))
        .put("wants", JSONArray(prefs.mailWants.map { it.removePrefix("http://${Shelf.HOST}/").split('/') }.filter { it[0] == member.id }.map { it[2] }.sorted()))

    private fun fromMember(depot: Depot, there: Map<String, Stored>, member: Member, page: JSONObject) {
        page.optJSONArray("clubs").objects().forEach { Groups.invited(member.id, it) }
        page.optJSONArray("circles")?.let { all -> for (i in 0 until all.length()) Together.invited(member.id, JSONObject().put("circle", all.getJSONObject(i))) }
        // Kept beside the books until you ask for it.
        page.optJSONObject("library")?.let { Club.learnShelf(member, it.put("mine", page.optJSONObject("mine"))) }
        page.optJSONArray("had")?.let { all -> if ((0 until all.length()).any { all.getString(it) == member.gives }) api.givenBack(member) }
        val room = room(member.key)
        page.optJSONArray("wants")?.let { all -> for (i in 0 until all.length()) all.getString(i).let { id -> api.sharedBook(member, id)?.let { put(depot, there, room, room.book(id), it.path) } } }
    }

    private fun fromCircle(id: String, page: JSONObject) {
        Together.learn(id, page, page.getString("from"))
        page.optJSONArray("invites")?.let { all -> for (i in 0 until all.length()) Together.invited(page.getString("from"), JSONObject().put("circle", all.getJSONObject(i))) }
    }

    // ---------- people far away ----------

    /** Those sent and not used yet, with when they were made. */
    private fun letters(): List<String> {
        val now = System.currentTimeMillis()
        changeLetters { all -> all.filter { now - it.substringAfter(':').toLong() < LETTER_MS }.toSet() }
        return prefs.mailLetters.map { it.substringBefore(':') }
    }

    // The web page, downloads and the mailbox each have their own thread, so one at a time.

    @Synchronized
    private fun changeLetters(change: (Set<String>) -> Set<String>) {
        val before = prefs.mailLetters
        change(before).let { if (it != before) prefs.mailLetters = it }
    }

    @Synchronized
    private fun changeWants(change: (Set<String>) -> Set<String>) {
        val before = prefs.mailWants
        change(before).let { if (it != before) prefs.mailWants = it }
    }

    /** Text that connects whoever pastes it on their Nook, and asks them into a club if you like. Null while the mailbox is off. */
    fun letter(club: String): String? {
        if (!isOn) return null
        val group = Groups.mine.firstOrNull { it.id == club }
        val secret = Secret.random(32).hex()
        changeLetters { it + "$secret:${System.currentTimeMillis()}" }
        return Letter(secret, Club.id, Club.name, group?.shared()?.toString().orEmpty()).toString()
    }

    /** Takes such a text. The answer is for people. */
    fun accept(text: String): String {
        if (!isOn) throw Problem("Turn on the online mailbox first, on the Book club page of the Nook.")
        val letter = Letter.of(text) ?: throw Problem("This isn’t an invitation, or a part of it is missing.")
        if (letter.from == Club.id) throw Problem("This is your own invitation. Send it to somebody else.")
        val club = letter.club.takeIf { it.isNotEmpty() }?.let { JSONObject(it) }
        val known = Club.members.find(letter.from) != null
        if (known && club == null) throw Problem("${letter.name} is a member already.")
        if (!known) join(letter.from, letter.name, letter.secret)
        if (club != null) Groups.invited(letter.from, club)
        main.post { look() }
        return if (club == null) "${letter.name} is in your Book club now" else "The invitation to “${Group.cleanName(club.getString("name"))}” is on the Nook now"
    }

    private fun join(id: String, name: String, secret: String) {
        val now = System.currentTimeMillis()
        Club.members.put(Member(id, name.ifEmpty { "Nook" }, secret, books = true, notes = false, since = now))
        Club.changed()
    }

    /** Somebody has used an invitation of yours: their first page is in its room. */
    private fun taken(depot: Depot, there: Collection<Stored>, secret: String) {
        val room = room(secret)
        val file = there.firstOrNull { room.isPage(it.name) && it.name != room.page(Club.id) } ?: return
        val page = page(depot, room, file.name) ?: return
        val id = page.getString("from")
        if (Notice.isId(id) && id != Club.id && Club.members.find(id) == null) join(id, Notice.cleanName(page.getString("name")), secret)
        changeLetters { all -> all.filter { !it.startsWith(secret) }.toSet() }
    }
}
