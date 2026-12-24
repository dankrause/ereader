package dev.personal.nooklauncher.books

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseTest {
    private fun sorts(vararg authors: String, fileAs: String? = null) = peopleOf(authors.toList(), fileAs).map { it.sort }
    private fun names(vararg authors: String) = peopleOf(authors.toList(), null).map { it.name }

    @Test fun authorsAsTheFilesWriteThem() {
        assertEquals(listOf("Kurt Vonnegut"), names("Vonnegut, Kurt"))
        assertEquals(listOf("Neil Gaiman", "Michael Reaves"), names("Neil Gaiman; Michael Reaves"))
        assertEquals(listOf("Melissa Yi", "Melissa Yuan-Innes"), names("Melissa Yi, Melissa Yuan-Innes"))
        assertEquals(listOf("Anne Petty", "Jonathan Maberry", "Brett J. Talley"), names("Anne Petty, Jonathan Maberry, Brett J. Talley"))
        assertEquals(listOf("Walter Isaacson"), names("Isaacson, Walter [Isaacson, Walter]", "chenjin5.com"))
        assertEquals(listOf("The Damn Interesting Editors"), names("Damn Interesting Editors, The"))
        assertEquals(listOf("Ursula K. Le Guin"), names("Le Guin, Ursula K."))
        assertEquals(listOf("Billy Dee Williams", "Rob MacGregor"), names("Williams, Billy Dee", "MacGregor, Rob"))
        assertEquals(emptyList<String>(), names())
    }

    @Test fun authorsByLastName() {
        assertEquals(listOf("Le Guin, Ursula K."), sorts("Ursula K. Le Guin"))
        assertEquals(listOf("Vonnegut, Kurt"), sorts("Vonnegut, Kurt", fileAs = "Kurt, Vonnegut,"))
        assertEquals(listOf("King, Martin Luther"), sorts("Martin Luther King, Jr."))
        assertEquals(listOf("Homer"), sorts("Homer"))
        // The file knows best where a name splits, but only if it is about this name.
        assertEquals(listOf("Noux, O'Neil De"), sorts("O'Neil De Noux", fileAs = "Noux, O'Neil De"))
        assertEquals(listOf("Maas, Sarah J."), sorts("Sarah J. Maas", fileAs = "Unknown"))
        assertEquals(listOf("Benford, Gregory"), sorts("Gregory Benford", fileAs = "Last, First M"))
    }

    private fun by(title: String, author: String, series: String? = null, groups: List<Group> = emptyList()) =
        book(title, author).copy(people = peopleOf(listOf(author), null), series = series, groups = groups)

    @Test fun spellingsOfOneAuthorAreOneEntry() {
        val books = listOf(by("a", "Kevin J Anderson"), by("b", "Kevin J. Anderson"), by("c", "Kevin J. Anderson"), by("d", "Homer"))
        val facets = authorFacets(books)
        assertEquals(listOf("Anderson, Kevin J." to 3, "Homer" to 1), facets.map { it.name to it.count })
        assertEquals(3, books.count { facets[0].scope.has(it) })
    }

    @Test fun seriesInOrder() {
        val books = listOf(by("Z", "A", "Saga #10"), by("Y", "A", "Saga #2"), by("X", "A", "Saga"), by("W", "A", "The Hill"), by("V", "A"))
        assertEquals(listOf("The Hill" to 1, "Saga" to 3), seriesFacets(books).map { it.name to it.count })
        val saga = seriesFacets(books)[1].scope
        assertEquals(listOf("Y", "Z", "X"), books.filter { saga.has(it) }.arrange(Filter.ALL, Sort.NUMBER).map { it.title })
    }

    @Test fun search() {
        val book = by("Howl’s Moving Castle", "René Wynne-Jones", "Castles #1", listOf(Group(Kind.TAG, "Funny")))
        for (words in listOf("howls", "howl's castle", "RENE", "wynne jones", "castles 1", "funny moving")) assertTrue(words, Scope.Found(words).has(book))
        assertFalse(Scope.Found("howl vonnegut").has(book))
        assertFalse(Scope.Found("?!").has(book))
    }

    @Test fun lettersToJumpTo() {
        assertEquals('T', book("The Thief").letter(Sort.TITLE))
        assertEquals('E', book("“Élan”").letter(Sort.TITLE))
        assertEquals('#', book("1984").letter(Sort.TITLE))
        assertEquals(null, book("1984").letter(Sort.RECENT))
        val sorted = listOf(book("Zero"), book("1984"), book("A Zoo"), book("Emma")).arrange(Filter.ALL, Sort.TITLE)
        assertEquals(listOf('#', 'E', 'Z', 'Z'), sorted.map { it.letter(Sort.TITLE) })
    }

    private fun groups(sizes: String, most: Int) = letterGroups(sizes.split(' ').flatMap { s -> List(s.drop(1).toInt()) { s[0] } }, most).map { it.label to it.start }

    @Test fun letterGroupsAreAboutEqual() {
        assertEquals(listOf("A" to 0, "B" to 1), groups("A1 B1", 9))
        assertEquals(listOf("#–C" to 0, "D" to 6, "E–Z" to 16), groups("#1 A2 C3 D10 E4 Z1", 3))
        // The titles of Dan's library.
        val all = groups("A9 B17 C17 D9 E3 F7 G8 H12 I10 K1 L11 M6 N8 O4 P5 R6 S14 T7 U2 W4 Y1 Z3", 9)
        assertEquals(listOf("A", "B", "C", "D–F", "G–H", "I–L", "M–P", "R–S", "T–Z"), all.map { it.first })
        assertEquals(43, all[3].second)
    }

    @Test fun noLetterGroupsForAFewPages() {
        val letters = "AABBCCDD".toList()
        assertEquals(0, letterGroups(letters, 2, 9).size)
        assertEquals(3, letterGroups(letters, 3, 9).size)
        assertEquals(0, letterGroups(emptyList(), 1, 9).size)
        assertEquals(0, letterGroups("AAAA".toList(), 4, 9).size)
    }

    @Test fun shelvesWithoutBooksAreListed() {
        val a = Group(Kind.SHELF, "To lend")
        val all = listOf(a, Group(Kind.SHELF, "Empty"), Group(Kind.TAG, "to lend"))
        assertEquals(listOf("Empty" to 0, "To lend" to 1), groupFacets(listOf(by("x", "y", groups = listOf(a))), all, Kind.SHELF).map { it.name to it.count })
        assertEquals(a, all.named(Kind.SHELF, " to LEND"))
    }
}
