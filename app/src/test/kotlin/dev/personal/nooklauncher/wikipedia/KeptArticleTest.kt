package dev.personal.nooklauncher.wikipedia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeptArticleTest {
    private fun read(n: Int) = KeptArticle("r$n", "Read $n", "", opened = n.toLong(), fetched = n.toLong())

    @Test fun theListComesBack() {
        val all = listOf(KeptArticle("1", "Narwhal", "Whale", setOf("Narwhale"), 5, 6, 7, 1, 200, 3, 24, 99), read(1))
        assertEquals(all, KeptList.decode(KeptList.encode(all)))
        assertTrue(all[0].isCalled("Narwhale") && !all[1].isCalled("Narwhal"))
    }

    @Test fun whatYouSavedStays() {
        val saved = KeptArticle("s", "Saved", "", saved = 1, fetched = 1)
        val all = listOf(saved) + (1..60).map { read(it) }
        val left = KeptList.shortened(all)
        assertEquals(KeptList.MOST_RECENT + 1, left.size)
        assertTrue(saved in left && read(60) in left && read(1) !in left)
        assertEquals(setOf("s") + (51..60).map { "r$it" }, KeptList.withFiles(left))
        assertEquals(setOf("s"), KeptList.withFiles(left, 0))
        assertEquals(26, KeptList.withFiles(left, 25).size)
        assertEquals(listOf(saved), KeptList.cleared(left))
        assertEquals("saved for later is not read yet", "Read 60", KeptList.recent(left).first().title)
        assertEquals(listOf(saved), KeptList.saved(left))
    }
}
