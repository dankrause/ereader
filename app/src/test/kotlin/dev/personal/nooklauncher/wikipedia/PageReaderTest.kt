package dev.personal.nooklauncher.wikipedia

import dev.personal.nooklauncher.reader.ArticleFile
import dev.personal.nooklauncher.reader.EpubFile
import dev.personal.nooklauncher.reader.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The pieces of HTML are shortened from what Wikipedia sent on 2026-12-28. */
class PageReaderTest {
    @get:Rule val temp = TemporaryFolder()

    private fun read(html: String) = PageReader("<div class=\"mw-parser-output\">$html</div>", "Narwhal", "Toothed whale").read()

    private fun body(html: String) = read(html).parts.joinToString("").substringAfter("</p>\n").trim()

    private fun img(file: String, width: Int = 250, height: Int = 166) =
        "<a href=\"/wiki/File:$file\" class=\"mw-file-description\"><img src=\"//thumb.wikimedia.org/x/thumb/3/3c/$file/250px-$file?a=b\" width=\"$width\" height=\"$height\" class=\"mw-file-element\" data-file-width=\"4256\" data-file-height=\"2832\" /></a>"

    @Test fun textStaysWithoutNotesAndWhatLeadsElsewhere() {
        assertEquals(
            "<p class=\"f\">The <b>narwhal</b> is a <a href=\"wiki:Toothed whale\">toothed whale</a> &amp; swims.</p>",
            body(
                "<style data-mw-deduplicate=\"x\">.a{b:c}</style><div class=\"shortdescription\" style=\"display:none\">Whale</div>" +
                    "<p>The <b>narwhal</b> is a <a href=\"/wiki/Toothed_whale\" title=\"Toothed whale\">toothed whale</a><sup id=\"c\" class=\"reference\"><a href=\"#n\"><span>&#91;</span>1<span>&#93;</span></a></sup> &amp; swims.\n</p>" +
                    "<p class=\"mw-empty-elt\"></p><div class=\"navbox\"><table><tr><td><a href=\"/wiki/Whale\">Whale</a></td></tr></table></div>"
            )
        )
        assertEquals("a poem", "<p class=\"f\">one<br/> two</p>", body("<p>one<br />\ntwo</p>"))
        assertEquals("only links to articles", "<p class=\"f\">a b c <a href=\"wiki:2001: A Space Odyssey\">d</a></p>",
            body("<p><a href=\"https://x.org\">a</a> <a href=\"/wiki/Help:IPA\">b</a> <a href=\"/w/index.php?title=X&amp;redlink=1\">c</a> <a href=\"/wiki/2001:_A_Space_Odyssey#Plot\">d</a></p>"))
    }

    @Test fun headingsMakeTheContents() {
        val long = "<p>${"Long text. ".repeat(3000)}</p>"
        val all = read("<p>a</p><h2 id=\"T\">Taxonomy</h2><h3 id=\"E\">Evolution</h3>$long<h2>Empty</h2><h2>Tusk</h2><p>b</p><h2>References</h2><h3>Books</h3><p>c</p><h2>Films</h2><p>d</p>")
        assertEquals(listOf("Introduction 0 0", "Taxonomy 0 0", "Evolution 1 0", "Tusk 0 1", "Films 0 1"), all.contents.map { "${it.title} ${it.depth} ${it.part}" })
        assertTrue(all.parts.none { "Books" in it } && "id=\"${all.contents[3].anchor}\"" in all.parts[1])
    }

    @Test fun theBoxAtTheSideBecomesFacts() {
        val all = read(
            "<table class=\"infobox\"><tbody><tr><th colspan=\"2\" class=\"infobox-above\">Narwhal</th></tr><tr><td colspan=\"2\">${img("N.jpg")}<div class=\"infobox-caption\">In Russia</div></td></tr>" +
                "<tr><th colspan=\"2\">Classification</th></tr><tr><th>Kingdom:</th><td>Animalia</td></tr><tr><th>Genus:</th><td><i>Monodon</i><br/>Linnaeus</td></tr>" +
                "<tr><td colspan=\"2\">${img("Map.svg", 200, 200)}</td></tr><tr><td colspan=\"2\">Where they live</td></tr><tr><th colspan=\"2\">Nothing below</th></tr></tbody></table><p>Text</p>"
        )
        assertEquals(listOf("Classification=", "Kingdom=Animalia", "Genus=Monodon\nLinnaeus", "=Where they live"), all.facts.map { "${it.name}=${it.value}" })
        assertEquals(listOf("N.jpg", "Map.svg"), all.pictures.map { it.file })
        assertEquals(all.pictures[1].name, all.facts.last().picture)
        assertTrue("its picture begins the article", all.parts[0].indexOf(all.pictures[0].name) in 1 until all.parts[0].indexOf("Text"))
    }

    @Test fun picturesHaveTheirSizeInTheName() {
        val all = read("<figure>${img("Tusk%2C_old.jpg")}<figcaption>A <a href=\"/wiki/Tusk\">tusk</a></figcaption></figure><p>Flag <span>${img("F.svg", 23, 15)}</span> of</p>")
        assertEquals("Tusk,_old.jpg", all.pictures.single().file)
        assertEquals("A tusk", all.pictures.single().caption)
        assertTrue(all.pictures[0].name, Regex("p0-488x32[34]").matches(all.pictures[0].name))
        assertTrue("<p class=\"c\">A <a href=\"wiki:Tusk\">tusk</a></p>\n<p class=\"f\">Flag of</p>" in all.parts[0])
    }

    private fun table(vararg rows: String) = "<table class=\"wikitable\"><tbody>" + rows.joinToString("") { "<tr>$it</tr>" } + "</tbody></table>"

    private fun cells(tag: String, vararg all: String) = all.joinToString("") { "<$tag>$it</$tag>" }

    @Test fun narrowTablesStayTables() = assertEquals(
        "<div class=\"r b\" data-stops=\"3.60\">Name<tab/>Votes</div>\n<div class=\"r l\" data-stops=\"3.60\">Qatar<tab/>11</div>\n<div class=\"r l\" data-stops=\"3.60\">Japan<tab/>3</div>\n<p class=\"e\"></p>",
        body(table(cells("th", "Name", "Votes"), cells("td", "Qatar", "11"), cells("td", "Japan<br/>", "3"))).replace("3.15", "3.60")
    )

    @Test fun aNameOverSeveralColumnsIsThereOnce() = assertEquals(
        listOf("Bid<tab/>Votes", "<tab/>First<tab/>Second", "Qatar<tab/>11<tab/>10"),
        body(table("<th rowspan=\"2\">Bid</th><th colspan=\"2\">Votes</th>", cells("th", "First", "Second"), cells("td", "Qatar", "11", "10")))
            .lines().dropLast(1).map { it.replace(Regex("^<div[^>]*>|</div>$"), "") }
    )

    @Test fun inWideTablesEachRowIsABlock() {
        val much = "Sea like a mirror, and so on for quite a while"
        assertEquals(
            listOf("<p class=\"t\">0 · Calm</p>", "Wind<tab/>None", "Sea<tab/>$much", "<p class=\"t\">1 · Light air</p>", "Wind<tab/>None", "Sea<tab/>Ripples"),
            body(table(cells("th", "No", "Name", "Wind", "Sea"), cells("td", "0", "Calm") + "<td rowspan=\"2\">None</td>" + cells("td", much), cells("td", "1", "Light air", "Ripples")))
                .lines().dropLast(1).map { it.replace(Regex("^<div class=\"r\" data-stops=\"[\\d.]+\">|</div>$"), "") }
        )
    }

    @Test fun formulasAreOneLine() {
        fun math(inside: String) = body("<p><math>$inside</math></p>").removeSurrounding("<p class=\"f\">", "</p>")
        assertEquals("<i>a</i><i>x</i><sup>2</sup> + <i>c</i> = 0", math("<mrow><mi>a</mi><msup><mi>x</mi><mn>2</mn></msup><mo>+</mo><mi>c</mi><mo>=</mo><mn>0</mn></mrow>"))
        assertEquals("(−<i>b</i> ± √(4<i>c</i>))/2", math("<mfrac><mrow><mo>−</mo><mi>b</mi><mo>±</mo><msqrt><mn>4</mn><mi>c</mi></msqrt></mrow><mn>2</mn></mfrac>"))
    }

    @Test fun theReaderOpensWhatIsWritten() {
        val article = read(
            "<figure>${img("N.jpg")}<figcaption>Whale</figcaption></figure><p>Text</p><h2>Votes</h2><p>So:</p>" + table(cells("th", "Name", "Votes"), cells("td", "Qatar", "11")) + "<h3>Later</h3><p>End &amp; more</p>"
        )
        val file = temp.newFile("article.epub")
        ArticleFile.write(file, article.parts, article.contents, "From Wikipedia")
        EpubFile(file, temp.root).use { book ->
            assertEquals(listOf("Introduction 0", "Votes 0", "Later 1"), book.contents.map { "${it.title} ${it.depth}" })
            val ch = book.chapter(0, false)
            val picture = ch.pictures.values.single()
            assertEquals("known before it is here", 488, picture.width)
            assertEquals(ch.text.indexOf("Votes"), ch.anchors[book.contents[1].anchor])
            val row = ch.blocks[ch.blockAt(ch.text.indexOf("Qatar"))]
            assertEquals("Qatar\t11", ch.text.substring(row.start, row.start + 8))
            assertEquals(1, row.stops.size)
            assertEquals(Kind.HEADING, ch.blocks[0].kind)
            assertEquals("Qatar 11", ch.passage(row.start, row.start + 8))
            assertTrue(ch.text.endsWith("From Wikipedia"))
            assertEquals(null, book.open(picture.file))
            java.io.File(temp.root, picture.file).writeText("x")
            assertEquals("x", book.open(picture.file)!!.use { it.reader().readText() })
        }
    }

    @Test fun extrasComeBack() {
        val extras = ArticleExtras(listOf(Fact("a", "b"), Fact("", "c", "p1")), listOf(KeptPicture("p1", "F.jpg", "cap", "https://x", "Kim", "CC0")))
        val back = ArticleExtras.of(extras.toJson())
        assertEquals(listOf("a b null", " c p1"), back.facts.map { "${it.name} ${it.value} ${it.picture}" })
        assertEquals("Kim", back.pictures.single().credit)
    }
}
