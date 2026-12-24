package dev.personal.nooklauncher.books

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PassagesTest {
    private fun mark(made: Long, from: Int, to: Int, note: String = "", onlyMe: Boolean = false) = Mark(made, 1, from, to, "mine $from", note, 3, onlyMe = onlyMe)
    private fun high(made: Long, from: Int, to: Int, note: String = "", chapter: Int = 1) = Highlight("theirs $from", note, "3", made, chapter, from, to)
    private fun set(who: String, vararg marks: Highlight, stamp: Long = 1) = Theirs(who.lowercase(), "$who’s Nook", "k", "T", "A", highlights = marks.toList(), stamp = stamp)

    private val mine = Reading(marks = listOf(mark(1, 100, 200, "My note"), mark(2, 400, 400)))

    @Test fun onePassageForAllWhoMarkedIt() {
        val all = passages(mine, listOf(set("Kim", high(5, 110, 210, "Hers")), set("Lee", high(6, 100, 195), high(7, 300, 350))), setOf("me"), null).all
        assertEquals(listOf(100, 300), all.map { it.from })
        assertEquals(listOf("You", "Kim", "Lee"), all[0].voices.map { it.who })
        assertEquals(listOf("You", "Kim"), all[0].noted.map { it.who })
        assertEquals(1L, all[0].mine!!.made)
        assertNull(all[1].mine)
    }

    @Test fun twoOfYoursStayTwo() = assertEquals(2, passages(Reading(marks = listOf(mark(1, 10, 20), mark(2, 11, 20))), emptyList(), setOf("me"), null).all.size)

    @Test fun nothingFromFurtherOn() {
        val theirs = listOf(set("Kim", high(5, 100, 200, chapter = 0), high(6, 499, 510), high(7, 500, 510), high(8, 3, 9, chapter = 2)))
        val some = passages(mine, theirs, setOf("me"), Reached(1, 500))
        assertEquals(2, some.ahead)
        assertEquals(listOf(5L, 1L, 6L), some.all.map { it.voices[0].made })
        assertEquals("yours are always there", 1, passages(mine, theirs, setOf("me"), Reached(0, 0)).all.size)
    }

    @Test fun answersComeBelowTheirNote() {
        val reading = mine.copy(answers = listOf(Answer(9, Theirs.nameOf("kim", 5), "Really?")))
        val kim = set("Kim", high(5, 300, 350, "Odd"), Highlight("", "I agree", "", 6, answers = Theirs.nameOf("me", 1)))
        val all = passages(reading, listOf(kim), setOf("me"), null).all
        assertEquals(2, all.size)
        assertEquals("I agree", all[0].voices.single().answers.single().note)
        assertEquals("Really?", all[1].voices.single().answers.single().note)
    }

    @Test fun yourCopyDecidesWhereAPassageIs() {
        val moved = set("Kim", high(5, 10, 20), high(6, 30, 40)).copy(spots = listOf(Spot(3, 70, 80, 12), Spot(-1)))
        val all = passages(Reading(), listOf(moved), setOf("me"), null).all
        assertEquals(listOf(3, -1), all.map { it.chapter })
        assertEquals(12, all[0].page)
        assertEquals(moved.spots, spotsOf(moved.spots!!.toText()))
    }

    @Test fun onlyWhatOthersMaySee() {
        val book = Book("/a.epub", "k", "T", "A", "A", "", "", "", "", null, 1, "", 0, 0, 0, 0, null, "About it", emptyList(), emptyList())
        val reading = mine.copy(marks = mine.marks + mark(3, 5, 9, "secret", onlyMe = true), answers = listOf(Answer(9, "kim:5", "Yes")), revised = 7)
        val set = annotations(book, reading, "me", "My Nook")
        assertEquals(listOf(1L, 9L), set.highlights.map { it.made })
        assertEquals(1, set.marked)
        assertEquals(set, Theirs.of(org.json.JSONObject(set.toJson().toString())))
    }

    @Test fun theNewestCounts() {
        val old = set("Kim", high(5, 1, 2), stamp = 5).copy(hidden = true, spots = listOf(Spot(1, 1, 2, 1)))
        assertNull("the same again", newer(old, old.copy(hidden = false, spots = null), true))
        assertNull("older, passed on by somebody", newer(old, set("Kim", stamp = 4), false))
        assertNull("only its owner can say something else with the same stamp", newer(old, set("Kim", stamp = 5), false))
        val now = newer(old, set("Kim", high(5, 1, 2, "new"), stamp = 6), false)!!
        assertTrue(now.hidden)
        assertNull("has to be looked for again", now.spots)
        assertEquals(old.spots, newer(old, set("Kim", high(5, 1, 2), stamp = 6).copy(note = "n"), true)!!.spots)
    }

    @Test fun lettersInTheMargin() {
        assertEquals(mapOf("kim" to "Ki", "kay" to "Ka", "lee" to "L"), signs(listOf(set("Kim"), set("Kay"), set("Lee"))))
    }

    @Test fun counts() {
        assertEquals("14 highlights, 6 with a note", annotationsText(14, 6))
        assertEquals("1 highlight", annotationsText(1, 0))
        assertEquals("A note about the book", annotationsText(0, 0))
    }

    @Test fun toTalkAbout() {
        val kim = set("Kim", high(5, 100, 200, "Why?"), high(6, 300, 350, "Yes."), high(7, 600, 650, "And then?").copy(page = "9"))
        val reading = mine.copy(answers = listOf(Answer(9, Theirs.nameOf("kim", 6), "No.")))
        val all = passages(reading, listOf(kim), setOf("me"), null).all
        assertEquals(listOf(100), all.toTalkAbout(Topic.MOST, null).map { it.from })
        assertEquals(listOf(100, 600), all.toTalkAbout(Topic.QUESTIONS, null).map { it.from })
        assertEquals("nothing from after the stop", listOf(100), all.toTalkAbout(Topic.QUESTIONS, 8).map { it.from })
        assertEquals(listOf(300), all.toTalkAbout(Topic.ANSWERED, 8).map { it.from })
    }

    @Test fun answersToAnEarlierNookOfYours() {
        val kim = set("Kim", Highlight("", "Welcome back", "", 6, answers = Theirs.nameOf("old", 1)))
        assertEquals("Welcome back", passages(mine, listOf(kim), setOf("old", "me"), null).all[0].voices[0].answers.single().note)
    }
}
