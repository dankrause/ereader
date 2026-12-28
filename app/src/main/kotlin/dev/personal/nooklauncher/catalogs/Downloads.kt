package dev.personal.nooklauncher.catalogs

import android.annotation.SuppressLint
import android.content.Context
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.BookStore
import dev.personal.nooklauncher.books.Epub
import dev.personal.nooklauncher.books.bookKey
import dev.personal.nooklauncher.books.fileName
import dev.personal.nooklauncher.books.freeFile
import dev.personal.nooklauncher.system.Awake
import dev.personal.nooklauncher.system.md5
import dev.personal.nooklauncher.system.online
import dev.personal.nooklauncher.system.storagePath
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.Executors

/**
 * One book on its way. [path] is set when it has arrived, [error] when it failed. Without an [offer], the file is still
 * to be found on [page]; [library] is what you had at the start, so that a book you own isn't fetched again.
 */
class Download(
    @Volatile var offer: Offer?, val page: String?, val title: String, @Volatile var author: String, val catalog: Catalog,
    var library: List<Book>, val group: Int,
    /** Told on the main thread with the key of the book once it is here, empty if you had it, or with null when it was cancelled. */
    val ended: ((String?) -> Unit)? = null
) {
    /** What the library will know it by, unless it was there already. */
    @Volatile var key: String? = null
    /** It turned out to be in the library. */
    @Volatile var already = false
    @Volatile var percent = -1
    @Volatile var path: String? = null
    @Volatile var error: String? = null
    @Volatile var cancelled = false
    val running get() = path == null && error == null
    val progress get() = if (percent < 0) "Waiting" else "$percent%"
}

/** The library's own path may start differently from the one the book was saved under. */
fun bookFor(download: Download?, books: List<Book>): Book? {
    val path = download?.path ?: return null
    return books.firstOrNull { storagePath(it.path) == storagePath(path) }
}

/**
 * Fetches books one after the other into "NOOK/My Files". What has arrived of a broken download is kept, and the next
 * try goes on from there. Nothing is ever overwritten.
 */
@SuppressLint("StaticFieldLeak") // the application context
class Downloads private constructor(private val context: Context) {
    /** By the address of the file, of the page it is on, or both; belongs to the main thread. */
    private val all = LinkedHashMap<String, Download>()
    private var group = 0
    /** Address to path, for books found through their page; belongs to the worker. */
    private val saved = HashMap<String, String>()
    /** The Wi-Fi didn't come back; also the worker's, but a new request starts afresh. */
    @Volatile private var gaveUp = false
    var listener: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "downloads").apply { priority = Thread.MIN_PRIORITY } }

    private val awake = Awake(context, "download", cpu = true)

    fun of(entry: Entry): Download? = entry.offers.firstNotNullOfOrNull { all[it.url] } ?: entry.page?.let { all[it] }

    val active get() = all.values.any { it.running }

    /** What is going on, in a few words; empty when nothing is. */
    fun summary(): String {
        val each = all.values.distinct()
        val running = each.filter { it.running }
        val failed = each.filter { it.group == group && it.error != null }
        val errors = failed.map { it.error }.distinct()
        return when {
            running.isNotEmpty() && !online(context) -> WAITING
            running.size == 1 -> "Downloading “${running[0].title}”"
            running.size > 1 -> "Downloading ${running.size} books"
            failed.size == 1 -> "“${failed[0].title}” didn’t download: ${failed[0].error}"
            failed.size > 1 -> "${failed.size} books didn’t download" + if (errors.size == 1) ": ${errors[0]}" else "."
            else -> ""
        }
    }

    fun start(entry: Entry, offer: Offer, catalog: Catalog) {
        group++
        add(entry, offer, catalog)
        listener?.invoke()
    }

    /** The best file of each; for a book whose files are one page further on, that page is read first. */
    fun startAll(entries: List<Entry>, catalog: Catalog, ended: ((Entry, String?) -> Unit)? = null) {
        group++
        for (entry in entries) add(entry, if (entry.offers.isEmpty()) null else bestOffer(entry), catalog, ended?.let { tell -> { book: String? -> tell(entry, book) } })
        listener?.invoke()
    }

    private fun add(entry: Entry, offer: Offer?, catalog: Catalog, ended: ((String?) -> Unit)? = null) {
        gaveUp = false
        val keys = entry.offers.map { it.url } + listOfNotNull(entry.page)
        if (offer != null && all[offer.url]?.running == true) return
        if (offer == null && of(entry)?.running == true) return
        val download = Download(offer, entry.page, entry.title, entry.by, catalog, BookStore.get(context).books, group, ended)
        // Other editions of this book no longer decide what its button says.
        keys.forEach { if (all[it]?.running != true) all.remove(it) }
        all[offer?.url ?: entry.page!!] = download
        worker.execute { run(download) }
    }

    fun cancel(download: Download) {
        drop(download)
        listener?.invoke()
    }

    fun cancelAll(entries: List<Entry>) {
        entries.mapNotNull { of(it) }.filter { it.running }.forEach { drop(it) }
        listener?.invoke()
    }

    private fun drop(download: Download) {
        download.cancelled = true
        if (download.running) download.ended?.invoke(null)
        all.values.removeAll { it === download }
    }

    private fun run(download: Download) {
        if (download.cancelled) return
        awake.hold(AWAKE_MS)
        try {
            awaitWifi(download)
            if (download.cancelled) return
            val offer = download.offer ?: find(download)
            val file = if (offer == null) null else fetch(download, offer)
            if (file != null) {
                saved[offer!!.url] = file.path
                download.path = file.path
                Log.i(TAG, "saved ${file.path}, ${file.length()} bytes")
                BookStore.get(context).refresh()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "download failed", t)
            download.error = Net.describe(t)
        } finally {
            // Finished downloads stay on the list, but needn't hold on to a whole library each.
            download.library = emptyList()
            awake.release()
        }
        if (download.path != null) main.post { if (!download.cancelled) download.ended?.invoke(download.key.orEmpty()) }
        changed()
    }

    /** The Nook loses its Wi-Fi now and then, usually for less than a minute. Waits once, not for each book in turn. */
    private fun awaitWifi(download: Download) {
        if (online(context)) {
            gaveUp = false
            return
        }
        if (gaveUp) return
        changed()
        val end = SystemClock.elapsedRealtime() + WIFI_WAIT_MS
        while (!online(context) && !download.cancelled && SystemClock.elapsedRealtime() < end) SystemClock.sleep(1000)
        gaveUp = !online(context) && !download.cancelled
        changed()
    }

    private fun changed() = main.post { listener?.invoke() }

    /** Reads the book's page. Null when there is nothing left to fetch. */
    private fun find(download: Download): Offer? {
        val feed = try {
            Opds.open(context, download.page!!, download.catalog)
        } catch (e: Problem) {
            throw e
        } catch (e: IOException) {
            Log.i(TAG, "page broke off: $e")
            SystemClock.sleep(3000)
            awaitWifi(download)
            if (download.cancelled) return null
            Opds.open(context, download.page!!, download.catalog)
        }
        if (download.cancelled) return null
        val book = feed.singleBook() ?: throw Problem("There’s no single book on its page.")
        if (book.offers.isEmpty()) throw Problem("This catalog has no EPUB of this book.")
        val offer = bestOffer(book)
        download.author = book.by
        val mine = Owned(download.library).find(book)?.path ?: saved[offer.url]?.takeIf { File(it).exists() }
        if (mine != null) {
            download.already = true
            download.path = mine
            return null
        }
        download.offer = offer
        main.post { if (!download.cancelled && all[offer.url]?.running != true) all[offer.url] = download }
        return offer
    }

    private fun fetch(download: Download, offer: Offer): File? {
        if (Environment.getExternalStorageState() != Environment.MEDIA_MOUNTED) throw Problem("The storage is in use by the computer.")
        // On the same storage as the books, so the finished file only has to be renamed. The library skips "Android".
        val folder = context.externalCacheDir ?: throw Problem("The storage can’t be used right now.")
        folder.mkdirs()
        // Half files nobody came back for.
        folder.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > KEEP_PARTS_MS }?.forEach { it.delete() }
        val part = File(folder, md5(offer.url) + ".part")
        var tries = 0
        while (true) {
            try {
                if (!receive(download, offer, part)) return null
                break
            } catch (e: Problem) {
                throw e
            } catch (e: IOException) {
                if (++tries >= TRIES || download.cancelled) throw e
                Log.i(TAG, "try $tries broke off at ${part.length()}: $e")
                SystemClock.sleep(3000L * tries)
                awaitWifi(download)
                if (download.cancelled) return null
            }
        }
        val book = Epub.parse(part)
        if (book.error != null) {
            part.delete()
            throw Problem("The server sent something that isn’t an EPUB.")
        }
        val target = freeFile(File(Environment.getExternalStorageDirectory(), "NOOK/My Files").apply { mkdirs() }, name(download))
        download.key = bookKey(book)
        // The date it was added, which decides its place under "Recent".
        part.setLastModified(System.currentTimeMillis())
        if (!part.renameTo(target)) throw Problem("The book couldn’t be saved.")
        return target
    }

    /** False when cancelled. */
    private fun receive(download: Download, offer: Offer, part: File): Boolean {
        val mark = File(part.path + ".version")
        val version = if (part.exists() && mark.exists()) mark.readText() else ""
        val have = if (version.isEmpty()) 0 else part.length()
        // The server sends the rest only if its file is still the same one.
        val headers = if (have > 0) mapOf("Range" to "bytes=$have-", "If-Range" to version) else emptyMap()
        Net.get(context, offer.url, download.catalog, headers + ("Accept-Encoding" to "identity")).use { response ->
            if (response.code() == 416) {
                part.delete()
                mark.delete()
                throw IOException("can't go on from $have")
            }
            Net.check(response, download.catalog)
            val body = response.body()!!
            val from = if (response.code() == 206) have else 0
            val total = if (body.contentLength() > 0) from + body.contentLength() else offer.size
            if (total > part.parentFile!!.usableSpace) throw Problem("Not enough space on the Nook.")
            if (from == 0L) {
                part.delete()
                // Weak marks ("W/") can't be used to continue.
                val strong = response.header("ETag")?.takeIf { !it.startsWith("W/") } ?: response.header("Last-Modified")
                if (strong == null) mark.delete() else mark.writeText(strong)
            }
            var done = from
            var told = 0L
            var renewed = SystemClock.uptimeMillis()
            FileOutputStream(part, from > 0).use { out ->
                val buffer = ByteArray(32_768)
                val input = body.byteStream()
                while (true) {
                    if (download.cancelled) return false
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    val now = SystemClock.uptimeMillis()
                    if (now - renewed > RENEW_MS) {
                        renewed = now
                        awake.hold(AWAKE_MS)
                    }
                    if (total > 0 && now - told > TELL_MS) {
                        // Every new number is an e-ink update, so not too often.
                        told = now
                        download.percent = (done * 100 / total).toInt().coerceIn(0, 99)
                        changed()
                    }
                }
            }
            if (body.contentLength() > 0 && done < total) throw IOException("ended early, $done of $total")
        }
        mark.delete()
        return true
    }

    private fun name(download: Download) = fileName(download.title + if (download.author.isEmpty()) "" else " - " + download.author)

    companion object {
        private const val TAG = "Downloads"
        private const val TRIES = 4
        private const val WIFI_WAIT_MS = 60_000L
        const val WAITING = "Waiting for the Wi-Fi to come back…"
        private const val TELL_MS = 2500L
        /** Longer than all tries of a download that gets nowhere. One that moves on renews it. */
        private const val AWAKE_MS = 15 * 60_000L
        private const val RENEW_MS = 60_000L
        private const val KEEP_PARTS_MS = 7 * 24 * 3_600_000L

        @SuppressLint("StaticFieldLeak")
        @Volatile private var instance: Downloads? = null

        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: Downloads(context.applicationContext).also { instance = it }
        }
    }
}
