package dev.personal.nooklauncher.club

import android.content.Context
import android.util.Log
import dev.personal.nooklauncher.books.Backup
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.BookStore
import dev.personal.nooklauncher.books.Covers
import dev.personal.nooklauncher.books.annotations
import dev.personal.nooklauncher.system.BadRequest
import dev.personal.nooklauncher.system.HttpServer
import dev.personal.nooklauncher.system.Reply
import dev.personal.nooklauncher.system.Request
import dev.personal.nooklauncher.system.hex
import dev.personal.nooklauncher.system.md5
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * What other Nooks can ask for. Two that don't know each other yet can only begin a [Meeting]; everything else is
 * encrypted, and only for members and those you read a book with. Nothing here changes a book or a note of yours. Runs on the server's threads.
 */
class ClubApi(private val context: Context) {
    private val store = BookStore.get(context)

    /** Questions already answered, so that a recorded one can't be asked again. */
    private val nonces = LinkedHashSet<String>()

    fun answer(r: Request): Reply = try {
        when (if (r.method == "POST") r.path else "/") {
            "/meet" -> plain(Club.met(open(r), r.from))
            "/reveal" -> plain(Club.revealed(open(r)))
            "/agree" -> sealed(hear(r) { Club.meetingKey(it) }) { question -> Said(Club.answered(question.from, question.text.getString("do") == "agree")) }
            "/club" -> sealed(hear(r) { id -> Club.members.find(id)?.key?.unhex() }) { member(it) }
            else -> if (r.path.startsWith("/group/")) {
                val group = Groups.find(r.path.removePrefix("/group/"))
                if (group == null) HttpServer.error(403, STRANGER) else sealed(hear(r) { group.secret.unhex() }) { question ->
                    Groups.learn(group.id, question.text, question.from)
                    Said(Groups.page(group.id) ?: JSONObject())
                }
            } else {
                val circle = Together.circles.find(r.path.removePrefix("/circle/"))
                if (circle == null) HttpServer.error(if (r.path.startsWith("/circle/")) 403 else 404, STRANGER)
                else sealed(hear(r) { circle.secret.unhex() }) { together(circle, it) }
            }
        }
    } catch (e: BadRequest) {
        throw e
    } catch (e: JSONException) {
        HttpServer.error(400, "The two launchers don’t understand each other. Is one of them older?")
    } catch (e: IOException) {
        Log.i(TAG, "${r.path}: $e")
        HttpServer.error(400, "The question didn’t arrive in one piece.")
    } catch (e: Exception) {
        Log.e(TAG, r.path, e)
        HttpServer.error(500, "Something went wrong on the other Nook.")
    }

    /** An answer, perhaps with a file behind it. */
    private class Said(val text: JSONObject = JSONObject(), val file: (OutputStream) -> Unit = {})

    private fun member(question: Talk.Question): Said {
        val member = Club.members.find(question.from) ?: throw BadRequest(403, STRANGER)
        val text = question.text
        if (text.getString("do") == "invite") return Said().also { Together.invited(member.id, text) }
        if (text.getString("do") == "club") return Said().also { Groups.invited(member.id, text.getJSONObject("group")) }
        if (!Club.isOpen) return sorry("Open the Book club on ${Club.name} too.")
        // One that only looks who is there must not keep this Nook awake.
        if (!text.optBoolean("quiet") && text.getString("do") != "bye") Club.touch(member.id)
        return when (text.getString("do")) {
            "library" -> Said(library(member, text.optString("known")))
            // Only after this member was told that they may: anybody can call their Nook what they like.
            "mine" -> former(member)?.let { Said(it) } ?: sorry("${Club.name} hasn’t given anything back yet. That’s done there, on the page of your Nook.")
            // It has arrived, so nobody needs it twice.
            "thanks" -> Said().also { givenBack(member) }
            "annotations" -> annotations(member, text)
            "cover" -> cover(book(member, text) ?: return gone())
            "file" -> file(member.id, book(member, text) ?: return gone(), text.optLong("from"), text.optString("version"))
            "bye" -> {
                Club.left(member.id)
                Said()
            }
            else -> sorry("The other Nook has an older launcher, which can’t do this.")
        }
    }

    /** From somebody who reads a book with you. They needn't be a member. */
    private fun together(circle: Circle, question: Talk.Question): Said {
        val text = question.text
        val what = text.getString("do")
        if (what != "file" && what != "cover") return Said(Together.answer(circle, question.from, text))
        val book = Together.book(circle)?.takeIf { !it.isPrivate && circle.part(Club.id) == Part.JOINED } ?: return gone()
        return if (what == "cover") cover(book) else file(question.from, book, text.optLong("from"), text.optString("version"))
    }

    private fun sorry(words: String) = Said(JSONObject().put("error", words))

    private fun gone() = sorry("${Club.name} doesn’t share this book any more.")

    // ---------- your books, which are only ever read ----------

    private fun shared(member: Member) = if (member.books) store.books.filter { !it.isPrivate } else null

    /** Asked for by number, so that no other file can be reached. */
    private fun book(member: Member, text: JSONObject) = text.getString("id").let { id -> shared(member)?.firstOrNull { Shelf.id(it) == id } }

    /** What a member may see of yours, unless they know this version. */
    fun library(member: Member, known: String): JSONObject {
        val all = JSONObject().put("name", Club.name)
        shared(member)?.let { all.put("books", Shelf.describe(it)) }
        if (member.notes) all.put("annotations", Shelf.offer(store.written(store.books)))
        val version = md5(all.toString())
        return if (version == known) JSONObject().put("same", true) else all.put("version", version)
    }

    /** What this member wrote on an earlier Nook, if you gave it back. */
    fun former(member: Member): JSONObject? = if (member.gives.isEmpty()) null
    else JSONObject().put("former", member.gives).put("sets", JSONArray(store.theirs.values.flatten().filter { it.member == member.gives }.map { it.toJson() }))

    fun givenBack(member: Member) {
        if (member.gives.isEmpty()) return
        store.forget(member.gives)
        Club.members.remove(member.gives)
        Club.members.change(member.id) { it.copy(gives = "") }
        Club.changed()
    }

    /** The annotations themselves too, for the mailbox, where nobody can ask for them. A member still chooses which to take. */
    fun wholeLibrary(member: Member): JSONObject {
        val all = library(member, "")
        val sets = JSONArray(if (member.notes) store.written(store.books).filter { !it.isEmpty }.map { it.toJson() } else emptyList<JSONObject>())
        return if (sets.toString().length < MOST / 2) all.put("sets", sets) else all
    }

    fun sharedBook(member: Member, id: String): Book? = shared(member)?.firstOrNull { Shelf.id(it) == id }


    /** Only what was asked for by the key of the book, after its owner chose to take it. */
    private fun annotations(member: Member, text: JSONObject): Said {
        val keys = text.getJSONArray("keys").let { list -> (0 until list.length()).map { list.getString(it) } }.toSet()
        val sets = if (member.notes) store.written(store.books.filter { it.key in keys }) else emptyList()
        return Said(JSONObject().put("sets", JSONArray(sets.map { it.toJson() })))
    }

    private fun cover(book: Book): Said {
        val file = Covers.file(context, book) ?: return sorry("This book has no cover.")
        return send(file, 0, "") { }
    }

    private fun file(who: String, book: Book, from: Long, version: String): Said {
        if (!Backup.ready()) return sorry("${Club.name} is connected to a computer at the moment.")
        // Sending a large book is use too, also when it takes longer than the idle time.
        return try {
            send(File(book.path), from, version) { Club.touch(who) }
        } catch (e: FileNotFoundException) {
            gone()
        }
    }

    /** From the middle only when the file is still the one with that [version]. */
    private fun send(file: File, from: Long, version: String, each: () -> Unit): Said {
        val size = file.length()
        val now = "$size-${file.lastModified()}"
        val start = if (version == now && from in 1 until size) from else 0
        val input = FileInputStream(file)
        return Said(JSONObject().put("size", size).put("version", now).put("from", start)) { out ->
            input.use {
                it.channel.position(start)
                val buffer = ByteArray(32_768)
                while (true) {
                    val n = it.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    each()
                }
            }
        }
    }

    private fun open(r: Request) = JSONObject(r.text())

    private fun hear(r: Request, keyOf: (String) -> ByteArray?): Talk.Question {
        if (r.length > MOST) throw BadRequest(413, "That’s too much at once.")
        val question = Talk.hear(r.body, Club.id, keyOf) ?: throw BadRequest(403, STRANGER)
        synchronized(nonces) {
            if (!nonces.add(question.nonce.hex())) throw BadRequest(403, "This was asked before.")
            if (nonces.size > MOST_NONCES) nonces.iterator().run {
                next()
                remove()
            }
        }
        return question
    }

    private fun plain(text: JSONObject) = Reply.bytes(200, "application/json; charset=utf-8", text.toString().toByteArray())

    private fun sealed(question: Talk.Question, work: (Talk.Question) -> Said): Reply {
        val said = work(question)
        return Reply(200, "application/octet-stream", -1) { out -> Talk.answer(out, question, said.text, said.file) }
    }

    companion object {
        private const val TAG = "ClubApi"
        /** The annotations of one person in one book are the most anybody sends. */
        const val MOST = 3_000_000L
        const val MOST_NONCES = 5000
        private const val STRANGER = "The two Nooks aren’t connected any more. Connect them again."
    }
}
