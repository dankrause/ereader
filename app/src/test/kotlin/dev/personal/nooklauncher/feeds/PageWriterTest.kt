package dev.personal.nooklauncher.feeds

import dev.personal.nooklauncher.reader.EpubFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PageWriterTest {
    @get:Rule val temp = TemporaryFolder()

    private val sentence = "This is a sentence, with a comma, that is long enough to be taken for a part of an article by any measure."

    private fun write(html: String) = PageWriter("https://example.org/a/b", "Title", "Site · Today").write(MainText(html).ofFeed())

    private fun body(html: String) = write(html).parts.joinToString("").substringAfter("</p>\n").trim()

    private fun page(html: String) = MainText(html).let { PageWriter("https://example.org/", "Title", "").write(it.ofPage()).parts.joinToString("") }

    // ---------- finding the article ----------

    @Test fun theArticleOfAPage() {
        val text = page(
            "<html><body><nav><a href=\"/\">Home</a><a href=\"/x\">World</a></nav><div class=\"wrap\"><div class=\"col\"><p>$sentence 1</p><p>$sentence 2</p></div><div class=\"ad-slot ad\"><p>Buy this, now, at once, it is $sentence</p></div>" +
                "<div class=\"col\"><p>$sentence 3</p><ul class=\"share\"><li><a href=\"#\">Tweet</a></li></ul></div></div><div class=\"related-posts\"><p>$sentence other</p></div><footer><p>$sentence imprint</p></footer></body></html>"
        )
        for (part in listOf("1", "2", "3")) assertTrue(part, "measure. $part" in text)
        for (part in listOf("Home", "Buy", "Tweet", "other", "imprint")) assertFalse(part, part in text)
    }

    @Test fun aFormAroundThePageDoesNotTakeItAway() = assertTrue("measure. 1" in page("<body><form><div><p>$sentence 1</p><p>$sentence 2</p></div></form></body>"))

    @Test fun titles() {
        assertEquals("A & B", MainText("<head><meta property=\"og:title\" content=\"A &amp; B\"><title>A | Site</title></head><body><h1>H</h1></body>").title)
        assertEquals("H", MainText("<head><title>A | Site</title></head><body><h1>H</h1></body>").title)
    }

    @Test fun menusInFeedsAreLeftOut() = assertEquals(
        "<p class=\"f\">$sentence</p>",
        body("<div class=\"hds-secondary-navigation\"><p>Menu</p></div><ul><li><a href=\"/1\">One</a></li><li><a href=\"/2\">Two</a></li></ul><p>$sentence</p><script>var a = '</p>';</script>")
    )

    @Test fun attributesWithTagsInThem() = assertEquals("<p class=\"f\">Text</p>", body("<div data-x=\"<p>no</p>\" data-y='a > b'><p>Text</p></div>"))

    // ---------- writing it ----------

    @Test fun paragraphs() {
        assertEquals("<p class=\"f\">One</p>\n<p>Two <i>and</i> more</p>", body("<p>One<p>Two <i>and</i>\n more"))
        assertEquals("<p class=\"f\">One</p>\n<p>Two<br/>lines</p>", body("One<br><br>Two<br/>lines"))
        assertEquals("<p class=\"f\">a &lt; b &amp; c</p>", body("<p>a &lt; b &amp; c</p>"))
    }

    @Test fun links() = assertEquals(
        "<p class=\"f\">See <a href=\"https://example.org/a/c?x=1&amp;y=2\">this</a> and that or mail</p>",
        body("<p>See <a href=\"c?x=1&amp;y=2\">this</a> and <a href=\"#top\">that</a> or <a href=\"mailto:a@example.org\">mail</a></p>")
    )

    @Test fun headings() {
        val text = write("<p>$sentence</p><h2>Part</h2><p>$sentence</p><h3>Deeper</h3><p>x y</p><h2>Title</h2><p>z</p><h2>Nothing follows</h2>")
        assertEquals(listOf("Title 0", "Part 0", "Deeper 1"), text.contents.map { "${it.title} ${it.depth}" })
        assertFalse("Nothing follows" in text.parts.joinToString())
    }

    @Test fun listsQuotesAndCode() {
        assertEquals("<ul><li>One</li><li>Two<ol><li>Deep</li></ol></li></ul>", body("<ul>\n<li><p>One</p></li><li>Two<ol><li>Deep</li></ol></li></ul>"))
        assertEquals("<blockquote><p class=\"f\">One</p>\n<p>Two</p>\n</blockquote>", body("<blockquote><p>One</p><p>Two</p></blockquote>"))
        assertEquals("<pre>a\n  b &lt; c</pre>", body("<pre><code>a\n  b &lt; c\n</code></pre>"))
    }

    @Test fun tables() {
        assertEquals("<div class=\"r b\">Name · Size</div>\n<div class=\"r l\">Ant · 1</div>", body("<table><tr><th>Name</th><th>Size</th></tr><tr><td>Ant</td><td>1</td></tr></table>"))
        assertEquals("<p class=\"f\">Only for looks</p>", body("<table><tr><td><p>Only for looks</p></td></tr></table>"))
    }

    @Test fun pictures() {
        val text = write(
            "<figure><img src=\"data:x\" data-src=\"/no.jpg\" srcset=\"/s.jpg 300w, /m.jpg 1000w, /l.jpg 2000w\" width=\"1600\" height=\"800\"><figcaption>A <b>dog</b></figcaption></figure>" +
                "<img src=\"dot.gif\" width=\"1\" height=\"1\"><img class=\"avatar\" src=\"me.jpg\"><img src=\"icon.svg\"><img src=\"tall.png\" width=\"400\" height=\"800\"><img src=\"/m.jpg\"><img src=\"any.jpg\">"
        )
        assertEquals(
            listOf("p0-488x244 https://example.org/m.jpg", "p1-190x380 https://example.org/a/tall.png", "p2-488x322 https://example.org/a/any.jpg"),
            text.pictures.map { "${it.name} ${it.address}" }
        )
        assertTrue("<img src=\"p0-488x244\"/></div>\n<p class=\"c\">A <b>dog</b></p>" in text.parts[0])
    }

    @Test fun theWordsUnderAComic() = assertEquals("<div class=\"i\"><img src=\"p0-488x322\"/></div>\n<p class=\"c\">One two three four five six</p>", body("<img src=\"a.png\" title=\"One two three four five six\">"))

    @Test fun sizesOfPicturesThatCame() {
        val file = StoryFile(write("<p>x</p><img src=\"a.png\"><img src=\"b.png\"><img src=\"c.png\">"), "From here")
        val new = StoryFile.of(file.fitted(mapOf("p0-488x322" to Pair(1000, 500), "p1-488x322" to Pair(0, 0)), PageWriter.HIGH)!!.toJson())
        assertEquals(listOf("p0-488x244", "p1-488x322", "p2-488x322"), new.pictures.map { it.name })
        assertTrue("\"p0-488x244\"" in new.parts[0] && "\"p1-488x322\"" in new.parts[0] && "\"p0-488x322\"" !in new.parts[0])
        assertEquals("From here", new.end)
        assertNull("right already", new.fitted(mapOf("p0-488x244" to Pair(1000, 500)), PageWriter.HIGH))
    }

    @Test fun theReaderOpensIt() {
        val file = temp.newFile("article.epub")
        StoryFile(write("<p>$sentence</p><h2>Part</h2><p>One <a href=\"https://other.org/x\">link</a></p><img src=\"a.png\">"), "").writeBook(file)
        EpubFile(file, temp.root).use { book ->
            val ch = book.chapter(0, false)
            assertTrue(ch.text.startsWith("Title"))
            assertEquals("https://other.org/x", ch.links.single().to)
            assertEquals(488, ch.pictures.values.single().width)
            assertEquals(listOf("Title", "Part"), book.contents.map { it.title })
        }
    }
}
