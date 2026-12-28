package dev.personal.nooklauncher.wikipedia

import dev.personal.nooklauncher.catalogs.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The beginnings of articles are Wikipedia's own, as it sent them on 2026-12-28. */
class WikipediaTest {
    @Test fun searchesForThePlainWords() {
        assertEquals("Captain Nemo", Wikipedia.query("Captain Nemo;"))
        assertEquals("Lloyd's List", Wikipedia.query("‘Lloyd’s List’,"))
        assertEquals("sea-unicorn M Aronnax", Wikipedia.query("sea-unicorn\nM. Aronnax"))
        assertEquals("Łódź café", Wikipedia.query("“Łódź” (café)"))
        assertEquals("", Wikipedia.query("— …"))
    }

    @Test fun leavesOutWhatSteersTheSearch() = assertEquals("intitle whale fish sea", Wikipedia.query("intitle:whale -fish ~\"sea\"*"))

    @Test fun cutsALongPassageAfterAWord() {
        val query = Wikipedia.query("leagues ".repeat(40))
        assertTrue(query, query.length <= 100 && query.endsWith("leagues"))
    }

    @Test fun readsMatchesInTheirOrder() {
        val found = Wikipedia.read("""{"query": {"pages": [
            {"title": "Captain Nemo", "index": 3, "description": "Character created by Jules Verne", "extract": "Captain Nemo\nis a character."},
            {"title": "Nemo", "index": 2, "pageprops": {"disambiguation": ""}, "extract": "Nemo may refer to:"},
            {"title": "USS Nautilus", "index": 4, "extract": "USS Nautilus may refer to:\n\nUSS Nautilus (1799), a 12-gun schooner"},
            {"title": "Finding Nemo", "index": 1}
        ]}}""")
        assertEquals(listOf("Finding Nemo", "Captain Nemo"), found.map { it.title })
        assertEquals("", found[0].about + found[0].summary)
        assertEquals("Captain Nemo is a character.", found[1].summary)
    }

    @Test fun nothingFoundIsNoProblem() = assertEquals(0, Wikipedia.read("""{"batchcomplete": true, "limits": {"extracts": 20}}""").size)

    @Test(expected = Problem::class) fun aRefusalIsAProblem() { Wikipedia.read("""{"error": {"code": "ratelimited", "info": "…"}}""") }

    @Test fun takesOutWhatIsLeftOfThePronunciation() {
        fun check(sent: String, shown: String) = assertEquals(shown, Wikipedia.tidy(sent))
        check("Captain Nemo ( NAY-moh; also known as Prince Dakkar) is", "Captain Nemo (also known as Prince Dakkar) is")
        check("David Glasgow Farragut (; also spelled Glascoe; July 5, 1801 – August 14, 1870) was", "David Glasgow Farragut (also spelled Glascoe; July 5, 1801 – August 14, 1870) was")
        check("Jules Gabriel Verne ( VURN; French: [ʒyl]; 8 February 1828) was", "Jules Gabriel Verne (French: [ʒyl]; 8 February 1828) was")
        check("Worcestershire (  WUUST-ər-shər,  -\u2060sheer; written abbreviation: Worcs) is", "Worcestershire (written abbreviation: Worcs) is")
        check("Worcester sauce (  WUUS-tər(-shər)) is", "Worcester sauce is")
        check("A nautilus (from Latin  nautilus 'sails') is", "A nautilus (from Latin nautilus 'sails') is")
        check("Cut off ( NAY-moh", "Cut off ( NAY-moh")
    }

    @Test fun aLinkMayLeadToAListOfMeanings() {
        val json = """{"query": {"pages": [{"title": "Mercury", "pageprops": {"disambiguation": ""}, "extract": "Mercury may refer to:"}, {"title": "Nope", "missing": true}]}}"""
        assertEquals(listOf("Mercury"), Wikipedia.read(json, all = true).map { it.title })
        assertEquals(0, Wikipedia.read(json).size)
    }

    @Test fun readsAnArticle() {
        val page = Wikipedia.readPage("""{"parse": {"title": "Narwhal", "properties": {"wikibase-shortdesc": "Toothed whale"}, "text": "<p>x</p>"}}""")
        assertEquals(listOf("Narwhal", "Toothed whale", "<p>x</p>"), listOf(page.title, page.about, page.html))
    }

    @Test fun aMissingArticleIsSaidPlainly() = try {
        Wikipedia.readPage("""{"error": {"code": "missingtitle"}}""")
        throw AssertionError()
    } catch (e: Problem) {
        assertEquals("Wikipedia has no article with this name.", e.message)
    }

    @Test fun readsWherePicturesAre() {
        val found = Wikipedia.readPictures("""{"query": {"pages": [
            {"title": "File:Narwhal tusk.jpg", "missing": true, "imageinfo": [{"thumburl": "https://thumb.wikimedia.org/960px-N.jpg", "url": "https://upload.wikimedia.org/N.jpg",
            "extmetadata": {"Artist": {"value": "<a href='//x'>Kim &amp; Lee</a>"}, "LicenseShortName": {"value": "CC0"}}}]}, {"title": "File:Gone.jpg", "missing": true}]}}""")
        val one = found.getValue(Wikipedia.plainName("narwhal_tusk.jpg"))
        assertEquals(listOf("https://thumb.wikimedia.org/960px-N.jpg", "Kim & Lee", "CC0"), listOf(one.address, one.credit, one.license))
        assertEquals(1, found.size)
        assertTrue(Wikipedia.isPictureAddress(one.address) && !Wikipedia.isPictureAddress("http://thumb.wikimedia.org/N.jpg") && !Wikipedia.isPictureAddress("https://wikimedia.org.example.com/N.jpg"))
    }
}
