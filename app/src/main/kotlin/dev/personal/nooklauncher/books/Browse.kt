package dev.personal.nooklauncher.books

import java.text.Normalizer
import java.util.Locale

/** Ways to find books: names to compare and sort by, search, and grouping by author, series, shelf or tag. No Android here. */

private val MARKS = Regex("\\p{M}+")
private val QUOTES = Regex("['’‘`]")
private val OTHER = Regex("[^\\p{L}\\p{N}]+")
private val ARTICLE = Regex("^(the|a|an) ")

/** Small letters without accents or punctuation, so "René" is found by "rene" and "Howl’s" by "howls". */
fun fold(text: String): String {
    // Taking accents apart is slow, and most names have none.
    val plain = if (text.all { it.code < 128 }) text else MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "")
    return OTHER.replace(QUOTES.replace(plain.lowercase(Locale.US), ""), " ").trim()
}

/** What a title is sorted by: "The Thief" is under T for "thief". */
fun foldTitle(title: String) = fold(title).let { ARTICLE.replace(it, "") }

/** The A–Z entry of a folded text. Digits and everything else share "#", which comes first, as they do in the sorting. */
fun letterOf(folded: String): Char = folded.firstOrNull()?.takeIf { it in 'a'..'z' }?.uppercaseChar() ?: '#'

/** One author, as "Neil Gaiman" and as "Gaiman, Neil". */
data class Person(val name: String, val sort: String) {
    /** The same for "J.S. Morin" and "J. S. Morin". */
    val key = fold(name).replace(" ", "")
}

/**
 * The people in a book's author fields. Files write them in many ways: "Vonnegut, Kurt", two names in one field, or a
 * web address among the names. [fileAs] is the sorted form of the first one; many are wrong, so it only counts when it
 * is made of the same words as the name.
 */
fun peopleOf(authors: List<String>, fileAs: String?): List<Person> {
    val names = authors.flatMap { splitNames(it) }.filter { !WEB.matches(it) }
    return names.mapIndexed { i, name ->
        val good = fileAs?.trim()?.takeIf { i == 0 && it.count { c -> c == ',' } == 1 && !it.endsWith(",") && words(it) == words(name) }
        Person(name, good ?: sortName(name))
    }.distinctBy { it.key }
}

private val WEB = Regex("(?i)\\S+\\.(com|net|org)")
private val BRACKETS = Regex("\\s*\\[[^\\]]*\\]")
private val SPACES = Regex("\\s+")
private val SUFFIXES = setOf("jr", "sr", "ii", "iii", "iv", "phd", "md")
private val PARTICLES = setOf("de", "du", "da", "di", "la", "le", "van", "von", "der", "den", "del", "st")

private fun words(name: String) = fold(name).split(' ').sorted()

private fun splitNames(field: String): List<String> = BRACKETS.replace(field, "").split(';').flatMap { part ->
    val parts = part.split(',').map { SPACES.replace(it, " ").trim() }.filter { it.isNotEmpty() }
    when {
        parts.size < 2 -> parts
        parts.size == 2 && fold(parts[1]) in SUFFIXES -> listOf("${parts[0]}, ${parts[1]}")
        parts.size == 2 && surnameFirst(parts[0], parts[1]) -> listOf("${parts[1]} ${parts[0]}")
        else -> parts
    }
}

/** "Vonnegut, Kurt" or "Le Guin, Ursula K.", but not "Melissa Yi, Melissa Yuan-Innes". */
private fun surnameFirst(first: String, second: String) =
    ' ' !in first || ' ' !in second || fold(first).substringBefore(' ') in PARTICLES

private fun sortName(name: String): String {
    val words = name.substringBefore(',').split(' ')
    var from = words.size - 1
    if (from > 1 && fold(words[from]) in SUFFIXES) from--
    while (from > 1 && fold(words[from - 1]) in PARTICLES) from--
    if (from <= 0) return name
    return words.drop(from).joinToString(" ") + ", " + words.take(from).joinToString(" ")
}

/** Your own two ways to group books. A shelf and a tag work the same; they are only listed apart. */
enum class Kind(val label: String, val plural: String) { SHELF("shelf", "shelves"), TAG("tag", "tags") }

data class Group(val kind: Kind, val name: String)

/** Names that differ only in capitals or spaces are the same shelf or tag. */
fun List<Group>.named(kind: Kind, name: String) = firstOrNull { it.kind == kind && it.name.trim().equals(name.trim(), ignoreCase = true) }

/** The part of the library a page shows. */
sealed class Scope {
    abstract val title: String
    abstract fun has(book: Book): Boolean

    /** The sort tabs, best first. */
    open val sorts get() = listOf(Sort.TITLE, Sort.AUTHOR, Sort.RECENT)

    data class ByAuthor(val key: String, override val title: String) : Scope() {
        override fun has(book: Book) = book.people.any { it.key == key }
        override val sorts get() = listOf(Sort.TITLE, Sort.RECENT)
    }

    data class BySeries(val key: String, override val title: String) : Scope() {
        override fun has(book: Book) = book.seriesName?.let { fold(it) } == key
        override val sorts get() = listOf(Sort.NUMBER, Sort.TITLE, Sort.RECENT)
    }

    data class InGroup(val group: Group) : Scope() {
        override val title get() = group.name
        override fun has(book: Book) = group in book.groups
    }

    /** Every word has to be somewhere: in the title, an author, the series, a subject, a shelf or tag, or your note. */
    data class Found(val words: String) : Scope() {
        private val parts = fold(words).split(' ').filter { it.isNotEmpty() }
        override val title get() = "“$words”"
        override fun has(book: Book) = parts.isNotEmpty() && parts.all { it in book.searchText }
    }
}

/** An author, a series, a shelf or a tag in a list, with the number of books. */
data class Facet(val name: String, val sort: String, val count: Int, val detail: String, val scope: Scope) {
    val letter get() = letterOf(sort)
}

fun authorFacets(books: List<Book>): List<Facet> {
    val found = HashMap<String, MutableList<Person>>()
    for (book in books) for (person in book.people) found.getOrPut(person.key) { ArrayList() }.add(person)
    return found.map { (key, same) ->
        // The spelling most of the books use.
        val person = same.groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<Person, Int>> { it.value }.thenBy { it.key.sort }).first().key
        Facet(person.sort, fold(person.sort), same.size, "", Scope.ByAuthor(key, person.name))
    }.sortedBy { it.sort }
}

fun seriesFacets(books: List<Book>): List<Facet> = books.filter { it.seriesName != null }.groupBy { fold(it.seriesName!!) }.map { (key, same) ->
    val name = same.first().seriesName!!
    val authors = same.flatMap { it.people }.distinctBy { it.key }.map { it.name }
    Facet(name, foldTitle(name), same.size, if (authors.size > 3) "${authors[0]} and others" else authors.joinToString(", "), Scope.BySeries(key, name))
}.sortedBy { it.sort }

/** Also those without books: they are yours, and stay until you remove them. */
fun groupFacets(books: List<Book>, groups: List<Group>, kind: Kind): List<Facet> = groups.filter { it.kind == kind }.map { group ->
    Facet(group.name, foldTitle(group.name), books.count { group in it.groups }, "", Scope.InGroup(group))
}.sortedBy { it.sort }

fun booksText(count: Int) = if (count == 1) "1 book" else "$count books"

/** A button that jumps to a part of a sorted list, such as "D–F". [start] is the position of its first item. */
data class LetterGroup(val label: String, val start: Int)

/**
 * Splits a sorted list into at most [most] groups of whole letters, as equal in size as the letters allow.
 * [letters] has the letter of every item.
 */
fun letterGroups(letters: List<Char>, most: Int): List<LetterGroup> {
    val starts = letters.indices.filter { it == 0 || letters[it] != letters[it - 1] }
    val n = starts.size
    if (n == 0 || most < 1) return emptyList()
    val ends = starts + letters.size
    // best[i] is the lowest cost of the first i letters, with one more group in each round. Large groups
    // cost far more than small ones, because they take the most page turns.
    var best = LongArray(n + 1) { if (it == 0) 0 else Long.MAX_VALUE }
    val cuts = ArrayList<IntArray>()
    repeat(minOf(most, n)) {
        val next = LongArray(n + 1) { Long.MAX_VALUE }
        val cut = IntArray(n + 1)
        for (to in 1..n) for (from in 0 until to) {
            if (best[from] == Long.MAX_VALUE) continue
            val size = (ends[to] - ends[from]).toLong()
            val cost = best[from] + size * size * size * size
            if (cost < next[to]) {
                next[to] = cost
                cut[to] = from
            }
        }
        best = next
        cuts.add(cut)
    }
    val groups = ArrayList<LetterGroup>()
    var to = n
    for (cut in cuts.asReversed()) {
        val from = cut[to]
        val first = letters[starts[from]]
        val last = letters[starts[to - 1]]
        groups.add(0, LetterGroup(if (first == last) "$first" else "$first–$last", starts[from]))
        to = from
    }
    return groups
}

/** The letter groups for a list on so many pages; none when turning the pages is just as quick. */
fun letterGroups(letters: List<Char>, pages: Int, most: Int): List<LetterGroup> =
    if (pages < 3) emptyList() else letterGroups(letters, minOf(most, pages)).takeIf { it.size > 1 }.orEmpty()
