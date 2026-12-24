package dev.personal.nooklauncher.club

import java.nio.ByteBuffer
import java.util.Locale

/**
 * Two Nooks agreeing on a key for the first time. Both show [number], and only when it is the same is nobody in
 * between. The one who [starts] promises its key before it sees the other's: otherwise someone in between could try
 * keys until the four digits match. No Android here.
 */
class Meeting(private val me: String, val starts: Boolean) {
    private val keys = Secret.keys()
    val open: ByteArray = keys.public.encoded
    val nonce = Secret.random(16)
    val promise get() = Secret.hash(open, nonce)

    var number = ""
        private set
    /** What the two will share; empty until [meet]. */
    var key = ByteArray(0)
        private set

    fun meet(other: String, otherOpen: ByteArray, otherNonce: ByteArray) {
        val mine = arrayOf(me.unhex(), open, nonce)
        val theirs = arrayOf(other.unhex(), otherOpen, otherNonce)
        val all = if (starts) mine + theirs else theirs + mine
        val seen = Secret.derive(Secret.shared(keys.private, otherOpen), "meeting", *all)
        key = Secret.derive(seen, "key")
        number = "%04d".format(Locale.US, (ByteBuffer.wrap(Secret.derive(seen, "number")).int.toLong() and 0xffffffffL) % 10_000)
    }

    companion object {
        /** Whether a key is the one that was promised. */
        fun kept(promise: ByteArray, open: ByteArray, nonce: ByteArray) = promise.contentEquals(Secret.hash(open, nonce))
    }
}
