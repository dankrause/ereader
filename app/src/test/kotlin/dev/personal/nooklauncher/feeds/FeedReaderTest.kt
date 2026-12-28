package dev.personal.nooklauncher.feeds

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class FeedReaderTest {
    private val address = "https://example.org/feed"
    private val long = (1..400).joinToString(" ") { "word$it" }

    private fun rss(items: String) = "<?xml version=\"1.0\"?><rss version=\"2.0\"><channel><title>News &amp; more</title><link>https://example.org/</link>" +
        "<atom:link href=\"https://example.org/feed\" rel=\"self\"/><image><title>Logo</title><link>https://other.org</link></image>$items</channel></rss>"

    private fun one(items: String) = FeedReader.read(rss(items), address)!!.items.single()

    private fun utc(text: String) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(text)!!.time

    @Test fun rss() {
        val feed = FeedReader.read(rss("<item><title><![CDATA[Fish &#8211; <i>chips</i>]]></title><link>https://example.org/a?x=1&amp;y=2</link><guid>7</guid><pubDate>Mon, 28 Dec 2026 05:05:00 +0100</pubDate><description>&lt;p&gt;Short&lt;/p&gt;</description></item>"), address)!!
        assertEquals("News & more", feed.title)
        assertEquals("https://example.org/", feed.site)
        val item = feed.items.single()
        assertEquals("Fish – chips", item.title)
        assertEquals("https://example.org/a?x=1&y=2", item.link)
        assertEquals("7", item.id)
        assertEquals(utc("2026-12-28 04:05:00"), item.time)
        assertEquals("<p>Short</p>", item.html)
        assertEquals(StoryKind.SUMMARY, item.kind)
        assertTrue(feed.isShort)
    }

    @Test fun atom() {
        val item = FeedReader.read(
            "<feed xmlns=\"http://www.w3.org/2005/Atom\"><title type=\"text\">A &lt; B</title><link rel=\"self\" href=\"/feed\"/><link href=\"/\"/><entry><title>1 &lt; 2</title><id>tag:1</id>" +
                "<link rel=\"replies\" href=\"/a#comments\"/><link rel=\"alternate\" type=\"text/html\" href=\"a.html\"/><published>2026-12-23T16:05:31Z</published><updated>2026-12-27T00:00:00Z</updated>" +
                "<author><name>Kim</name></author><content type=\"xhtml\"><div xmlns=\"http://www.w3.org/1999/xhtml\"><p class=\"x\">A &amp; b $long</p><br/></div></content></entry></feed>", address
        )!!.items.single()
        assertEquals("1 < 2", item.title)
        assertEquals("https://example.org/a.html", item.link)
        assertEquals(utc("2026-12-23 16:05:31"), item.time)
        assertTrue(item.html, "<p class=\"x\">A &amp; b word1" in item.html)
        assertEquals(StoryKind.WHOLE, item.kind)
    }

    @Test fun rdf() = assertEquals(listOf("One", "Two"), FeedReader.read(
        "<rdf:RDF><channel><title>Old</title><link>https://example.org</link></channel><item><title>One</title><link>https://example.org/1</link><dc:date>2026-12-02</dc:date></item><item><title>Two</title><link>https://example.org/2</link><dc:date>2026-12-01</dc:date></item></rdf:RDF>", address
    )!!.items.map { it.title })

    @Test fun aWebPageIsNoFeed() {
        assertNull(FeedReader.read("<!doctype html><html><head><title>x</title></head><body>&lt;rss&gt;</body></html>", address))
        assertNull(FeedReader.read("", address))
    }

    @Test fun theNewestComesFirst() = assertEquals(listOf("b", "a"), FeedReader.read(rss(
        "<item><title>a</title><pubDate>1 Dec 2026 10:00 GMT</pubDate></item><item><title>b</title><pubDate>Tue, 01 Dec 2026 10:00:00 EST</pubDate></item>"
    ), address)!!.items.map { it.title })

    @Test fun kinds() {
        fun kind(content: String, summary: String = "") = one("<item><title>t</title><link>https://example.org/a</link><description><![CDATA[$summary]]></description><content:encoded><![CDATA[$content]]></content:encoded></item>").kind
        val some = (1..150).joinToString(" ") { "w$it" }
        assertEquals(StoryKind.WHOLE, kind("<p>$long</p>", "Short"))
        assertEquals(StoryKind.WHOLE, kind("<p>$some</p>", "Short"))
        assertEquals("says that there is more", StoryKind.SUMMARY, kind("<p>$some</p><p><a href=\"x\">Read full article</a></p>", "Short"))
        assertEquals("cut off", StoryKind.SUMMARY, kind("<p>$some […]</p>", "Short"))
        assertEquals("no more than the summary", StoryKind.SUMMARY, kind("<img src=\"a.jpg\"><p>$some</p>", some))
        assertEquals(StoryKind.PICTURE, kind("<img src=\"a.jpg\">"))
        assertEquals("what WordPress adds doesn't count", StoryKind.SUMMARY, kind("<p>Few words.</p><p>The post <a>${"Title ".repeat(30)}</a> first appeared on <a>Site</a>.</p>", "Few words."))
    }

    @Test fun aPictureBesideTheText() = assertEquals(
        "<img src=\"https://example.org/big.jpg\" width=\"800\" height=\"400\"/><p>Text</p>",
        one("<item><title>t</title><link>https://example.org/a</link><description>&lt;p&gt;Text&lt;/p&gt;</description><media:thumbnail url=\"https://example.org/s.jpg\" width=\"100\" height=\"50\"/>" +
            "<media:content url=\"https://example.org/big.jpg\" type=\"image/jpeg\" width=\"800\" height=\"400\"><media:title>Not the title</media:title></media:content><enclosure url=\"https://example.org/a.mp3\" type=\"audio/mpeg\"/></item>").html
    )

    @Test fun times() {
        assertEquals(utc("2026-12-28 05:05:00"), FeedReader.timeOf("Mon, 28 Dec 2026 05:05:00 GMT"))
        assertEquals(utc("2026-12-28 10:05:00"), FeedReader.timeOf("Mon, 28 Dec 2026 05:05:00 EST"))
        assertEquals(utc("2026-12-28 05:05:00"), FeedReader.timeOf("2026-12-28T07:05:00.123+02:00"))
        assertEquals(utc("2026-12-28 00:00:00"), FeedReader.timeOf("2026-12-28"))
        assertEquals(utc("2026-06-01 08:30:00"), FeedReader.timeOf("1 June 26 08:30 +0000"))
        assertEquals(0, FeedReader.timeOf("yesterday"))
    }

    @Test fun namedFeeds() {
        val page = "<html><head><link rel=\"stylesheet\" href=\"a.css\"><link rel=\"alternate\" type=\"application/rss+xml\" title=\"Site &raquo; Feed\" href=\"/feed/\">" +
            "<link rel=\"alternate\" type=\"application/rss+xml\" title=\"Site &raquo; Comments Feed\" href=\"/comments/feed/\"><link rel='alternate' hreflang='de' href='/de'></head>"
        assertEquals(listOf("https://example.org/feed/"), FeedReader.named(page, "https://example.org/blog").map { it.address })
        assertTrue("https://example.org/blog/feed/" in FeedReader.guesses("https://example.org/blog?x"))
        assertTrue("https://example.org/atom.xml" in FeedReader.guesses("https://example.org/blog?x"))
    }

    @Test fun opml() = assertEquals(
        listOf("https://a.org/feed Tom & Al", "https://b.org/x?a=1&b=2 B"),
        FeedReader.opml("<opml><body><outline text=\"News\"><outline text=\"Tom &amp; Al\" type=\"rss\" xmlUrl=\"https://a.org/feed\"/></outline><outline title=\"B\" text=\"b\" xmlUrl=\"https://b.org/x?a=1&amp;b=2\"/>" +
            "<outline text=\"twice\" xmlUrl=\"https://a.org/feed\"/><outline text=\"bad\" xmlUrl=\"file:///etc\"/></body></opml>").map { "${it.address} ${it.title}" }
    )

    @Test fun aListForOtherPrograms() {
        val feeds = listOf(Feed("https://a.org/x?a=1&b=2", "Tom & \"Al\" <3"), Feed("https://b.org/feed", "B"))
        assertEquals(feeds.map { it.address to it.name }, FeedReader.opml(FeedReader.toOpml(feeds)).map { it.address to it.title })
    }

    @Test fun charsets() {
        val text = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><rss>é</rss>"
        assertEquals(text, FeedReader.textOf(text.toByteArray(Charsets.ISO_8859_1), null))
        assertEquals("é", FeedReader.textOf("é".toByteArray(), "no-such-charset"))
        assertEquals("é", FeedReader.textOf("\uFEFFé".toByteArray(), "utf-8"))
    }
}
