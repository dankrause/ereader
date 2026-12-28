package dev.personal.nooklauncher.feeds

import dev.personal.nooklauncher.online.pastDay

/** What the pages of feeds say about articles. No Android here. */
object Lines {
    /** "Today", "Yesterday", "Saturday" or "December 9". */
    fun day(ms: Long, now: Long) = pastDay(ms, now).removePrefix("on ").removePrefix("in ").replaceFirstChar { it.uppercase() }

    /** The line below a headline. [isOwn]: among others of the same feed, which needn't be named. */
    fun about(story: Story, now: Long, isOwn: Boolean = false): String = listOf(
        if (isOwn) "" else story.source, day(story.date, now),
        when {
            story.isWanted -> "The text comes with Wi-Fi"
            story.kind == StoryKind.SUMMARY -> "Summary only"
            story.kind == StoryKind.PICTURE -> "Picture"
            else -> ""
        }
    ).filter { it.isNotEmpty() }.joinToString(" · ")

    fun articles(count: Int) = if (count == 1) "1 article" else "$count articles"

    /** What was found at an address, before you follow it. */
    fun about(found: FoundFeed, now: Long): String {
        val items = found.text.items
        val newest = items.maxOfOrNull { it.time } ?: 0
        return listOf(
            articles(items.size) + if (newest > 0) ", newest ${pastDay(newest, now)}" else "",
            when {
                !found.text.isShort -> ""
                found.hasFull == true -> "Full articles on request"
                else -> "Only summaries"
            }
        ).filter { it.isNotEmpty() }.joinToString(" · ")
    }
}
