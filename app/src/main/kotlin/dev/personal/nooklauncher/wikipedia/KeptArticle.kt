package dev.personal.nooklauncher.wikipedia

import org.json.JSONArray
import org.json.JSONObject

/**
 * An article you read or saved, and where you were in it. Times are 0 for never. [names] are other titles that lead to it.
 * [size] is what its files take, once all its pictures are here.
 */
data class KeptArticle(
    val id: String, val title: String, val about: String, val names: Set<String> = emptySet(), val opened: Long = 0, val saved: Long = 0, val fetched: Long = 0,
    val chapter: Int = 0, val at: Int = 0, val page: Int = 0, val pages: Int = 0, val size: Long = 0
) {
    val isSaved get() = saved > 0

    fun isCalled(name: String) = title == name || name in names
}

/** The list of them as it is written to a file, and which ones stay. No Android here. */
object KeptList {
    fun encode(all: List<KeptArticle>): String = JSONObject().put("version", 1).put("articles", JSONArray(all.map {
        JSONObject().put("id", it.id).put("title", it.title).put("about", it.about).put("names", JSONArray(it.names)).put("opened", it.opened).put("saved", it.saved)
            .put("fetched", it.fetched).put("chapter", it.chapter).put("at", it.at).put("page", it.page).put("pages", it.pages).put("size", it.size)
    })).toString()

    fun decode(text: String): List<KeptArticle> {
        val all = JSONObject(text).getJSONArray("articles")
        return (0 until all.length()).map { all.getJSONObject(it) }.map { one ->
            val names = one.optJSONArray("names") ?: JSONArray()
            KeptArticle(
                one.getString("id"), one.getString("title"), one.optString("about"), (0 until names.length()).map { names.getString(it) }.toSet(), one.optLong("opened"),
                one.optLong("saved"), one.optLong("fetched"), one.optInt("chapter"), one.optInt("at"), one.optInt("page"), one.optInt("pages"), one.optLong("size")
            )
        }
    }

    fun recent(all: List<KeptArticle>) = all.filter { it.opened > 0 }.sortedByDescending { it.opened }

    fun saved(all: List<KeptArticle>) = all.filter { it.isSaved }.sortedByDescending { it.saved }

    /** Without the oldest ones. What you saved always stays. */
    fun shortened(all: List<KeptArticle>): List<KeptArticle> {
        val stay = all.filter { !it.isSaved }.sortedByDescending { maxOf(it.opened, it.fetched) }.take(MOST_RECENT).toSet()
        return all.filter { it.isSaved || it in stay }
    }

    /** Those whose files stay, by number: the saved ones, and the last few you read. The others are fetched again when you open them. */
    fun withFiles(all: List<KeptArticle>, most: Int = MOST_FILES): Set<String> =
        (all.filter { it.isSaved } + all.filter { !it.isSaved && it.fetched > 0 }.sortedByDescending { maxOf(it.opened, it.fetched) }.take(most)).map { it.id }.toSet()

    const val MOST_RECENT = 50
    const val MOST_FILES = 10
    /** How many to choose from. */
    val FILES = listOf(0, 10, 25, 50)

    /** Without those you read and didn't save. The others are no longer listed as read. */
    fun cleared(all: List<KeptArticle>) = all.filter { it.isSaved }.map { it.copy(opened = 0) }
}
