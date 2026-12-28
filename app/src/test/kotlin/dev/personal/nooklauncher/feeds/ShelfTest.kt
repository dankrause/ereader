package dev.personal.nooklauncher.feeds

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfTest {
    private val day = 24 * 3600_000L
    private val now = 1000 * day
    private val address = "https://example.org/feed"
    private val start = Shelf(listOf(Feed(address, "News")))

    private fun item(id: String, time: Long, html: String = "x", kind: StoryKind = StoryKind.SUMMARY) = Item(id, "T$id", "https://example.org/$id", time, html, kind)

    private fun sent(vararg items: Item) = FeedText("News", "", "https://example.org", items.toList())

    @Test fun theFirstTimeOnlyFewAreNew() {
        val many = start.merged(address, sent(*(0 until 60).map { item("$it", now - it * day / 4) }.toTypedArray()), now)
        assertEquals(Shelf.MOST, many.stories.size)
        assertEquals(10, many.new.size)
        val old = start.merged(address, sent(item("a", now - 90 * day), item("b", now - 91 * day)), now)
        assertEquals("the newest one at least", listOf("Ta"), old.new.map { it.title })
    }

    @Test fun laterEveryUnknownOneIsNew() {
        var shelf = start.merged(address, sent(item("a", now)), now)
        shelf = shelf.change(shelf.stories[0].key) { it.copy(isRead = true, kind = StoryKind.FETCHED, at = 7) }
        shelf = shelf.merged(address, sent(item("b", now - 20 * day), item("a", now, "longer")), now + day)
        assertEquals(listOf("Tb"), shelf.new.map { it.title })
        val a = shelf.stories.single { it.id == "a" }
        assertEquals("what you did with it stays", listOf(true, StoryKind.FETCHED, 7), listOf(a.isRead, a.kind, a.at))
        assertEquals(6, a.length)
    }

    @Test fun whatStays() {
        val stories = listOf(
            Story(address, "in the feed", "", "", "", StoryKind.WHOLE, found = 0, seen = now, isRead = true), Story(address, "gone", "", "", "", StoryKind.WHOLE, found = 0, seen = now - day),
            Story(address, "gone and saved", "", "", "", StoryKind.WHOLE, found = 0, seen = 0, saved = 1), Story(address, "gone lately", "", "", "", StoryKind.WHOLE, found = now - 29 * day, seen = now - day),
            Story("", "old page", "", "", "", StoryKind.FETCHED, found = 0)
        )
        assertEquals(listOf("in the feed", "gone and saved", "gone lately"), start.copy(stories = stories).shortened(now).stories.map { it.id })
        assertEquals(listOf("in the feed", "gone and saved"), start.copy(stories = stories).shortened(now, 7).stories.map { it.id })
    }

    @Test fun removingAFeedKeepsWhatYouSaved() {
        val shelf = start.merged(address, sent(item("a", now), item("b", now)), now)
        val left = shelf.change(shelf.stories[0].key) { it.copy(saved = 5) }.without(shelf.feeds[0])
        assertEquals(listOf("Ta"), left.stories.map { it.title })
        assertEquals("News", left.saved[0].source)
        assertTrue(left.new.isEmpty())
    }

    @Test fun aFeedCanStayOffTheNewList() {
        val shelf = start.merged(address, sent(item("a", now)), now).changeFeed(address, renamed = true) { it.copy(isOnNew = false, name = "Other") }
        assertTrue(shelf.new.isEmpty())
        assertEquals("Other", shelf.stories[0].source)
    }

    @Test fun picturesOfWhatYouReadLongAgoGo() {
        val shelf = Shelf(stories = (1..12).map { Story(address, "$it", "", "", "", StoryKind.WHOLE, isRead = true, opened = it.toLong(), saved = if (it == 1) 1 else 0) })
        assertEquals(listOf("2"), shelf.faded().map { it.id })
    }

    @Test fun aDateInTheFutureIsNone() {
        assertEquals(now, Story("", "", "", "", "", StoryKind.WHOLE, time = now + 9 * day, found = now).date)
        assertEquals(now - 1, Story("", "", "", "", "", StoryKind.WHOLE, time = now - 1, found = now).date)
    }

    @Test fun comesBackFromTheFile() {
        val shelf = Shelf(
            listOf(Feed(address, "News", "s", isShort = true, getsFull = true, isOnNew = false, etag = "\"e\"", changed = "c", problem = "p")),
            listOf(Story(address, "a", "News", "T", "l", StoryKind.PICTURE, 1, 2, 3, isRead = true, opened = 4, saved = 5, isWanted = true, isClosed = true, length = 6, chapter = 7, at = 8)), 9
        )
        assertEquals(shelf, Shelf.decode(shelf.encode()))
    }

    @Test fun addresses() {
        assertEquals("https://example.org/a?id=3", Address.plain("https://example.org/a?utm_source=rss&id=3&utm_medium=x"))
        assertEquals("example.org/a", Address.shown("https://www.example.org/a/?at_medium=RSS&at_campaign=rss"))
        assertEquals("https://example.org/a#b", Address.plain("https://example.org/a?fbclid=1#b"))
    }

    @Test fun lines() {
        val story = Story(address, "a", "News", "T", "l", StoryKind.SUMMARY, now - day, now)
        assertEquals("News · Yesterday · Summary only", Lines.about(story, now))
        assertEquals("Yesterday", Lines.about(story.copy(kind = StoryKind.WHOLE), now, isOwn = true))
        val found = FoundFeed(address, sent(item("a", now - day)), "", "")
        assertEquals("1 article, newest yesterday · Only summaries", Lines.about(found, now))
        assertFalse("Only" in Lines.about(found.also { it.hasFull = true }, now))
    }
}
