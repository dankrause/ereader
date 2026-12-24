package dev.personal.nooklauncher.club

import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.Theirs
import dev.personal.nooklauncher.books.annotationsText
import dev.personal.nooklauncher.books.languageName
import dev.personal.nooklauncher.books.ofPerson
import dev.personal.nooklauncher.catalogs.Entry
import dev.personal.nooklauncher.catalogs.Offer
import dev.personal.nooklauncher.system.md5
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** That a member has annotations for a book, without what they say. [note] is the one about the book as a whole. */
class Offered(val key: String, val title: String, val authors: String, val marked: Int, val noted: Int, val stamp: Long, val note: String) {
    val text get() = annotationsText(marked, noted)

    /** For looking it up among the books you have. */
    val entry get() = Entry(title, listOf(authors).filter { it.isNotEmpty() }, ids = listOf(key))
}

/**
 * What a member shows: their books, as they were when last asked, and which of them have annotations. Kept in memory
 * only. [books] and [offered] are null when they don't share those. No Android here.
 */
class Shelf(val version: String, val name: String, val books: List<Entry>?, val offered: List<Offered>?) {
    /** Those you don't have. */
    fun new(owned: (Entry) -> Boolean) = books.orEmpty().filter { !owned(it) }

    fun offeredFor(entry: Entry) = offered?.firstOrNull { it.key in entry.ids }

    companion object {
        private const val ABOUT = 4000
        private const val NOTE = 20_000
        /** Not a real address: [Club] answers for it. */
        const val HOST = "club.invalid"

        /** Changes along with the file, so what was kept from an earlier one is never mistaken for it. */
        fun id(book: Book) = md5("${book.path}|${book.size}|${book.added}").take(16)

        /** What another Nook may know about your books: no paths, reading times, marks or shelves. */
        fun describe(books: List<Book>) = JSONArray().apply {
            for (b in books) put(
                JSONObject().put("id", id(b)).put("key", b.key).put("title", b.title).put("authors", JSONArray(b.people.map { it.name }.ifEmpty { listOf(b.authors) }))
                    .put("series", b.series.orEmpty()).put("details", listOf(b.details, languageName(b.language)).filter { it.isNotEmpty() }.joinToString(" · "))
                    .put("subjects", b.subjects).put("about", b.description.take(ABOUT)).put("size", b.size).put("cover", b.cover != null)
            )
        }

        /** Which books have annotations, so that nobody gets what they didn't ask for. */
        fun offer(sets: List<Theirs>) = JSONArray().apply {
            for (t in sets) if (!t.isEmpty) put(
                JSONObject().put("key", t.key).put("title", t.title).put("authors", t.authors).put("marked", t.marked).put("noted", t.noted)
                    .put("stamp", t.stamp).put("note", t.note.take(NOTE))
            )
        }

        fun read(member: String, answer: JSONObject): Shelf {
            val name = answer.getString("name")
            val offered = answer.objects("annotations")?.map {
                Offered(it.getString("key"), it.optString("title"), it.optString("authors"), it.optInt("marked"), it.optInt("noted"), it.optLong("stamp"), it.optString("note"))
            }
            val byKey = offered.orEmpty().associateBy { it.key }
            return Shelf(answer.getString("version"), name, answer.objects("books")?.map { entry(member, name, it, byKey[it.getString("key")]) }, offered)
        }

        private fun JSONObject.objects(name: String) = optJSONArray(name)?.let { list -> (0 until list.length()).map { list.getJSONObject(it) } }

        private fun inList(o: Offered) = if (o.marked == 0) "a note" else annotationsText(o.marked, 0)

        fun home(member: String) = "http://$HOST/$member/"

        private fun entry(member: String, name: String, book: JSONObject, offered: Offered?): Entry {
            val id = book.getString("id")
            val cover = if (book.optBoolean("cover")) "${home(member)}cover/$id" else null
            val authors = book.getJSONArray("authors").let { list -> (0 until list.length()).map { list.getString(it) } }.filter { it.isNotEmpty() }
            val size = book.getLong("size")
            return Entry(
                book.getString("title"), authors, book.optString("about"), offers = listOf(Offer("${home(member)}file/$id", "", size)), cover = cover, thumbnail = cover,
                series = book.optString("series"), details = book.optString("details"), subjects = book.optString("subjects"), ids = listOf(book.getString("key")),
                inList = "%.1f MB".format(Locale.US, maxOf(0.1, size / 1_000_000.0)) + (offered?.let { " · " + inList(it) } ?: ""),
                note = offered?.note.orEmpty(), noteTitle = ofPerson(name, "note")
            )
        }
    }
}
