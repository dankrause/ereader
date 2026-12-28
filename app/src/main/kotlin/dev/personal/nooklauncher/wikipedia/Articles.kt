package dev.personal.nooklauncher.wikipedia

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.catalogs.Net
import dev.personal.nooklauncher.catalogs.Problem
import dev.personal.nooklauncher.reader.ArticleFile
import dev.personal.nooklauncher.system.md5
import dev.personal.nooklauncher.system.online
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The articles of Wikipedia on this Nook, in a folder of their own, apart from your books and notes. An article is fetched
 * with its text first; its pictures follow one by one while you read it, or while you do something else if you saved it.
 * They stop when the launcher leaves the screen, and go on the next time.
 */
@SuppressLint("StaticFieldLeak") // the application context
object Articles {
    private const val TAG = "Articles"
    private const val TEXT = "article.epub"
    private const val EXTRAS = "extras.json"
    /** One you didn't save is fetched again after this time, as others go on writing it. */
    private const val FRESH_MS = 7 * 24 * 3600_000L
    /** Wikipedia asks not to be hurried. */
    private const val PAUSE_MS = 300L
    private const val MOST_BYTES = 6_000_000L

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "articles").apply { priority = Thread.MIN_PRIORITY + 1 } }
    private val pictures = Executors.newSingleThreadExecutor { Thread(it, "article pictures").apply { priority = Thread.MIN_PRIORITY } }
    private val main = Handler(Looper.getMainLooper())

    /** Null until it is read. Only used in here, under the lock of this object. */
    private var all: List<KeptArticle>? = null
    /** The article on screen, and who wants to know about its pictures; on the main thread. */
    @Volatile private var watched: String? = null
    private var onPicture: ((String) -> Unit)? = null
    /** It is a picture that is on screen, so it comes even if articles come without. */
    @Volatile private var isAsked = false

    private fun root(context: Context) = File(context.applicationContext.filesDir, "wikipedia")

    private fun listFile(context: Context) = File(root(context), "articles.json")

    fun folder(context: Context, id: String) = File(root(context), id)

    fun text(context: Context, id: String) = File(folder(context, id), TEXT)

    fun extras(context: Context, id: String): ArticleExtras = try {
        ArticleExtras.of(File(folder(context, id), EXTRAS).readText())
    } catch (e: Exception) {
        Log.w(TAG, "no extras", e)
        ArticleExtras(emptyList(), emptyList())
    }

    // ---------- the list ----------

    @Synchronized
    fun list(context: Context): List<KeptArticle> = all ?: read(context).also { found ->
        all = found
        // What is left of articles that were on their way when the battery ran out.
        removeUnknown(context, found)
    }

    private fun removeUnknown(context: Context, all: List<KeptArticle> = list(context)) {
        val known = all.map { it.id }.toSet() + listOfNotNull(watched)
        root(context).listFiles()?.filter { it.isDirectory && it.name !in known }?.forEach { it.deleteRecursively() }
    }

    private fun read(context: Context): List<KeptArticle> {
        val file = listFile(context)
        if (!file.isFile) return emptyList()
        return try {
            KeptList.decode(file.readText())
        } catch (e: Exception) {
            Log.w(TAG, "the list is damaged", e)
            file.renameTo(File(file.path + ".damaged"))
            emptyList()
        }
    }

    fun find(context: Context, title: String) = list(context).firstOrNull { it.isCalled(title) }

    fun get(context: Context, id: String) = list(context).firstOrNull { it.id == id }

    @Synchronized
    private fun change(context: Context, to: (List<KeptArticle>) -> List<KeptArticle>) {
        val before = list(context)
        val now = to(before)
        if (now == before) return
        all = now
        val app = context.applicationContext
        worker.execute { write(app) }
    }

    private fun change(context: Context, id: String, to: (KeptArticle) -> KeptArticle) = change(context) { all -> all.map { if (it.id == id) to(it) else it } }

    private fun write(context: Context): Unit = try {
        val file = listFile(context)
        root(context).mkdirs()
        val temp = File(file.path + ".new")
        FileOutputStream(temp).use {
            it.write(KeptList.encode(list(context)).toByteArray())
            it.fd.sync()
        }
        if (!temp.renameTo(file)) throw IOException("could not replace ${file.name}") else Unit
    } catch (e: IOException) {
        Log.w(TAG, "the list wasn't written", e)
        Unit
    }

    fun opened(context: Context, id: String) = change(context, id) { it.copy(opened = System.currentTimeMillis()) }

    fun setPlace(context: Context, id: String, chapter: Int, at: Int, page: Int, pages: Int) =
        change(context, id) { it.copy(chapter = chapter, at = at, page = page, pages = pages) }

    /** Keeps an article that is here for good, or no longer. */
    fun setSaved(context: Context, id: String, on: Boolean) {
        change(context, id) { it.copy(saved = if (on) System.currentTimeMillis() else 0) }
        if (on) finish(context)
    }

    // ---------- fetching ----------

    /** On the main thread: the article, or what went wrong. */
    fun open(context: Context, title: String, then: (KeptArticle?, String?) -> Unit) {
        val app = context.applicationContext
        worker.execute {
            val result = try {
                Pair(load(app, title), null)
            } catch (t: Throwable) {
                // Throwable on purpose: an article can be too large for the memory.
                Log.w(TAG, "not opened", t)
                Pair(null, Net.describe(t))
            }
            main.post { then(result.first, result.second) }
        }
    }

    /** The article from this Nook, or from Wikipedia. Off the main thread. */
    fun load(context: Context, title: String): KeptArticle {
        val here = find(context, title)?.takeIf { text(context, it.id).isFile }
        if (here != null && (here.isSaved || !online(context) || System.currentTimeMillis() - here.fetched in 0..FRESH_MS)) return here
        return try {
            fetch(context, title)
        } catch (e: IOException) {
            here ?: throw e
        }
    }

    private fun fetch(context: Context, title: String): KeptArticle {
        val page = Wikipedia.page(context, title)
        val id = md5(page.title)
        val article = PageReader(page.html, page.title, page.about).read()
        val known = try {
            Wikipedia.pictures(context, article.pictures.map { it.file })
        } catch (e: IOException) {
            Log.w(TAG, "no pictures", e)
            emptyMap()
        }
        val extras = ArticleExtras(article.facts, article.pictures.map { one ->
            val source = known[Wikipedia.plainName(one.file)]
            KeptPicture(one.name, one.file, one.caption, source?.address.orEmpty(), source?.credit.orEmpty(), source?.license.orEmpty())
        })
        val now = System.currentTimeMillis()
        root(context).mkdirs()
        // Beside the others first, so that there is never half an article.
        val fresh = File(root(context), "new-$id-${System.nanoTime()}")
        try {
            if (!fresh.mkdirs()) throw IOException("no room for the article")
            val day = SimpleDateFormat("MMMM d, yyyy", Locale.US).format(Date(now))
            ArticleFile.write(File(fresh, TEXT), article.parts, article.contents, "From Wikipedia, the free encyclopedia, as it was on $day. The text is under the license CC BY-SA 4.0.")
            File(fresh, EXTRAS).writeText(extras.toJson())
            // The one on the first page comes along, or that page would be drawn twice.
            if (Prefs(context).wikiPictures) extras.pictures.firstOrNull()?.takeIf { it.address.isNotEmpty() && "\"${it.name}\"" in article.parts[0].take(FIRST_PAGE) }?.let { download(context, it, fresh) }
            synchronized(this) {
                val folder = folder(context, id)
                folder.deleteRecursively()
                if (!fresh.renameTo(folder)) throw IOException("no room for the article")
                change(context) { all ->
                    val old = all.firstOrNull { it.id == id }
                    val new = (old ?: KeptArticle(id, page.title, page.about)).let { it.copy(about = page.about, fetched = now, size = 0, names = if (title == page.title) it.names else it.names + title) }
                    tidy(context, all.filter { it.id != id } + new, id)
                }
            }
        } finally {
            fresh.deleteRecursively()
        }
        return get(context, id) ?: throw Problem("The article wasn’t kept.")
    }

    /** Removes the files of articles you read a while ago, but not of the [newest], which is about to open. */
    private fun tidy(context: Context, all: List<KeptArticle>, newest: String? = null): List<KeptArticle> {
        val left = KeptList.shortened(all)
        val files = KeptList.withFiles(left, Prefs(context).wikiKeep) + listOfNotNull(watched, newest)
        (all.map { it.id } - files).forEach { folder(context, it).deleteRecursively() }
        return left
    }

    /** After you chose to keep fewer. */
    fun keepFewer(context: Context) {
        val app = context.applicationContext
        worker.execute { change(app) { tidy(app, it) } }
    }

    /** Forgets what you read. What you saved stays. */
    fun clearRead(context: Context) {
        val app = context.applicationContext
        change(app) { KeptList.cleared(it) }
        worker.execute { synchronized(this) { tidy(app, list(app)); removeUnknown(app) } }
    }

    // ---------- pictures ----------

    /** The article on screen: its pictures come now, and [then] gets the name of each. */
    fun watch(context: Context, id: String, isAsked: Boolean = false, then: (String) -> Unit) {
        watched = id
        this.isAsked = isAsked
        onPicture = then
        complete(context, id)
    }

    fun unwatch(id: String) {
        if (watched != id) return
        watched = null
        onPicture = null
    }

    /** Fetches what is still missing of the articles you saved. */
    fun finish(context: Context) = KeptList.saved(list(context)).filter { it.size == 0L }.forEach { complete(context, it.id) }

    private fun isWanted(context: Context, id: String) = Net.inFront && (watched == id && isAsked || Prefs(context).wikiPictures && (watched == id || get(context, id)?.isSaved == true))

    private fun complete(context: Context, id: String) {
        val app = context.applicationContext
        pictures.execute {
            try {
                fetchPictures(app, id)
            } catch (t: Throwable) {
                // The next time the article is opened it goes on.
                Log.w(TAG, "pictures", t)
            }
        }
    }

    private fun fetchPictures(context: Context, id: String) {
        val folder = folder(context, id)
        if (!File(folder, EXTRAS).isFile) return
        var extras = extras(context, id)
        fun missing() = extras.pictures.filter { !File(folder, it.name).exists() }
        if (missing().isNotEmpty() && isWanted(context, id) && online(context)) {
            // Wikipedia didn't say where they are when the article was fetched.
            if (extras.pictures.all { it.address.isEmpty() }) extras = located(context, folder, extras)
            for (one in missing()) {
                if (!isWanted(context, id) || !online(context)) return
                download(context, one, folder)
                main.post { if (watched == id) onPicture?.invoke(one.name) }
                Thread.sleep(PAUSE_MS)
            }
        }
        if (missing().isEmpty() || !Prefs(context).wikiPictures) folder.listFiles()?.sumOf { it.length() }?.let { size -> change(context, id) { it.copy(size = size) } }
    }

    private fun located(context: Context, folder: File, extras: ArticleExtras): ArticleExtras {
        val known = Wikipedia.pictures(context, extras.pictures.map { it.file })
        val new = ArticleExtras(extras.facts, extras.pictures.map { one ->
            known[Wikipedia.plainName(one.file)]?.let { KeptPicture(one.name, one.file, one.caption, it.address, it.credit, it.license) } ?: one
        })
        val temp = File(folder, "$EXTRAS.new")
        temp.writeText(new.toJson())
        temp.renameTo(File(folder, EXTRAS))
        return new
    }

    /** One that doesn't exist any more, or that Android can't draw, leaves an empty file, so that nobody asks for it again. */
    private fun download(context: Context, picture: KeptPicture, folder: File) {
        val part = File(folder, picture.name + ".part")
        try {
            if (Wikipedia.isPictureAddress(picture.address)) Net.get(context, picture.address, null, Wikipedia.agent(context)).use { response ->
                if (response.code() == 429 || response.code() >= 500) Net.check(response, null)
                val body = response.body()
                if (response.isSuccessful && body != null && body.contentLength() <= MOST_BYTES) part.outputStream().use { body.byteStream().copyTo(it) }
            }
            if (!part.exists()) part.createNewFile()
            part.renameTo(File(folder, picture.name))
        } catch (e: IOException) {
            Log.w(TAG, "a picture didn't come: ${e.javaClass.simpleName}")
        } finally {
            part.delete()
        }
    }

    fun hasPicture(context: Context, id: String, name: String) = File(folder(context, id), name).length() > 0

    /** Decodes a picture for a view that is [width] wide, in pixels, and answers on the main thread; with null when it isn't here. */
    fun picture(context: Context, id: String, name: String, width: Int, then: (Bitmap?) -> Unit) {
        val file = File(folder(context, id), name)
        worker.execute {
            val found = try {
                val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, size)
                BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
                    inSampleSize = 1
                    while (size.outWidth / (inSampleSize * 2) >= width) inSampleSize *= 2
                    inPreferredConfig = Bitmap.Config.RGB_565
                })
            } catch (e: OutOfMemoryError) {
                null
            }
            main.post { then(found) }
        }
    }

    /** In letters of the first part: a picture before this is on the first page. */
    private const val FIRST_PAGE = 1500
}
