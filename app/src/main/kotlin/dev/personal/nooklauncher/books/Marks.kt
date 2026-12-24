package dev.personal.nooklauncher.books

import org.json.JSONArray
import org.json.JSONObject

/** What our own reader keeps about a book. Places are the number of a file in the EPUB and of a letter in its text. No Android here. */

/** Where you are in a book. [own] is the book's own style instead of plain text. */
data class ReadingPlace(val chapter: Int, val at: Int, val page: Int, val pages: Int, val heading: String = "", val own: Boolean = false)

/** A passage you marked, perhaps with a note, or a bookmark, which is where [from] and [to] are the same. [made] also tells them apart. */
data class Mark(
    val made: Long, val chapter: Int, val from: Int, val to: Int, val text: String, val note: String = "", val page: Int, val heading: String = "",
    /** Never shown to others. */
    val onlyMe: Boolean = false
) {
    val isBookmark get() = from == to
}

/** A word you looked up. */
data class Word(val made: Long, val word: String, val chapter: Int, val at: Int, val page: Int)

/** What you wrote below somebody's note. [to] says which, as in [Theirs.nameOf]. */
data class Answer(val made: Long, val to: String, val text: String)

/**
 * All of that for one book. [ahead] also shows what others wrote further on than you are, and [kept] keeps your
 * annotations in this book from everybody. [revised] goes up with every change that others may see.
 */
data class Reading(
    val place: ReadingPlace? = null, val marks: List<Mark> = emptyList(), val words: List<Word> = emptyList(), val answers: List<Answer> = emptyList(),
    val ahead: Boolean = false, val kept: Boolean = false, val revised: Long = 0
) {
    val highlights get() = marks.filter { !it.isBookmark }
    val bookmarks get() = marks.filter { it.isBookmark }
    val isEmpty get() = place == null && marks.isEmpty() && words.isEmpty() && answers.isEmpty()

    fun toJson(): JSONObject = JSONObject().apply {
        place?.let {
            put("place", JSONObject().put("chapter", it.chapter).put("at", it.at).put("page", it.page).put("pages", it.pages).put("heading", it.heading).put("own", it.own))
        }
        if (marks.isNotEmpty()) put("marks", JSONArray(marks.map {
            JSONObject().put("made", it.made).put("chapter", it.chapter).put("from", it.from).put("to", it.to).put("text", it.text).put("note", it.note)
                .put("page", it.page).put("heading", it.heading).apply { if (it.onlyMe) put("onlyMe", true) }
        }))
        if (answers.isNotEmpty()) put("answers", JSONArray(answers.map { JSONObject().put("made", it.made).put("to", it.to).put("text", it.text) }))
        if (ahead) put("ahead", true)
        if (kept) put("kept", true)
        if (revised != 0L) put("revised", revised)
        if (words.isNotEmpty()) put("words", JSONArray(words.map {
            JSONObject().put("made", it.made).put("word", it.word).put("chapter", it.chapter).put("at", it.at).put("page", it.page)
        }))
    }

    companion object {
        fun of(from: JSONObject) = Reading(
            from.optJSONObject("place")?.let {
                ReadingPlace(it.getInt("chapter"), it.getInt("at"), it.getInt("page"), it.getInt("pages"), it.optString("heading"), it.optBoolean("own"))
            },
            list(from, "marks").map {
                Mark(it.getLong("made"), it.getInt("chapter"), it.getInt("from"), it.getInt("to"), it.getString("text"), it.optString("note"), it.getInt("page"), it.optString("heading"), it.optBoolean("onlyMe"))
            },
            list(from, "words").map { Word(it.getLong("made"), it.getString("word"), it.getInt("chapter"), it.getInt("at"), it.getInt("page")) },
            list(from, "answers").map { Answer(it.getLong("made"), it.getString("to"), it.getString("text")) },
            from.optBoolean("ahead"), from.optBoolean("kept"), from.optLong("revised")
        )

        private fun list(from: JSONObject, name: String) = from.optJSONArray(name)?.let { all -> (0 until all.length()).map { all.getJSONObject(it) } }.orEmpty()
    }
}
