package dev.personal.nooklauncher.catalogs

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.books.BookStore
import dev.personal.nooklauncher.books.Group
import dev.personal.nooklauncher.books.Kind
import dev.personal.nooklauncher.system.online
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.Executors

/**
 * The pages of catalogs you follow. Looks for new books when you open Catalogs, at most once a day, or when Wi-Fi is
 * turned on, and hands those you want to [Downloads]. Never looks while the launcher is away.
 */
@SuppressLint("StaticFieldLeak") // the application context
object Follows {
    private const val TAG = "Follows"
    private const val TRIES = 3
    const val WHEN_OPENED = 0
    const val WHEN_ASKED = 1

    private lateinit var context: Context
    private val main = Handler(Looper.getMainLooper())
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "followed lists").apply { priority = Thread.MIN_PRIORITY } }
    /** Two, so that a server that doesn't answer can't hold up the others. */
    private val askers = Executors.newFixedThreadPool(2) { Thread(it, "new in catalogs").apply { priority = Thread.MIN_PRIORITY + 1 } }

    /** The page on screen; on the main thread. */
    var listener: (() -> Unit)? = null

    fun prepare(context: Context) {
        this.context = context.applicationContext
        writer.execute { all }
    }

    private val prefs by lazy { Prefs(context) }
    private val file by lazy { File(context.filesDir, "follows.json") }
    private val downloads get() = Downloads.get(context)

    private fun tell() = main.post { listener?.invoke() }

    // ---------- the list ----------

    /** Null until it is read. Only used in here, under the lock of this object. */
    private var kept: List<Follow>? = null
    private var isWriting = false

    val all: List<Follow>
        @Synchronized get() = kept ?: read().also { kept = it }

    fun find(address: String) = all.firstOrNull { it.address == address }

    private fun read(): List<Follow> {
        if (!file.isFile) return emptyList()
        return try {
            Following.decode(file.readText())
        } catch (e: Exception) {
            Log.w(TAG, "the list is damaged", e)
            file.renameTo(File(file.path + ".damaged"))
            emptyList()
        }
    }

    @Synchronized
    private fun change(to: (List<Follow>) -> List<Follow>) {
        val now = to(all)
        if (now == kept) return
        kept = now
        // Several changes in a row are written once.
        if (isWriting) return
        isWriting = true
        writer.execute { write() }
    }

    private fun change(address: String, to: (Follow) -> Follow) = change { all -> all.map { if (it.address == address) to(it) else it } }

    private fun write() {
        val now = synchronized(this) {
            isWriting = false
            all
        }
        try {
            val temp = File(file.path + ".new")
            FileOutputStream(temp).use {
                it.write(Following.encode(now).toByteArray())
                it.fd.sync()
            }
            if (!temp.renameTo(file)) throw IOException("could not replace ${file.name}")
        } catch (e: IOException) {
            Log.w(TAG, "the list wasn't written", e)
        }
    }

    /** Follows a page, and looks at it for the first time. */
    fun add(new: Follow) {
        if (find(new.address) != null) return
        change { it + new }
        tell()
        look(listOf(new))
    }

    fun edit(new: Follow) = change(new.address) {
        it.copy(name = new.name, gets = new.gets, most = new.most, onlyEnglish = new.onlyEnglish, onShelf = new.onShelf)
    }

    /** Its books stay. */
    fun remove(old: Follow) = change { all -> all.filter { it.address != old.address } }

    /** From the backup. What these pages have now counts as known. */
    fun takeBack(these: List<Follow>) = change { all -> all + these.filter { new -> all.none { it.address == new.address } } }

    /** A catalog has another address. */
    fun moved(from: String, to: String) = change { all -> all.map { it.moved(from, to) } }

    fun visit(address: String) = change(address) { it.copy(visited = System.currentTimeMillis()) }

    /** Without its login, if you removed the catalog. */
    fun catalog(follow: Follow) = Catalogs(context).all().firstOrNull { it.url == follow.catalog } ?: Catalog(Catalogs.site(follow.address), follow.catalog)

    // ---------- looking ----------

    /** How many lists are still to answer; on the main thread, as is the rest of this. */
    private var left = 0
    val isLooking get() = left > 0

    /** The page of catalogs is open. */
    fun opened() {
        if (all.isEmpty() || !online(context)) return
        val now = System.currentTimeMillis()
        if (prefs.followsWhen == WHEN_OPENED) look(all.filter { it.isDue(now) })
        // Those that were on their way when the launcher ended.
        for (follow in all) fetch(follow, follow.found.filter { it.isWanted && downloads.of(it.entry) == null })
    }

    fun look(these: List<Follow> = all) {
        if (isLooking || these.isEmpty()) return
        left = these.size
        tell()
        for (follow in these) askers.execute {
            val problem = try {
                // Not once the launcher has left the screen. That is no fault of the catalog.
                if (Net.inFront && online(context)) take(follow.address)
                ""
            } catch (t: Throwable) {
                // Throwable on purpose: a page can be too large for the memory.
                Log.w(TAG, "no answer: ${t.javaClass.simpleName}")
                if (online(context)) Net.describe(t) else ""
            }
            if (problem.isNotEmpty()) change(follow.address) { it.copy(problem = problem, tried = System.currentTimeMillis()) }
            main.post {
                find(follow.address)?.let { now -> fetch(now, now.found.filter { it.isWanted && downloads.of(it.entry)?.running != true }) }
                left--
                if (left == 0) tell()
            }
        }
    }

    private fun take(address: String) {
        val follow = find(address) ?: return
        val catalog = catalog(follow)
        val entries = ArrayList<Entry>()
        val read = HashSet<String>()
        var next: String? = address
        while (next != null && !follow.isEnough(entries, read.size) && read.add(next)) {
            val feed = Opds.open(context, next, catalog)
            entries.addAll(feed.entries)
            next = feed.next.takeIf { feed.entries.isNotEmpty() }
        }
        val owned = Owned(BookStore.get(context).books)
        change(address) { it.after(entries, System.currentTimeMillis()) { entry -> owned.find(entry) != null } }
    }

    // ---------- getting ----------

    /** Because you asked for them. */
    fun get(follow: Follow, these: List<Found>) {
        val keys = these.map { it.key }
        change(follow.address) { now -> keys.fold(now) { all, key -> all.change(key) { it.copy(isWanted = true, tries = 0) } } }
        find(follow.address)?.let { now -> fetch(now, now.found.filter { it.key in keys }) }
    }

    private fun fetch(follow: Follow, these: List<Found>) {
        // Downloads keep the Nook awake, so none begins once you have put it away.
        if (these.isEmpty() || !Net.inFront) return
        val owned = Owned(BookStore.get(context).books)
        val (here, missing) = these.partition { owned.find(it.entry) != null }
        for (one in here) change(follow.address) { all -> all.change(one.key) { it.copy(isWanted = false, isGot = true) } }
        // Those came just before the launcher ended.
        if (follow.onShelf) shelve(follow, here.filter { it.tries > 0 }.mapNotNull { owned.find(it.entry)?.key })
        val catalog = catalog(follow)
        val wanted = missing.filter { it.tries < TRIES }
        for (one in missing - wanted.toSet()) change(follow.address) { all -> all.change(one.key) { it.copy(isWanted = false) } }
        for (one in wanted) change(follow.address) { all -> all.change(one.key) { it.copy(tries = it.tries + 1) } }
        if (wanted.isNotEmpty()) downloads.startAll(wanted.map { it.entry }, catalog) { entry, book -> ended(follow.address, Found.keyOf(entry), book) }
    }

    /** Also once it is cancelled, without a [book] then. A failed one is tried again with the next look. */
    private fun ended(address: String, key: String, book: String?) {
        change(address) { all -> all.change(key) { it.copy(isWanted = false, isGot = book != null) } }
        val follow = find(address) ?: return
        if (follow.onShelf) shelve(follow, listOfNotNull(book).filter { it.isNotEmpty() })
        listener?.invoke()
    }

    private fun shelve(follow: Follow, books: List<String>) {
        if (books.isNotEmpty()) BookStore.get(context).changeGroups(books.map { Group(Kind.SHELF, follow.name) to it }, emptyList())
    }
}
