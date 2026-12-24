package dev.personal.nooklauncher.club

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class PostTest {
    private val room = Room(ByteArray(32) { 7 })
    private val other = Room(ByteArray(32) { 8 })

    private fun seal(name: String, text: String) = ByteArrayOutputStream().let { out ->
        room.seal(name, out) { it.write(text.toByteArray()) }
        out.toByteArray()
    }

    private fun refuses(what: String, work: () -> Unit) {
        try {
            work()
        } catch (e: IOException) {
            return
        }
        fail(what)
    }

    @Test fun onlyTheRoomOpensIt() {
        val name = room.page("dan")
        val file = seal(name, "Hello there")
        assertEquals("Hello there", room.open(name, file.inputStream()).reader().readText())
        assertFalse(String(file, Charsets.ISO_8859_1).contains("Hello"))
        refuses("another key") { other.open(name, file.inputStream()).readBytes() }
        refuses("put in another place") { room.open(room.page("kim"), file.inputStream()).readBytes() }
        refuses("cut off") { room.open(name, file.copyOf(file.size - 1).inputStream()).readBytes() }
        file[20] = (file[20] + 1).toByte()
        refuses("changed") { room.open(name, file.inputStream()).readBytes() }
    }

    @Test fun neverTheSameTwice() = assertFalse(seal("a/x", "same").contentEquals(seal("a/x", "same")))

    @Test fun namesTellNothing() {
        assertTrue(room.isPage(room.page("dan")))
        assertFalse(other.isPage(room.page("dan")))
        assertNotEquals(room.page("dan"), room.page("kim"))
        assertFalse("dan" in room.page("dan"))
        // Each room has names of its own for the same person.
        assertNotEquals(room.page("dan").substringAfterLast('/'), other.page("dan").substringAfterLast('/'))
    }

    @Test fun letterSurvivesMail() {
        val letter = Letter("ab".repeat(32), "0123456789abcdef", "Kim’s Nook", "{\"name\":\"Thursday\"}")
        assertEquals(letter, Letter.of("Hi!\n> " + letter.toString().chunked(70).joinToString("\r\n") + "\nBye"))
        assertNull(Letter.of(letter.toString().dropLast(9)))
        assertNull(Letter.of("NOOK-00-END"))
        assertNull(Letter.of("hello"))
    }
}
