package dev.personal.nooklauncher.club

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.BookStore
import dev.personal.nooklauncher.books.Theirs
import dev.personal.nooklauncher.books.annotationsText
import dev.personal.nooklauncher.catalogs.Catalog
import dev.personal.nooklauncher.catalogs.Entry
import dev.personal.nooklauncher.catalogs.Offer
import dev.personal.nooklauncher.catalogs.Owned
import dev.personal.nooklauncher.catalogs.Problem
import dev.personal.nooklauncher.system.BadRequest
import dev.personal.nooklauncher.system.hex
import java.io.IOException
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/** Somebody you can invite. */
class Guest(val id: String, val name: String)

/**
 * Reading one book with several people: the invitations, and what goes from Nook to Nook. Two that share a [Circle] tell
 * each other everything they know about it, also what others wrote. So each only has to meet one of the others now and
 * then. Nothing here is asked for by a timer: [Club] says when somebody is there.
 */
@SuppressLint("StaticFieldLeak") // the application context
object Together {
    private const val TAG = "Together"
    private val main = Handler(Looper.getMainLooper())
    /** Two Nooks that both stay on a launcher page don't ask each other more often. */
    private const val PAUSE_MS = 10 * 60_000L
    private const val MOST_FRESH = 500
    /** What you left is remembered for this long, so that the others hear about it. */
    private const val LEFT_MS = 60 * 86_400_000L

    private lateinit var context: Context
    private lateinit var store: BookStore
    lateinit var circles: Circles
        private set
    private val worker = Executors.newFixedThreadPool(2) { Thread(it, "together").apply { priority = Thread.MIN_PRIORITY } }
    /** When each Nook was last asked about each circle. The main thread's. */
    private val asked = HashMap<String, Long>()
    private val me get() = Club.id

    fun prepare(from: Context) {
        context = from
        store = BookStore.get(from)
        circles = Circles(from)
        val now = System.currentTimeMillis()
        for (c in circles.all) if (c.part(me) == Part.LEFT && now - (c.find(me)?.stamp ?: 0) > LEFT_MS) circles.remove(c.id)
    }

    /** Whether others may want to reach this Nook because of a book you read together. */
    val isNeeded get() = circles.all.any { it.part(me) != Part.LEFT } || Groups.all.any { it.part(me) != Part.LEFT }

    val invitations get() = circles.all.filter { it.part(me) == Part.INVITED }

    val reading get() = circles.all.filter { it.part(me) == Part.JOINED }

    fun of(book: Book): Circle? = Owned(listOf(book)).let { one -> reading.filter { one.find(it.book.entry) != null }.maxByOrNull { it.made } }

    /** Your copy, which may be another edition. */
    fun book(circle: Circle): Book? = Owned(store.books).find(circle.book.entry)

    fun title(book: Book) = Title(book.key, book.title, book.authors, book.details, book.size)

    private fun change(id: String, change: (Circle) -> Circle) {
        if (circles.change(id, change)) Club.changed()
    }

    private fun mine(id: String, change: (Reader) -> Reader) = change(id) { circle ->
        val before = circle.find(me) ?: return@change circle
        val now = change(before)
        if (now == before) circle else circle.with(now.copy(stamp = maxOf(System.currentTimeMillis(), before.stamp + 1)))
    }

    /** The others hear at once that you have the book now, so that they don't keep it ready for you. */
    fun arrived(id: String) {
        val circle = circles.find(id) ?: return
        if (circle.find(me)?.has == true || book(circle) == null) return
        refresh(id)
        meetAll()
    }

    /** What you say about yourself, brought up to date. */
    private fun refresh(id: String) {
        val circle = circles.find(id) ?: return
        if (circle.part(me) != Part.JOINED) return
        val book = book(circle)
        val place = book?.let { store.reading(it.key).place }?.let { Spotted(it.page, it.pages, it.heading) } ?: book?.takeIf { it.page > 0 }?.let { Spotted(it.page, it.pages, "") }
        mine(id) { it.copy(name = Club.name, has = book != null, place = if (it.hidesPlace) null else place, finished = book?.finished == true) }
    }

    // ---------- what you decide ----------

    /** Begins to read a book with others, and invites them. */
    fun begin(book: Book, guests: List<Guest>, shares: Boolean, open: Boolean, club: String = ""): String {
        val now = System.currentTimeMillis()
        val id = Secret.random(16).hex()
        if (shares) store.setKept(book, false)
        circles.put(Circle(id, Secret.random(32).hex(), title(book), me, open, now, listOf(Reader(me, Club.name, now, Part.JOINED, shares, has = true)), club))
        refresh(id)
        invite(id, guests)
        return id
    }

    fun invite(id: String, guests: List<Guest>) {
        change(id) { circle ->
            guests.filter { it.id != me && circle.find(it.id)?.part?.let { part -> part == Part.LEFT } != false }.fold(circle) { all, guest ->
                all.with(Reader(guest.id, guest.name, (all.find(guest.id)?.stamp ?: 0) + 1, Part.INVITED)).let { it.copy(told = it.told - guest.id) }
            }
        }
        meetAll()
    }

    /** Your answer to an invitation. */
    fun join(id: String, shares: Boolean, takes: Boolean, ahead: Boolean) {
        change(id) { it.copy(takes = takes) }
        mine(id) { it.copy(part = Part.JOINED, shares = shares) }
        val circle = circles.find(id) ?: return
        val key = book(circle)?.key ?: circle.book.key
        if (shares) store.setKept(key, false)
        if (ahead != store.reading(key).ahead) store.setAhead(key, ahead)
        refresh(id)
        meetAll()
    }

    /** Also for "No, thanks". What you have stays. */
    fun leave(id: String) {
        mine(id) { Reader(it.id, it.name, it.stamp, Part.LEFT) }
        meetAll()
    }

    fun share(id: String, on: Boolean) {
        circles.find(id)?.let { circle -> if (on) book(circle)?.let { store.setKept(it, false) } }
        mine(id) { it.copy(shares = on) }
    }

    fun take(id: String, on: Boolean) {
        change(id) { it.copy(takes = on) }
        if (on) Mailbox.soon()
    }

    fun hidePlace(id: String, on: Boolean) {
        mine(id) { it.copy(hidesPlace = on, place = null) }
        refresh(id)
    }

    fun setStop(id: String, end: Spotted) = mine(id) { it.copy(stop = Stop(System.currentTimeMillis(), end)) }

    fun pick(id: String, title: Title, on: Boolean) = mine(id) { it.copy(picks = it.picks.filter { p -> p.key != title.key } + if (on) listOf(title) else emptyList()) }

    fun like(id: String, key: String, on: Boolean) = mine(id) { it.copy(likes = if (on) it.likes + key else it.likes - key) }

    fun looked(id: String) = circles.change(id) { it.copy(fresh = emptySet()) }

    // ---------- what there is ----------

    /** What the others wrote in this book, as far as you have it. */
    fun sets(circle: Circle): List<Theirs> {
        val people = circle.readers.map { it.id }.toSet() - me
        return store.theirs[book(circle)?.key ?: circle.book.key].orEmpty().filter { it.member in people }
    }

    /** New annotations since you last looked, by person. */
    fun news(circle: Circle): Map<Theirs, Int> =
        sets(circle).associateWith { set -> set.highlights.count { Theirs.nameOf(set.member, it.made) in circle.fresh } }.filterValues { it > 0 }

    /** All sets this Nook can pass on, with the key the circle uses. */
    private fun known(circle: Circle): List<Theirs> = (book(circle)?.let { store.written(listOf(it)) }.orEmpty() + sets(circle)).map { it.copy(key = circle.book.key) }

    private fun stamps(circle: Circle) = (sets(circle).associate { it.member to it.stamp } + (me to Long.MAX_VALUE)).let { have ->
        // Those you don't want count as known.
        if (circle.takes) have else have + circle.readers.associate { it.id to Long.MAX_VALUE }
    }

    /** Like an entry of a catalog, so that its pages and downloads work for it too. */
    fun entry(circle: Circle): Entry = "http://${Shelf.HOST}/${circle.id}".let { home ->
        Entry(
            circle.book.title, listOf(circle.book.authors).filter { it.isNotEmpty() }, offers = listOf(Offer("$home/file/0", "", circle.book.size)), cover = "$home/cover/0",
            thumbnail = "$home/cover/0", details = circle.book.details, ids = listOf(circle.book.key)
        )
    }

    fun catalog(circle: Circle) = Catalog(circle.find(circle.from.ifEmpty { circle.by })?.name ?: "Book club", "http://${Shelf.HOST}/${circle.id}/")

    // ---------- with other Nooks ----------

    /** Somebody is there, or something is new. Talks to all who can be reached. On the main thread. */
    fun meetAll(now: Boolean = true) {
        // Those who aren't there yet are asked as soon as they are.
        if (now) {
            asked.clear()
            Mailbox.soon()
        }
        Groups.meet(Club.nooks, now)
        for (nook in Club.nooks) if (nook.port > 0) meet(nook)
    }

    /** Not more often than now and then. */
    private fun meet(nook: Nook) {
        val time = System.currentTimeMillis()
        for (circle in circles.all) {
            val other = circle.find(nook.id) ?: continue
            val part = circle.part(me)
            // A club's own page tells who may join.
            if (part == Part.INVITED || other.part == Part.INVITED && circle.club.isNotEmpty()) continue
            val name = circle.id + nook.id
            if (time - (asked[name] ?: 0) < PAUSE_MS) continue
            asked[name] = time
            val asksThem = other.part == Part.INVITED && nook.id !in circle.told
            if (part == Part.LEFT && asksThem) continue
            worker.execute {
                try {
                    if (asksThem) invite(circle.id, nook) else exchange(circle.id, nook)
                } catch (e: Exception) {
                    Log.i(TAG, "${nook.id}: $e")
                    // Tried again with the next sign of life.
                    main.post { asked.remove(name) }
                }
            }
        }
    }

    /** Members are asked with the key you two have, others with that of a circle you are both in. */
    private fun invite(id: String, nook: Nook) {
        val circle = circles.find(id) ?: return
        val question = JSONObject().put("do", "invite").put("circle", circle.invitation(newsText(circle))).put("quiet", true)
        val member = Club.members.find(nook.id)
        val shared = circles.all.firstOrNull { it.id != id && it.find(nook.id)?.part == Part.JOINED && it.part(me) == Part.JOINED }
        when {
            member != null -> Link.ask(nook.address, nook.port, "/club", member.key.unhex(), me, nook.id, question).file.close()
            shared != null -> Link.ask(nook.address, nook.port, "/circle/${shared.id}", shared.secret.unhex(), me, nook.id, question).file.close()
            else -> return
        }
        change(id) { it.copy(told = it.told + nook.id) }
    }

    private fun newsText(circle: Circle): String {
        val sets = known(circle).filter { circle.find(it.member)?.shares == true && !it.isEmpty }
        if (sets.isEmpty()) return ""
        return annotationsText(sets.sumOf { it.marked }, sets.sumOf { it.noted }) + ", from " + namesText(sets.map { if (it.member == me) Reader(me, Club.name, 0, Part.JOINED).person else circle.find(it.member)!!.person })
    }

    /** For somebody who isn't there: what they need to join. */
    fun invitation(circle: Circle) = circle.invitation(newsText(circle))

    /** Those a member hasn't answered. */
    fun invitedMember(id: String) = circles.all.filter { it.club.isEmpty() && it.find(id)?.part == Part.INVITED && it.part(me) == Part.JOINED }

    fun told(id: String, who: String) = change(id) { it.copy(told = it.told + who) }

    /**
     * What this Nook leaves in the mailbox for a circle: what it says about itself, and about those who have written
     * nothing there. [isThere] tells who has. Null when it has no say.
     */
    fun page(id: String, isThere: (String) -> Boolean): JSONObject? {
        refresh(id)
        val circle = circles.find(id) ?: return null
        val readers = circle.readers.filter { it.id == me || !isThere(it.id) }
        val sets = if (circle.part(me) != Part.JOINED) emptyList() else circle.toPass(known(circle), emptyMap()).filter { it.member == me || !isThere(it.member) }
        // Those who are no members can only be invited to another book here.
        val invites = circles.all.filter { other -> other.id != id && other.club.isEmpty() && other.part(me) == Part.JOINED && other.readers.any { it.part == Part.INVITED && Club.members.find(it.id) == null && circle.find(it.id) != null } }
        return JSONObject().put("from", me).put("readers", JSONArray(readers.map { it.toJson() })).put("sets", JSONArray(sets.map { it.toJson() }))
            .put("invites", JSONArray(invites.map { invitation(it) }))
    }

    /** The file, if somebody in the circle still needs the book and you may send it. */
    fun lacking(id: String): String? {
        val circle = circles.find(id)?.takeIf { it.part(me) == Part.JOINED } ?: return null
        if (circle.people.none { it.id != me && !it.has && it.part != Part.LEFT }) return null
        return book(circle)?.takeIf { !it.isPrivate }?.path
    }

    private fun exchange(id: String, nook: Nook) {
        refresh(id)
        val circle = circles.find(id) ?: return
        val answer = askAbout(circle, nook, JSONObject().put("do", "exchange").put("readers", readers(circle)).put("have", have(circle)))
        learn(id, answer, nook.id)
        val give = circles.find(id)?.takeIf { it.part(me) == Part.JOINED }?.let { it.toPass(known(it), stampsOf(answer.getJSONObject("have"))) }.orEmpty()
        // One by one, so that no single question gets too long.
        for (set in give) askAbout(circle, nook, JSONObject().put("do", "give").put("sets", JSONArray().put(set.toJson())))
    }

    private fun askAbout(circle: Circle, nook: Nook, question: JSONObject): JSONObject =
        Link.ask(nook.address, nook.port, "/circle/${circle.id}", circle.secret.unhex(), me, nook.id, question.put("quiet", true)).run {
            file.close()
            text
        }

    private fun readers(circle: Circle) = JSONArray(circle.readers.map { it.toJson() })

    private fun have(circle: Circle) = JSONObject().apply { for ((who, stamp) in stamps(circle)) put(who, stamp) }

    private fun stampsOf(from: JSONObject): Map<String, Long> = from.keys().asSequence().associateWith { from.getLong(it) }

    private fun names(set: Theirs) = set.highlights.map { Theirs.nameOf(set.member, it.made) }

    /** Takes in what somebody of the circle told. Also from what waits in a mailbox. */
    fun learn(id: String, from: JSONObject, who: String) {
        val readers = from.optJSONArray("readers")?.let { all -> (0 until all.length()).map { Reader.of(all.getJSONObject(it)) } }.orEmpty().filter { Notice.isId(it.id) }
        change(id) { it.merge(readers, me).copy(heard = System.currentTimeMillis()) }
        val circle = circles.find(id) ?: return
        if (!circle.takes || circle.part(me) != Part.JOINED) return
        val key = book(circle)?.key ?: circle.book.key
        val sets = from.optJSONArray("sets")?.let { all -> (0 until all.length()).map { Theirs.of(all.getJSONObject(it)) } }.orEmpty()
        val others = sets.filter { it.member != me && circle.find(it.member) != null }
        val had = sets(circle).flatMap { names(it) }.toSet()
        val new = others.flatMap { names(it) } - had
        // Two people may bring the same ones at the same time, so they are kept by name and not counted.
        if (new.isNotEmpty()) change(id) { it.copy(fresh = (it.fresh + new).toList().takeLast(MOST_FRESH).toSet()) }
        others.groupBy { it.member == who }.forEach { (direct, some) ->
            store.take(some.map { it.copy(key = key) }, direct)
        }
    }

    // ---------- answers, on threads of the server ----------

    fun answer(circle: Circle, who: String, text: JSONObject): JSONObject {
        val id = circle.id
        when (text.getString("do")) {
            "exchange" -> {
                refresh(id)
                learn(id, text, who)
                val now = circles.find(id) ?: throw BadRequest(403, "")
                val sets = if (now.part(me) == Part.JOINED) now.toPass(known(now), stampsOf(text.getJSONObject("have"))) else emptyList()
                return JSONObject().put("readers", readers(now)).put("have", have(now)).put("sets", JSONArray(sets.map { it.toJson() }))
            }
            "give" -> learn(id, text, who)
            "invite" -> invited(who, text)
            else -> return JSONObject().put("error", "The other Nook has an older launcher, which can’t do this.")
        }
        return JSONObject()
    }

    /** Somebody you know wants to read a book with you. */
    fun invited(who: String, text: JSONObject) {
        val new = Circle.of(text.getJSONObject("circle")).copy(takes = true, from = who, told = emptySet(), heard = System.currentTimeMillis(), fresh = emptySet())
        if (!Circle.isId(new.id) || new.part(me) != Part.INVITED) return
        val before = circles.find(new.id)
        if (before == null) circles.put(new) else circles.put(before.merge(new.readers, me).copy(from = who, news = new.news))
        Club.changed()
    }

    /** What everybody in the club hears about a book some of it read: enough to join, and nothing that changes all the time. */
    fun notice(circle: Circle) = circle.copy(readers = circle.readers.map { Reader(it.id, it.name, 0, it.part, it.shares, it.has) }).invitation(newsText(circle))

    /** Your club reads a book. Everybody in it may join, also those who came later. */
    fun offered(club: String, who: String, from: JSONObject) {
        val new = Circle.of(from).copy(takes = true, from = who, told = emptySet(), heard = System.currentTimeMillis(), fresh = emptySet())
        if (!Circle.isId(new.id) || new.club != club) return
        if (circles.find(new.id) != null) return change(new.id) { it.merge(new.readers, me) }
        val mine = new.find(me)
        if (mine != null && mine.part != Part.INVITED) return
        circles.put(new.with(Reader(me, Club.name, 1, Part.INVITED)))
        Club.changed()
    }

    /** The book or its cover from somebody who has it. Not on the main thread. */
    fun fetch(circle: Circle, question: JSONObject): Pair<String, Talk.Answer> {
        val first = listOf(circle.from, circle.by)
        val there = Club.nooks.filter { it.port > 0 && circle.find(it.id)?.has == true }.sortedBy { nook -> first.indexOf(nook.id).let { if (it < 0) 9 else it } }
        // From the mailbox if nobody is there, or none of them could send it.
        for (nook in there) try {
            return Pair(nook.id, Link.ask(nook.address, nook.port, "/circle/${circle.id}", circle.secret.unhex(), me, nook.id, question))
        } catch (e: Problem) {
            Log.i(TAG, "no book from ${nook.id}: $e")
        } catch (e: IOException) {
            Log.i(TAG, "no book from ${nook.id}: $e")
        }
        if (question.getString("do") != "file") throw Problem("Nobody is there.")
        return Pair(circle.id, Mailbox.fetch(circle, null, "", entry(circle).offers[0].url))
    }
}
