package dev.personal.nooklauncher.books

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupTest {
    private val lent = Group(Kind.SHELF, "Lent “out”")
    private val funny = Group(Kind.TAG, "funny")

    @Test fun everythingComesBack() {
        val all = Copy(
            listOf(
                Mine("urn:isbn:1", "Emma", "Jane Austen", 1_797_980_000_000, true, "Line 1\nLine “2” é", listOf(lent, funny)),
                Mine("b|c", "", "", null, false, ""),
                Mine("d", "D", "", 5, null, null),
                Mine("e", "E", "", null, null, null, listOf(funny)),
                Mine("f", "F", "", 5, null, null, reading = Reading(
                    ReadingPlace(3, 120, 14, 200, "Chapter “2”", true),
                    listOf(Mark(1, 2, 10, 20, "A passage\nof two lines", "note", 9, "One"), Mark(2, 2, 30, 30, "", "", 10), Mark(4, 2, 50, 60, "x", "", 10, onlyMe = true)),
                    listOf(Word(3, "dogged", 2, 40, 10)), listOf(Answer(5, "00ff:7", "Yes")), ahead = true, kept = true, revised = 9
                ))
            ),
            listOf(lent, Group(Kind.SHELF, "Empty"), funny),
            listOf(Theirs("00112233445566ff", "Kim’s Nook", "b|c", "Emma", "Jane Austen", "Two\nlines", listOf(Highlight("“Quoted”", "", "12"), Highlight("a", "b", "3", 4, 5, 6, 7, "Two"), Highlight("", "Yes", "", 8, answers = "ff:1")), 44, true))
        )
        assertEquals(all, Backup.decode(Backup.encode(all)))
        assertEquals(Copy(emptyList(), emptyList()), Backup.decode(Backup.encode(Copy(emptyList(), emptyList()))))
    }

    @Test fun copiesFromBeforeShelvesStillWork() = assertEquals(
        Copy(listOf(Mine("a", "A", "B", 7, true, "n")), emptyList()),
        Backup.decode("""{"version": 1, "books": [{"key": "a", "title": "A", "authors": "B", "opened": 7, "finished": true, "note": "n"}]}""")
    )

    @Test fun halfAFileIsNotTakenForAnEmptyOne() {
        val text = Backup.encode(Copy(listOf(Mine("a", "A", "", 1, true, "note")), emptyList()))
        assertThrows(Exception::class.java) { Backup.decode(text.take(text.length / 2)) }
        assertThrows(Exception::class.java) { Backup.decode("") }
    }
}
