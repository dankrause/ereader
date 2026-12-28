package dev.personal.nooklauncher.settings

import dev.personal.nooklauncher.books.Filter
import dev.personal.nooklauncher.books.Sort
import org.junit.Assert.assertEquals
import org.junit.Test

class WordsTest {
    @Test fun aStepBeginsAtTheNearestValue() {
        assertEquals(120_000, Words.step(Words.TIMEOUTS, 60_000, 1))
        assertEquals("one the stock settings chose", 60_000, Words.step(Words.TIMEOUTS, 45_000, 1))
        assertEquals("the ends stay", 0, Words.step(Words.FLASHES, 0, -1))
        assertEquals(50, Words.step(Words.FLASHES, 50, 1))
    }

    @Test fun wordsFitTheirNumbers() {
        assertEquals(listOf("15 s", "1 min", "30 min"), listOf(15_000, 60_000, 1_800_000).map { Words.timeout(it) })
        assertEquals(listOf("Never", "1 page", "20 pages"), listOf(0, 1, 20).map { Words.flash(it) })
        assertEquals("Turned off. Web access is off", Words.wifi(false, false, false))
        assertEquals("Not connected yet. Web access is on", Words.wifi(true, false, true))
        assertEquals("Looks for nothing", Words.wifiStart(false, false, false))
        assertEquals("Updates, Book club, followed lists", Words.wifiStart(true, true, true))
        assertEquals("Followed lists", Words.wifiStart(false, false, true))
        assertEquals("Malabar 18, normal lines", Words.reading("Malabar", 18, 1))
        assertEquals("Opens on ${Filter.ALL.label}, by last read", Words.library(Filter.ALL, Sort.RECENT))
        assertEquals("Keeps only what you saved", Words.wikipedia(0))
        assertEquals("1 feed, only when you ask", Words.feeds(1, 2))
        assertEquals("No feeds yet", Words.feeds(0, 0))
    }
}
