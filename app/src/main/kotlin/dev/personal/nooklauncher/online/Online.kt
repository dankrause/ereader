package dev.personal.nooklauncher.online

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.BookStore
import dev.personal.nooklauncher.books.Covers
import dev.personal.nooklauncher.books.Epub
import dev.personal.nooklauncher.books.Theirs
import dev.personal.nooklauncher.books.annotations
import dev.personal.nooklauncher.books.fileName
import dev.personal.nooklauncher.books.freeFile
import dev.personal.nooklauncher.books.highlightsOf
import dev.personal.nooklauncher.catalogs.Catalog
import dev.personal.nooklauncher.catalogs.Net
import dev.personal.nooklauncher.catalogs.Owned
import dev.personal.nooklauncher.catalogs.Problem
import dev.personal.nooklauncher.club.objects
import dev.personal.nooklauncher.device.Pictures
import dev.personal.nooklauncher.system.hex
import dev.personal.nooklauncher.system.md5
import dev.personal.nooklauncher.system.online
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors
import okhttp3.HttpUrl
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

/**
 * The clubs of the online service. Everything you do is kept in a list first and shows at once; it goes out, and what is
 * new comes in, while the launcher is on screen: soon after you did something, otherwise at most every half hour. Then the
 * books go around. The service decides, see `service/`; what it said last is in [State]. Read by any thread.
 */
@SuppressLint("StaticFieldLeak") // the application context
object Online {
    private const val TAG = "Online"
    /** The covers of the clubs' books look like those of a catalog, see [Net.inside]. */
    private const val HOST = "clubs.invalid"
    private const val PAUSE_MS = 30 * 60_000L
    /** You read or wrote something, which isn't worth a connection each time. */
    private const val NEWS_MS = 5 * 60_000L
    /** Several things in a row go out together. */
    private const val SOON_MS = 1500L
    /** You look at a club: what it says may be this old. */
    private const val FRESH_MS = 60_000L
    /** After an exchange that failed. */
    private const val AGAIN_MS = 60_000L
    private const val MOST_ACTS = 40
    private const val MOST_MARKS = 400
    private const val MOST_FRESH = 500
    private const val MOST_NEWS = 5
    const val MOST_BYTES = 100L shl 20
    /** The Nook's own part of the storage must not run full. */
    private const val SPARE_BYTES = 150L shl 20

    private lateinit var context: Context
    private lateinit var prefs: Prefs
    private lateinit var store: BookStore
    private lateinit var service: Service
    lateinit var account: Account
        private set
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "clubs").apply { priority = Thread.MIN_PRIORITY + 1 } }
    private val porter = Executors.newSingleThreadExecutor { Thread(it, "club books").apply { priority = Thread.MIN_PRIORITY } }
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "club state").apply { priority = Thread.MIN_PRIORITY } }
    /** Tells the pages that something changed. */
    private var changed: () -> Unit = {}

    @Volatile private var state = State()
    /** With what you did since the last exchange. */
    @Volatile var clubs: List<OnlineClub> = emptyList()
        private set
    @Volatile var me: Me? = null
        private set
    /** Why the last exchange came to nothing. */
    @Volatile var problem = ""
        private set
    @Volatile var isBusy = false
        private set
    /** Books on their way, by checksum, in percent. */
    @Volatile var loading: Map<String, Int> = emptyMap()
        private set
    private var last = -PAUSE_MS
    private var failed = false

    fun prepare(from: Context, changed: () -> Unit) {
        context = from
        this.changed = changed
        prefs = Prefs(from)
        store = BookStore.get(from)
        service = Service(from)
        account = Account(prefs, service)
        if (account.exists) state = State.read(file)
        look()
        Net.inside[HOST] = ::cover
    }

    private val file get() = File(context.filesDir, "clubs.json")

    /** Whether this launcher knows a service at all. */
    val exists get() = service.exists
    /** Signed in, with a confirmed address. */
    val isIn get() = account.exists && account.isConfirmed
    var isOn: Boolean
        get() = prefs.clubsOnline
        set(value) {
            prefs.clubsOnline = value
            if (value) sync() else changed()
        }

    val uid get() = account.uid
    /** On the clock of the service, which decides about deadlines. */
    val now get() = System.currentTimeMillis() + state.ahead
    val met get() = state.met
    val news get() = state.news

    fun find(id: String) = clubs.firstOrNull { it.id == id }

    // ---------- the state ----------

    @Synchronized
    private fun change(how: (State) -> State) {
        val new = how(state)
        if (new === state) return
        state = new
        look()
        if (account.exists) writer.execute {
            // Only the latest one matters.
            if (state === new) try {
                State.write(file, new)
            } catch (e: IOException) {
                Log.e(TAG, "not saved", e)
            }
        }
        changed()
    }

    private fun look() {
        val now = state
        me = now.me?.let { Me(it) }
        val mine = account.uid
        clubs = now.clubs.map { (id, club) ->
            OnlineClub(id, now.queue.filter { it.text("club") == id }.fold(club) { all, act -> foresee(all, mine, act) })
        }.filter { club -> now.queue.none { it.text("club") == club.id && it.text("do") == "leave" } }.sortedBy { it.name.lowercase() }
        val open = clubs.mapNotNull { club -> club.current?.takeIf { mine !in it.out } }.map { copyFile(it.hash).path }.toSet()
        main.post { store.setClubOpen(open) }
    }

    private fun changeReads(club: String, book: String, how: (Reads) -> Reads) = change { now ->
        val name = State.nameOf(club, book)
        val before = now.reads[name] ?: Reads()
        val after = how(before)
        if (after == before && name in now.reads) now else now.copy(reads = now.reads + (name to after))
    }

    fun reads(club: String, book: String) = state.reads[State.nameOf(club, book)] ?: Reads()

    // ---------- what you do ----------

    private fun act(what: String, club: String, more: JSONObject.() -> Unit) =
        JSONObject().put("op", UUID.randomUUID().toString()).put("do", what).put("at", now).apply { if (club.isNotEmpty()) put("club", club) }.apply(more)

    /** Kept until the service has heard it, also without Wi-Fi. */
    fun act(what: String, club: OnlineClub? = null, more: JSONObject.() -> Unit = {}) {
        val new = act(what, club?.id.orEmpty(), more)
        change { it.copy(queue = it.queue.filter { old -> !replaces(new, old) } + new) }
        soon()
    }

    /** Only the last word counts where you can change your mind. */
    private fun replaces(new: JSONObject, old: JSONObject): Boolean {
        val keys = when (new.text("do")) {
            "vote" -> listOf("id")
            "rank", "target", "offer" -> emptyList()
            "sit", "rate" -> listOf("book")
            else -> return false
        }
        return !busyWith(old) && (keys + "do" + "club").all { new.text(it) == old.text(it) }
    }

    @Volatile private var sending: Set<String> = emptySet()
    private fun busyWith(act: JSONObject) = act.text("op") in sending

    /** What still waits to go out, such as "round" in a club. */
    fun waiting(club: String, vararg what: String) = state.queue.filter { it.text("club") == club && it.text("do") in what }

    fun waitsFor(what: String, key: String, value: String) = state.queue.any { it.text("do") == what && it.text(key) == value }

    /** For what can't wait, such as a new club. [done] gets the answer, or null and the reason, on the main thread. */
    fun ask(what: String, more: JSONObject.() -> Unit, done: (Any?, String) -> Unit) {
        val act = act(what, "", more)
        worker.execute {
            var said: Any? = null
            val why = try {
                exchange(listOf(act)) { said = it }
            } catch (t: Throwable) {
                Log.i(TAG, "$what: $t")
                Net.describe(t)
            }
            main.post { done(if (why.isEmpty()) said ?: true else null, why) }
        }
    }

    fun forgetNews(one: News) = change { it.copy(news = it.news - one) }

    fun share(club: OnlineClub, book: ClubBook, on: Boolean) {
        if (on) copy(club, book)?.let { store.setKept(it, false) }
        changeReads(club.id, book.id) { it.copy(shares = on) }
        soon()
    }

    fun looked(club: String, book: String) {
        if (reads(club, book).fresh.isNotEmpty()) changeReads(club, book) { it.copy(fresh = emptySet()) }
    }

    fun isAtHome(club: String) = club !in state.hidden

    fun setAtHome(club: String, on: Boolean) = change { it.copy(hidden = if (on) it.hidden - club else it.hidden + club) }

    // ---------- signing in ----------

    /** Runs something of [account] away from the main thread. [done] gets nothing when it went well, or the reason why not. */
    fun signIn(work: Account.() -> Unit, done: (String) -> Unit) = worker.execute {
        val why = try {
            account.work()
            ""
        } catch (t: Throwable) {
            Log.i(TAG, "account: $t")
            Net.describe(t)
        }
        main.post {
            if (why.isEmpty() && isIn) sync()
            done(why)
            changed()
        }
    }

    /** Notes, places and books stay; the clubs come back with the next sign-in. */
    fun signOut() {
        account.signOut()
        change { State() }
        writer.execute { listOf(file, File(file.path + ".old")).forEach { it.delete() } }
        problem = ""
        changed()
    }

    // ---------- when to connect ----------

    /** From the clock of the status bar, and when the launcher appears. On the main thread. */
    fun minute() {
        if (!isIn || !isOn || isBusy || !online(context)) return
        val passed = SystemClock.elapsedRealtime() - last
        val pause = if (failed) AGAIN_MS else if (state.queue.isNotEmpty()) 0 else if (hasNews()) NEWS_MS else PAUSE_MS
        if (passed > pause) sync()
    }

    /** For the pages of the clubs, which should show what is so now. On the main thread. */
    fun freshen() {
        if (isIn && isOn && !isBusy && online(context) && SystemClock.elapsedRealtime() - last > FRESH_MS) sync()
    }

    /** However long ago the last exchange was. On the main thread. */
    fun lookNow() {
        if (isIn && isOn && !isBusy && online(context)) sync()
    }

    private val later = Runnable { if (isIn && isOn && online(context)) sync() }

    private fun soon() = main.post {
        main.removeCallbacks(later)
        main.postDelayed(later, SOON_MS)
    }

    fun sync() {
        if (!isIn) return
        isBusy = true
        last = SystemClock.elapsedRealtime()
        changed()
        worker.execute {
            try {
                exchange(emptyList()) { }
                failed = false
                problem = ""
            } catch (t: Throwable) {
                Log.w(TAG, "no exchange", t)
                failed = true
                problem = Net.describe(t)
            } finally {
                isBusy = false
                changed()
            }
            carry()
        }
    }

    // ---------- the exchange ----------

    /** Something about you that only the latest version of counts of, and what to remember once it has arrived. */
    private class Word(val act: JSONObject, val arrived: () -> Unit)

    /** Everything that waits, both ways. [now] goes first, and [said] gets its answer. Returns what was wrong with that. */
    private fun exchange(now: List<JSONObject>, said: (Any?) -> Unit): String {
        var first = now
        var why = ""
        for (round in 1..MOST_ROUNDS) {
            val queue = state.queue.take(MOST_ACTS)
            sending = queue.map { it.text("op") }.toSet()
            try {
                val words = words()
                val question = JSONObject().put("name", account.name)
                    .put("since", JSONObject().put("me", state.me?.optLong("rev") ?: 0).put("clubs", JSONObject(state.clubs.mapValues { it.value.optLong("rev") })))
                    .put("acts", JSONArray(first + queue + words.map { it.act })).put("notes", wanted())
                val answer = talk("/sync", question).use { JSONObject(it.body()!!.string()) }
                val results = answer.getJSONArray("results").objects().associateBy { it.text("op") }
                for (act in first) results[act.text("op")]?.let {
                    why = it.text("error")
                    if (why.isEmpty()) said(it.opt("result"))
                }
                learn(answer, queue, results)
                for (word in words) if (results[word.act.text("op")]?.has("error") == false) word.arrived()
                val more = answer.getJSONArray("notes").objects().any { learnNotes(it) }
                first = emptyList()
                if (!more && state.queue.isEmpty() && words.size < MOST_WORDS) return why
            } finally {
                sending = emptySet()
            }
        }
        return why
    }

    private const val MOST_ROUNDS = 10
    private const val MOST_WORDS = 10

    /** With a new pass if the service doesn't like this one. */
    private fun talk(path: String, question: JSONObject): Response = try {
        service.ask(path, question, account.token())
    } catch (e: SignedOut) {
        account.refuse()
        service.ask(path, question, account.token())
    }

    private fun learn(answer: JSONObject, sent: List<JSONObject>, results: Map<String, JSONObject>) {
        val time = System.currentTimeMillis()
        val ops = sent.map { it.text("op") }.toSet()
        val left = sent.filter { it.text("do") == "leave" }.map { it.text("club") }.toSet()
        change { before ->
            val who = answer.optJSONObject("me") ?: before.me
            val mine = who?.optJSONArray("clubs").texts().toSet()
            val views = answer.optJSONObject("clubs").map { all, id -> all.getJSONObject(id) }
            val clubs = (before.clubs + views.mapValues { (id, view) -> join(before.clubs[id], view) }).filterKeys { it in mine }
            val refused = sent.mapNotNull { act ->
                results[act.text("op")]?.text("error")?.takeIf { it.isNotEmpty() }?.let { News(before.clubs[act.text("club")]?.optJSONObject("main")?.text("name").orEmpty(), it) }
            }
            val lost = before.clubs.filterKeys { it !in mine && it !in left }.values.map { News(it.optJSONObject("main")?.text("name").orEmpty(), "You aren’t in this club any more.") }
            before.copy(
                me = who, clubs = clubs, queue = before.queue.filter { it.text("op") !in ops }, news = (before.news + refused + lost).distinct().takeLast(MOST_NEWS),
                reads = before.reads.filterKeys { it.substringBefore('/') in mine }, hidden = before.hidden.filter { it in mine }.toSet(), ahead = answer.getLong("now") - time, met = time
            )
        }
        me?.let { account.learnName(it.name) }
    }

    /** Only the parts that changed come. */
    private fun join(before: JSONObject?, view: JSONObject): JSONObject {
        val all = JSONObject()
        for (from in listOfNotNull(before, view)) for (part in from.keys()) all.put(part, from.get(part))
        return all
    }

    // ---------- where you are, and what you wrote ----------

    /** The books of a club that you can still write in, as long as they are here. */
    private fun shelves(club: OnlineClub) = listOfNotNull(club.current) + club.shelf.filter { uid in it.members }

    private fun placeOf(book: Book): JSONObject {
        val place = store.reading(book.key).place
        return JSONObject().put("page", place?.page ?: book.page).put("pages", place?.pages ?: book.pages).put("heading", place?.heading ?: book.heading).put("done", book.finished)
    }

    private fun sharesNow(reads: Reads, book: Book) = reads.shares == true && !book.isPrivate && !store.reading(book.key).kept

    private fun hasNews() = clubs.any { club ->
        shelves(club).any { b ->
            val book = copy(club, b) ?: return@any false
            val reads = reads(club.id, b.id)
            b === club.current && book.page > 0 && placeOf(book).toString() != reads.place || sharesNow(reads, book) && store.reading(book.key).revised != reads.revised
        }
    }

    private fun words(): List<Word> {
        val all = ArrayList<Word>()
        for (club in clubs) for (b in shelves(club)) {
            if (all.size >= MOST_WORDS) return all
            val book = copy(club, b) ?: continue
            decideSharing(club, b, book)
            val reads = reads(club.id, b.id)
            val place = placeOf(book)
            if (b === club.current && place.getInt("page") > 0 && place.toString() != reads.place) {
                val act = act("place", club.id) { put("book", b.id) }
                for (name in place.keys()) act.put(name, place.get(name))
                all.add(Word(act) { changeReads(club.id, b.id) { it.copy(place = place.toString()) } })
            }
            notes(club, b, book, reads)?.let { all.add(it) }
        }
        return all
    }

    /** What you wrote in a book before a club read it isn't shown to anybody without asking you. */
    private fun decideSharing(club: OnlineClub, b: ClubBook, book: Book) {
        if (reads(club.id, b.id).shares != null) return
        val mine = annotations(book, store.reading(book.key), uid, "")
        changeReads(club.id, b.id) { it.copy(shares = b === club.current && mine.isEmpty) }
    }

    /** What changed in your annotations since the club last got them; nothing at all when you don't share them. */
    private fun notes(club: OnlineClub, b: ClubBook, book: Book, reads: Reads): Word? {
        val act = act("notes", club.id) { put("book", b.id) }
        if (!sharesNow(reads, book)) {
            if (reads.sent.isEmpty() && reads.about.isEmpty()) return null
            return Word(act.put("clear", true)) { changeReads(club.id, b.id) { it.copy(sent = emptyMap(), about = "", revised = 0) } }
        }
        val reading = store.reading(book.key)
        if (reading.revised == reads.revised && reads.revised != 0L) return null
        val mine = annotations(book, reading, uid, "")
        val people = club.names.keys
        val marks = mine.highlights.filter { it.answers.isEmpty() || it.answers.substringBefore(':') in people }.associateBy { it.made.toString() }
        val sums = marks.mapValues { md5(it.value.toString()) }
        val new = sums.filter { (made, sum) -> reads.sent[made] != sum }.keys.take(MOST_MARKS)
        val gone = reads.sent.keys - marks.keys
        val about = if (mine.note.isEmpty()) "" else md5(mine.note)
        val isAll = new.size < MOST_MARKS
        val done = { changeReads(club.id, b.id) { it.copy(sent = it.sent - gone + new.associateWith { made -> sums.getValue(made) }, about = about, revised = if (isAll) reading.revised else 0) } }
        if (new.isEmpty() && gone.isEmpty() && about == reads.about) {
            done()
            return null
        }
        if (new.isNotEmpty()) act.put("put", JSONArray(new.map { made ->
            val h = marks.getValue(made)
            JSONObject().put("made", h.made).put("text", h.text).put("note", h.note).put("page", h.page).put("heading", h.heading).put("chapter", h.chapter).put("from", h.from).put("to", h.to)
                .apply { if (h.answers.isNotEmpty()) put("answers", h.answers) }
        }))
        if (gone.isNotEmpty()) act.put("drop", JSONArray(gone.map { it.toLong() }))
        if (about != reads.about) act.put("about", mine.note)
        return Word(act, done)
    }

    // ---------- what the others wrote ----------

    /** Asked for only where you have the book. */
    private fun wanted() = JSONArray(clubs.flatMap { club ->
        (listOfNotNull(club.current) + club.shelf).filter { it === club.current || copy(club, it) != null }
            .map { JSONObject().put("club", club.id).put("book", it.id).put("since", reads(club.id, it.id).rev) }
    })

    private fun notesFile(club: String, book: String) = File(File(context.filesDir, "club-notes").apply { mkdirs() }, "$club-$book.json")

    /** Returns whether there is more. */
    private fun learnNotes(from: JSONObject): Boolean {
        val club = find(from.getString("club")) ?: return false
        val id = from.getString("book")
        val sets = from.getJSONArray("sets").objects()
        if (sets.isNotEmpty()) {
            val file = notesFile(club.id, id)
            val all = if (file.exists() && reads(club.id, id).rev > 0) JSONObject(file.readText()) else JSONObject()
            val fresh = HashSet<String>()
            for (set in sets) {
                val who = set.getString("who")
                val one = all.optJSONObject(who) ?: JSONObject().put("marks", JSONObject()).also { all.put(who, it) }
                val marks = one.getJSONObject("marks")
                for (made in set.optJSONArray("drop").texts()) marks.remove(made)
                for (mark in set.optJSONArray("put").objects()) {
                    val made = mark.getLong("made")
                    if (!marks.has("$made")) fresh.add(Theirs.nameOf(who, made))
                    marks.put("$made", mark)
                }
                if (set.has("about")) one.put("about", set.getString("about"))
            }
            val new = File(file.path + ".new")
            new.writeText(all.toString())
            new.renameTo(file)
            changeReads(club.id, id) { it.copy(fresh = (it.fresh + fresh).toList().takeLast(MOST_FRESH).toSet()) }
            club.book(id)?.let { publish(club, it) }
        }
        if (reads(club.id, id).rev != from.getLong("rev")) changeReads(club.id, id) { it.copy(rev = from.getLong("rev")) }
        return from.optBoolean("more")
    }

    /** Puts what the others wrote beside your annotations, under the key of the copy you read. */
    private fun publish(club: OnlineClub, b: ClubBook) {
        val file = notesFile(club.id, b.id)
        if (!file.exists()) return
        val key = copy(club, b)?.key ?: b.key
        val all = JSONObject(file.readText())
        store.take(all.keys().asSequence().toList().map { who ->
            val one = all.getJSONObject(who)
            val marks = one.getJSONObject("marks")
            val list = JSONArray(marks.keys().asSequence().toList().sortedBy { it.toLong() }.map { marks.getJSONObject(it) })
            val before = store.theirs[key].orEmpty().firstOrNull { it.member == who }
            Theirs(who, club.names[who] ?: "Somebody", key, b.title, b.authors, one.optString("about"), highlightsOf(list), maxOf(System.currentTimeMillis(), (before?.stamp ?: 0) + 1))
        }, direct = true)
    }

    /** What the others wrote in a book of a club, as far as it is here. */
    fun sets(club: OnlineClub, b: ClubBook): List<Theirs> = store.theirs[copy(club, b)?.key ?: b.key].orEmpty().filter { it.member in club.names && it.member != uid }

    /** New annotations since you last looked, by person. */
    fun fresh(club: OnlineClub, b: ClubBook): Map<Theirs, Int> = reads(club.id, b.id).fresh.let { fresh ->
        if (fresh.isEmpty()) emptyMap() else sets(club, b).associateWith { set -> set.highlights.count { Theirs.nameOf(set.member, it.made) in fresh } }.filterValues { it > 0 }
    }

    // ---------- the books ----------

    private fun copyFile(hash: String) = File(store.clubFolder, "$hash.epub")

    /** The copy you read a club's book in: your own, or the club's. Null while there is none on this Nook. */
    fun copy(club: OnlineClub, b: ClubBook): Book? {
        val own = reads(club.id, b.id).own.ifEmpty { state.files[b.hash].orEmpty() }
        if (own.isNotEmpty()) store.books.firstOrNull { it.path == own }?.let { return it }
        return clubCopy(b)
    }

    /** The club's own copy. */
    fun clubCopy(b: ClubBook): Book? = copyFile(b.hash).path.let { path -> store.clubBooks.firstOrNull { it.path == path } }

    /** A book of yours that seems to be the same. You decide whether it is, unless it is the very same file. */
    fun similar(club: OnlineClub, b: ClubBook): Book? {
        val reads = reads(club.id, b.id)
        if (reads.wantsFile || copy(club, b) != null) return null
        return Owned(store.books).find(b.entry)
    }

    fun useOwn(club: OnlineClub, b: ClubBook, book: Book?) {
        changeReads(club.id, b.id) { if (book == null) it.copy(wantsFile = true) else it.copy(own = book.path) }
        worker.execute {
            if (book != null) decideSharing(club, b, book)
            publish(club, b)
            carry()
        }
    }

    /** Your file for a book nobody else could send. */
    fun supply(club: OnlineClub, b: ClubBook, book: Book, done: (String) -> Unit) = worker.execute {
        val why = try {
            val file = shareable(book)
            val hash = md5(file)
            change { it.copy(files = it.files + (hash to book.path)) }
            changeReads(club.id, b.id) { it.copy(own = book.path) }
            act("supply", club) { put("book", b.id).put("hash", hash).put("size", file.length()) }
            ""
        } catch (e: Problem) {
            e.message.orEmpty()
        }
        main.post { done(why) }
    }

    private fun shareable(book: Book): File {
        val file = File(book.path)
        if (!file.isFile) throw Problem("This book can’t be read at the moment.")
        if (book.isPrivate) throw Problem("This book has the tag “private”, so it is never sent to anybody.")
        if (file.length() > MOST_BYTES) throw Problem("This book is too large to share. The limit is 100 MB.")
        val locked = try {
            Epub.isLocked(file)
        } catch (e: IOException) {
            throw Problem("This file is damaged.")
        }
        if (locked) throw Problem("This book has copy protection, so nobody else could open it. Choose another one.")
        return file
    }

    /** Puts a book forward, or makes it the next one. [what] is "round", "add" or "next". */
    fun nominate(club: OnlineClub, what: String, book: Book, note: String, days: Pair<Int, Int>, done: (String) -> Unit) = worker.execute {
        val why = try {
            val file = shareable(book)
            val hash = md5(file)
            val about = JSONObject().put("title", book.title).put("authors", book.authors).put("details", book.details).put("about", book.description).put("key", book.key)
                .put("isbn", isbnOf(book.key)).put("hash", hash).put("size", file.length()).put("pages", book.pages).put("note", note)
            val cover = smallCover(book)
            change { it.copy(files = it.files + (hash to book.path)) }
            act(what, club) {
                put("book", about).put("cover", cover)
                if (what == "round") put("addDays", days.first).put("voteDays", days.second)
            }
            ""
        } catch (t: Throwable) {
            Log.i(TAG, "not put forward", t)
            Net.describe(t)
        }
        main.post { done(why) }
    }

    /** Whether a book can go to others. [done] gets nothing if so, or the reason why not. */
    fun check(book: Book, done: (String) -> Unit) = worker.execute {
        val why = try {
            shareable(book)
            ""
        } catch (e: Problem) {
            e.message.orEmpty()
        }
        main.post { done(why) }
    }

    /** As text; empty without a cover. */
    private fun smallCover(book: Book): String {
        val file = Covers.file(context, book) ?: return ""
        val whole = Pictures.decode(300, 450) { file.inputStream() } ?: return ""
        val small = Pictures.fit(whole, 300, 450)
        for (quality in listOf(80, 60, 40)) {
            val out = ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (out.size() <= MOST_COVER) return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
        return ""
    }

    private const val MOST_COVER = 80_000

    private fun md5(file: File): String {
        val sum = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buffer = ByteArray(65_536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                sum.update(buffer, 0, n)
            }
        }
        return sum.digest().hex()
    }

    /** Brings and gets the files that are missing, one after the other. */
    private fun carry() = porter.execute {
        try {
            tidy()
            // As soon as a book is here, so that its page doesn't say one thing now and another after the next exchange.
            for (club in clubs) club.current?.let { b -> copy(club, b)?.let { decideSharing(club, b, it) } }
            for (club in clubs) for (b in listOfNotNull(club.current, club.next)) {
                if (!online(context)) return@execute
                try {
                    carry(club, b)
                } catch (e: IOException) {
                    // The next exchange tries again, and goes on where this one ended.
                    Log.i(TAG, "“${b.title}”: $e")
                } finally {
                    progress(b.hash, null)
                }
                if (b === club.current) copy(club, b)?.let { decideSharing(club, b, it) }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "books", t)
        }
    }

    private fun carry(club: OnlineClub, b: ClubBook) {
        if (b.isWaiting && b.to == uid) return bring(club, b)
        if (!b.isThere || uid in b.out || copy(club, b) != null) return
        val same = similar(club, b)
        if (same != null) {
            if (md5(File(same.path)) == b.hash) useOwn(club, b, same)
            return
        }
        get(club, b)
    }

    private fun bring(club: OnlineClub, b: ClubBook) {
        if (waiting(club.id, "sent").any { it.text("book") == b.id }) return
        val file = File(state.files[b.hash] ?: copy(club, b)?.path ?: return)
        if (!file.isFile) return
        val hash = md5(file)
        // Changed since, perhaps by Calibre.
        if (hash != b.hash) {
            change { it.copy(files = it.files + (hash to file.path)) }
            return act("supply", club) { put("book", b.id).put("hash", hash).put("size", file.length()) }
        }
        progress(b.hash, 0)
        try {
            service.bring(club.id, b.hash, file, account::token) { progress(b.hash, (it * 100 / maxOf(1, file.length())).toInt().coerceIn(0, 99)) }
        } catch (e: Problem) {
            // It may have arrived the last time, without us hearing of it. The service knows.
            Log.i(TAG, "not brought: $e")
        }
        act("sent", club) { put("book", b.id).put("hash", b.hash) }
    }

    /** For a book the club has finished, or one you sat out. */
    fun getNow(club: OnlineClub, b: ClubBook) = porter.execute {
        try {
            get(club, b)
        } catch (e: IOException) {
            problem = Net.describe(e)
        } finally {
            progress(b.hash, null)
        }
    }

    private fun get(club: OnlineClub, b: ClubBook) {
        val file = copyFile(b.hash)
        if (!file.exists()) {
            store.clubFolder.mkdirs()
            val part = File(file.path + ".part")
            if (store.clubFolder.usableSpace < b.size + SPARE_BYTES) throw Problem("Not enough space on the Nook for “${b.title}”.")
            progress(b.hash, 0)
            // An older version of the launcher may have left something longer.
            if (part.length() > b.size) part.delete()
            while (part.length() < b.size) {
                service.fetch(club.id, b.hash, part.length(), account.token()).use { response ->
                    val before = part.length()
                    FileOutputStream(part, true).use { response.body()!!.byteStream().copyTo(it) }
                    if (part.length() == before) throw IOException("nothing came")
                }
                progress(b.hash, (part.length() * 100 / maxOf(1, b.size)).toInt().coerceIn(0, 99))
            }
            if (md5(part) != b.hash) {
                part.delete()
                throw IOException("damaged on the way")
            }
            part.renameTo(file)
        }
        Log.i(TAG, "got “${b.title}”, ${file.length()} bytes")
        store.fileAdded(file)
        publish(club, b)
        // It can be opened now, and what the others wrote is wanted.
        look()
        soon()
        changed()
    }

    private fun progress(hash: String, percent: Int?) {
        val before = loading
        loading = if (percent == null) before - hash else before + (hash to percent)
        if (loading != before) changed()
    }

    /** Copies that no club of yours knows any more. One you have opened is yours to finish, so it goes into the library first. */
    private fun tidy() {
        val known = clubs.flatMap { listOfNotNull(it.current, it.next) + it.shelf }.map { it.hash }.toSet()
        val gone = store.clubFolder.listFiles().orEmpty().filter { it.name.substringBefore('.') !in known }
        // Before the first exchange after signing in, nothing is known yet.
        if (state.met == 0L || gone.isEmpty()) return
        val done = gone.filter { file ->
            // Not known yet, perhaps because the library is still being read. The next time will do.
            val copy = store.find(file.path) ?: return@filter !file.name.endsWith(".epub")
            try {
                if (copy.opened > 0 && store.books.none { it.key == copy.key }) keep(copy)
                true
            } catch (e: IOException) {
                Log.w(TAG, "“${copy.title}” stays with the clubs", e)
                false
            }
        }
        done.forEach { it.delete() }
        store.filesGone(done.map { it.path })
    }

    /** What you wrote stays, and shows again if you get the book once more. */
    fun removeCopy(b: ClubBook) = porter.execute {
        val file = copyFile(b.hash)
        file.delete()
        store.filesGone(listOf(file.path))
        changed()
    }

    /** A copy for your library, which stays whatever the club does. [done] gets how it went. */
    fun addToLibrary(copy: Book, done: (String) -> Unit) = porter.execute {
        val words = try {
            keep(copy)
            "It’s in your library now."
        } catch (e: IOException) {
            Log.w(TAG, "not added", e)
            (e as? Problem)?.message ?: "The storage can’t be used right now."
        }
        main.post { done(words) }
    }

    private fun keep(copy: Book) {
        val from = File(copy.path)
        val folder = File(Environment.getExternalStorageDirectory(), "NOOK/My Files").apply { mkdirs() }
        if (folder.usableSpace < from.length() + (1 shl 20)) throw Problem("Not enough space on the Nook.")
        val part = File(context.externalCacheDir ?: throw Problem("The storage can’t be used right now."), "${from.name}.part")
        from.copyTo(part, overwrite = true)
        val target = freeFile(folder, fileName(copy.title + if (copy.authors.isEmpty()) "" else " - " + copy.authors))
        if (!part.renameTo(target)) throw Problem("The book couldn’t be saved.")
        store.fileAdded(target)
        // From now on the clubs read this one, as it is the same file.
        change { it.copy(files = it.files + (from.nameWithoutExtension to target.path)) }
    }

    // ---------- covers and stories ----------

    fun coverUrl(club: String, book: String, code: String = "") = "http://$HOST/$club/$book" + if (code.isEmpty()) "" else "?code=" + code.replace(" ", "")

    val catalog get() = Catalog("Book club", "http://$HOST/")

    private fun cover(url: HttpUrl, @Suppress("UNUSED_PARAMETER") headers: Map<String, String>): Response {
        val (club, book) = url.pathSegments()
        return talk("/cover", JSONObject().put("club", club).put("book", book).put("code", url.queryParameter("code").orEmpty()))
    }

    /** How a finished book was chosen, and what was decided while the club read it. Null with the reason when that can't be had. */
    fun story(club: OnlineClub, b: ClubBook, done: (JSONObject?, String) -> Unit) = worker.execute {
        val file = File(File(context.filesDir, "club-notes").apply { mkdirs() }, "story-${club.id}-${b.id}.json")
        var why = ""
        val story = try {
            // It doesn't change any more.
            if (file.exists()) JSONObject(file.readText()) else talk("/archive", JSONObject().put("club", club.id).put("book", b.id)).use { response ->
                response.body()!!.string().also { file.writeText(it) }.let { JSONObject(it) }
            }
        } catch (t: Throwable) {
            why = Net.describe(t)
            null
        }
        main.post { done(story, why) }
    }

    // ---------- for other pages ----------

    /** The books the clubs read now, for the home page: those that are here and that you haven't finished. */
    fun atHome(): List<Book> = if (!prefs.clubsHome) emptyList() else clubs.filter { isAtHome(it.id) }
        .mapNotNull { club -> club.current?.takeIf { uid !in it.out }?.let { copy(club, it) } }.filter { !it.finished }.distinctBy { it.key }

    /** The club that reads a book now. */
    fun clubOf(book: Book): OnlineClub? = clubs.firstOrNull { club -> club.current?.let { copy(club, it)?.path } == book.path }
        ?: clubs.firstOrNull { club -> club.shelf.any { clubCopy(it)?.path == book.path } }

    /** Somebody waits for an answer of yours. */
    val badge get() = isIn && (me?.let { it.invites.isNotEmpty() || it.asking.isNotEmpty() } == true || clubs.any { waitsForYou(it) } || news.isNotEmpty())

    fun waitsForYou(club: OnlineClub) = club.offeredTo == uid || club.proposals.any { undecided(it) } || club.round?.let { undecided(it, club) } == true

    fun undecided(p: Proposal) = if (p.isAsked) p.who == uid else p.mine == null && !(p.kind == "ban" && p.who == uid)

    fun undecided(r: Round, club: OnlineClub) = if (r.isVote) r.mine == null else uid !in r.answers && waiting(club.id, "add").isEmpty()
}
