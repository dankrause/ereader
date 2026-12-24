package dev.personal.nooklauncher.club

import dev.personal.nooklauncher.system.hex
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * How things lie in the mailbox. Those who share a [secret], two members, a club or a circle, have a room of their own. The
 * names say nothing to anybody else, and each file has its own key, made from the secret, the name and some random
 * bytes in front. So a file can't be read, changed or put in another's place. No Android here.
 */
class Room(private val secret: ByteArray) {
    /** What the mailbox calls it. */
    val room = Secret.derive(secret, "room").hex().take(32)

    /** What the Nook with this number wrote. */
    fun page(who: String) = "$PAGES$room/${part(who)}"

    fun book(which: String) = "$BOOKS$room/${part(which)}"

    fun isPage(name: String) = name.startsWith("$PAGES$room/")

    private fun part(of: String) = Secret.derive(secret, "name", of.toByteArray()).hex().take(32)

    private fun key(name: String, salt: ByteArray) = Secret.derive(secret, "file", name.toByteArray(), salt)

    fun seal(name: String, out: OutputStream, write: (OutputStream) -> Unit) {
        val salt = Secret.random(SALT)
        out.write(salt)
        SealedOut(out, key(name, salt)).let {
            write(it)
            it.finish()
        }
    }

    fun open(name: String, from: InputStream): InputStream {
        val salt = ByteArray(SALT)
        DataInputStream(from).readFully(salt)
        return SealedIn(from, key(name, salt))
    }

    companion object {
        private const val SALT = 16
        const val PAGES = "a/"
        const val BOOKS = "b/"
        /** The mailbox clears a page away after a year. One's own are written again long before. */
        const val RENEW_MS = 300 * 86_400_000L
    }
}

/** An invitation for somebody far away, as text to send in any way you like. Whoever has it can use it, once. [club] is a [Group] they are asked into, as JSON, or nothing. */
data class Letter(val secret: String, val from: String, val name: String, val club: String = "") {
    override fun toString(): String {
        val out = ByteArrayOutputStream()
        out.write(JSONObject().put("secret", secret).put("from", from).put("name", name).put("club", club).toString().toByteArray())
        return BEGIN + out.toByteArray().hex() + END
    }

    companion object {
        private const val BEGIN = "NOOK-"
        private const val END = "-END"

        /** Null when it isn't one. Mail programs break long lines, so white space doesn't matter. */
        fun of(text: String): Letter? {
            val words = Regex("$BEGIN([0-9a-f]+)$END").find(text.filter { !it.isWhitespace() })?.groupValues?.get(1) ?: return null
            return try {
                val from = JSONObject(ByteArrayInputStream(words.unhex()).reader().readText())
                Letter(from.getString("secret"), from.getString("from"), Notice.cleanName(from.getString("name")), from.optString("club"))
                    .takeIf { Notice.isId(it.from) && it.secret.length == 64 }
            } catch (e: Exception) {
                null
            }
        }
    }
}
