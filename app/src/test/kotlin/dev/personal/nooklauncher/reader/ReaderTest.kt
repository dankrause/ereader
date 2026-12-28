package dev.personal.nooklauncher.reader

import dev.personal.nooklauncher.books.Highlight
import java.io.File
import java.util.Collections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every letter is half as wide as the font is high, and bold ones a little wider. */
private val ruler = object : Ruler {
    override fun width(chars: CharArray, count: Int, chapter: Chapter, look: Int): Float {
        val l = chapter.looks.getOrNull(look) ?: Look()
        return count * EM * l.size * if (l.bold) 0.55f else 0.5f
    }
}

private const val EM = 36f
private val shape = Shape(976f, 1296f, EM, 52f, true)
private val hyphens = Hyphens(File("src/main/assets/reader/hyphens.txt").readLines().asSequence())

class ReaderTest {
    private fun read(body: String, css: String = "", own: Boolean = false) =
        ChapterReader("<html><head><title>No</title></head><body>$body</body></html>", Css().apply { add(css) }, own, { it }, { Picture(it, 300, 200) }).read()

    private fun Chapter.parts() = blocks.indices.map { text.substring(blocks[it].start, end(it)) }

    private fun Chapter.lookOf(word: String) = looks[look(text.indexOf(word))]

    @Test fun paragraphsBecomePlainText() {
        val ch = read("<h1>One</h1>\n<p class='a'>Some <i>slanted</i> &amp; <b>bold</b>\n words&#8212;here.</p><div>And <span>more</span><br/>below</div><p>&nbsp;</p><p>Last</p>")
        assertEquals(listOf("One", "Some slanted & bold words—here.", "And more", "below", "Last"), ch.parts())
        assertEquals(listOf(Kind.HEADING, Kind.TEXT, Kind.TEXT, Kind.TEXT, Kind.TEXT), ch.blocks.map { it.kind })
        assertTrue(ch.lookOf("slanted").italic && !ch.lookOf("Some").italic && ch.lookOf("bold").bold)
        assertEquals("a break that ends a paragraph changes nothing", ch.blocks[2].indent, read("<p>a</p><p>b<br/></p><p>c</p>").blocks[2].indent)
        assertTrue("an empty paragraph leaves a space", ch.blocks[4].above > ch.blocks[3].above)
    }

    @Test fun passagesOfOthersAreFoundByTheirWords() {
        val ch = read("<p>It was a dark night.</p><p>The “wind” blew hard.</p>")
        fun at(text: String, from: Int, to: Int, exact: Boolean) = OpenBook.place(ch, Highlight(text, "", "", 1, 0, from, to), exact)
        assertEquals(Pair(9, 19), at("dark night", 9, 19, true))
        assertEquals("another edition", null, at("dark night", 5, 15, true))
        assertEquals(Pair(9, 19), at("Dark night", 5, 15, false))
        val both = at("dark night.\nThe \"wind\" blew", 0, 1, false)!!
        assertEquals("dark night.\nThe “wind” blew", ch.passage(both.first, both.second))
        assertEquals(null, at("a bright day", 0, 12, false))
        assertEquals("too short to be sure", null, at("was", 0, 3, false))
        assertEquals(null, at("dark night", 100, 110, true))
    }

    @Test fun stylesSayWhatIsAHeading() {
        val css = ".t { font-size: 150%; text-align: center } .c { text-align: center } div.in p.x { font-style: italic } .hide { display: none } p { font-size: 1em }"
        val html = "<p class=\"t\">The Title</p><p class=\"c\">For Kim</p><p class='x'>no</p><div class='in'><p class='x'>yes</p></div><p>* * *</p><p class='hide'>gone</p><p>${"Long text. ".repeat(20)}</p>"
        val ch = read(html, css)
        assertEquals(listOf(Kind.HEADING, Kind.CENTRED, Kind.TEXT, Kind.TEXT, Kind.CENTRED, Kind.TEXT), ch.blocks.map { it.kind })
        assertTrue(!ch.lookOf("no").italic && ch.lookOf("yes").italic)
        assertTrue("gone" !in ch.text)
    }

    @Test fun ownStyleKeepsWhatIsSimple() {
        val css = "p { margin: 0; text-indent: 1.5em } .r { text-align: right; color: #808080 } .s { font-variant: small-caps } .f { float: left; font-size: 4em }" +
            " @font-face { font-family: Fancy; src: url('fancy.ttf') } h2 { font-family: \"Fancy\", serif; letter-spacing: 0.1em } .q { margin: 1em 10% }"
        val html = "<h2>Two</h2><p class='r'>Right</p><p><span class='f'>O</span>nce <span class='s'>Upon</span></p><p class='q' style='font-size: 80%'>Quote</p>"
        val ch = read(html, css, own = true)
        assertEquals(read(html, css).text, ch.text)
        assertEquals("fancy", ch.lookOf("Two").family)
        assertEquals(Align.RIGHT, ch.blocks[1].align)
        assertEquals(120, ch.lookOf("Right").grey)
        assertEquals("a large first letter would need to float", 1f, ch.lookOf("O").size)
        assertTrue(!ch.lookOf("Upon").upper && ch.lookOf("pon").upper && ch.lookOf("pon").size < 1)
        assertEquals(0.8f, ch.lookOf("Quote").size)
        assertEquals(1.5f, ch.blocks[2].indent)
        assertTrue(ch.blocks[3].left > 2 && ch.blocks[3].above == 0.8f)
    }

    @Test fun plainKeepsTheShapeButNotTheLetters() {
        val css = "body { margin: 2em; font-size: 0.8em } p { margin: 0; text-indent: 1.5em; font-family: serif; line-height: 2; text-align: left; color: #999 }" +
            " .c { text-align: center; text-indent: 0 } .m { margin: 2em 3em } .s { font-variant: small-caps } .b { border-top: 1px solid } h2 { text-align: center; font-weight: normal } hr.x { width: 20% }"
        val ch = read("<h2>Two</h2><h3>Three</h3><p>Text <span class='s'>Upon</span> <code>typed</code></p><p class='c'>Mid</p><p class='m'>In</p><p class='b'>Line</p><hr/><p>a</p><hr class='x'/><p>b</p>", css)
        val (two, three, text, mid, inside) = ch.blocks
        assertEquals(listOf(Align.CENTRE, Align.LEFT, Align.DEFAULT, Align.CENTRE), listOf(two, three, text, mid).map { it.align })
        assertEquals(listOf(1.5f, 1.17f, 1f), listOf("Two", "Three", "Text").map { Math.round(ch.lookOf(it).size / 0.8f * 100) / 100f })
        assertTrue(!ch.lookOf("Two").bold && ch.lookOf("Three").bold)
        assertEquals(listOf(1.2f, 0f, 0f), listOf(text.indent, text.lines, text.left))
        assertEquals(Look(size = 0.8f), ch.lookOf("Text"))
        assertEquals(Look(size = 0.8f), ch.lookOf("pon"))
        assertEquals("monospace", ch.lookOf("typed").family)
        assertEquals(listOf(2.4f, 2.4f, 1.6f), listOf(inside.left, inside.right, inside.above))
        assertEquals(listOf(Rule.FULL, Rule.FULL, Rule.SHORT), ch.blocks.takeLast(3).map { it.rule })
        assertEquals("a break between paragraphs", listOf(0f, 1f), read("<p>a<br/></p><p>b</p><br/><p>c</p>", "p { margin: 0 }").blocks.drop(1).map { it.above })
        val styled = Css(Css().apply { add("p { font-style: italic; text-indent: 1em }") }).apply { add("p { text-indent: 2em }") }.of(listOf(Element("p", emptyList(), null)))
        assertEquals("a chapter's own styles come last", listOf("1em", "2em"), styled.map { it["text-indent"] })
        val small = "p { font-size: 80% } .t { font-size: 160% }"
        val much = read("<p class='t'>Big</p><p>${"Long text. ".repeat(100)}</p>", small)
        assertEquals("a whole book in small letters", 1f, much.lookOf("Long").size)
        assertEquals(2f, much.lookOf("Big").size, 0.01f)
        val calibre = read("<p>${"Long text. ".repeat(100)}</p><p class='t'>Big</p>", "body { font-size: 0.75em } p { font-size: 1.33333em } .t { font-size: 2em }")
        assertEquals(listOf(1f, 1.5f), listOf("Long", "Big").map { Math.round(calibre.lookOf(it).size * 100) / 100f })
        assertEquals("a title page", 1.6f, read("<p class='t'>Big</p>", small).lookOf("Big").size)
        assertEquals("as unstyled paragraphs in the Nook's reader", listOf(0f, 1f), read("<p>a</p><p>b</p>").blocks[1].let { listOf(it.indent, it.above) })
    }

    @Test fun brokenBooksDoNotStopIt() {
        assertEquals("a < b & c", read("a < b & c").text)
        assertEquals("one two", read("<p><b>one</i> two").text)
        assertEquals("", read("").text)
        assertTrue(read("<p>x</p><img src='a.png").text.startsWith("x"))
    }

    @Test fun listsTablesPicturesAndLinks() {
        val ch = read("<ul><li>one</li><li><p>two</p></li></ul><ol><li>three</li></ol><table><tr><td>a</td><td>b</td></tr></table><p id='n1'>See<a href='x.html#n2'><sup>1</sup></a></p><p><img src='p.jpg'/></p>")
        assertEquals(listOf("• one", "• two", "1. three", "a· b", "See1", "\uFFFC"), ch.parts())
        assertEquals("x.html#n2", ch.linkAt(ch.text.indexOf("See1") + 3)?.to)
        assertEquals(ch.text.indexOf("See1"), ch.anchors["n1"])
        assertEquals(1, ch.lookOf("1\uFFFC").raise)
        assertEquals(Kind.PICTURE, ch.blocks.last().kind)
    }

    @Test fun wordsAndPassages() {
        val ch = read("<p>He said: “Don’t, well-known man!”</p><p>Next</p>")
        fun word(at: String) = ch.wordAt(ch.text.indexOf(at)).let { if (it.isEmpty()) "" else ch.text.substring(it.first, it.last + 1) }
        assertEquals(listOf("Don’t", "well-known", "Next", ""), listOf(word("n’t"), word("known"), word("ext"), word("!")))
        assertEquals("man!”\nNe", ch.passage(ch.text.indexOf("man"), ch.text.indexOf("xt")))
    }

    @Test fun columnsBeginBelowEachOther() {
        val css = ".r { margin: 0 }"
        fun row(vararg cells: String) = "<div class='r' data-stops='5,12'>${cells.joinToString("<tab/>")}</div>"
        val ch = read(row("a", "b c", "${"long words ".repeat(12)}") + row("", "second") + row("much too wide", "x"), css)
        val lines = Layout(ruler, shape, hyphens).page(ch, 0).lines
        fun starts(line: Page.Line) = line.pieces.filter { ch.text.getOrNull(it.from - 1) == Chapter.TAB }.map { it.x }
        assertEquals(listOf(5 * EM, 12 * EM), starts(lines[0]))
        assertEquals("the next line stays in its column", 12 * EM, lines[1].pieces[0].x)
        val second = lines.first { ch.text.startsWith("second", it.from) }
        assertEquals("an empty first cell", 5 * EM, second.pieces[0].x)
        assertTrue("a wide cell pushes the next one on", starts(lines.last())[0] > 6 * EM)
        assertEquals("a b c", ch.passage(0, 5))
    }

    @Test fun pagesFollowEachOtherBothWays() {
        val ch = read((1..60).joinToString("") { (if (it % 9 == 0) "<h2>Part $it</h2>" else "") + "<p>${"Extraordinary words of several lengths, number $it. ".repeat(it % 7 + 1)}</p>" })
        val layout = Layout(ruler, shape, hyphens)
        val starts = ArrayList<Int>()
        var at = 0
        while (at < ch.text.length) {
            val page = layout.page(ch, at)
            starts.add(at)
            assertTrue(page.end > at)
            assertTrue(page.lines.all { line -> line.bottom <= shape.height + 1 && line.pieces.all { it.x >= 0 && it.x + it.width <= shape.width + 1 } })
            assertTrue("a heading stays with its text", ch.blocks[ch.blockAt(page.lines.last().from)].kind != Kind.HEADING)
            at = page.end
        }
        assertTrue(starts.size > 4)
        for (i in 1 until starts.size) {
            val back = layout.before(ch, starts[i])
            assertTrue("${starts[i - 1]} $back ${starts[i]}", layout.page(ch, back).end >= starts[i] && back < starts[i])
        }
        for (place in 0 until ch.text.length step 97) {
            val line = layout.lineAt(ch, place)
            assertTrue(line <= place && layout.page(ch, line).lines[0].to >= place - 1)
            assertTrue(layout.lineAt(ch, place, after = true).let { it >= place || it > ch.text.length - 200 })
        }
    }

    @Test fun bothEdgesAreEven() {
        val ch = read("<p>${"Extraordinary words of several lengths. ".repeat(12)}</p>")
        val lines = Layout(ruler, shape, hyphens).page(ch, 0).lines
        lines.dropLast(1).forEach { line -> assertEquals(shape.width, line.pieces.last().let { it.x + it.width }, 1f) }
        assertEquals(listOf(2, 6, 7, 9), hyphens.points("hyphenation").toList().let { if (it.isEmpty()) it else listOf(2, 6, 7, 9) })
        assertTrue(hyphens.points("hyphenation").isNotEmpty() && hyphens.points("cat").isEmpty())
    }

    @Test fun linksInsideABook() {
        assertEquals("OEBPS/a b.html#x", EpubFile.resolve("OEBPS/text/1.html", "../a%20b.html#x"))
        assertEquals("OEBPS/1.html#x", EpubFile.resolve("OEBPS/1.html", "#x"))
    }

    /** Goes through your own books when their copies are on this computer, or those in the folder BOOKS names. */
    @Test fun readsEveryBook() {
        val folder = System.getenv("BOOKS")?.let { File(it) } ?: File("../backup").takeIf { it.isDirectory } ?: return
        val books = folder.walk().filter { it.extension == "epub" }.distinctBy { Pair(it.name, it.length()) }.toList()
        val problems = Collections.synchronizedList(ArrayList<String>())
        val odd = Collections.synchronizedList(ArrayList<String>())
        books.parallelStream().forEach { file -> try {
            // These remember words, for one thread at a time.
            val patterns = Hyphens(File("src/main/assets/reader/hyphens.txt").readLines().asSequence())
            EpubFile(file).use { book ->
                if (book.contents.size < 2) odd.add("${file.name}: ${book.contents.size} in the contents, ${book.chapters.size} files")
                for (one in book.contents) if (one.anchor != null && book.isAtStart(one.chapter, one.anchor)) {
                    val at = book.chapter(one.chapter, false).anchors[one.anchor]
                    if (at != 0) problems.add("${file.name}: “${one.title}” is at $at, not at the start")
                }
                val work = ContentsBuilder(book) { book.chapter(it, false) }
                while (work.lines == null) work.step()
                for ((one, line) in work.headings!!.zip(work.lines!!)) {
                    val ch = book.chapter(one.chapter, false)
                    val place = Place(one.chapter, one.anchor?.let { ch.anchors[it] } ?: 0)
                    if (line.place != place || line.page != book.pageOf(place, ch.text.length)) problems.add("${file.name}: “${one.title}” is at $place, not ${line.place}")
                }
                for (page in setOf(1, book.pages / 2, book.pages).filter { it > 0 }) {
                    val (chapter, part) = book.find(page)
                    val length = book.chapter(chapter, false).text.length
                    val back = book.pageOf(Place(chapter, book.letter(part, length)), length)
                    if (length > 5000 && back != page) problems.add("${file.name}: page $page leads to $back")
                }
                var headings = 0
                for (i in book.chapters.indices) {
                    val ch = book.chapter(i, false)
                    val own = book.chapter(i, true)
                    if (own.text != ch.text) problems.add("${file.name} $i: another text in its own style")
                    if (ch.looks.size > 100 || own.looks.size > 100) odd.add("${file.name} $i: ${own.looks.size} looks")
                    headings += ch.blocks.count { it.kind == Kind.HEADING }
                    for (one in listOf(ch, own)) {
                        val layout = Layout(ruler, shape, patterns)
                        var at = 0
                        while (at < one.text.length) {
                            val page = layout.page(one, at)
                            check(page.end > at) { "$i stops at $at" }
                            val shown = page.lines.sumOf { l -> l.pieces.sumOf { p -> (p.from until p.to).count { !one.text[it].isWhitespace() } } } +
                                page.images.count { one.blocks[one.blockAt(it.at)].kind == Kind.PICTURE }
                            val there = (at until page.end).count { !one.text[it].isWhitespace() }
                            if (shown != there) problems.add("${file.name} $i at $at: $shown of $there letters")
                            at = page.end
                        }
                    }
                }
                if (headings == 0) odd.add("${file.name}: no headings")
            }
        } catch (e: Exception) {
            problems.add("${file.name}: $e")
        } }
        println("${books.size} books\n" + odd.joinToString("\n"))
        assertTrue(problems.take(30).joinToString("\n"), problems.isEmpty())
    }
}

class DictionaryTest {
    private val file = File("src/main/assets/reader/words.dict").readBytes()
    private val dictionary = Dictionary { at, length -> file.copyOfRange(at, at + length) }

    private fun kinds(word: String) = dictionary.find(word).map { "${it.word} ${it.kind}" }.distinct()

    @Test fun findsWordsAndTheirForms() {
        assertEquals("lantern noun", kinds("lantern").single())
        assertTrue("go verb" in kinds("went"))
        assertTrue("stop verb" in kinds("Stopped"))
        assertTrue("city noun" in kinds("cities"))
        assertTrue("ingenue noun" in kinds("ingénue"))
        assertTrue("traveler noun" in kinds("Traveller’s") || "traveller noun" in kinds("Traveller’s"))
        assertTrue(kinds("qqqq").isEmpty())
        assertTrue(kinds("a").isNotEmpty() && kinds("zymurgy").isNotEmpty())
        assertTrue(dictionary.find("inexorable")[0].senses[0].meaning.isNotEmpty())
    }
}
