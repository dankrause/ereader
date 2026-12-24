package dev.personal.nooklauncher.books

import org.junit.Assert.assertEquals
import org.junit.Test

class BookTextTest {
    @Test fun languagesAreNamed() {
        assertEquals("English", languageName("en"))
        assertEquals("English", languageName("en-US"))
        assertEquals("", languageName("und"))
        assertEquals("", languageName("UND"))
    }
}
