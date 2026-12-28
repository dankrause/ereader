package dev.personal.nooklauncher.pages

import org.junit.Assert.assertEquals
import org.junit.Test

class FittedColumnTest {
    // The details of a book in a catalog, in pixels as on the Nook: title, authors, language, subjects.
    private fun texts(title: Int) = listOf(TextLines(title, 1, 54, 0, 0), TextLines(1, 1, 35, 14, 1), TextLines(1, 0, 29, 10, 2), TextLines(2, 0, 29, 10, 4))

    @Test fun nothingIsLeftOutWhenAllFits() = assertEquals(listOf(1, 1, 1, 2), linesThatFit(texts(1), 372))

    /** “Twenty Thousand Leagues Under the Seas: An Underwater Tour of the World”: the button lost its bottom line. */
    @Test fun aLongTitleTakesALineFromTheSubjects() = assertEquals(listOf(4, 1, 1, 1), linesThatFit(texts(4), 364))

    @Test fun theNextTextGivesOnlyWhenTheFirstHasNoMore() {
        assertEquals(listOf(4, 1, 1, 0), linesThatFit(texts(4), 304))
        assertEquals(listOf(4, 1, 0, 0), linesThatFit(texts(4), 303))
        assertEquals(listOf(3, 1, 0, 0), linesThatFit(texts(4), 264))
    }

    @Test fun titleAndAuthorsKeepALine() = assertEquals(listOf(1, 1, 0, 0), linesThatFit(texts(4), 0))
}
