package dev.personal.nooklauncher.club

import dev.personal.nooklauncher.books.Theirs
import dev.personal.nooklauncher.online.Goal
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CirclesTest {
    private fun reader(id: String, stamp: Long, part: Part = Part.JOINED, shares: Boolean = true) = Reader(id, "$id’s Nook", stamp, part, shares)
    private val book = Title("k", "Emma", "Jane Austen", "1815", 900_000)
    private val circle = Circle("0f".repeat(16), "ab".repeat(32), book, "dan", false, 5, listOf(reader("dan", 10), reader("kim", 1, Part.INVITED, false)))

    @Test fun survivesTheWay() {
        val full = circle.with(reader("lee", 3).copy(place = Spotted(3, 10, "One"), stop = Stop(4, Spotted(5, 10, "Two")), picks = listOf(book), likes = setOf("x"), hidesPlace = true, finished = true,
            aim = Aim(5, Goal(weekly = 3)), ending = Ending(6, true), remarks = listOf(Remark(7, "Well!")), stars = 4))
            .copy(takes = false, from = "dan", news = "n", told = setOf("kim"), heard = 7, fresh = setOf("kim:4"))
        assertEquals(full, Circle.of(JSONObject(full.toJson().toString())))
        val sent = full.invitation("1 highlight")
        for (own in listOf("told", "fresh", "takes", "heard")) assertFalse(own, sent.has(own))
    }

    @Test fun theNewestWordCountsWhoeverBringsIt() {
        val now = circle.merge(listOf(reader("kim", 20), reader("dan", 99, Part.LEFT), reader("lee", 2)), me = "dan")
        assertEquals(Part.JOINED, now.part("kim"))
        assertEquals("only you say that you leave", Part.JOINED, now.part("dan"))
        assertEquals(3, now.people.size)
        assertEquals(now, now.merge(listOf(reader("kim", 19, Part.LEFT)), me = "dan"))
    }

    @Test fun whatSomebodySetsLastCountsForAll() {
        val set = circle.with(reader("kim", 20).copy(aim = Aim(5, Goal(weekly = 3)), ending = Ending(5, true)))
        assertEquals(3, set.goal?.weekly)
        assertEquals(5, set.ended)
        val changed = set.with(reader("dan", 11).copy(aim = Aim(6, null), ending = Ending(6, false)))
        assertEquals(null, changed.goal)
        assertEquals(0, changed.ended)
    }

    @Test fun canBeInvitedAgain() {
        val left = circle.with(reader("dan", 30, Part.LEFT))
        assertEquals(Part.INVITED, left.merge(listOf(reader("dan", 31, Part.INVITED)), me = "dan").part("dan"))
        assertEquals(Part.JOINED, circle.merge(listOf(reader("dan", 31, Part.INVITED)), me = "dan").part("dan"))
    }

    @Test fun passesOnOnlyWhatIsSharedHere() {
        fun set(who: String, stamp: Long) = Theirs(who, who, "k", "Emma", "", "x", stamp = stamp)
        val all = circle.with(reader("kim", 20)).with(reader("lee", 2, shares = false)).with(reader("sam", 2, Part.LEFT))
        val sets = listOf(set("dan", 5), set("kim", 6), set("lee", 7), set("sam", 7), set("stranger", 8))
        assertEquals(listOf("dan", "kim"), all.toPass(sets, emptyMap()).map { it.member })
        assertEquals(listOf("kim"), all.toPass(sets, mapOf("dan" to 5L, "kim" to 5L)).map { it.member })
    }

    @Test fun theLastStopCounts() {
        val both = circle.with(reader("dan", 11).copy(stop = Stop(5, Spotted(9, 10, "a")))).with(reader("kim", 12).copy(stop = Stop(6, Spotted(5, 10, "b"))))
        assertEquals("b", both.stop!!.end.heading)
        assertEquals("another edition has other pages", 50, both.stop!!.end.pageOf(100))
    }

    @Test fun mostWantedFirst() {
        fun pick(key: String) = Title(key, "Book $key", "")
        val all = circle.with(reader("dan", 11).copy(picks = listOf(pick("a"), pick("b")))).with(reader("kim", 12).copy(likes = setOf("b"), picks = listOf(pick("c"))))
        assertEquals(listOf("b", "a", "c"), all.ideas().map { it.book.key })
        assertEquals(2, all.ideas()[0].likes.size)
    }

    @Test fun names() {
        assertEquals("Kim", namesText(listOf("Kim")))
        assertEquals("Kim, Sam and Lee", namesText(listOf("Kim", "Sam", "Lee")))
        assertEquals("a, b and 3 others", namesText(listOf("a", "b", "c", "d", "e"), 3))
        assertTrue(Circle.isId(circle.id))
    }
}
