package dev.personal.nooklauncher.books

import java.util.Locale

enum class Filter(val label: String) { READING("Reading"), UNREAD("Unread"), FINISHED("Finished"), ALL("All") }

/** [NUMBER], the order within a series, comes last: settings store the position in this list. */
enum class Sort(val label: String) {
    RECENT("Recent"), TITLE("Title"), AUTHOR("Author"), NUMBER("Number");

    companion object {
        /** Those that make sense for the whole library. */
        val WHOLE = listOf(RECENT, TITLE, AUTHOR)
    }
}

/** One book as shown on screen: file details, the reader's progress, and what you added yourself. */
data class Book(
    val path: String,
    val key: String,
    val title: String,
    val authors: String,
    val authorSort: String,
    val series: String?,
    /** Publisher and year. */
    val details: String,
    val language: String,
    val description: String,
    /** The cover picture inside the EPUB. */
    val cover: String?,
    val size: Long,
    val subjects: String,
    val added: Long,
    val opened: Long,
    val page: Int,
    val pages: Int,
    /** Your own mark; null means "decide from the page number". */
    val finishedMark: Boolean?,
    val note: String,
    /** The authors one by one; [authors] has the same in one line. */
    val people: List<Person> = emptyList(),
    /** Your shelves and tags, by name. */
    val groups: List<Group> = emptyList(),
    /** The chapter you are in. */
    val heading: String = ""
) {
    val finished get() = finishedMark ?: (pages > 1 && page >= pages)
    val percent get() = if (pages > 0) (page * 100 / pages).coerceIn(0, 100) else null
    val titleSort = foldTitle(title)
    val seriesName get() = series?.let { SERIES_NUMBER.replace(it, "") }?.takeIf { it.isNotBlank() }
    val seriesNumber get() = series?.let { SERIES_NUMBER.find(it) }?.groupValues?.get(1)?.toDoubleOrNull()
    val searchText by lazy {
        (listOf(title, authors, series.orEmpty(), subjects, note) + people.map { it.name } + groups.map { it.name }).joinToString("\n") { fold(it) }
    }

    /** Never shown to others in the book club. */
    val isPrivate get() = groups.any { it.kind == Kind.TAG && it.name.equals("private", true) }

    fun inKind(kind: Kind) = groups.filter { it.kind == kind }.map { it.name }

    /** The A–Z entry of this book in a sorted list; null when that order has no letters. */
    fun letter(sort: Sort) = when (sort) {
        Sort.TITLE -> letterOf(titleSort)
        Sort.AUTHOR -> letterOf(authorSort)
        else -> null
    }

    fun matches(filter: Filter) = when (filter) {
        Filter.ALL -> true
        Filter.FINISHED -> finished
        Filter.READING -> !finished && opened > 0
        Filter.UNREAD -> !finished && opened == 0L
    }

    private companion object {
        val SERIES_NUMBER = Regex(" #([\\d.]+)$")
    }
}

fun List<Book>.arrange(filter: Filter, sort: Sort): List<Book> = filter { it.matches(filter) }.sortedWith(
    when (sort) {
        // Books that were never opened have no "recent", so they follow by the date they were added.
        Sort.RECENT -> compareByDescending<Book> { it.opened }.thenByDescending { it.added }
        Sort.TITLE -> compareBy { it.titleSort }
        Sort.AUTHOR -> compareBy<Book> { it.authorSort }.thenBy { it.titleSort }
        Sort.NUMBER -> compareBy<Book> { it.seriesNumber ?: Double.MAX_VALUE }.thenBy { it.titleSort }
    }
)

/** What a book is known by, whatever its file is called. */
fun bookKey(book: Epub.Info) =
    book.identifier?.takeIf { it.isNotBlank() } ?: "${book.title.orEmpty()}|${book.authors.firstOrNull().orEmpty()}".lowercase(Locale.US)

/** The book being read: the one opened last, unless it is finished. */
fun List<Book>.current(): Book? = filter { it.matches(Filter.READING) }.maxByOrNull { it.opened }

/** Other books you started, then books you haven't opened, newest first. */
fun List<Book>.upNext(startedOnly: Boolean = false): List<Book> {
    val now = current()
    return arrange(Filter.READING, Sort.RECENT).filter { it !== now } + if (startedOnly) emptyList() else arrange(Filter.UNREAD, Sort.RECENT)
}
