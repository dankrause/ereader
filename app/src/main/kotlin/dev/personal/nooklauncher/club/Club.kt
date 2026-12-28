package dev.personal.nooklauncher.club

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.BookStore
import dev.personal.nooklauncher.books.Theirs
import dev.personal.nooklauncher.books.annotationsText
import dev.personal.nooklauncher.books.asMine
import dev.personal.nooklauncher.books.personOf
import dev.personal.nooklauncher.catalogs.Entry
import dev.personal.nooklauncher.catalogs.Net
import dev.personal.nooklauncher.catalogs.Owned
import dev.personal.nooklauncher.catalogs.Problem
import dev.personal.nooklauncher.online.Online
import dev.personal.nooklauncher.system.BadRequest
import dev.personal.nooklauncher.system.HttpServer
import dev.personal.nooklauncher.system.WhileUsed
import dev.personal.nooklauncher.system.hex
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.net.ConnectException
import java.util.concurrent.Executors
import okhttp3.HttpUrl
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Okio
import org.json.JSONArray
import org.json.JSONObject

/** Two Nooks about to connect. Belongs to whoever holds the lock of [Club]; the pages only read it. */
class Encounter(val id: String, val name: String, val address: String, val port: Int, val meeting: Meeting, val promise: ByteArray) {
    val began = SystemClock.elapsedRealtime()
    /** Both know the number now. */
    @Volatile var ready = false
    /** Your yes has arrived there, and theirs here. */
    @Volatile var mine = false
    @Volatile var theirs = false
    var books = true
    var notes = false
    @Volatile var done = false
    /** Why it came to nothing. */
    @Volatile var failed: String? = null
    /** Their address at the online service, if they said it. */
    @Volatile var email = ""
    val person get() = personOf(name)
}

/**
 * The book club: other people's Nooks on the same network, to share books and notes with.
 *
 * Others can reach this Nook while a page of the Book club is open, and until [IDLE_MINUTES] after a member last used
 * the connection. Only that second case keeps the Nook awake. Finding each other is up to [Nearby]. Belongs to the main
 * thread, unless something says otherwise.
 */
@SuppressLint("StaticFieldLeak") // the application context
object Club {
    const val IDLE_MINUTES = 15
    private const val TAG = "Club"
    private const val IDLE_MS = IDLE_MINUTES * 60_000L
    /** Somebody who began to connect and never came back must not block others. */
    private const val MEET_MS = 60_000L
    private const val MOST_SEEN = 100
    private const val MINUTE_MS = 60_000L
    /** The new page comes first. */
    private const val AFTER_TURN_MS = 700L
    private val PORTS = 48621..48629

    private val main = Handler(Looper.getMainLooper())
    private val asker = Executors.newFixedThreadPool(2) { Thread(it, "club").apply { priority = Thread.MIN_PRIORITY + 1 } }
    private lateinit var context: Context
    private lateinit var prefs: Prefs
    private lateinit var nearby: Nearby
    private var server: HttpServer? = null
    @Volatile private var use: WhileUsed? = null

    /** From several threads. */
    lateinit var members: Members
        private set
    /** What this Nook says about itself; read by several threads. */
    @Volatile private lateinit var me: Notice
    val id get() = me.id
    /** With those of earlier Nooks of yours, whose annotations you got back. Answers may still be to those. */
    val ids get() = prefs.clubFormer + me.id + prefs.accountIds

    /** Members with whom the connection is kept, awake; from several threads. */
    @Volatile var active: Set<String> = emptySet()
        private set
    @Volatile var encounter: Encounter? = null
        private set

    /** Called when anything here changes. */
    var listener: (() -> Unit)? = null

    fun prepare(from: Context) {
        if (::nearby.isInitialized) return
        context = from.applicationContext
        prefs = Prefs(context)
        members = Members(context)
        me = Notice(prefs.clubId ?: Secret.random(Talk.ID).hex().also { prefs.clubId = it }, false, 0, name)
        // Needs the number of this Nook.
        Together.prepare(context)
        Mailbox.prepare(context)
        Online.prepare(context) { changed() }
        nearby = Nearby(context, { me }, { members.all }) { main.post { nooksChanged() } }
        Net.inside[Shelf.HOST] = ::fetch
        if (Mailbox.isOn) recallShelves()
        use = WhileUsed(context, "book club", IDLE_MS, ClubService::class.java) { disconnectAll() }
    }

    // ---------- on and off ----------

    /** Whether the launcher is on screen. */
    var inFront = false
        set(value) {
            field = value
            listen()
            serveOrNot()
            if (value) {
                Mailbox.minute()
                Online.minute()
            }
        }

    /** Whether one of the Book club's own pages is on screen. */
    var pageOpen = false
        set(value) {
            if (value == field) return
            field = value
            if (value) {
                Together.meetAll()
                serve()
                update()
                listen()
                nearby.look(now = true, closely = true)
            } else {
                door = false
                greeted.clear()
                serveOrNot()
                update()
                listen()
            }
        }

    /** Whether its first page is on screen, where somebody new can knock. */
    @Volatile var door = false

    /** Whether to look for Nooks on other pages too. */
    var looks: Boolean
        get() = prefs.clubLooks
        set(value) {
            prefs.clubLooks = value
            listen()
            serveOrNot()
        }

    /** Whether members may look at your books now. */
    @Volatile var isOpen = false
        private set

    /** While you read a book with others, they can also bring and get what belongs to it on other pages of the launcher, and in a book. */
    private fun serveOrNot() = if (pageOpen || active.isNotEmpty() || inFront && looks && Together.isNeeded) serve() else stopServing()

    private fun listen() = nearby.listen(pageOpen || inFront && looks)

    private var lastMinute = 0L

    /** After a page was turned in a book, where the clock of the status bar stands still. No timer: without turning nothing happens. */
    fun pageTurned() {
        if (SystemClock.elapsedRealtime() - lastMinute >= MINUTE_MS) main.postDelayed(whileReading, AFTER_TURN_MS)
    }

    private val whileReading = Runnable { if (inFront) minute() }

    /** Once a minute while the launcher is on screen, from the clock in its status bar or [pageTurned]. */
    fun minute() {
        lastMinute = SystemClock.elapsedRealtime()
        main.removeCallbacks(whileReading)
        nearby.look(now = pageOpen, closely = pageOpen)
        Together.meetAll(now = false)
        Mailbox.minute()
        Online.minute()
    }

    fun lookNow() {
        nearby.look(now = true, closely = true)
        Mailbox.look()
    }

    /** Nearby and online, each unless you turned it off. */
    fun lookEverywhere() {
        nearby.look(now = true, closely = pageOpen)
        Mailbox.look()
        Online.lookNow()
    }

    fun askAddress(address: String, failed: () -> Unit) = nearby.ask(address, failed)

    private fun serve() {
        if (server != null) return
        val api = ClubApi(context)
        try {
            server = HttpServer(PORTS) { api.answer(it) }
        } catch (e: IOException) {
            // Books can still be fetched from others.
            Log.w(TAG, "can't be reached", e)
            return
        }
        Log.i(TAG, "open, port ${server?.port}")
        update()
    }

    private fun stopServing() {
        val old = server ?: return
        server = null
        // Not on the main thread: closing sockets counts as network use there.
        asker.execute { old.close() }
        Log.i(TAG, "closed")
        update()
    }

    private fun update() {
        isOpen = pageOpen || active.isNotEmpty()
        val now = me.copy(port = server?.port ?: 0, name = if (isOpen) name else "")
        if (now == me) return
        me = now
        nearby.tell()
    }

    /** The name others see. */
    var name: String
        // Two that nobody named yet can still be told apart.
        get() = prefs.clubName ?: "Nook ${1000 + (prefs.clubId.orEmpty().hashCode() and 0xffff) % 9000}"
        set(value) {
            prefs.clubName = Notice.cleanName(value).ifEmpty { null }
            update()
            listener?.invoke()
        }

    // ---------- who is there ----------

    val nooks get() = nearby.all()

    fun nook(id: String) = nearby.find(id)

    /** Somebody invites you, a member is nearby, or a Nook you haven't seen on the Book club page yet. */
    val badge get() = Together.invitations.isNotEmpty() || Online.badge || nooks.any { members.find(it.id) != null || it.id !in prefs.clubSeen }

    private fun nooksChanged() {
        val all = nooks
        if (door && all.any { it.id !in prefs.clubSeen }) prefs.clubSeen = (all.map { it.id } + prefs.clubSeen).distinct().take(MOST_SEEN).toSet()
        for (nook in all) if (nook.port > 0) members.change(nook.id) { it.copy(address = nook.address, port = nook.port) }
        greet()
        Together.meetAll(now = false)
        listener?.invoke()
    }

    /** From any thread. */
    fun changed() = main.post {
        // Invited for the first time, or the last one was left.
        serveOrNot()
        listener?.invoke()
    }

    /** The first page came to the front. */
    fun openDoor() {
        if (door) return
        door = true
        // Later, because this page is still being built.
        main.post { nooksChanged() }
    }

    // ---------- talking to members ----------

    /** Someone is using the connection, so the time starts again. From any thread. */
    fun touch(id: String) {
        if (id !in active) {
            synchronized(this) { active = active + id }
            main.post {
                // The other side may want something too, also when this page is closed by then.
                if (active.isNotEmpty()) {
                    serve()
                    update()
                }
                listener?.invoke()
            }
        }
        use?.touch()
    }

    /** Asks a member, not on the main thread. [quiet] when nobody is using it, so that it doesn't keep the Nooks awake. */
    fun ask(member: Member, question: JSONObject, quiet: Boolean = false): Talk.Answer {
        val now = members.find(member.id) ?: throw Problem("${member.name} isn’t a member any more.")
        if (now.address.isEmpty()) throw Problem("${now.name} hasn’t been found yet.")
        val answer = try {
            Link.ask(now.address, now.port, "/club", now.key.unhex(), id, now.id, question.put("quiet", quiet))
        } catch (e: ConnectException) {
            main.post { nearby.lost(now.id) }
            throw Problem("${now.name} can’t be reached. Open the Book club there too.")
        }
        members.change(now.id) { it.copy(last = System.currentTimeMillis()) }
        if (!quiet) touch(now.id)
        return answer
    }

    fun disconnect(member: Member) {
        if (member.id !in active) return
        asker.execute {
            try {
                Link.ask(member.address, member.port, "/club", member.key.unhex(), id, member.id, JSONObject().put("do", "bye")).file.close()
            } catch (e: IOException) {
                // It will notice by itself, after a quarter of an hour.
            }
        }
        left(member.id)
    }

    /** The connection with this one has ended, on either side. From any thread. */
    fun left(id: String) {
        synchronized(this) { active = active - id }
        main.post { if (active.isEmpty()) disconnectAll() else listener?.invoke() }
    }

    private fun disconnectAll() {
        synchronized(this) { active = emptySet() }
        use?.end()
        serveOrNot()
        update()
        listener?.invoke()
    }

    fun remove(member: Member) {
        members.remove(member.id)
        synchronized(this) { shelves = shelves - member.id }
        BookStore.get(context).forget(member.id)
        asker.execute { shelfFile(member.id).delete() }
        disconnect(member)
        listener?.invoke()
    }

    // ---------- their books ----------

    /** What members show, by their id. */
    @Volatile var shelves: Map<String, Shelf> = emptyMap()
        private set
    /** Members already asked since the page was opened. */
    private val greeted = HashSet<String>()

    /** Asks reachable members what they have, once for each time the page is open. That doesn't count as use. */
    private fun greet() {
        if (!pageOpen) return
        for (member in members.all) {
            if (nook(member.id)?.isOpen != true || !greeted.add(member.id)) continue
            asker.execute {
                try {
                    fetchShelf(member, quiet = true)
                } catch (e: Exception) {
                    Log.i(TAG, "no shelf: $e")
                }
            }
        }
    }

    /** Asks what a member shows; quick when nothing has changed. Not on the main thread. */
    fun fetchShelf(member: Member, quiet: Boolean = false): Shelf {
        val before = shelves[member.id]
        val answer = ask(member, JSONObject().put("do", "library").put("known", before?.version.orEmpty()), quiet).run {
            file.close()
            text
        }
        val shelf = if (before != null && answer.optBoolean("same")) before else Shelf.read(member.id, answer)
        members.change(member.id) { it.copy(name = Notice.cleanName(shelf.name).ifEmpty { it.name }) }
        if (shelf !== before) refresh(member, shelf, quiet)
        synchronized(this) { shelves = shelves + (member.id to shelf) }
        changed()
        return shelf
    }

    /** The same, as it lay in the mailbox. Kept as a file, because it is only read when it is new. */
    fun learnShelf(member: Member, answer: JSONObject) {
        val shelf = Shelf.read(member.id, answer)
        members.change(member.id) { it.copy(name = Notice.cleanName(shelf.name).ifEmpty { it.name }) }
        shelfFile(member.id).writeText(answer.toString())
        val taken = BookStore.get(context).theirs.values.flatten().filter { it.member == member.id }.map { it.title }.toSet()
        // What you took follows their changes; what you didn't take only waits in the file.
        keep(member, setsOf(answer.optJSONArray("sets")).filter { it.title in taken && shelf.offered.orEmpty().any { o -> o.key == it.key } && hasOlder(it) })
        synchronized(this) { shelves = shelves + (member.id to shelf) }
        changed()
    }

    private fun setsOf(all: JSONArray?) = if (all == null) emptyList() else (0 until all.length()).map { Theirs.of(all.getJSONObject(it)) }

    private fun mine(set: Theirs, owned: Owned) = owned.find(Entry(set.title, listOf(set.authors), ids = listOf(set.key)))?.key ?: set.key

    private fun hasOlder(set: Theirs): Boolean {
        val store = BookStore.get(context)
        return store.theirs[mine(set, Owned(store.books))].orEmpty().any { it.member == set.member && it.stamp != set.stamp }
    }

    private fun keep(member: Member, sets: List<Theirs>) {
        val store = BookStore.get(context)
        val owned = Owned(store.books)
        store.take(sets.filter { it.member == member.id }.map { it.copy(key = mine(it, owned)) }, direct = true)
    }

    private fun shelfFile(id: String) = File(context.filesDir, "shelf-$id.json")

    /** Shows what members had when they were last online, until they are asked themselves. */
    private fun recallShelves() = asker.execute {
        for (member in members.all) try {
            val file = shelfFile(member.id)
            if (member.id in shelves || !file.exists()) continue
            val shelf = Shelf.read(member.id, JSONObject(file.readText()))
            synchronized(this) { if (member.id !in shelves) shelves = shelves + (member.id to shelf) }
        } catch (e: Exception) {
            Log.w(TAG, "a damaged shelf", e)
        }
        changed()
    }

    /** What was taken from a member before follows their changes. What they stop sharing stays here. */
    private fun refresh(member: Member, shelf: Shelf, quiet: Boolean) {
        val store = BookStore.get(context)
        val owned = Owned(store.books)
        val old = shelf.offered.orEmpty().filter { offered ->
            val key = owned.find(offered.entry)?.key ?: offered.key
            store.theirs[key].orEmpty().any { it.member == member.id && it.stamp != offered.stamp }
        }
        if (old.isNotEmpty()) fetchAnnotations(member, old.map { it.key }, quiet)
    }

    /** Your copy of a book may have another key than theirs; then it is kept under yours. */
    private fun fetchAnnotations(member: Member, keys: List<String>, quiet: Boolean) {
        val answer = ask(member, JSONObject().put("do", "annotations").put("keys", JSONArray(keys)), quiet).run {
            file.close()
            text
        }.getJSONArray("sets")
        keep(member, setsOf(answer))
    }

    /** Gets the annotations members have for these books of theirs. [failed] gets the reason, on the main thread. */
    fun take(wanted: List<Pair<Member, Offered>>, failed: (String) -> Unit) = wanted.groupBy({ it.first }, { it.second.key }).forEach { (member, keys) ->
        asker.execute {
            try {
                val file = shelfFile(member.id)
                if (nook(member.id)?.isOpen != true && Mailbox.isOn && file.exists()) keep(member, setsOf(JSONObject(file.readText()).optJSONArray("sets")).filter { it.key in keys })
                else fetchAnnotations(member, keys, quiet = false)
            } catch (t: Throwable) {
                Log.i(TAG, "no annotations", t)
                main.post { failed((t as? Problem)?.message ?: "${member.name} doesn’t answer. Try again.") }
            }
        }
    }

    /** What a member took from you when you had another Nook becomes yours again. [done] gets how it went, on the main thread. */
    fun getBack(member: Member, done: (String) -> Unit) = asker.execute {
        val words = try {
            val direct = nook(member.id)?.isOpen == true || !Mailbox.isOn
            val answer = if (direct) ask(member, JSONObject().put("do", "mine")).run {
                file.close()
                text
            } else shelfFile(member.id).takeIf { it.exists() }?.let { JSONObject(it.readText()).optJSONObject("mine") }
                ?: throw Problem("Nothing in the mailbox yet. ${member.person} has to give it back first, on the page of your Nook.")
            val sets = answer.getJSONArray("sets").let { all -> (0 until all.length()).map { Theirs.of(all.getJSONObject(it)) } }
            val store = BookStore.get(context)
            val owned = Owned(store.books)
            store.addReadings(sets.associate { set -> Pair(owned.find(Entry(set.title, listOf(set.authors), ids = listOf(set.key)))?.key ?: set.key, set.asMine()) }, emptyMap())
            main.post { for (set in sets) store.books.firstOrNull { it.key == set.key && it.note.isEmpty() && set.note.isNotEmpty() }?.let { store.setNote(it, set.note) } }
            prefs.clubFormer = prefs.clubFormer + answer.getString("former")
            // Through the mailbox, the next page says so.
            if (direct) ask(member, JSONObject().put("do", "thanks")).file.close() else Mailbox.soon()
            "You have them back: ${annotationsText(sets.sumOf { it.marked }, sets.sumOf { it.noted })}."
        } catch (t: Throwable) {
            Log.i(TAG, "nothing back", t)
            (t as? Problem)?.message ?: "${member.name} doesn’t answer. Try again."
        }
        main.post { done(words) }
    }

    /** Annotations for a book of yours that members offer and you haven't taken. */
    fun offers(book: Book): List<Pair<Member, Offered>> {
        val have = BookStore.get(context).theirs[book.key].orEmpty().map { it.member }
        val one = Owned(listOf(book))
        return members.all.filter { it.id !in have }.mapNotNull { member -> shelves[member.id]?.offered?.firstOrNull { one.find(it.entry) != null }?.let { Pair(member, it) } }
    }

    /** For opening someone's books. [done] gets them or the reason why not, on the main thread. */
    fun look(member: Member, done: (Shelf?, String) -> Unit) = asker.execute {
        val (shelf, why) = try {
            (shelves[member.id]?.takeIf { nook(member.id)?.isOpen != true && Mailbox.isOn } ?: fetchShelf(member)).let { Pair(it, if (it.books == null) "${member.name} shares no books with you." else "") }
        } catch (t: Throwable) {
            Log.i(TAG, "can't look", t)
            Pair(null, (t as? Problem)?.message ?: "${member.name} doesn’t answer. Try again.")
        }
        main.post { done(shelf?.takeIf { it.books != null }, why) }
    }

    /** Covers and books of members, asked for like those of a catalog, so that its pages and downloads work for them too. */
    private fun fetch(url: HttpUrl, headers: Map<String, String>): Response {
        val (host, what, book) = url.pathSegments()
        val from = headers["Range"]?.removePrefix("bytes=")?.removeSuffix("-")?.toLongOrNull() ?: 0
        val question = JSONObject().put("do", what).put("id", book).put("from", from).put("version", headers["If-Range"].orEmpty())
        val circle = Together.circles.find(host)
        val (who, answer) = if (circle != null) Together.fetch(circle, question)
        else {
            val member = members.find(host) ?: throw Problem("This Nook isn’t a member any more.")
            if (nook(host)?.isOpen == true || !Mailbox.isOn) Pair(host, ask(member, question))
            else if (what == "file") Pair("", Mailbox.fetch(null, member, book, "http://${Shelf.HOST}/$host/$what/$book"))
            else throw Problem("${member.name} isn’t here.")
        }
        val start = answer.text.getLong("from")
        // A long book is use too.
        val file = object : FilterInputStream(answer.file) {
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, len).also { if (members.find(who) != null && nook(who) != null) touch(who) }
        }
        return Response.Builder().request(Request.Builder().url(url).build()).protocol(Protocol.HTTP_1_1)
            .code(if (start > 0) 206 else 200).message("OK").header("ETag", answer.text.getString("version"))
            .body(ResponseBody.create(null, answer.text.getLong("size") - start, Okio.buffer(Okio.source(file)))).build()
    }

    // ---------- connecting ----------

    /** Begins to connect. [failed] gets the reason, on the main thread. */
    fun connect(nook: Nook, failed: (String) -> Unit) {
        val meeting = Meeting(id, starts = true)
        val e = Encounter(nook.id, nook.name, nook.address, nook.port, meeting, ByteArray(0))
        synchronized(this) {
            if (busy()) return
            encounter = e
        }
        val hello = JSONObject().put("id", id).put("name", name).put("port", server?.port ?: 0).put("promise", meeting.promise.hex())
        asker.execute {
            try {
                val answer = Link.plain(nook.address, nook.port, "/meet", hello)
                if (answer.getString("id") != nook.id) throw Problem("Another Nook has this address now. Look again.")
                meeting.meet(nook.id, answer.getString("open").unhex(), answer.getString("nonce").unhex())
                Link.plain(nook.address, nook.port, "/reveal", JSONObject().put("id", id).put("open", meeting.open.hex()).put("nonce", meeting.nonce.hex()))
                e.ready = true
                changed()
            } catch (t: Exception) {
                Log.i(TAG, "not connected: $t")
                synchronized(this) { if (encounter === e) encounter = null }
                main.post { failed((t as? Problem)?.message ?: "${nook.name} doesn’t answer. Try again.") }
            }
        }
    }

    private fun busy() = encounter?.let { !it.done && it.failed == null && (it.ready || SystemClock.elapsedRealtime() - it.began < MEET_MS) } == true

    /** Somebody new knocks. On a thread of the server, like the next three. */
    @Synchronized
    fun met(hello: JSONObject, from: String): JSONObject {
        val other = hello.getString("id")
        if (!Notice.isId(other) || other == id) throw BadRequest(400, "This isn’t a Nook.")
        if (!door) throw BadRequest(409, "Open the first page of the Book club on ${name} too.")
        if (busy()) throw BadRequest(409, "$name is connecting with someone at the moment.")
        val meeting = Meeting(id, starts = false)
        encounter = Encounter(other, Notice.cleanName(hello.getString("name")).ifEmpty { "Nook" }, from, hello.getInt("port"), meeting, hello.getString("promise").unhex())
        return JSONObject().put("id", id).put("open", meeting.open.hex()).put("nonce", meeting.nonce.hex())
    }

    @Synchronized
    fun revealed(hello: JSONObject): JSONObject {
        val e = encounter?.takeIf { it.id == hello.getString("id") && !it.ready && !it.meeting.starts && it.failed == null } ?: throw BadRequest(409, "Start again.")
        val open = hello.getString("open").unhex()
        val nonce = hello.getString("nonce").unhex()
        if (!Meeting.kept(e.promise, open, nonce)) {
            encounter = null
            throw BadRequest(403, "The keys don’t match. Start again.")
        }
        e.meeting.meet(e.id, open, nonce)
        e.ready = true
        changed()
        return JSONObject()
    }

    fun meetingKey(from: String) = encounter?.takeIf { it.id == from && it.ready && it.failed == null }?.meeting?.key

    /** The other person said yes or no. */
    @Synchronized
    fun answered(from: String, yes: Boolean, email: String): JSONObject {
        val e = encounter?.takeIf { it.id == from && it.failed == null } ?: return JSONObject().put("error", "Start again.")
        e.email = email.take(200)
        if (yes) e.theirs = true else if (!e.done) e.failed = "${e.name} said no."
        finish(e)
        return JSONObject()
    }

    /** You said yes. */
    fun agree(books: Boolean, notes: Boolean) {
        val e = encounter ?: return
        e.books = books
        e.notes = notes
        asker.execute {
            try {
                Link.ask(e.address, e.port, "/agree", e.meeting.key, id, e.id, JSONObject().put("do", "agree").put("email", if (Online.isIn) Online.account.email else "")).file.close()
                synchronized(this) {
                    e.mine = true
                    finish(e)
                }
            } catch (t: IOException) {
                e.failed = "${e.name} doesn’t answer any more."
                changed()
            }
        }
    }

    /** Both have to agree before either remembers the other. */
    private fun finish(e: Encounter) {
        if (e.mine && e.theirs && !e.done) {
            val now = System.currentTimeMillis()
            members.put(Member(e.id, e.name, e.meeting.key.hex(), e.books, e.notes, since = now, last = now, address = e.address, port = e.port, email = e.email))
            // Both do this, so nobody has to answer.
            if (e.email.isNotEmpty() && Online.isIn) Online.act("ask") { put("email", e.email) }
            e.done = true
            main.post { nearby.met(Nook(e.id, e.name, e.address, e.port, SystemClock.elapsedRealtime())) }
            Log.i(TAG, "a new member")
        }
        changed()
    }

    /** Leaves the page with the number: a no, unless it is done. */
    fun endMeeting() {
        val e = encounter ?: return
        encounter = null
        if (e.done || e.failed != null || !e.ready) return
        asker.execute {
            try {
                Link.ask(e.address, e.port, "/agree", e.meeting.key, id, e.id, JSONObject().put("do", "refuse")).file.close()
            } catch (t: IOException) {
                // Then it is over there as well.
            }
        }
    }
}

/** See [WhileUsed]. */
class ClubService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    // Not brought back by Android: without the launcher's memory there is nothing to go on with.
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY
}
