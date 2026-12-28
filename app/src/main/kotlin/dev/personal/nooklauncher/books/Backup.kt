package dev.personal.nooklauncher.books

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** What you added to a book yourself. [title] and [authors] are only there for people who read the file. */
data class Mine(
    val key: String, val title: String, val authors: String, val opened: Long?, val finished: Boolean?, val note: String?,
    val groups: List<Group> = emptyList(), val reading: Reading? = null)

/** [groups] has all shelves and tags, also those without a book. [theirs] are notes and highlights from the book club; its keys are never in here.
 * [settings] is null unless you want them in the copy; see [dev.personal.nooklauncher.settings.SettingsCopy]. */
data class Copy(val books: List<Mine>, val groups: List<Group>, val theirs: List<Theirs> = emptyList(), val settings: JSONObject? = null)

/**
 * A copy of your notes, Finished marks, shelves and tags, and what our own reader keeps, on the shared storage, because they exist nowhere else. It is written after
 * each change and read back once by a launcher that starts without data. Call off the main thread.
 */
object Backup {
    private const val TAG = "Backup"
    private val folder get() = File(Environment.getExternalStorageDirectory(), "Nook Launcher")
    val file get() = File(folder, "Notes and marks.json")

    fun ready() = Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED

    /** Empty when there is no copy. One that can't be read is set aside, so it isn't overwritten. */
    fun read(): Copy {
        if (!file.isFile) return Copy(emptyList(), emptyList())
        val text = file.readText()
        return try {
            decode(text)
        } catch (e: Exception) {
            Log.w(TAG, "the copy is damaged", e)
            if (!file.renameTo(File(folder, "Notes and marks, damaged ${System.currentTimeMillis()}.json"))) throw IOException("can't set the damaged copy aside")
            Copy(emptyList(), emptyList())
        }
    }

    fun write(context: Context, all: Copy) {
        folder.mkdirs()
        // Written in full before it takes the old one's place, so a flat battery can't leave half a file.
        val temp = File(file.path + ".new")
        FileOutputStream(temp).use {
            it.write(encode(all).toByteArray())
            it.fd.sync()
        }
        if (!temp.renameTo(file)) throw IOException("could not replace ${file.name}")
        // Without this a computer doesn't see the file over USB.
        MediaScannerConnection.scanFile(context, arrayOf(file.path), null, null)
    }

    fun encode(all: Copy): String {
        val books = JSONArray()
        for (mine in all.books) books.put(JSONObject().apply {
            put("key", mine.key)
            put("title", mine.title)
            put("authors", mine.authors)
            // Nothing is written for null.
            put("opened", mine.opened)
            put("finished", mine.finished)
            put("note", mine.note)
            for (kind in Kind.values()) if (mine.groups.any { it.kind == kind }) put(kind.plural, names(mine.groups, kind))
            mine.reading?.let { put("reading", it.toJson()) }
        })
        val copy = JSONObject().put("version", 6)
        for (kind in Kind.values()) copy.put(kind.plural, names(all.groups, kind))
        val club = JSONArray()
        for (t in all.theirs) club.put(t.toJson().put("hidden", t.hidden))
        return copy.put("books", books).put("club", club).put("settings", all.settings).toString(2)
    }

    private fun names(groups: List<Group>, kind: Kind) = JSONArray(groups.filter { it.kind == kind }.map { it.name })

    /** Version 1, from before 0.29, has no shelves or tags. */
    private fun groups(from: JSONObject): List<Group> = Kind.values().flatMap { kind ->
        val names = from.optJSONArray(kind.plural) ?: JSONArray()
        (0 until names.length()).map { Group(kind, names.getString(it)) }
    }

    /** New in version 3. */
    private fun theirs(from: JSONObject): List<Theirs> {
        val club = from.optJSONArray("club") ?: JSONArray()
        return (0 until club.length()).map { club.getJSONObject(it) }.map {
            Theirs.of(it).copy(hidden = it.optBoolean("hidden"))
        }
    }

    fun decode(text: String): Copy {
        val copy = JSONObject(text)
        val books = copy.getJSONArray("books")
        return Copy((0 until books.length()).map { i ->
            val book = books.getJSONObject(i)
            Mine(
                book.getString("key"), book.optString("title"), book.optString("authors"),
                if (book.has("opened")) book.getLong("opened") else null,
                if (book.has("finished")) book.getBoolean("finished") else null,
                if (book.has("note")) book.getString("note") else null,
                groups(book), book.optJSONObject("reading")?.let { Reading.of(it) }
            )
        }, groups(copy), theirs(copy), copy.optJSONObject("settings"))
    }
}
