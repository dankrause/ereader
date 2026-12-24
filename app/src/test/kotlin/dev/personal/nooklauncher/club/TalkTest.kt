package dev.personal.nooklauncher.club

import dev.personal.nooklauncher.system.hex
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class TalkTest {
    private val ann = "00112233445566ff"
    private val ben = "a0a1a2a3a4a5a6a7"
    private val key = ByteArray(32) { it.toByte() }

    private fun seal(content: ByteArray) = ByteArrayOutputStream().also { out ->
        SealedOut(out, key).run {
            write(content)
            finish()
        }
    }.toByteArray()

    @Test fun anySizeComesBack() {
        for (size in listOf(0, 1, SealedOut.BLOCK - 1, SealedOut.BLOCK, SealedOut.BLOCK + 1, 200_000)) {
            val content = ByteArray(size) { (it * 7).toByte() }
            assertArrayEquals(content, SealedIn(seal(content).inputStream(), key).readBytes())
        }
    }

    @Test fun changesAreNoticed() {
        val sealed = seal(ByteArray(70_000) { 5 })
        for (at in listOf(0, 3, 4, 20_000, sealed.size - 1)) {
            val bad = sealed.copyOf().also { it[at] = (it[at] + 1).toByte() }
            assertThrows("byte $at", IOException::class.java) { SealedIn(bad.inputStream(), key).readBytes() }
        }
        val block = 4 + SealedOut.BLOCK + SealedOut.CHECK
        // Cut off, also exactly between two blocks; and with the first block left out.
        for (part in listOf(sealed.copyOf(sealed.size - 1), sealed.copyOf(block), sealed.copyOf(2 * block), sealed.copyOfRange(block, sealed.size))) {
            assertThrows(IOException::class.java) { SealedIn(part.inputStream(), key).readBytes() }
        }
        assertThrows(IOException::class.java) { SealedIn(sealed.inputStream(), ByteArray(32)).readBytes() }
    }

    private fun converse(file: ByteArray): Pair<Talk.Question, ByteArray> {
        val (sent, nonce) = Talk.ask(key, ann, ben, JSONObject().put("do", "file"))
        val question = Talk.hear(sent.inputStream(), ben) { if (it == ann) key else null }!!
        val out = ByteArrayOutputStream()
        Talk.answer(out, question, JSONObject().put("size", file.size)) { it.write(file) }
        val answer = Talk.understand(out.toByteArray().inputStream(), key, ann, nonce)
        assertEquals(file.size, answer.text.getInt("size"))
        assertArrayEquals(file, answer.file.readBytes())
        return Pair(question, sent)
    }

    @Test fun questionAndAnswer() {
        val (question, sent) = converse(ByteArray(100_000) { it.toByte() })
        assertEquals(ann, question.from)
        assertEquals("file", question.text.getString("do"))
        assertFalse("readable on the way", "file" in sent.toString(Charsets.ISO_8859_1))
    }

    @Test fun onlyForMembersAndOnlyForTheOneAsked() {
        val (sent, _) = Talk.ask(key, ann, ben, JSONObject())
        assertNull(Talk.hear(sent.inputStream(), ben) { null })
        assertThrows(IOException::class.java) { Talk.hear(sent.inputStream(), ann) { key } }
    }

    @Test fun answerToAnotherQuestion() {
        val (sent, _) = Talk.ask(key, ann, ben, JSONObject())
        val out = ByteArrayOutputStream()
        Talk.answer(out, Talk.hear(sent.inputStream(), ben) { key }!!, JSONObject())
        val (_, later) = Talk.ask(key, ann, ben, JSONObject())
        assertThrows(IOException::class.java) { Talk.understand(out.toByteArray().inputStream(), key, ann, later) }
    }

    @Test fun meeting() {
        val a = Meeting(ann, true)
        val b = Meeting(ben, false)
        assertTrue(Meeting.kept(a.promise, a.open, a.nonce))
        assertFalse(Meeting.kept(a.promise, b.open, a.nonce))
        a.meet(ben, b.open, b.nonce)
        b.meet(ann, a.open, a.nonce)
        assertTrue(a.number, Regex("\\d{4}").matches(a.number))
        assertEquals(a.number, b.number)
        assertArrayEquals(a.key, b.key)
        assertEquals(32, a.key.size)
    }

    @Test fun someoneInBetween() {
        val a = Meeting(ann, true)
        val b = Meeting(ben, false)
        val toA = Meeting(ben, false)
        val toB = Meeting(ann, true)
        a.meet(ben, toA.open, toA.nonce)
        b.meet(ann, toB.open, toB.nonce)
        assertNotEquals(a.key.hex(), b.key.hex())
    }
}
