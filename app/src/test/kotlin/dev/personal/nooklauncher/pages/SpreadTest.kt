package dev.personal.nooklauncher.pages

import org.junit.Assert.assertEquals
import org.junit.Test

class SpreadTest {
    private val widths = listOf(10f, 30f, 20f)
    private val spread = Spread(widths, 100f)

    @Test fun theSameSpaceEverywhere() {
        val left = widths.indices.map { spread.middles[it] - widths[it] / 2 }
        val right = widths.indices.map { spread.middles[it] + widths[it] / 2 }
        for (gap in listOf(left[0], left[1] - right[0], left[2] - right[1], 100f - right[2])) assertEquals(10f, gap, 0.01f)
    }

    @Test fun everyTapReachesTheNearestOne() = assertEquals(listOf(0, 0, 1, 1, 2, 2), listOf(-1f, 24f, 26f, 64f, 66f, 120f).map { spread.at(it) })
}
