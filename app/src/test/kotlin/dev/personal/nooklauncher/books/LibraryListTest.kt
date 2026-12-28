package dev.personal.nooklauncher.books

import dev.personal.nooklauncher.system.storagePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

fun book(
    title: String, authors: String = "Someone", opened: Long = 0, added: Long = 0, finished: Boolean? = null,
    page: Int = 0, pages: Int = 0, key: String = title, path: String = "/sdcard/NOOK/$title.epub"
) = Book(
    path = path, key = key, title = title, authors = authors, authorSort = authors.lowercase(), series = null, details = "",
    language = "", description = "", cover = null, size = 1, subjects = "", added = added, opened = opened, page = page,
    pages = pages, finishedMark = finished, note = ""
)

class LibraryListTest {
    private val reading = book("The Reading", opened = 5)
    private val older = book("An Older One", opened = 3)
    private val done = book("Done", opened = 9, finished = true)
    private val new = book("New", added = 8)
    private val old = book("Old", added = 2)
    private val all = listOf(old, done, older, new, reading)

    @Test fun currentIsTheLastOpenedUnfinishedBook() {
        assertEquals(reading, all.current())
        assertNull(listOf(done, new).current())
    }

    @Test fun upNextIsStartedBooksThenNewest() = assertEquals(listOf(older, new, old), all.upNext())

    @Test fun upNextCanLeaveOutWhatYouHaveNotStarted() = assertEquals(listOf(older), all.upNext(startedOnly = true))

    @Test fun filters() {
        assertEquals(listOf(done), all.arrange(Filter.FINISHED, Sort.RECENT))
        assertEquals(listOf(new, old), all.arrange(Filter.UNREAD, Sort.RECENT))
        assertEquals(5, all.arrange(Filter.ALL, Sort.RECENT).size)
    }

    @Test fun titlesSortWithoutTheirArticle() =
        assertEquals(listOf("Done", "New", "Old", "An Older One", "The Reading"), all.arrange(Filter.ALL, Sort.TITLE).map { it.title })

    @Test fun yourOwnMarkWinsOverThePageNumber() {
        assertEquals(true, book("a", page = 10, pages = 10).finished)
        assertEquals(false, book("a", page = 10, pages = 10, finished = false).finished)
        assertEquals(false, book("a").finished)
    }

    @Test fun pathsThroughOtherMountPointsAreTheSameBook() {
        assertEquals("/storage/emulated/0/NOOK/a.epub", storagePath("/sdcard/NOOK/a.epub"))
        assertEquals("/elsewhere/a.epub", storagePath("/elsewhere/a.epub"))
    }
}
