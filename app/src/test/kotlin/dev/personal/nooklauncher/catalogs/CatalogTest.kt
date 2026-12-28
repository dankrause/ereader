package dev.personal.nooklauncher.catalogs

import dev.personal.nooklauncher.books.book
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogTest {
    private fun entry(title: String, author: String, vararg offers: Offer, ids: List<String> = emptyList()) =
        Entry(title, listOf(author), offers = offers.toList(), ids = ids)

    private fun epub(url: String, title: String = "") = Offer(url, title, 0)

    @Test fun typedAddressesAreCompleted() {
        assertEquals("https://manybooks.net/opds", Catalogs.address(" manybooks.net/opds "))
        assertEquals("http://192.168.1.5:8080/opds", Catalogs.address("192.168.1.5:8080/opds"))
        assertEquals("http://calibre.local", Catalogs.address("calibre.local"))
        assertEquals("http://nas/opds", Catalogs.address("nas/opds"))
        assertEquals("http://example.org", Catalogs.address("http://example.org"))
        assertEquals("", Catalogs.address("  "))
    }

    @Test fun ownedBooksAreFoundByIdOrTitleAndAuthor() {
        val emma = book("Emma", "Austen, Jane", key = "urn:isbn:978-0-14-143958-7")
        val owned = Owned(listOf(emma, book("The Idiot", "Fyodor Dostoevsky")))
        assertEquals(emma, owned.find(entry("Another title", "Nobody", ids = listOf("9780141439587"))))
        assertEquals(emma, owned.find(entry("Emma", "Jane Austen")))
        assertEquals("The Idiot", owned.find(entry("Idiot", "Fyodor Dostoevsky"))?.title)
        assertNull(owned.find(entry("Emma", "Someone Else")))
        assertNull(owned.find(Entry("Emma")))
        assertEquals("as in Gutenberg's lists", emma, owned.find(Entry("Emma", text = "Jane Austen", page = "https://www.gutenberg.org/ebooks/158.opds")))
        assertNull(owned.find(Entry("Emma", text = "75270 downloads", page = "https://www.gutenberg.org/ebooks/158.opds")))
    }

    @Test fun picksThePlainEpubWithPictures() {
        val best = bestOffer(entry("a", "b", epub("a.kepub"), epub("a.epub.noimages"), epub("a.epub3.images"), epub("a.epub.images")))
        assertEquals("a.epub.images", best.url)
    }

    @Test fun editionsOfOneBookBecomeOneEntry() {
        val feed = Feed("page", "", listOf(entry("Emma", "Jane Austen", epub("1")), entry("Emma", "Jane Austen", epub("2"), epub("1"))), null, null)
        assertEquals(listOf("1", "2"), feed.singleBook()!!.offers.map { it.url })
        assertNull(Feed("page", "", feed.entries + entry("Persuasion", "Jane Austen", epub("3")), null, null).singleBook())
    }

    @Test fun catalogsWithoutADescriptionShowTheirSite() {
        assertEquals("manybooks.net", Catalogs.site("https://www.manybooks.net/opds"))
        assertEquals("192.168.1.5:8080", Catalogs.site("http://192.168.1.5:8080/opds"))
        assertEquals("nas", Catalogs.site("http://me@nas"))
    }

    @Test fun aCatalogMaySayWhatItIs() {
        fun about(info: String) = Opds.parse("https://a.org/", """{"metadata": {"title": "A" $info}, "navigation": []}""")!!.about
        assertEquals("Free books since 1971.", about(""", "description": "Free  books\n since 1971." """))
        assertEquals("Old books", about(""", "subtitle": "Old books" """))
        assertEquals("", about(""))
    }

    @Test fun linksInACatalog() {
        assertEquals("https://a.org/x/b.epub", Opds.resolve("https://a.org/x/feed.xml", "b.epub"))
        assertEquals("https://c.org/", Opds.resolve("https://a.org/x", "https://c.org"))
    }

    /** What these addresses answered on 2026-12-28. Gutenberg calls all of them a catalog. */
    @Test fun onlyLinksToCatalogsShow() {
        assertEquals("Facebook", false, Links.isCatalog(200, "text/html; charset=\"utf-8\""))
        assertEquals("Bluesky", false, Links.isCatalog(404, "text/html"))
        assertEquals("Gutenberg", true, Links.isCatalog(200, "application/atom+xml; charset=UTF-8"))
        assertEquals("ManyBooks", true, Links.isCatalog(200, "application/xml"))
        assertEquals("OPDS 2", true, Links.isCatalog(200, "application/opds+json"))
        assertEquals("a blog", false, Links.isCatalog(200, "application/rss+xml"))
        assertNull("it wants a login first", Links.isCatalog(401, "application/xhtml+xml"))
        assertNull(Links.isCatalog(200, null))
    }

    @Test fun onlyOtherWebsitesAreAsked() {
        assertTrue(Links.isElsewhere("https://www.facebook.com/gutenberg.new", "https://www.gutenberg.org/ebooks.opds/"))
        assertTrue(!Links.isElsewhere("https://www.gutenberg.org/ebooks/1.opds", "https://gutenberg.org/ebooks.opds/"))
        assertTrue("the page came from elsewhere", !Links.isElsewhere("https://b.org/2", "https://b.org/1", "https://a.org/"))
    }

    @Test fun aLineThatLeadsNowhereGoes() {
        assertTrue(!Links.leadsSomewhere(Entry("See also: en.wikipedia")))
        assertTrue(Links.leadsSomewhere(Entry("Popular", page = "https://a.org/popular")))
        assertTrue("a book only for sale", Links.leadsSomewhere(entry("Emma", "Jane Austen")))
    }

    /** The example of RFC 2069, as corrected in its errata. */
    @Test fun digestLogin() {
        val catalog = Catalog("", "", "Mufasa", "CircleOfLife")
        val answer = Net.digest(
            "Digest realm=\"testrealm@host.com\", nonce=\"dcd98b7102dd2f0e8b11d0f600bfb0c093\", opaque=\"5ccc069c403ebaf9f0171e9517f40e41\"",
            catalog, "GET", "/dir/index.html"
        )
        assertNotNull(answer)
        assertTrue(answer!!, "response=\"1949323746fe6a43ef61f9606e7febea\"" in answer)
        assertNull(Net.digest("Digest realm=\"r\", nonce=\"n\", algorithm=SHA-256", catalog, "GET", "/"))
    }
}
