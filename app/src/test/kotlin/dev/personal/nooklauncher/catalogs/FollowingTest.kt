package dev.personal.nooklauncher.catalogs

import dev.personal.nooklauncher.settings.SettingsCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowingTest {
    private val day = 24 * 3600_000L
    private val start = 1_798_000_000_000L
    private fun book(n: Int, title: String = "Book $n") = Entry(title, listOf("Kim Lee"), offers = listOf(Offer("https://a.org/get/$n.epub", "EPUB", 0)))
    private fun books(vararg n: Int) = n.map { book(it) }
    private val list = Follow("https://a.org/new", "https://a.org/", "New", isSorted = true)
    private fun Follow.look(entries: List<Entry>, now: Long, owned: Set<String> = emptySet()) = after(entries, now) { it.title in owned }
    private fun Follow.titles() = found.map { it.title.removePrefix("Book ").toInt() }

    @Test fun theFirstLookOnlyRemembers() {
        val first = list.look(books(3, 2, 1), start)
        assertTrue(first.found.isEmpty())
        val next = first.look(books(5, 4, 3, 2, 1), start + day)
        assertEquals(listOf(5, 4), next.titles())
        assertEquals(2, next.news)
        assertTrue(next.found.all { it.isWanted })
        assertEquals("nothing twice", 2, next.look(books(5, 4, 3), start + 2 * day).found.size)
    }

    @Test fun itCanBeginWithTheNewest() {
        val first = list.copy(begins = true, most = 2).look(books(5, 4, 3, 2, 1), start)
        assertEquals(listOf(5, 4), first.titles())
        assertTrue(first.look(books(5, 4, 3, 2, 1), start + day).found.size == 2)
    }

    @Test fun onlySoManyAtATime() {
        val next = list.copy(most = 2).look(books(1), start).look(books(5, 4, 3, 2, 1), start + day)
        assertEquals(listOf(true, true, false, false), next.found.map { it.isWanted })
        assertTrue(list.copy(gets = false).look(books(1), start).look(books(2, 1), start + day).found.none { it.isWanted })
    }

    /** One was taken out of the catalog, so an old one moved up into the first page. */
    @Test fun whatMovesUpIsNotNew() = assertTrue(list.look(books(4, 3, 2), start).look(books(4, 2, 1), start + day).found.isEmpty())

    @Test fun withoutAnOrderAnyPlaceCounts() {
        val mixed = list.copy(isSorted = false).look(books(1, 2, 3), start)
        assertEquals(listOf(9), mixed.look(books(1, 2, 3, 9), start + day).titles())
    }

    @Test fun booksYouHaveAndOtherLanguagesAreLeftOut() {
        val old = list.copy(onlyEnglish = true).look(books(1), start)
        fun gutenberg(n: Int, title: String) = Entry(title, text = "Someone", page = "https://www.gutenberg.org/ebooks/$n.opds", thumbnail = "https://a.org/$n.png")
        val new = old.look(listOf(gutenberg(12, "Seitsemän veljestä (Finnish)"), gutenberg(11, "Emma (Volume 1)"), book(2)) + book(1), start + day, setOf("Book 2"))
        assertTrue(new.found.map { it.title }.toString(), new.found.none { "Finnish" in it.title || it.title == "Book 2" })
        assertTrue(Following.isEnglish(gutenberg(1, "Emma (Volume 1)")) && !Following.isEnglish(gutenberg(2, "Faust (German)")))
        assertTrue("another catalog doesn’t mean it that way", Following.isEnglish(book(3, "Learning (German)")))
        assertFalse(Following.isEnglish(Entry("Faust", language = "German")))
    }

    @Test fun howFarToRead() {
        assertFalse("nothing read yet", list.isEnough(emptyList(), 0))
        assertTrue("no end of books without an EPUB", list.isEnough(emptyList(), 10))
        assertTrue("the first page will do", list.isEnough(books(3, 2), 1))
        val known = list.look(books(3, 2), start)
        assertFalse(known.isEnough(books(9, 8), 1))
        assertTrue(known.isEnough(books(4, 3), 1))
        assertFalse(list.copy(isSorted = false).isEnough(books(3, 2), 1))
        assertTrue(list.copy(isSorted = false).isEnough((1..100).map { book(it) }, 1))
    }

    @Test fun onceADay() {
        val looked = list.look(books(1), start)
        assertFalse(looked.isDue(start + 1000))
        assertTrue(looked.isDue(start + day))
        assertTrue(list.isDue(start))
    }

    @Test fun aPageOfWaysToOthers() {
        val links = list.copy(isLinks = true, isSorted = false).look(listOf(Entry("A", page = "https://a.org/a")), start)
            .look(listOf(Entry("A", page = "https://a.org/a"), Entry("B", page = "https://a.org/b")), start + day)
        assertEquals(listOf("B"), links.found.map { it.title })
        assertFalse(links.found[0].isWanted)
    }

    @Test fun theNewestFirst() {
        fun of(url: String, newest: String? = null) = Following.newest(Feed(url, "", emptyList(), null, null, newest = newest))
        assertEquals(Pair("https://www.gutenberg.org/ebooks/search.opds/?query=sea&sort_order=release_date", true), of("https://www.gutenberg.org/ebooks/search.opds/?query=sea&start_index=26"))
        assertEquals(Pair("https://www.gutenberg.org/ebooks/bookshelf/68.opds?sort_order=release_date", true), of("https://www.gutenberg.org/ebooks/bookshelf/68.opds"))
        assertEquals(Pair("https://manybooks.net/opds/new_titles", true), of("https://manybooks.net/opds/new_titles"))
        assertEquals(false, of("https://manybooks.net/opds/genres/10").second)
        assertEquals("a word in a search isn’t an order", false, of("https://a.org/search?q=new").second)
        assertEquals(Pair("https://b.org/?by=date", true), of("https://b.org/", "https://b.org/?by=date"))
        assertTrue(Following.isNewest("Sorted by newest") && !Following.isNewest("Sorted by popularity"))
    }

    /** Your own server at home got another number. */
    @Test fun aCatalogThatMoves() {
        val home = Follow("http://10.0.0.2:8080/opds/new", "http://10.0.0.2:8080/opds", "New", isSorted = true)
        fun at(server: String, vararg n: Int) = n.map { Entry("Book $it", offers = listOf(Offer("http://$server/get/$it.epub", "EPUB", 0))) }
        val moved = home.look(at("10.0.0.2:8080", 2, 1), start).moved("http://10.0.0.2:8080/opds", "http://10.0.0.9:8080/opds")
        assertEquals("http://10.0.0.9:8080/opds/new", moved.address)
        assertTrue("and no book is new because of it", moved.look(at("10.0.0.9:8080", 2, 1), start + day).found.isEmpty())
        assertEquals(home, home.moved("https://other.org/", "https://b.org/"))
    }

    @Test fun theFileKeepsAll() {
        val all = listOf(list.copy(most = 1).look(books(1), start).look(books(3, 2, 1), start + day).copy(problem = "x"), list.copy(address = "https://a.org/b", begins = true))
        val back = Following.decode(Following.encode(all))
        assertEquals(Following.encode(all), Following.encode(back))
        assertEquals(all.map { it.copy(found = emptyList()) }, back.map { it.copy(found = emptyList()) })
        assertEquals(all[0].found.map { it.key }, back[0].found.map { it.key })
        val chosen = Following.decodeChoices(Following.choices(all[0]))
        assertTrue("the backup has no books", chosen.seen.isEmpty() && chosen.found.isEmpty() && chosen.name == "New" && chosen.most == 1)
        assertTrue("followsWhen" in SettingsCopy.KEYS)
    }

    @Test fun whatItSays() {
        val looked = list.look(books(1), start)
        assertEquals("Books · looked today, 8:02 PM", Following.about(looked, "Books", start, "8:02 PM"))
        assertTrue(Following.about(looked, "Books", start + 20 * day, "8:02 PM").startsWith("Books · nothing new since "))
        assertEquals("Books · not looked at yet", Following.about(list, "Books", start, ""))
        assertEquals("Sea", Following.name("“sea”"))
    }
}
