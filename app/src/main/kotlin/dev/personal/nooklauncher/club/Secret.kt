package dev.personal.nooklauncher.club

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Keys and encryption for the book club, from parts every Android since 4.0 has. No Android here.
 */
object Secret {
    private val random = SecureRandom()

    fun random(count: Int) = ByteArray(count).also { random.nextBytes(it) }

    fun keys(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    /** What two Nooks both arrive at, each from its own private and the other's public key. */
    fun shared(mine: PrivateKey, theirs: ByteArray): ByteArray = KeyAgreement.getInstance("ECDH").run {
        init(mine)
        doPhase(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(theirs)), true)
        generateSecret()
    }

    /** With the length of each part, so that moving a byte from one to the next makes a difference. */
    fun hash(vararg parts: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run {
        for (part in parts) {
            update(ByteBuffer.allocate(4).putInt(part.size).array())
            update(part)
        }
        digest()
    }

    /** A key for one purpose, made from another key. */
    fun derive(key: ByteArray, purpose: String, vararg parts: ByteArray): ByteArray = mac(key).doFinal(hash(purpose.toByteArray(), *parts))

    fun mac(key: ByteArray): Mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }

    /** The key must never be used for anything else: the count always starts at zero. */
    fun cipher(mode: Int, key: ByteArray): Cipher = Cipher.getInstance("AES/CTR/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(ByteArray(16))) }
}

fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

fun String.unhex() = ByteArray(length / 2) { substring(2 * it, 2 * it + 2).toInt(16).toByte() }

/**
 * Encrypts a stream in blocks. Each has a checksum that only the two Nooks can make, over its place in the stream too,
 * so nothing can be changed, left out or cut off unnoticed. [finish] writes the last one.
 */
class SealedOut(private val out: OutputStream, key: ByteArray) : OutputStream() {
    private val cipher = Secret.cipher(Cipher.ENCRYPT_MODE, Secret.derive(key, "read"))
    private val mac = Secret.mac(Secret.derive(key, "check"))
    private val buffer = ByteArray(BLOCK)
    private var filled = 0
    private var count = 0L

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        var from = off
        while (from < off + len) {
            if (filled == BLOCK) send(false)
            val n = minOf(BLOCK - filled, off + len - from)
            System.arraycopy(b, from, buffer, filled, n)
            filled += n
            from += n
        }
    }

    fun finish() {
        send(true)
        out.flush()
    }

    private fun send(last: Boolean) {
        val head = ByteBuffer.allocate(4).putInt(if (last) filled or LAST else filled).array()
        val sealed = cipher.update(buffer, 0, filled) ?: ByteArray(0)
        out.write(head)
        out.write(sealed)
        out.write(checksum(mac, count++, head, sealed))
        filled = 0
    }

    companion object {
        const val BLOCK = 32_768
        const val LAST = 1 shl 30
        const val CHECK = 16

        fun checksum(mac: Mac, count: Long, head: ByteArray, sealed: ByteArray): ByteArray {
            mac.update(ByteBuffer.allocate(8).putLong(count).array())
            mac.update(head)
            return mac.doFinal(sealed).copyOf(CHECK)
        }
    }
}

/** Reads what [SealedOut] wrote. Gives out nothing that hasn't been checked, and an end only where the sender put it. */
class SealedIn(input: InputStream, key: ByteArray) : InputStream() {
    private val input = DataInputStream(input)
    private val cipher = Secret.cipher(Cipher.DECRYPT_MODE, Secret.derive(key, "read"))
    private val mac = Secret.mac(Secret.derive(key, "check"))
    private var block = ByteArray(0)
    private var at = 0
    private var last = false
    private var count = 0L

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (at == block.size) {
            if (last) return -1
            next()
        }
        val n = minOf(len, block.size - at)
        System.arraycopy(block, at, b, off, n)
        at += n
        return n
    }

    private fun next() {
        val head = ByteArray(4).also { input.readFully(it) }
        val number = ByteBuffer.wrap(head).int
        val size = number and SealedOut.LAST.inv()
        if (size !in 0..SealedOut.BLOCK) throw IOException("not a sealed block")
        val sealed = ByteArray(size).also { input.readFully(it) }
        val check = ByteArray(SealedOut.CHECK).also { input.readFully(it) }
        if (!MessageDigest.isEqual(check, SealedOut.checksum(mac, count++, head, sealed))) throw IOException("a block was changed on the way")
        last = number and SealedOut.LAST != 0
        block = cipher.update(sealed) ?: ByteArray(0)
        at = 0
    }

    override fun close() = input.close()
}
