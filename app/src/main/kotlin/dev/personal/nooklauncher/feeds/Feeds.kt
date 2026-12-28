package dev.personal.nooklauncher.feeds

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.catalogs.Net
import dev.personal.nooklauncher.system.md5
import dev.personal.nooklauncher.system.online
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.abs

/**
 * The feeds you follow and their articles, in a folder of their own, apart from your books and notes. Looks for new articles
 * when you open the page of feeds, or as you chose, and never while the launcher is away. What a feed sent is kept as it is;
 * it becomes a small EPUB for our reader when you open it.
 */
@SuppressLint("StaticFieldLeak") // the application context
object Feeds {
    private const val TAG = "Feeds"
    /** What the feed sent, the article made of that or of the web page, and the same for the reader. */
    private const val ITEM = "item.html"
    private const val TEXT = "text.json"
    private const val BOOK = "article.epub"

    private const val OPENED_MS = 3600_000L
    private const val EVERY_PAGE_MS = 3 * 3600_000L
    /** How long an article waits for the picture on its first page. */
    private const val FIRST_PICTURE_MS = 4000L
    private const val PAUSE_MS = 200L
    const val WHEN_OPENED = 0
    const val EVERY_PAGE = 1
    private const val WHEN_ASKED = 2

    private lateinit var context: Context
    private val main = Handler(Looper.getMainLooper())
    private fun workers(count: Int, name: String, priority: Int) = Executors.newFixedThreadPool(count) { Thread(it, name).apply { this.priority = priority } }

    private val worker = workers(1, "articles of feeds", Thread.MIN_PRIORITY + 1)
    /** Several, so that a server that doesn't answer can't hold up the others. */
    private val askers = workers(3, "feeds", Thread.MIN_PRIORITY + 1)
    private val pictures = workers(1, "pictures of feeds", Thread.MIN_PRIORITY)

    /** The page on screen, told about everything that changes in the lists, and the toolbar. On the main thread. */
    var listener: (() -> Unit)? = null

    fun prepare(context: Context) {
        this.context = context.applicationContext
        // So that the page opens at once. Nothing to read for somebody who follows no feeds.
        worker.execute { shelf }
    }

    private val prefs by lazy { Prefs(context) }
    private val root by lazy { File(context.filesDir, "feeds") }
    private val listFile get() = File(root, "feeds.json")

    fun folder(key: String) = File(root, key)

    fun book(key: String) = File(folder(key), BOOK)

    private fun tell() = main.post { listener?.invoke() }

    // ---------- the lists ----------

    /** Null until it is read. Only used in here, under the lock of this object. */
    private var all: Shelf? = null

    val shelf: Shelf
        @Synchronized get() = all ?: read().also { found ->
            all = found
            // What is left of articles that were on their way when the battery ran out.
            val known = found.stories.map { it.key }.toSet()
            root.listFiles()?.filter { it.isDirectory && it.name !in known }?.forEach { it.deleteRecursively() }
        }

    private fun read(): Shelf {
        if (!listFile.isFile) return Shelf()
        return try {
            Shelf.decode(listFile.readText())
        } catch (e: Exception) {
            Log.w(TAG, "the list is damaged", e)
            listFile.renameTo(File(listFile.path + ".damaged"))
            Shelf()
        }
    }

    private var isWriting = false

    @Synchronized
    private fun change(to: (Shelf) -> Shelf) {
        val before = shelf
        val now = to(before)
        if (now == before) return
        all = now
        // Several changes in a row are written once.
        if (isWriting) return
        isWriting = true
        worker.execute { write() }
    }

    private fun write() {
        val now = synchronized(this) {
            isWriting = false
            shelf
        }
        try {
            root.mkdirs()
            val temp = File(listFile.path + ".new")
            FileOutputStream(temp).use {
                it.write(now.encode().toByteArray())
                it.fd.sync()
            }
            if (!temp.renameTo(listFile)) throw IOException("could not replace ${listFile.name}")
        } catch (e: IOException) {
            Log.w(TAG, "the list wasn't written", e)
        }
    }

    private fun change(key: String, to: (Story) -> Story) = change { it.change(key, to) }

    fun setSaved(key: String, on: Boolean) {
        change(key) { it.copy(saved = if (on) System.currentTimeMillis() else 0, isWanted = on && it.isWanted) }
        if (on) finish()
    }

    /** Fetches the rest of it once there is Wi-Fi. */
    fun getLater(key: String) = change(key) { it.copy(saved = if (it.isSaved) it.saved else System.currentTimeMillis(), isWanted = true) }

    fun setRead(key: String, on: Boolean) = change(key) { it.copy(isRead = on) }

    fun readAll(feed: Feed) = change { all -> all.copy(stories = all.stories.map { if (it.feed == feed.address) it.copy(isRead = true) else it }) }

    fun setPlace(key: String, chapter: Int, at: Int) = change(key) { it.copy(chapter = chapter, at = at) }

    fun setFull(address: String, on: Boolean) = change { all -> all.changeFeed(address) { it.copy(getsFull = on) } }

    /** With another address its articles come again with the next look. */
    fun edit(feed: Feed, new: Feed) = change { all ->
        val moved = if (feed.address == new.address) all else all.copy(
            looked = 0, feeds = all.feeds.map { if (it.address == feed.address) it.copy(address = new.address, etag = "", changed = "") else it },
            // Their number goes by the address, and with it their files. The new address sends them again.
            stories = all.stories.filter { it.feed != feed.address || it.isSaved }
        )
        moved.changeFeed(new.address, renamed = true) { it.copy(name = new.name, getsFull = new.getsFull, isOnNew = new.isOnNew) }
    }.also { clean() }

    fun remove(feed: Feed) {
        change { it.without(feed) }
        clean()
    }

    /** Removes the files of articles that are gone, and the pictures of those you read a while ago. */
    private fun clean() = worker.execute {
        val now = shelf
        val known = now.stories.map { it.key }.toSet()
        root.listFiles()?.filter { it.isDirectory && it.name !in known }?.forEach { it.deleteRecursively() }
        for (story in now.faded()) if (story.key != watched) {
            folder(story.key).listFiles()?.filter { it.name != ITEM && (it.name != TEXT || story.kind != StoryKind.FETCHED) }?.forEach { it.delete() }
        }
    }

    // ---------- adding ----------

    /** Off the main thread, as are [Web]'s own functions. False when you follow it already. */
    fun follow(found: FoundFeed, name: String = found.name): Boolean {
        val now = System.currentTimeMillis()
        if (shelf.feed(found.address) != null) return false
        change { it.copy(feeds = it.feeds + Feed(found.address, name)) }
        // In turn with the clean-up, which would take new texts for old ones.
        worker.submit { take(found, now) }.get()
        tell()
        return true
    }

    /** From a list of another program: only the names for now, and the articles with the next look. */
    fun followAll(named: List<FeedReader.Named>): Int {
        val new = named.filter { shelf.feed(it.address) == null }
        change { all -> all.copy(feeds = all.feeds + new.map { Feed(it.address, it.title.trim().ifEmpty { Address.site(it.address) }) }, looked = if (new.isEmpty()) all.looked else 0) }
        tell()
        return new.size
    }

    /** Feeds from the backup that you don't follow here. */
    fun takeBack(feeds: List<Feed>) {
        change { all -> feeds.filter { all.feed(it.address) == null }.let { new -> if (new.isEmpty()) all else all.copy(feeds = all.feeds + new, looked = 0) } }
        tell()
    }

    /** Keeps what a feed sent: first the texts, then the list that names them. */
    private fun take(found: FoundFeed, now: Long) {
        val before = shelf.of(shelf.feed(found.address) ?: return).associateBy { it.id }
        for (item in found.text.items.take(Shelf.MOST)) {
            val old = before[item.id]
            if (old != null && old.length == item.html.length) continue
            val folder = folder(md5("${found.address} ${item.id}"))
            folder.mkdirs()
            File(folder, ITEM).writeText(item.html)
            // Another text than before; one from the web page or one you saved stays as you know it.
            if (old != null && old.kind != StoryKind.FETCHED && !old.isSaved) File(folder, TEXT).delete()
        }
        change { all -> all.merged(found.address, found.text, now).changeFeed(found.address) { it.copy(etag = found.etag, changed = found.changed) } }
    }

    // ---------- looking for new articles ----------

    /** How many feeds have answered, of how many; null when it isn't looking. On the main thread, as is the rest of this. */
    var looking: Pair<Int, Int>? = null
        private set
    private var round = 0
    private var isEnding = false
    private val answers = ArrayList<Answer>()

    private class Answer(val feed: Feed, val found: FoundFeed?, val problem: String?)

    /** Whether the last look is longer ago than this. The clock may have been set back, so a time that lies ahead counts as long ago. */
    private fun isDue(after: Long) = abs(System.currentTimeMillis() - shelf.looked) > after

    /** The page of feeds is open. */
    fun opened() {
        if (prefs.feedsDot) {
            prefs.feedsDot = false
            tell()
        }
        if (prefs.feedsWhen != WHEN_ASKED && isDue(OPENED_MS) && online(context)) look() else finish()
    }

    /** From the clock of the status bar, and when the launcher appears. */
    fun minute() {
        if (prefs.feedsWhen == EVERY_PAGE && looking == null && online(context) && shelf.feeds.isNotEmpty() && isDue(EVERY_PAGE_MS)) look()
    }

    val badge get() = prefs.feedsDot

    fun look() {
        val feeds = shelf.feeds
        if (looking != null || feeds.isEmpty()) return
        val mine = ++round
        answers.clear()
        looking = Pair(0, feeds.size)
        tell()
        for (feed in feeds) askers.execute {
            if (mine != round) return@execute
            val answer = try {
                // Not once the launcher has left the screen. That is no fault of the feed.
                if (Net.inFront && online(context)) Answer(feed, Web.feed(context, feed), "") else Answer(feed, null, null)
            } catch (t: Throwable) {
                // Throwable on purpose: a feed can be too large for the memory.
                Log.w(TAG, "no answer: ${t.javaClass.simpleName}")
                Answer(feed, null, if (online(context)) Net.describe(t) else null)
            }
            main.post {
                if (mine != round || looking == null) return@post
                answers.add(answer)
                looking = Pair(answers.size, feeds.size)
                if (answers.size == feeds.size) stop() else tell()
            }
        }
    }

    /** Keeps what came until now. */
    fun stop() {
        if (looking == null || isEnding) return
        isEnding = true
        round++
        val came = ArrayList(answers)
        answers.clear()
        val before = shelf.new.map { it.key }.toSet()
        worker.execute {
            val now = System.currentTimeMillis()
            for (one in came) {
                if (one.found != null) take(one.found, now)
                one.problem?.let { problem -> change { all -> all.changeFeed(one.feed.address) { it.copy(problem = problem) } } }
            }
            if (came.any { it.problem != null }) change { it.copy(looked = now).shortened(now, prefs.feedsKeep) }
            clean()
            main.post {
                isEnding = false
                looking = null
                if (listener == null || !isPageOpen) prefs.feedsDot = prefs.feedsDot || prefs.feedsWhen == EVERY_PAGE && shelf.new.any { it.key !in before }
                tell()
                finish()
            }
        }
    }

    /** Whether the page of feeds or an article is on screen, where a dot would say nothing new. */
    var isPageOpen = false

    // ---------- opening ----------

    /** Whether opening an article fetches its web page first. */
    fun getsFull(story: Story) = story.kind == StoryKind.SUMMARY && !story.isClosed && story.link.isNotEmpty() && shelf.feed(story.feed)?.getsFull == true && online(context)

    /** Makes an article ready for the reader, with its full text if you always want that. On the main thread: null, or what went wrong. */
    fun read(story: Story, then: (String?) -> Unit) {
        // Without the full text there is still the summary.
        if (getsFull(story)) getFull(story) { open(story, then) } else open(story, then)
    }

    private fun open(story: Story, then: (String?) -> Unit) = worker.execute {
        val problem = try {
            makeBook(shelf.story(story.key) ?: story)
            null
        } catch (t: Throwable) {
            // Throwable on purpose: an article can be too large for the memory.
            Log.w(TAG, "not opened", t)
            Net.describe(t)
        }
        if (problem == null) change(story.key) { it.copy(isRead = true, opened = System.currentTimeMillis()) }
        main.post { then(problem) }
    }

    private fun highest(kind: StoryKind) = if (kind == StoryKind.SUMMARY) PageWriter.LOWER else if (kind == StoryKind.PICTURE) PageWriter.PAGE else PageWriter.HIGH

    /** The line below the title. */
    private fun below(story: Story) = listOf(story.source, if (story.time > 0) SimpleDateFormat("EEEE, MMMM d", Locale.US).format(Date(story.date)) else "").filter { it.isNotEmpty() }.joinToString(" · ")

    /** Over the names of pictures, which change when their size is known. */
    private val files = Any()

    private fun textOf(story: Story): StoryFile {
        val file = File(folder(story.key), TEXT)
        if (file.isFile) try {
            return StoryFile.of(file.readText())
        } catch (e: org.json.JSONException) {
            Log.w(TAG, "a damaged article")
        }
        val item = File(folder(story.key), ITEM)
        val html = if (item.isFile) item.readText() else ""
        val text = PageWriter(story.link, story.title, below(story), highest(story.kind)).write(MainText(html).ofFeed())
        return StoryFile(text, "").also { keep(story.key, it) }
    }

    private fun keep(key: String, text: StoryFile) {
        val folder = folder(key)
        folder.mkdirs()
        val temp = File(folder, "$TEXT.new")
        temp.writeText(text.toJson())
        if (!temp.renameTo(File(folder, TEXT))) throw IOException("no room for the article")
        File(folder, BOOK).delete()
    }

    private fun makeBook(story: Story) {
        val text = textOf(story)
        val folder = folder(story.key)
        // The one on the first page comes along, or that page would be drawn twice, and its size is known then.
        val first = text.pictures.firstOrNull()?.takeIf { "\"${it.name}\"" in text.parts[0].take(FIRST_PAGE) }
        if (first != null && !File(folder, first.name).exists() && online(context)) {
            val task = askers.submit { download(story.key, 0, first) }
            try {
                task.get(FIRST_PICTURE_MS, TimeUnit.MILLISECONDS)
            } catch (e: TimeoutException) {
                Log.i(TAG, "a slow picture")
            } catch (e: ExecutionException) {
                Log.i(TAG, "no picture")
            }
        }
        synchronized(files) {
            val now = textOf(story)
            val sizes = now.pictures.mapNotNull { one -> File(folder, one.name).takeIf { it.length() > 0 }?.let { one.name to sizeOf(it) } }.toMap()
            val fitted = now.fitted(sizes, highest(story.kind))
            if (fitted != null) {
                // First the names in the text: a picture that isn't found comes again.
                keep(story.key, fitted)
                now.pictures.zip(fitted.pictures).forEach { (old, new) -> if (old.name != new.name) File(folder, old.name).renameTo(File(folder, new.name)) }
            }
            val book = File(folder, BOOK)
            if (!book.isFile) {
                val temp = File(folder, "$BOOK.new")
                (fitted ?: now).writeBook(temp)
                if (!temp.renameTo(book)) throw IOException("no room for the article")
            }
        }
    }

    private fun sizeOf(file: File) = BitmapFactory.Options().apply { inJustDecodeBounds = true }.let {
        BitmapFactory.decodeFile(file.path, it)
        Pair(it.outWidth, it.outHeight)
    }

    // ---------- full articles ----------

    /** Fetches the web page of an article that is only a summary. On the main thread: null, or what went wrong. */
    fun getFull(story: Story, then: (String?) -> Unit) = askers.execute {
        val problem = try {
            fetchFull(story)
            null
        } catch (t: Throwable) {
            Log.w(TAG, "no full article: ${t.javaClass.simpleName}")
            Net.describe(t)
        }
        main.post { then(problem) }
    }

    private fun fetchFull(story: Story) {
        val item = File(folder(story.key), ITEM)
        try {
            val own = if (story.feed.isEmpty() && story.kind != StoryKind.FETCHED) "" else story.title
            val page = Web.page(context, story.link, own, below(story), if (item.isFile) Web.words(item.readText()) else 0)
            synchronized(files) {
                keep(story.key, StoryFile(page.text, "From ${Address.shown(story.link)}"))
                // Those of the summary had the same names.
                folder(story.key).listFiles()?.filter { PICTURE.matches(it.name) }?.forEach { it.delete() }
            }
            change(story.key) { it.copy(title = page.title, kind = StoryKind.FETCHED, isWanted = false, isClosed = false, chapter = 0, at = 0) }
        } catch (e: Refused) {
            change(story.key) { it.copy(isWanted = false, isClosed = true) }
            throw e
        }
    }

    /** A page that a link leads to, as an article that no feed sent. On the main thread: the article, or what went wrong. */
    fun openPage(link: String, then: (Story?, String?) -> Unit) = askers.execute {
        val story = page(link)
        val isNew = shelf.story(story.key) == null
        val problem = try {
            if (isNew) change { it.with(story) }
            if ((shelf.story(story.key) ?: story).kind != StoryKind.FETCHED) fetchFull(story)
            null
        } catch (t: Throwable) {
            Log.w(TAG, "no page: ${t.javaClass.simpleName}")
            // Nothing was asked to be kept.
            if (isNew) change { all -> all.copy(stories = all.stories.filter { it.key != story.key || it.isSaved }) }
            Net.describe(t)
        }
        main.post { then(if (problem == null) shelf.story(story.key) else null, problem) }
    }

    private fun page(link: String): Story {
        val address = link.substringBefore('#')
        return Story("", address, Address.site(address), Address.shown(address), address, StoryKind.SUMMARY, found = System.currentTimeMillis(), isRead = true)
    }

    fun isSavedPage(link: String) = shelf.story(page(link).key)?.isSaved == true

    /** Keeps the page behind a link for later, and fetches it now or when there is Wi-Fi. */
    fun savePage(link: String) {
        val story = page(link)
        change { if (it.story(story.key) == null) it.with(story) else it }
        val here = shelf.story(story.key) ?: return
        if (here.kind == StoryKind.FETCHED) setSaved(here.key, true) else {
            getLater(here.key)
            finish()
        }
    }

    // ---------- what comes by itself ----------

    /** The article on screen, and who wants to know about its pictures; on the main thread. */
    @Volatile private var watched: String? = null
    private var onPicture: ((String) -> Unit)? = null

    /** The pictures of the article on screen come now, and [then] gets the name of each. */
    fun watch(key: String, then: (String) -> Unit) {
        watched = key
        onPicture = then
        shelf.story(key)?.let { complete(it) }
    }

    fun unwatch(key: String) {
        if (watched != key) return
        watched = null
        onPicture = null
    }

    private var finishing = 0

    /** What you saved comes whole, and new articles too if you want them ahead of time. */
    fun finish() {
        if (!online(context)) return
        val mine = ++finishing
        val now = shelf
        val full = now.stories.filter { it.isWanted } + if (prefs.feedsFull) now.new.filter { it.kind == StoryKind.SUMMARY && !it.isClosed && it.link.isNotEmpty() && now.feed(it.feed)?.getsFull == true } else emptyList()
        val whole = now.saved.map { it.key } + if (prefs.feedsPictures) now.new.map { it.key } else emptyList()
        fun isOver() = mine != finishing || !Net.inFront || !online(context)
        if (full.isNotEmpty()) pictures.execute {
            for (story in full) {
                if (isOver()) return@execute
                try {
                    fetchFull(story)
                } catch (t: Throwable) {
                    Log.w(TAG, "not ahead: ${t.javaClass.simpleName}")
                }
                Thread.sleep(PAUSE_MS)
            }
            tell()
        }
        for (key in whole) pictures.execute { if (!isOver()) shelf.story(key)?.let { fetchPictures(it) { !isOver() } } }
    }

    private fun complete(story: Story) = pictures.execute { fetchPictures(story) { Net.inFront && watched == story.key } }

    private fun fetchPictures(story: Story, isWanted: () -> Boolean) = try {
        val folder = folder(story.key)
        val all = synchronized(files) { textOf(story) }.pictures
        all.forEachIndexed { i, one ->
            if (!File(folder, one.name).exists()) {
                if (!isWanted() || !online(context)) return@forEachIndexed
                val name = download(story.key, i, one)
                main.post { if (watched == story.key && name != null) onPicture?.invoke(name) }
                Thread.sleep(PAUSE_MS)
            }
        }
    } catch (t: Throwable) {
        // The next time the article is opened it goes on.
        Log.w(TAG, "pictures: ${t.javaClass.simpleName}")
        Unit
    }

    /** The name it got, or null. */
    private fun download(key: String, number: Int, picture: WebPicture): String? {
        val folder = folder(key)
        val part = File(folder, "part-$number-${System.nanoTime()}")
        try {
            Web.picture(context, picture.address, part)
            // One that Android can't draw stays an empty file.
            if (part.length() > 0 && sizeOf(part).first <= 0) part.outputStream().close()
            synchronized(files) {
                // It may be called something else by now, or belong to a text that was replaced.
                val now = StoryFile.of(File(folder, TEXT).readText()).pictures.getOrNull(number)?.takeIf { it.address == picture.address } ?: return null
                if (!part.renameTo(File(folder, now.name))) return null
                return now.name
            }
        } catch (e: IOException) {
            Log.w(TAG, "a picture didn't come: ${e.javaClass.simpleName}")
            return null
        } finally {
            part.delete()
        }
    }

    fun hasPicture(key: String, name: String) = File(folder(key), name).length() > 0

    private val PICTURE = Regex("p\\d+-\\d+x\\d+")
    /** In letters of the first part: a picture before this is on the first page. */
    private const val FIRST_PAGE = 1500
}
