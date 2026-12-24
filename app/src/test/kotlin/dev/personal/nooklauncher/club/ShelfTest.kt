package dev.personal.nooklauncher.club

import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.Group
import dev.personal.nooklauncher.books.Kind
import dev.personal.nooklauncher.books.Mark
import dev.personal.nooklauncher.books.Reading
import dev.personal.nooklauncher.books.annotations
import dev.personal.nooklauncher.books.Person
import dev.personal.nooklauncher.catalogs.Owned
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfTest {
    private val member = "00112233445566ff"

    private fun book(title: String, author: String, key: String, groups: List<Group> = emptyList()) = Book(
        "/storage/emulated/0/NOOK/My Files/$title.epub", key, title, author, author, "Series #2", "Press · 2010", "en", "About <b>it</b>", "cover.jpg", 9_800_000,
        "Fiction", 5, 7, 0, 0, null, "secret note", listOf(Person(author, author)), groups
    )

    private val emma = book("Emma", "Jane Austen", "urn:uuid:0123456789")
    private val dune = book("Dune", "Frank Herbert", "urn:isbn:9780441013593", listOf(Group(Kind.SHELF, "Lent out")))

    private fun shelf() = JSONObject().put("name", "Kim’s Nook").put("version", "1").put("books", Shelf.describe(listOf(emma, dune)))

    @Test fun looksLikeACatalog() {
        val entry = Shelf.read(member, JSONObject(shelf().toString())).books!![0]
        assertEquals("Emma", entry.title)
        assertEquals("Jane Austen", entry.by)
        assertEquals("9.8 MB", entry.inList)
        assertEquals("http://club.invalid/$member/file/${Shelf.id(emma)}", entry.offers.single().url)
        assertTrue(entry.isBook)
    }

    @Test fun tellsNoMoreThanNeeded() {
        val text = shelf().toString()
        for (own in listOf("My Files", "secret note", "Lent out")) assertFalse(own, own in text)
    }

    @Test fun knowsWhatIsNew() {
        val mine = Owned(listOf(book("Emma", "Austen, Jane", "another key")))
        assertEquals(listOf("Dune"), Shelf.read(member, shelf()).new { mine.find(it) != null }.map { it.title })
    }

    @Test fun anotherFileIsAnotherBook() = assertNotEquals(Shelf.id(emma), Shelf.id(emma.copy(size = 1)))

    @Test fun nothingShared() = assertNull(Shelf.read(member, JSONObject().put("name", "x").put("version", "1")).books)

    @Test fun saysThatThereAreAnnotationsButNotWhich() {
        val mark = Mark(1, 0, 5, 9, "a passage", "a thought", 1)
        val sets = listOf(annotations(emma, Reading(marks = listOf(mark)), "ff", "Kim’s Nook"), annotations(dune.copy(note = ""), Reading(), "ff", "Kim’s Nook"))
        val sent = shelf().put("annotations", Shelf.offer(sets))
        assertFalse("a thought" in sent.toString() || "a passage" in sent.toString())
        val shelf = Shelf.read(member, sent)
        assertEquals("1 highlight, with a note", shelf.offered!!.single().text)
        assertEquals("9.8 MB · 1 highlight", shelf.books!![0].inList)
        assertEquals("Kim’s note", shelf.books!![0].noteTitle)
        assertEquals("secret note", shelf.books!![0].note)
        assertNull(shelf.offeredFor(shelf.books!![1]))
        assertNull("not shared is not the same as none", Shelf.read(member, shelf()).offered)
    }

    @Test fun olderChoicesGiveNobodyMore() {
        fun list(old: String) = Members.decode("""[{"id": "0011", "name": "x", "key": "${"00".repeat(32)}", "books": true, $old "since": 1}]""").single().notes
        assertTrue(list("\"notes\": true, \"highlights\": true,"))
        assertFalse(list("\"notes\": true, \"highlights\": false,"))
        assertFalse(list("\"notes\": true,"))
        assertTrue(list("\"annotations\": true,"))
    }

    @Test fun privateTag() {
        assertTrue(emma.copy(groups = listOf(Group(Kind.TAG, "Private"))).isPrivate)
        assertFalse(emma.copy(groups = listOf(Group(Kind.SHELF, "private"))).isPrivate)
    }
}
