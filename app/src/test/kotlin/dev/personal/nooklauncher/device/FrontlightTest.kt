package dev.personal.nooklauncher.device

import org.junit.Assert.assertEquals
import org.junit.Test

class FrontlightTest {
    @Test fun stepsGoToTheNextFivePercent() {
        assertEquals(55, Frontlight.next(51, 1))
        assertEquals(50, Frontlight.next(51, -1))
        assertEquals(55, Frontlight.next(50, 1))
        assertEquals(45, Frontlight.next(50, -1))
        assertEquals(0, Frontlight.next(1, -1))
        assertEquals(0, Frontlight.next(0, -1))
        assertEquals(5, Frontlight.next(0, 1))
        assertEquals(100, Frontlight.next(100, 1))
        assertEquals(100, Frontlight.next(98, 1))
    }

    @Test fun severalStepsAtOnce() {
        assertEquals(65, Frontlight.after(51, 3))
        assertEquals(40, Frontlight.after(51, -3))
        assertEquals(51, Frontlight.after(51, 0))
        assertEquals(0, Frontlight.after(5, -9))
    }

    @Test fun everyStepIsStillItselfOnTheDevice() {
        for (percent in 0..100 step 5) assertEquals(percent, Frontlight.percentOf(Frontlight.valueOf(percent)))
        assertEquals(255, Frontlight.valueOf(100))
        assertEquals(1, Frontlight.percentOf(1))
    }
}
