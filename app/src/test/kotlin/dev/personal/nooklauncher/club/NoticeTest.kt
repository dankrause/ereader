package dev.personal.nooklauncher.club

import dev.personal.nooklauncher.books.ofPerson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeTest {
    private val id = "00112233445566ff"

    private fun decode(text: String) = text.toByteArray().let { Notice.decode(it, it.size) }

    @Test fun comesBack() {
        val all = Notice(id, true, 48621, "Kim’s Nook")
        val bytes = all.encode()
        assertTrue(bytes.size < Notice.MOST)
        assertEquals(all, Notice.decode(bytes.copyOf(Notice.MOST), bytes.size))
    }

    @Test fun noNameWhenItCannotBeReached() {
        val bytes = Notice(id, false, 0, "Kim’s Nook").encode()
        assertTrue("Kim" !in bytes.toString(Charsets.UTF_8))
        assertEquals(Notice(id, false, 0, ""), Notice.decode(bytes, bytes.size))
    }

    @Test fun nonsense() {
        for (text in listOf("", "hello", "[]", "{}", "{\"nook\":1}", "{\"nook\":2,\"id\":\"$id\"}", "{\"nook\":1,\"id\":\"../../etc\"}", "{\"nook\":1,\"id\":\"$id\",\"port\":70000}")) {
            assertNull(text, decode(text))
        }
        assertEquals("a b", decode("{\"nook\":1,\"id\":\"$id\",\"port\":5,\"name\":\" a\\n\\n b \"}")!!.name)
    }

    @Test fun members() {
        val all = listOf(Member(id, "Kim’s Nook", "00ff", true, false, 1, 2, "192.168.1.5", 48621), Member("a0a1a2a3a4a5a6a7", "x", "11", false, true))
        assertEquals(all, Members.decode(Members.encode(all)))
    }

    @Test fun people() {
        assertEquals("Kim’s note", ofPerson("Kim’s Nook", "note"))
        assertEquals("Kim’s note", ofPerson("Kim's nook", "note"))
        assertEquals("Nook 12’s note", ofPerson("Nook 12", "note"))
    }
}
