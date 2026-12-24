package dev.personal.nooklauncher.books

import org.json.JSONArray
import org.json.JSONObject

/**
 * A marked passage as others see it, with the note on it. [page] is a page in the reader it was made in. [chapter] is
 * -1 when only the words are known, as from a member with an early version. [made] tells the marks of one person apart.
 * One that [answers] a note, written as in [Theirs.nameOf], has no words of its own.
 */
data class Highlight(
    val text: String, val note: String, val page: String, val made: Long = 0, val chapter: Int = -1, val from: Int = 0, val to: Int = 0,
    val heading: String = "", val answers: String = ""
)

/** Where a passage of somebody else is in your copy of the book. [chapter] is -1 when it isn't there. */
data class Spot(val chapter: Int, val from: Int = 0, val to: Int = 0, val page: Int = 0)

/**
 * What another person wrote about a book. [member] is the number of their Nook, [who] its name. [title] and
 * [authors] are for people who read the backup, and to find the book when your copy has another key. You may not have it.
 */
data class Theirs(
    val member: String, val who: String, val key: String, val title: String, val authors: String, val note: String = "",
    val highlights: List<Highlight> = emptyList(),
    /** Goes up with every change its owner makes, so that the newest one wins when it comes from several sides. */
    val stamp: Long = 0,
    /** You don't want to see it on the pages of the book. */
    val hidden: Boolean = false,
    /** One for each of [highlights], once your copy of the book has been looked through. */
    val spots: List<Spot>? = null
) {
    val isEmpty get() = note.isEmpty() && highlights.isEmpty()

    /** How many passages, and how many of them have a note. */
    val marked get() = highlights.count { it.answers.isEmpty() }
    val noted get() = highlights.count { it.answers.isEmpty() && it.note.isNotEmpty() }

    /** The same words, whatever you did with them here. */
    fun says(other: Theirs) = note == other.note && highlights == other.highlights

    /** For another Nook. Whether it is hidden here, and where the passages are in this copy, is nobody else's business. */
    fun toJson(): JSONObject = JSONObject().put("member", member).put("who", who).put("key", key).put("title", title).put("authors", authors)
        .put("note", note).put("highlights", highlights.toJson()).put("stamp", stamp)

    companion object {
        /** Stands for one mark of one person. */
        fun nameOf(member: String, made: Long) = "$member:$made"

        fun of(from: JSONObject) = Theirs(
            from.getString("member"), from.getString("who"), from.getString("key"), from.optString("title"), from.optString("authors"), from.optString("note"),
            highlightsOf(from.optJSONArray("highlights")), from.optLong("stamp")
        )
    }
}

/**
 * What to keep of someone after hearing about them again. From themselves ([direct]) their latest word counts, from
 * somebody else only something newer. Null when nothing changes.
 */
fun newer(before: Theirs?, now: Theirs, direct: Boolean): Theirs? = when {
    before == null -> now
    now.stamp < before.stamp || now.stamp == before.stamp && (!direct || now.says(before)) -> null
    // What was found in your copy stays right as long as the passages are the same.
    else -> now.copy(hidden = before.hidden, spots = if (now.highlights == before.highlights) before.spots else null)
}

/** What others may see of yours in a book: not the bookmarks, and nothing that is only for you. */
fun annotations(book: Book, reading: Reading, me: String, name: String) = Theirs(
    me, name, book.key, book.title, book.authors, book.note,
    reading.highlights.filter { !it.onlyMe }.map { Highlight(it.text, it.note, "${it.page}", it.made, it.chapter, it.from, it.to, it.heading) } +
        reading.answers.map { Highlight("", it.text, "", it.made, answers = it.to) },
    maxOf(1, reading.revised)
)

/** What you wrote on an earlier Nook, from somebody who has it, as marks of your own. Words without a place can't be marked. */
fun Theirs.asMine() = Reading(
    marks = highlights.filter { it.answers.isEmpty() && it.chapter >= 0 }.map { Mark(it.made, it.chapter, it.from, it.to, it.text, it.note, it.page.toIntOrNull() ?: 0, it.heading) },
    answers = highlights.filter { it.answers.isNotEmpty() }.map { Answer(it.made, it.answers, it.note) }, revised = stamp
)

/** "14 highlights, 6 with a note". */
fun annotationsText(marked: Int, noted: Int) = when {
    marked == 0 -> "A note about the book"
    noted == 0 -> if (marked == 1) "1 highlight" else "$marked highlights"
    marked == 1 -> "1 highlight, with a note"
    else -> "$marked highlights, $noted with a note"
}

fun List<Highlight>.toJson() = JSONArray().also { all ->
    forEach {
        val one = JSONObject().put("text", it.text).put("note", it.note).put("page", it.page)
        if (it.made != 0L) one.put("made", it.made)
        if (it.chapter >= 0) one.put("chapter", it.chapter).put("from", it.from).put("to", it.to)
        if (it.heading.isNotEmpty()) one.put("heading", it.heading)
        if (it.answers.isNotEmpty()) one.put("answers", it.answers)
        all.put(one)
    }
}

fun highlightsOf(list: JSONArray?): List<Highlight> = if (list == null) emptyList() else (0 until list.length()).map { list.getJSONObject(it) }.map {
    Highlight(
        it.getString("text"), it.optString("note"), it.optString("page"), it.optLong("made"), it.optInt("chapter", -1), it.optInt("from"), it.optInt("to"),
        it.optString("heading"), it.optString("answers")
    )
}

fun List<Spot>.toText() = joinToString(";") { "${it.chapter},${it.from},${it.to},${it.page}" }

fun spotsOf(text: String): List<Spot> = if (text.isEmpty()) emptyList() else text.split(';').map { one ->
    one.split(',').map { it.toInt() }.let { Spot(it[0], it[1], it[2], it[3]) }
}
