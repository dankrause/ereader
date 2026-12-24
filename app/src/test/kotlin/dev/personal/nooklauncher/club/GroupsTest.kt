package dev.personal.nooklauncher.club

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

class GroupsTest {
    private val dan = Reader("d".repeat(16), "Dan", 10, Part.JOINED)
    private val kim = Reader("e".repeat(16), "Kim", 1, Part.INVITED)
    private val lee = Reader("f".repeat(16), "Lee", 5, Part.JOINED)
    private val club = Group("1".repeat(32), "ab".repeat(32), "Thursday", 3, listOf(dan, kim))

    @Test fun survivesBeingKept() {
        val all = club.copy(from = dan.id, told = setOf(kim.id))
        assertEquals(all, Group.of(all.toJson()))
        assertEquals("what others get", club, Group.of(club.shared()))
    }

    @Test fun theNewestWordCounts() {
        val there = club.copy(name = "Friday", named = 4, people = listOf(dan.copy(stamp = 9, part = Part.LEFT), kim.copy(stamp = 2, part = Part.JOINED), lee))
        val both = club.merge(there, dan.id)
        assertEquals("Friday", both.name)
        assertEquals(listOf(Part.JOINED, Part.JOINED, Part.JOINED), both.people.map { it.part })
        assertEquals("whoever tells whom", both, there.merge(club, kim.id).copy(people = both.people))
        assertEquals("Friday", there.merge(club, kim.id).name)
    }

    @Test fun othersDontDecideForYou() {
        val told = club.merge(club.copy(people = listOf(dan.copy(stamp = 99, part = Part.LEFT))), dan.id)
        assertEquals(Part.JOINED, told.part(dan.id))
    }

    @Test fun clubsAreApart() {
        val other = club.copy(id = "2".repeat(32), secret = "cd".repeat(32))
        assertNotEquals(Room(club.secret.unhex()).room, Room(other.secret.unhex()).room)
        // The same person has another name in each room, so nobody sees that it is the same one.
        assertNotEquals(Room(club.secret.unhex()).page(dan.id).substringAfterLast('/'), Room(other.secret.unhex()).page(dan.id).substringAfterLast('/'))
    }

    @Test fun nameForTheScreen() {
        assertEquals("Book club", Group.cleanName(" \n "))
        assertFalse(Group.cleanName("x".repeat(99)).length > Group.MOST_LETTERS)
    }
}
