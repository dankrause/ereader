package dev.personal.nooklauncher.reader

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ContentsTest {
    @get:Rule val temp = TemporaryFolder()

    /** [lines] are titles and links. The files aren't compressed, so that their pages are easy to count. */
    private fun epub(chapters: List<String>, lines: List<Pair<String, String>>): File {
        val file = temp.newFile("${System.nanoTime()}.epub")
        val texts = chapters.mapIndexed { i, body -> "c$i.html" to "<html><body>$body</body></html>" }
        val items = texts.indices.joinToString("") { "<item id='c$it' href='c$it.html'/>" } + "<item id='ncx' href='toc.ncx' media-type='application/x-dtbncx+xml'/>"
        val points = lines.joinToString("") { (title, link) -> "<navPoint><navLabel><text>$title</text></navLabel><content src='$link'/></navPoint>" }
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.setLevel(0)
            val parts = texts + listOf(
                "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='book.opf'/></rootfiles></container>",
                "book.opf" to "<package><manifest>$items</manifest><spine toc='ncx'>${texts.indices.joinToString("") { "<itemref idref='c$it'/>" }}</spine></package>",
                "toc.ncx" to "<ncx><navMap>$points</navMap></ncx>"
            )
            for ((name, text) in parts) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
            }
        }
        return file
    }

    private fun long(words: Int) = "<p>" + "Some words. ".repeat(words) + "</p>"

    @Test fun placesInsideAFileGetTheirPage() {
        val chapters = listOf("<h1 id='a'>One</h1>${long(400)}<h2 id='b'>Two</h2>${long(400)}<h2 id='c'>Three</h2>${long(10)}", "<h1>Four</h1>${long(10)}")
        EpubFile(epub(chapters, listOf("One" to "c0.html#a", "Two" to "c0.html#b", "Three" to "c0.html#c", "Four" to "c1.html", "Lost" to "c1.html#gone"))).use { book ->
            val read = ArrayList<Int>()
            val work = ContentsBuilder(book) { number -> book.chapter(number, false).also { read.add(number) } }
            var steps = 0
            while (work.lines == null) {
                work.step()
                assertTrue("a step without end", ++steps < 20)
            }
            val lines = work.lines!!
            val text = book.chapter(0, false).text
            assertEquals(listOf("One", "Two", "Three", "Four", "Lost"), lines.map { it.title })
            assertEquals(listOf(0, text.indexOf("Two"), text.indexOf("Three"), 0, 0), lines.map { it.place.at })
            assertEquals(lines.map { book.pageOf(it.place, book.chapter(it.place.chapter, false).text.length) }, lines.map { it.page })
            assertTrue(lines[1].page > 1 && lines[2].page > lines[1].page && lines[3].page > lines[2].page)
            assertEquals("each file is read once for its text", listOf(0, 1), read)
        }
    }

    @Test fun chaptersOfAThinBookAreFoundOneFileAtATime() {
        val chapters = listOf("<p>Cover</p>", "<h1>One</h1>${long(5)}", "<h1>Two</h1>${long(5)}")
        EpubFile(epub(chapters, listOf("Start" to "c0.html"))).use { book ->
            val work = ContentsBuilder(book) { book.chapter(it, false) }
            repeat(2) { work.step() }
            assertNull(work.headings)
            work.step()
            assertEquals(listOf("One", "Two"), work.headings?.map { it.title })
            work.step()
            assertEquals(listOf(1, 2), work.lines?.map { it.place.chapter })
        }
        EpubFile(epub(listOf("<p>a</p>", "<p>b</p>"), listOf("Start" to "c0.html"))).use { book ->
            val work = ContentsBuilder(book) { book.chapter(it, false) }
            repeat(3) { work.step() }
            assertEquals("nothing better was found", listOf("Start"), work.lines?.map { it.title })
        }
    }

    @Test fun aFailedStepCanBeTriedAgain() {
        EpubFile(epub(listOf("<p>x</p><h2 id='b'>Two</h2>"), listOf("One" to "c0.html", "Two" to "c0.html#b"))).use { book ->
            var fails = true
            val work = ContentsBuilder(book) { if (fails) throw OutOfMemoryError() else book.chapter(it, false) }
            try {
                work.step()
                fail("it should fail")
            } catch (e: OutOfMemoryError) {
                fails = false
            }
            work.step()
            assertEquals(listOf("One", "Two"), work.lines?.map { it.title })
        }
    }

    @Test fun savedOnesComeBackOnlyForTheSameBookAndApp() {
        val folder = File(temp.root, "contents")
        val saved = SavedContents(folder)
        val lines = listOf(ContentsLine("“One” é", 0, Place(0, 0), 1), ContentsLine("Two", 1, Place(3, 70000), 214))
        val name = SavedContents.name("/a.epub", 10, 5)
        assertNull("nothing there yet", saved.read(name, 7))
        saved.write(name, 7, lines)
        assertEquals(lines, saved.read(name, 7))
        assertEquals("nothing is left beside it", listOf(name), folder.list()!!.toList())
        assertNull("another version", saved.read(name, 8))
        assertNull("the book changed", saved.read(SavedContents.name("/a.epub", 10, 6), 7))

        val moved = SavedContents.name("/b.epub", 10, 5)
        saved.moved(name, moved)
        assertEquals(lines, saved.read(moved, 7))
        saved.write(name, 7, lines)
        saved.keepOnly(setOf(moved))
        assertNull(saved.read(name, 7))
        assertNotNull(saved.read(moved, 7))

        val file = File(folder, moved)
        val whole = file.readBytes()
        for (length in whole.indices) {
            file.writeBytes(whole.copyOf(length))
            assertNull("cut off at $length", saved.read(moved, 7))
        }
    }
}
