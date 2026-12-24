package dev.personal.nooklauncher.club

import android.content.Context
import dev.personal.nooklauncher.catalogs.Net
import dev.personal.nooklauncher.catalogs.Problem
import okhttp3.MediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream

/** A file in the mailbox. [id] changes with every new version of it, and [time] is when that one arrived. */
data class Stored(val name: String, val id: String, val time: Long, val size: Long)

/**
 * The service that keeps the files of the mailbox: `mailbox/worker.js`, at Cloudflare. It only sees encrypted files
 * with names that mean nothing, see [Post], and only shows those in rooms one can name. Not for the main thread.
 */
class Depot(private val context: Context, private val home: String, private val pass: String) {
    /** The time over there: the clock of a Nook can be years off. */
    var now = 0L
        private set

    /** What is in these rooms. */
    fun look(rooms: Collection<String>): List<Stored> = rooms.distinct().chunked(MOST_ROOMS).flatMap { some ->
        val question = RequestBody.create(MediaType.parse("application/json"), JSONObject().put("rooms", JSONArray(some)).toString())
        val answer = ask { url("$home/look").post(question) }.use { JSONObject(it.body()!!.string()) }
        now = answer.getLong("now")
        val files = answer.getJSONArray("files")
        (0 until files.length()).map { i -> files.getJSONObject(i).let { Stored(it.getString("name"), it.getString("id"), it.getLong("time"), it.getLong("size")) } }
    }

    /** To be closed. */
    fun read(name: String): InputStream = ask { url("$home/file/$name") }.body()!!.byteStream()

    /** In place of an older one. */
    fun write(name: String, file: File) = ask { url("$home/file/$name").put(RequestBody.create(MediaType.parse("application/octet-stream"), file)) }.close()

    private fun ask(request: Request.Builder.() -> Unit): Response {
        var tries = 0
        while (true) {
            val response = try {
                Net.send(context, Request.Builder().apply(request).header("Authorization", "Bearer $pass"))
            } catch (e: IOException) {
                if (e is Problem || ++tries >= TRIES) throw e
                continue
            }
            if (response.isSuccessful) return response
            val code = response.code()
            response.close()
            // A room that is being moved to another computer over there answers a moment later.
            if (code in AGAIN && ++tries < TRIES) continue
            throw when (code) {
                404 -> Missing()
                401 -> Problem("The mailbox doesn’t know this launcher. Is there a newer version?")
                413 -> Problem("This is too large for the mailbox.")
                429 -> Problem("The mailbox has had enough for today. It goes on tomorrow.")
                507 -> Problem("The mailbox is full. Old books are cleared away after a month.")
                else -> Problem("The mailbox answered with error $code.")
            }
        }
    }

    private companion object {
        const val TRIES = 3
        const val MOST_ROOMS = 40
        val AGAIN = setOf(500, 502, 503, 504)
    }
}

/** There is no such file. */
class Missing : Problem("It isn’t in the mailbox.")
