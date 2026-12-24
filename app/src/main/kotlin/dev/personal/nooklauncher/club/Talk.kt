package dev.personal.nooklauncher.club

import dev.personal.nooklauncher.system.hex
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * How two members' Nooks talk: a question, and an answer that may have a file behind it. Every one gets a key of its
 * own, made from the key the two share. No Android here.
 */
object Talk {
    /** Bytes in the id of a Nook. */
    const val ID = 8
    private const val NONCE = 16
    /** A library with its descriptions; enough for some thousands of books. */
    private const val MAX_TEXT = 24_000_000

    class Question(val from: String, val nonce: ByteArray, val key: ByteArray, val text: JSONObject)
    class Answer(val text: JSONObject, val file: InputStream)

    /** The bytes to send, and the nonce that the answer needs. */
    fun ask(key: ByteArray, from: String, to: String, text: JSONObject): Pair<ByteArray, ByteArray> {
        val nonce = Secret.random(NONCE)
        val out = ByteArrayOutputStream()
        out.write(from.unhex())
        out.write(nonce)
        SealedOut(out, Secret.derive(key, "question", to.unhex(), nonce)).run {
            write(text.toString().toByteArray())
            finish()
        }
        return Pair(out.toByteArray(), nonce)
    }

    /** [keyOf] knows the members; null when this isn't one. */
    fun hear(input: InputStream, me: String, keyOf: (String) -> ByteArray?): Question? {
        val data = DataInputStream(input)
        val from = ByteArray(ID).also { data.readFully(it) }
        val nonce = ByteArray(NONCE).also { data.readFully(it) }
        val key = keyOf(from.hex()) ?: return null
        val text = SealedIn(data, Secret.derive(key, "question", me.unhex(), nonce)).readBytes().toString(Charsets.UTF_8)
        return Question(from.hex(), nonce, key, JSONObject(text))
    }

    fun answer(out: OutputStream, to: Question, text: JSONObject, file: (OutputStream) -> Unit = {}) {
        val nonce = Secret.random(NONCE)
        out.write(nonce)
        val sealed = SealedOut(out, Secret.derive(to.key, "answer", to.from.unhex(), to.nonce, nonce))
        val bytes = text.toString().toByteArray()
        DataOutputStream(sealed).writeInt(bytes.size)
        sealed.write(bytes)
        file(sealed)
        sealed.finish()
    }

    /** [nonce] is the one of the question, [me] who asked it. */
    fun understand(input: InputStream, key: ByteArray, me: String, nonce: ByteArray): Answer {
        val other = ByteArray(NONCE).also { DataInputStream(input).readFully(it) }
        val sealed = DataInputStream(SealedIn(input, Secret.derive(key, "answer", me.unhex(), nonce, other)))
        val size = sealed.readInt()
        if (size !in 2..MAX_TEXT) throw IOException("answer of $size bytes")
        return Answer(JSONObject(ByteArray(size).also { sealed.readFully(it) }.toString(Charsets.UTF_8)), sealed)
    }
}
