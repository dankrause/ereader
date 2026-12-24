package dev.personal.nooklauncher.online

import android.content.Context
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.R
import dev.personal.nooklauncher.catalogs.Net
import dev.personal.nooklauncher.catalogs.Problem
import java.io.File
import java.io.RandomAccessFile
import okhttp3.MediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject

/** Nobody is signed in, or not any more. */
class SignedOut(message: String = "Sign in again, on the Book club page.") : Problem(message)

/** The address hasn't been confirmed. */
class Unconfirmed : Problem("Confirm your email address first.")

/**
 * How to talk to the online service (`service/` in the sources). Its address is all the launcher knows about it, and is
 * built in. Not for the main thread.
 */
class Service(private val context: Context) {
    private val api = Prefs(context).serviceTest?.let { "http://$it:5001/demo-nook/us-central1/api" } ?: context.getString(R.string.service)

    val exists get() = api.isNotEmpty()

    /** Something about the account, such as "enter". [pass] once somebody is signed in. */
    fun account(what: String, question: JSONObject, pass: String = ""): JSONObject = ask("/account/$what", question, pass).use { parse(it) }

    private fun parse(response: Response) = try {
        JSONObject(response.body()!!.string())
    } catch (e: JSONException) {
        JSONObject()
    }

    /** To be closed. */
    fun ask(path: String, question: JSONObject, pass: String): Response =
        send(Request.Builder().url(api + path).post(RequestBody.create(MediaType.parse("application/json"), question.toString())), pass)

    private fun send(request: Request.Builder, pass: String): Response {
        if (pass.isNotEmpty()) request.header("Authorization", "Bearer $pass")
        val response = Net.send(context, request)
        if (response.isSuccessful) return response
        val words = response.use { parse(it).text("error") }
        throw when (response.code()) {
            401 -> SignedOut()
            403 -> if (words.startsWith("Confirm")) Unconfirmed() else Problem(words)
            else -> Problem(words.ifEmpty { "The online service answered with error ${response.code()}." })
        }
    }

    // ---------- the books, in parts ----------

    /** The next part of a book, from byte [from] on. To be closed. */
    fun fetch(club: String, hash: String, from: Long, pass: String): Response =
        send(Request.Builder().url("$api/book/$club/$hash").header("Accept-Encoding", "identity").header("Range", "bytes=$from-"), pass)

    /** The parts that are missing there. [pass] is asked for each, as many take longer than one is good for. */
    fun bring(club: String, hash: String, book: File, pass: () -> String, tell: (Long) -> Unit) {
        val there = send(Request.Builder().url("$api/book/$club/$hash/"), pass()).use { parse(it) }.optJSONObject("parts")
        RandomAccessFile(book, "r").use { file ->
            val buffer = ByteArray(PART)
            for (n in 0..(file.length() - 1) / PART) {
                val size = minOf(PART.toLong(), file.length() - n * PART).toInt()
                if (there?.optInt("$n") != size) {
                    file.seek(n * PART)
                    file.readFully(buffer, 0, size)
                    send(Request.Builder().url("$api/book/$club/$hash/$n").put(RequestBody.create(MediaType.parse("application/octet-stream"), buffer, 0, size)), pass()).close()
                }
                tell(n * PART + size)
            }
        }
    }

    private companion object {
        /** As in `service/functions/books.js`. */
        const val PART = 8 shl 20
    }
}
