package dev.personal.nooklauncher.web

import android.content.Context
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.books.Backup
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.BookStore
import dev.personal.nooklauncher.books.Covers
import dev.personal.nooklauncher.books.Epub
import dev.personal.nooklauncher.books.Filter
import dev.personal.nooklauncher.books.Group
import dev.personal.nooklauncher.books.Kind
import dev.personal.nooklauncher.books.bookKey
import dev.personal.nooklauncher.books.fileName
import dev.personal.nooklauncher.books.foldTitle
import dev.personal.nooklauncher.books.freeFile
import dev.personal.nooklauncher.books.named
import dev.personal.nooklauncher.books.peopleOf
import dev.personal.nooklauncher.catalogs.Catalogs
import dev.personal.nooklauncher.catalogs.Net
import dev.personal.nooklauncher.catalogs.Problem
import dev.personal.nooklauncher.club.Mailbox
import dev.personal.nooklauncher.feeds.Address
import dev.personal.nooklauncher.feeds.FeedReader
import dev.personal.nooklauncher.feeds.Feeds
import dev.personal.nooklauncher.feeds.FoundFeed
import dev.personal.nooklauncher.feeds.Lines
import dev.personal.nooklauncher.feeds.Web
import dev.personal.nooklauncher.system.BadRequest
import dev.personal.nooklauncher.system.HttpServer
import dev.personal.nooklauncher.system.Reply
import dev.personal.nooklauncher.system.Request
import dev.personal.nooklauncher.system.md5
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * What the web page can ask for. The page itself is in assets/web. Runs on the server's threads; changes to the library
 * go through the main thread, like those made on the Nook.
 */
class WebApi(private val context: Context) {
    private val store = BookStore.get(context)
    private val main = Handler(Looper.getMainLooper())
    private val version = context.packageManager.getPackageInfo(context.packageName, 0).let { "\"${it.lastUpdateTime}\"" }

    /** Books that came in although you have them, until you decide. */
    private class Waiting(val part: File, val name: String)
    private val waiting = ConcurrentHashMap<String, Waiting>()
    private val zips = ConcurrentHashMap<String, List<String>>()

    /** Web access goes off, so nobody can decide any more. The page sends the book again if you want it. */
    fun close() {
        waiting.values.forEach { it.part.delete() }
        waiting.clear()
    }

    init {
        // Left over from a time the launcher was closed halfway.
        thread(name = "old uploads") { parts()?.listFiles()?.filter { it.name.startsWith(PART) }?.forEach { it.delete() } }
    }

    fun answer(request: Request): Reply = try {
        route(request)
    } catch (e: BadRequest) {
        throw e
    } catch (e: JSONException) {
        HttpServer.error(400, "Load this page again.")
    } catch (e: IOException) {
        // Usually the connection, and then nobody gets to read this.
        Log.w(TAG, "${request.method} ${request.path}", e)
        HttpServer.error(500, "Something went wrong. Try again.")
    } catch (e: Exception) {
        Log.e(TAG, "${request.method} ${request.path}", e)
        HttpServer.error(500, "Something went wrong. Try again.")
    }

    private fun route(r: Request): Reply {
        val read = r.method == "GET" || r.method == "HEAD"
        if (read) PAGE[r.path]?.let { return asset(r, it.first, it.second) }
        if (!r.path.startsWith("/api/")) return HttpServer.error(404, "Not found")
        // Not a use of the page: one that only waits for the Nook must not keep it awake.
        if (r.path == "/api/ping") return json(JSONObject().put("in", WebAccess.knows(r.cookie(COOKIE))))
        // Other websites can make a browser send a request, but not with a header of its own.
        if (!read && r.headers["x-nook"] == null) return HttpServer.error(403, "Not allowed")
        if (r.path == "/api/login") return login(r)
        if (!WebAccess.knows(r.cookie(COOKIE))) return HttpServer.error(401, "Enter the code on your Nook.")
        WebAccess.touch()
        val part = r.path.removePrefix("/api/").split('/')
        return when {
            read -> when (part[0]) {
                "library" -> json(library())
                "cover" -> cover(book(part.getOrNull(1)))
                "file" -> file(File(book(part.getOrNull(1)).path))
                "zip" -> zip(part.getOrNull(1))
                "club" -> json(club())
                "feeds" -> json(feeds())
                "feedlist" -> Reply.bytes(200, "text/x-opml; charset=utf-8", FeedReader.toOpml(Feeds.shelf.feeds).toByteArray(), download("Feeds from the Nook.opml"))
                "backup" -> Reply.bytes(200, JSON, store.copyText().toByteArray(), download("Nook notes and marks.json"))
                else -> HttpServer.error(404, "Not found")
            }
            part[0] == "upload" && part.size == 1 -> upload(r)
            part[0] == "upload" -> decide(part[1], JSONObject(r.text()).getBoolean("keep"))
            else -> change(part[0], JSONObject(r.text()))
        }
    }

    // ---------- reading ----------

    private fun asset(r: Request, name: String, type: String): Reply {
        val headers = mapOf(
            "ETag" to version, "Cache-Control" to "no-cache", "X-Content-Type-Options" to "nosniff", "Referrer-Policy" to "no-referrer",
            "Content-Security-Policy" to "default-src 'self'; img-src 'self' data:; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"
        )
        if (r.headers["if-none-match"] == version) return Reply.bytes(304, type, ByteArray(0), headers)
        return Reply.bytes(200, type, context.assets.open("web/$name").use { it.readBytes() }, headers)
    }

    private fun login(r: Request): Reply {
        val session = WebAccess.enter(JSONObject(r.text()).optString("code")) ?: return HttpServer.error(403, "That’s not the code on the Nook now.")
        return Reply.bytes(200, JSON, "{}".toByteArray(), mapOf("Set-Cookie" to "$COOKIE=$session; Path=/; HttpOnly; SameSite=Strict"))
    }

    private fun library(): JSONObject {
        val books = store.books
        val groups = onMain { store.groups }
        val storage = Environment.getExternalStorageDirectory()
        val all = JSONArray()
        for (book in books) all.put(describe(book))
        return JSONObject().put("books", all).put("idle", Prefs(context).webIdle).put("addsOnly", Prefs(context).webAddsOnly)
            .put("ready", Backup.ready()).put("status", store.status)
            .put("free", storage.usableSpace).put("total", storage.totalSpace)
            .put("shelves", names(groups, Kind.SHELF)).put("tags", names(groups, Kind.TAG))
    }

    private fun club() = JSONObject().put("mailbox", Mailbox.isOn)

    private fun feeds(): JSONObject {
        val shelf = Feeds.shelf
        val all = JSONArray()
        for (feed in shelf.feeds.sortedBy { it.name.lowercase() }) {
            val about = if (feed.problem.isNotEmpty()) "Didn’t answer the last time" else Lines.articles(shelf.of(feed).size)
            all.put(JSONObject().put("address", feed.address).put("name", feed.name).put("about", "${Address.shown(feed.address)} · $about"))
        }
        return JSONObject().put("feeds", all)
    }

    private fun names(groups: List<Group>, kind: Kind) = JSONArray(groups.filter { it.kind == kind }.map { it.name })

    private fun describe(book: Book): JSONObject {
        val file = File(book.path)
        val root = Environment.getExternalStorageDirectory().path
        return JSONObject().put("id", id(book)).put("title", book.title).put("authors", book.authors)
            .put("titleSort", book.titleSort).put("authorSort", book.authorSort)
            .put("series", book.series.orEmpty()).put("about", book.subjects)
            .put("state", if (book.matches(Filter.FINISHED)) "finished" else if (book.matches(Filter.READING)) "reading" else "unread")
            .put("page", book.page).put("pages", book.pages).put("opened", book.opened).put("added", book.added).put("size", book.size).put("cover", book.cover != null)
            .put("file", file.name).put("folder", file.parent.orEmpty().removePrefix(root).trim('/').removePrefix("NOOK/"))
            .put("note", book.note).put("shelves", JSONArray(book.inKind(Kind.SHELF))).put("tags", JSONArray(book.inKind(Kind.TAG)))
    }

    private fun id(book: Book) = md5(book.path).take(16)

    @Volatile private var index: Pair<List<Book>, Map<String, Book>>? = null

    private fun find(id: String?): Book? {
        val books = store.books
        val known = index?.takeIf { it.first === books } ?: Pair(books, books.associateBy { id(it) }).also { index = it }
        return known.second[id]
    }

    private fun book(id: String?) = find(id) ?: throw BadRequest(404, "This book is no longer on the Nook.")

    private fun cover(book: Book): Reply {
        val file = Covers.file(context, book) ?: return HttpServer.error(404, "No cover")
        // Its address changes along with the file, so the browser never needs to ask twice.
        return Reply(200, "image/jpeg", file.length(), mapOf("Cache-Control" to "private, max-age=31536000, immutable")) { out -> file.inputStream().use { it.copyTo(out) } }
    }

    private fun file(file: File): Reply {
        needStorage()
        val input = try {
            FileInputStream(file)
        } catch (e: IOException) {
            throw BadRequest(404, "This book is no longer on the Nook.")
        }
        return Reply(200, "application/epub+zip", file.length(), download(file.name)) { out -> input.use { copy(it, out) } }
    }

    /** Sending a large book is use too, also when it takes longer than the idle time. */
    private fun copy(input: InputStream, out: OutputStream) {
        val buffer = ByteArray(65_536)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return
            out.write(buffer, 0, n)
            WebAccess.touch()
        }
    }

    /** Several books in one file. They are packed already, so they only go in one after the other. */
    private fun zip(token: String?): Reply {
        needStorage()
        val files = zips[token]?.map { File(it) }?.filter { it.isFile } ?: throw BadRequest(404, "Choose the books again.")
        return Reply(200, "application/zip", -1, download("Books from the Nook.zip")) { out ->
            val zip = ZipOutputStream(out)
            val used = HashSet<String>()
            for (file in files) {
                var name = file.name
                var n = 2
                while (!used.add(name.lowercase())) name = "${file.nameWithoutExtension} (${n++}).epub"
                val sum = CRC32()
                val buffer = ByteArray(65_536)
                file.inputStream().use { input ->
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        sum.update(buffer, 0, count)
                    }
                }
                WebAccess.touch()
                zip.putNextEntry(ZipEntry(name).apply {
                    method = ZipEntry.STORED
                    size = file.length()
                    compressedSize = file.length()
                    crc = sum.value
                    time = file.lastModified()
                })
                file.inputStream().use { copy(it, zip) }
                zip.closeEntry()
            }
            zip.finish()
        }
    }

    private fun download(name: String): Map<String, String> {
        val plain = name.map { if (it.code in 32..126 && it != '"' && it != '\\') it else '_' }.joinToString("")
        return mapOf(
            "Content-Disposition" to "attachment; filename=\"$plain\"; filename*=UTF-8''${URLEncoder.encode(name, "UTF-8").replace("+", "%20")}",
            "X-Content-Type-Options" to "nosniff", "Cache-Control" to "no-store"
        )
    }

    // ---------- adding ----------

    private fun parts() = context.externalCacheDir?.apply { mkdirs() }

    private fun upload(r: Request): Reply {
        needStorage()
        val name = r.query["name"].orEmpty()
        if (!name.endsWith(".epub", true)) throw BadRequest(400, "Only EPUB books work here.")
        if (r.length <= 0) throw BadRequest(400, "This file is empty.")
        // On the same storage as the books, so a whole file only has to be renamed. The library skips "Android".
        val folder = parts() ?: throw BadRequest(503, STORAGE_BUSY)
        if (r.length + SPARE > folder.usableSpace) throw BadRequest(507, "There isn’t enough space on the Nook.")
        val token = UUID.randomUUID().toString()
        val part = File(folder, "$PART$token.part")
        var keep = false
        try {
            FileOutputStream(part).use { copy(r.body, it) }
            val parsed = Epub.parse(part)
            if (parsed.error != null) throw BadRequest(400, "This file isn’t a readable EPUB.")
            val title = parsed.title?.takeIf { it != part.name } ?: name
            val people = peopleOf(parsed.authors, parsed.authorSort)
            val key = bookKey(parsed)
            val same = store.books.firstOrNull { book ->
                book.key == key || book.titleSort == foldTitle(title) && (people.isEmpty() || book.people.any { one -> people.any { it.key == one.key } })
            }
            if (same != null && r.query["keep"] == null) {
                waiting[token] = Waiting(part, name)
                keep = true
                return json(JSONObject().put("have", id(same)).put("token", token).put("title", title).put("authors", people.joinToString(", ") { it.name }))
            }
            return json(JSONObject().put("book", describe(save(part, name))))
        } finally {
            if (!keep) part.delete()
        }
    }

    private fun decide(token: String, keep: Boolean): Reply {
        val book = waiting.remove(token) ?: throw BadRequest(404, "Add this book again.")
        try {
            if (!keep) return json(JSONObject())
            needStorage()
            return json(JSONObject().put("book", describe(save(book.part, book.name))))
        } finally {
            book.part.delete()
        }
    }

    private fun save(part: File, name: String): Book {
        // The date it was added, which decides its place under "Recent".
        part.setLastModified(System.currentTimeMillis())
        val folder = File(Environment.getExternalStorageDirectory(), "NOOK/My Files").apply { mkdirs() }
        val target = synchronized(naming) {
            freeFile(folder, fileName(name.dropLast(5))).also { if (!part.renameTo(it)) throw BadRequest(500, "The book couldn’t be saved.") }
        }
        Log.i(TAG, "added ${target.path}, ${target.length()} bytes")
        return store.fileAdded(target) ?: throw BadRequest(500, "The book is saved, but the Nook is still busy. Load this page again in a minute.")
    }

    // ---------- changing ----------

    private fun change(what: String, data: JSONObject): Reply {
        if (!Allowed.change(what, Prefs(context).webAddsOnly)) return HttpServer.error(403, "This Nook only lets a browser add books. You can change that on the Nook, in Settings.")
        when (what) {
            "delete" -> return delete(data)
            "rename" -> return json(JSONObject().put("book", describe(rename(book(data.getString("id")), data.getString("name")))))
            "finished" -> book(data.getString("id")).let { onMain { store.setFinished(it, data.getBoolean("on")) } }
            "note" -> book(data.getString("id")).let { onMain { store.setNote(it, data.getString("note").trim()) } }
            "group" -> group(data)
            "feed" -> return try {
                json(feed(data))
            } catch (e: IOException) {
                HttpServer.error(400, Net.describe(e))
            }
            "zip" -> {
                if (zips.size > 20) zips.clear()
                val token = UUID.randomUUID().toString()
                zips[token] = ids(data).mapNotNull { find(it)?.path }
                return json(JSONObject().put("url", "/api/zip/$token"))
            }
            "invite" -> return json(JSONObject().put("text", Mailbox.letter() ?: throw BadRequest(400, "Turn on the online mailbox on the Nook first.")))
            "accept" -> return try {
                val words = Mailbox.accept(data.getString("text"))
                json(club().put("words", words))
            } catch (e: Problem) {
                HttpServer.error(400, e.message.orEmpty())
            }
            // After this answer is on its way.
            "off" -> main.postDelayed({ WebAccess.stop() }, 500)
            else -> return HttpServer.error(404, "Not found")
        }
        return json(library())
    }

    /** "find" an address, "add" one of those it found, "list" from another program, and "remove". */
    private fun feed(data: JSONObject): JSONObject {
        when (val action = data.getString("do")) {
            "find" -> {
                val address = Catalogs.address(data.getString("address"))
                if (HttpUrl.parse(address) == null) throw BadRequest(400, "This address isn’t complete.")
                val found = Web.find(context, address)
                if (found.isEmpty()) throw BadRequest(400, "No feed found there. If the website shows an address for its feed, type that one.")
                if (found.size > 1) {
                    val now = System.currentTimeMillis()
                    return JSONObject().put("found", JSONArray(found.map { JSONObject().put("address", it.address).put("name", it.name).put("about", Lines.about(it, now)) }))
                }
                return added(found[0])
            }
            "add" -> return added(Web.one(context, data.getString("address")))
            "list" -> {
                val all = FeedReader.opml(data.getString("text"))
                if (all.isEmpty()) throw BadRequest(400, "No feeds found in this file.")
                val new = Feeds.followAll(all)
                return feeds().put("words", if (new == 0) "You follow all of them already" else "${if (new == 1) "1 feed" else "$new feeds"} added")
            }
            "remove" -> Feeds.shelf.feed(data.getString("address"))?.let { onMain { Feeds.remove(it) } }
            else -> throw BadRequest(400, "Can’t $action")
        }
        return feeds()
    }

    private fun added(found: FoundFeed): JSONObject {
        val isNew = Feeds.follow(found)
        return feeds().put("words", if (isNew) "You follow ${found.name} now" else "You follow ${found.name} already")
    }

    private fun ids(data: JSONObject) = data.getJSONArray("ids").let { all -> (0 until all.length()).map { all.getString(it) } }

    private fun delete(data: JSONObject): Reply {
        needStorage()
        val gone = ArrayList<String>()
        val failed = ArrayList<String>()
        for (id in ids(data)) {
            val book = find(id) ?: continue
            val file = File(book.path)
            if (file.delete() || !file.exists()) gone.add(book.path) else failed.add(book.title)
        }
        Log.i(TAG, "deleted $gone")
        store.filesGone(gone)
        if (failed.isNotEmpty()) throw BadRequest(500, "Couldn’t delete ${failed.joinToString(", ")}.")
        return json(library())
    }

    private fun rename(book: Book, wanted: String): Book {
        needStorage()
        val old = File(book.path)
        val name = fileName(wanted.trim().let { if (it.endsWith(".epub", true)) it.dropLast(5) else it }, "")
        if (name.isEmpty()) throw BadRequest(400, "The name is missing.")
        val new = File(old.parentFile, "$name.epub")
        if (new.path == old.path) return book
        synchronized(naming) {
            // The storage sees no difference between capitals and small letters.
            if (new.exists() && !new.path.equals(old.path, true)) throw BadRequest(409, "There’s already a file with this name.")
            if (!old.renameTo(new)) throw BadRequest(500, "The file couldn’t be renamed.")
        }
        return store.fileMoved(book, new) ?: throw BadRequest(500, "The file is renamed, but the Nook is still busy. Load this page again in a minute.")
    }

    /** Shelves and tags: "new", "rename" and "remove" for the group itself, "put" and "take" for books in it. */
    private fun group(data: JSONObject) {
        val kind = if (data.getString("kind") == "tag") Kind.TAG else Kind.SHELF
        val name = tidy(data.getString("name"))
        if (name.isEmpty()) throw BadRequest(400, "The name is missing.")
        val keys = if (data.has("ids")) ids(data).mapNotNull { find(it)?.key }.distinct() else emptyList()
        onMain {
            val there = store.groups.named(kind, name)
            when (val action = data.getString("do")) {
                "new" -> if (there != null) taken(kind, there) else store.addGroup(Group(kind, name))
                "put" -> (there ?: Group(kind, name)).let { group -> store.changeGroups(keys.map { group to it }, emptyList()) }
                "take" -> if (there != null) store.changeGroups(emptyList(), keys.map { there to it })
                "remove" -> if (there != null) store.removeGroup(there)
                "rename" -> {
                    val to = tidy(data.getString("to"))
                    val other = store.groups.named(kind, to)
                    if (to.isEmpty()) throw BadRequest(400, "The name is missing.")
                    if (other != null && other != there) taken(kind, other)
                    if (there != null) store.renameGroup(there, to)
                }
                else -> throw BadRequest(400, "Can’t $action")
            }
        }
    }

    private fun taken(kind: Kind, group: Group): Nothing = throw BadRequest(409, "There is already a ${kind.label} called “${group.name}”.")

    private fun tidy(name: String) = name.trim().replace(Regex("\\s+"), " ").take(80)

    private fun needStorage() {
        if (!Backup.ready()) throw BadRequest(503, STORAGE_BUSY)
    }

    private fun <T> onMain(work: () -> T): T {
        val task = FutureTask(work)
        main.post(task)
        try {
            return task.get(20, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }

    private fun json(content: JSONObject) = Reply.bytes(200, JSON, content.toString().toByteArray(), mapOf("Cache-Control" to "no-store"))

    private companion object {
        const val TAG = "WebApi"
        const val COOKIE = "nook"
        const val PART = "web-"
        const val JSON = "application/json; charset=utf-8"
        const val STORAGE_BUSY = "The Nook’s storage is in use by a computer. Disconnect the cable first."
        /** Left free, so the Nook itself keeps working. */
        const val SPARE = 20_000_000L
        val naming = Any()
        val PAGE = mapOf(
            "/" to Pair("index.html", "text/html; charset=utf-8"),
            "/app.css" to Pair("app.css", "text/css; charset=utf-8"),
            "/app.js" to Pair("app.js", "text/javascript; charset=utf-8"),
            "/icon.svg" to Pair("icon.svg", "image/svg+xml")
        )
    }
}
