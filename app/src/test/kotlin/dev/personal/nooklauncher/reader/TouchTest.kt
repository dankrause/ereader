package dev.personal.nooklauncher.reader

import dev.personal.nooklauncher.reader.Touch.Zone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchTest {
    @Test fun theSidesTurnThePage() {
        fun at(choice: Int) = listOf(0f, 250f, 500f, 750f, 1000f).map { Touch.zone(it, 1000f, choice) }
        assertEquals(listOf(Zone.LEFT, Zone.MIDDLE, Zone.MIDDLE, Zone.MIDDLE, Zone.RIGHT), at(0))
        assertEquals(listOf(Zone.LEFT, Zone.LEFT, Zone.MIDDLE, Zone.RIGHT, Zone.RIGHT), at(1))
        assertEquals(Zone.LEFT, Touch.zone(390f, 1000f, 2))
        assertEquals("a value from a later version", Zone.MIDDLE, Touch.zone(350f, 1000f, 9))
    }

    @Test fun upMeansMoreLight() {
        assertEquals(2, Touch.light(-85f))
        assertEquals(-5, Touch.light(200f))
    }

    @Test fun belowTheText() {
        assertEquals("One", Footer.left(Footer.CHAPTER, "One"))
        assertEquals("", Footer.left(Footer.PAGE, "One"))
        assertEquals("Page 2 of 9", Footer.right(Footer.PAGE, 2, 9, ""))
        assertEquals("9:41 · 80% · Page 2 of 9", Footer.right(Footer.CHAPTER, 2, 9, "9:41 · 80%"))
        assertEquals("9:41 · 80%", Footer.right(Footer.NOTHING, 2, 9, "9:41 · 80%"))
        assertTrue(Footer.isEmpty(Footer.NOTHING, false) && !Footer.isEmpty(Footer.NOTHING, true) && !Footer.isEmpty(Footer.PAGE, false))
    }

    private fun read(body: String) = ChapterReader("<html><body>$body</body></html>", Css(), false, { it }, { null }).read()

    @Test fun paragraphsAsYouLikeThem() {
        val ch = read("<h1>One</h1><p>first</p><p>second</p><p>third</p><p>&nbsp;</p><p>new scene</p>")
        val usual = Paragraphs.INDENT.usual(ch)
        fun indents(how: Paragraphs) = (1..4).map { how.indent(ch, it) > 0 }
        fun above(how: Paragraphs) = (0..4).map { how.above(ch, it, usual) }
        assertEquals("not below a heading", listOf(false, true, true, true), indents(Paragraphs.INDENT))
        assertEquals(listOf(false, false, false, false), indents(Paragraphs.GAP))
        assertEquals(ch.blocks.map { it.above }, above(Paragraphs.BOOK))
        assertEquals(ch.blocks.map { it.indent }, ch.blocks.indices.map { Paragraphs.BOOK.indent(ch, it) })
        assertEquals("headings keep their room", ch.blocks[0].above, above(Paragraphs.GAP)[0])
        assertEquals(0f, above(Paragraphs.INDENT)[2])
        assertTrue(above(Paragraphs.GAP)[2] > 0)
        for (how in listOf(Paragraphs.INDENT, Paragraphs.GAP)) assertTrue("a new scene still shows", above(how)[4] > above(how)[3])
    }

    @Test fun aLineBreakIsNoParagraph() {
        val ch = read("<p>a</p><p>b<br/>c</p>")
        assertEquals(3, ch.blocks.size)
        assertEquals(ch.blocks[2].indent, Paragraphs.INDENT.indent(ch, 2))
        assertEquals(ch.blocks[2].above, Paragraphs.GAP.above(ch, 2, 0f))
    }
}
