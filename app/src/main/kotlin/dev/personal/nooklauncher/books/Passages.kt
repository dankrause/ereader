package dev.personal.nooklauncher.books

/** What one person wrote about a passage. [member] is empty for yourself. [note] may be empty: then it is only marked. */
class Voice(val member: String, val who: String, val made: Long, val note: String, val answers: List<Voice> = emptyList()) {
    val isMine get() = member.isEmpty()
}

/** A passage that you or others marked, once for all who did. [chapter] is -1 when it isn't in your copy of the book. */
class Passage(val chapter: Int, val from: Int, val to: Int, val text: String, val page: Int, val heading: String, val voices: List<Voice>, val mine: Mark?) {
    val noted get() = voices.filter { it.note.isNotEmpty() }
    val isPlaced get() = chapter >= 0

    /** Every note and answer, for comparing what is on the screen with what is known. */
    val state: String get() = "$chapter,$from,$to" + voices.joinToString { v -> "${v.member}:${v.made}:${v.note}" + v.answers.joinToString { "${it.member}:${it.note}" } }
}

/** [ahead] is how many passages of others are left out because you haven't read that far. */
class Passages(val all: List<Passage>, val ahead: Int)

/** Up to here you have read. */
data class Reached(val chapter: Int, val at: Int) {
    fun includes(spot: Spot) = spot.chapter < chapter || spot.chapter == chapter && spot.from < at
}

/** Everything marked in a book, in the order of its text. [me] are the numbers of this Nook and of earlier ones of yours, [reached] null to show all. No Android here. */
fun passages(reading: Reading, theirs: List<Theirs>, me: Set<String>, reached: Reached?): Passages {
    val answers = HashMap<String, ArrayList<Voice>>()
    for (a in reading.answers) answers.getOrPut(a.to) { ArrayList() }.add(Voice("", "You", a.made, a.text))
    for (t in theirs) for (h in t.highlights) if (h.answers.isNotEmpty()) answers.getOrPut(h.answers) { ArrayList() }.add(Voice(t.member, personOf(t.who), h.made, h.note))
    fun below(members: Set<String>, made: Long) = members.flatMap { answers[Theirs.nameOf(it, made)].orEmpty() }.sortedBy { it.made }

    val found = ArrayList<Passage>()
    for (m in reading.highlights) {
        found.add(Passage(m.chapter, m.from, m.to, m.text, m.page, m.heading, listOf(Voice("", "You", m.made, m.note, below(me, m.made))), m))
    }
    var ahead = 0
    for (t in theirs) t.highlights.forEachIndexed { i, h ->
        if (h.answers.isNotEmpty()) return@forEachIndexed
        // Until your copy has been looked through, their own places have to do.
        val spot = t.spots?.getOrNull(i) ?: Spot(h.chapter, h.from, h.to, h.page.toIntOrNull() ?: 0)
        if (reached != null && spot.chapter >= 0 && !reached.includes(spot)) ahead++
        else found.add(Passage(spot.chapter, spot.from, spot.to, h.text, spot.page, h.heading, listOf(Voice(t.member, personOf(t.who), h.made, h.note, below(setOf(t.member), h.made))), null))
    }
    val joined = ArrayList<Passage>()
    // Yours first, so that a shared passage has the ends you gave it.
    for (one in found) {
        val at = joined.indexOfFirst { it.isSameAs(one) }
        if (at < 0) joined.add(one) else joined[at] = joined[at].let { Passage(it.chapter, it.from, it.to, it.text, it.page, it.heading, it.voices + one.voices, it.mine) }
    }
    return Passages(joined.sortedWith(compareBy({ !it.isPlaced }, { it.chapter }, { it.from }, { it.to })), ahead)
}

enum class Topic { MOST, QUESTIONS, ANSWERED }

/** What is worth talking about, up to page [until] or in the whole book. */
fun List<Passage>.toTalkAbout(topic: Topic, until: Int?): List<Passage> {
    val some = if (until == null) this else filter { it.isPlaced && it.page <= until }
    fun words(p: Passage) = p.voices.flatMap { listOf(it) + it.answers }.map { it.note }
    return when (topic) {
        Topic.MOST -> some.filter { it.voices.size > 1 }.sortedByDescending { it.voices.size }
        Topic.QUESTIONS -> some.filter { p -> words(p).any { '?' in it } }
        Topic.ANSWERED -> some.filter { p -> p.voices.any { it.answers.isNotEmpty() } }
    }
}

/** Two people rarely begin and end on the same word, so at least half has to be the same. */
private fun Passage.isSameAs(other: Passage): Boolean {
    // Both of yours, so you meant two.
    if (mine != null && other.mine != null) return false
    if (!isPlaced || !other.isPlaced) return isPlaced == other.isPlaced && text == other.text
    if (chapter != other.chapter) return false
    return 2 * (minOf(to, other.to) - maxOf(from, other.from)) >= maxOf(to - from, other.to - other.from)
}

/** What stands in the margin for each person: the first letter of the name, or two when others begin with it as well. */
fun signs(theirs: List<Theirs>): Map<String, String> {
    val names = theirs.distinctBy { it.member }.associate { it.member to personOf(it.who).filter { c -> c.isLetterOrDigit() }.ifEmpty { "?" } }
    return names.mapValues { (member, name) ->
        val clash = names.any { (other, theirName) -> other != member && theirName.first().equals(name.first(), true) }
        if (clash) name.take(1).uppercase() + name.drop(1).take(1) else name.take(1).uppercase()
    }
}

/** "Kim" for "Kim’s Nook"; other names stay whole. */
fun personOf(name: String) = Regex("(.+)['’]s Nook", RegexOption.IGNORE_CASE).matchEntire(name.trim())?.groupValues?.get(1) ?: name

/** "Kim’s note" or "Nook 12’s note". */
fun ofPerson(name: String, thing: String) = "${personOf(name)}’s $thing"
