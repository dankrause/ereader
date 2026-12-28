package dev.personal.nooklauncher.device

import org.junit.Assert.assertEquals
import org.junit.Test

class LockScreenTest {
    private val names = listOf("a.png", "B.png", "c.png")

    @Test fun picturesTakeTurns() {
        assertEquals(listOf(0, 1, 2, 0), listOf("", "a.png", "b.png", "c.png").map { LockScreen.turn(names, it, false) })
        assertEquals("one that is gone", 1, LockScreen.turn(names, "aa.png", false))
    }

    @Test fun onePictureStaysForTheDay() {
        assertEquals(1, LockScreen.turn(names, "b.png", true))
        assertEquals("unless it is gone", 2, LockScreen.turn(names, "bb.png", true))
    }
}
