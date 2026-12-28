package dev.personal.nooklauncher.pages

import org.junit.Assert.assertEquals
import org.junit.Test

class SpreadTest {
    /** The button goes from 40 to 60. */
    private val spread = Spread(7, 10f, 100f)

    @Test fun theButtonIsInTheMiddle() = assertEquals(listOf(10f, 20f, 30f, 50f, 70f, 80f, 90f), spread.middles)

    @Test fun everyTapReachesTheNearestOne() = assertEquals(
        listOf(0, 0, 1, 2, 3, 3, 4, 5, 6, 6), listOf(-1f, 14f, 16f, 34f, 36f, 64f, 66f, 76f, 86f, 120f).map { spread.at(it) }
    )
}
