package dev.personal.nooklauncher.reader

/** How a stretch of text looks. [size] is times the reader's own size, [grey] from 0 for black to 255. */
data class Look(
    val italic: Boolean = false, val bold: Boolean = false, val size: Float = 1f, val family: String? = null, val grey: Int = 0,
    /** Drawn in capitals; the text itself stays as it is. */
    val upper: Boolean = false,
    /** 1 above the line, -1 below it. */
    val raise: Int = 0,
    val spacing: Float = 0f, val underlined: Boolean = false
)

enum class Kind { TEXT, HEADING, CENTRED, PICTURE }

/** [DEFAULT] leaves it to the reader's setting for the right edge. */
enum class Align { DEFAULT, EVEN, LEFT, CENTRE, RIGHT }

/** A line drawn above a block. */
enum class Rule { NONE, SHORT, FULL }

/** One paragraph, heading or picture, up to the start of the next. Sizes are in em of the reader's own font size. */
class Block(
    val start: Int, val kind: Kind, val align: Align = Align.DEFAULT, val indent: Float = 0f, val above: Float = 0f, val left: Float = 0f, val right: Float = 0f,
    /** The height of a line, in em; 0 is the reader's own. */
    val lines: Float = 0f, val newPage: Boolean = false, val rule: Rule = Rule.NONE,
    /** For a row of a table: where each column after the first begins. A [Chapter.TAB] in the text goes to the next one. */
    val stops: List<Float> = emptyList(),
    /** Begins after a line break and not as a paragraph of its own. */
    val goesOn: Boolean = false
)

class Picture(val file: String, val width: Int, val height: Int)

/** [to] is the name of a file in the book with perhaps "#" and a place in it, or an address on the web. */
class Link(val start: Int, val end: Int, val to: String)

/**
 * One file of a book as plain text. The text is the same whichever way it is drawn, so a place in it stays right when
 * you switch between plain and the book's own style. A picture is one [PICTURE_MARK] in the text.
 */
class Chapter(
    val text: String, val blocks: List<Block>, val looks: List<Look>, private val look: ByteArray, val pictures: Map<Int, Picture>, val links: List<Link>,
    /** Places other files can point at, by name. */
    val anchors: Map<String, Int>
) {
    fun look(at: Int) = look[at].toInt()

    fun end(block: Int) = if (block + 1 < blocks.size) blocks[block + 1].start else text.length

    /** The block a place is in. */
    fun blockAt(place: Int): Int {
        var low = 0
        var high = blocks.size - 1
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (blocks[middle].start <= place) low = middle else high = middle - 1
        }
        return low
    }

    fun linkAt(place: Int) = links.firstOrNull { place >= it.start && place < it.end }

    /** The word at a place, without the punctuation around it. Empty when there is none. */
    fun wordAt(place: Int): IntRange {
        if (place !in text.indices || !isLetter(place)) return IntRange.EMPTY
        var from = place
        while (from > 0 && isLetter(from - 1)) from--
        var to = place
        while (to < text.length - 1 && isLetter(to + 1)) to++
        // The next block may begin without a space in between.
        val block = blockAt(place)
        return maxOf(from, blocks[block].start)..minOf(to, end(block) - 1)
    }

    /** Hyphens and apostrophes count when there are letters on both sides. */
    private fun isLetter(at: Int): Boolean {
        val c = text[at]
        return c.isLetterOrDigit() || (c == '-' || c == '’' || c == '\'') && at > 0 && at < text.length - 1 && text[at - 1].isLetterOrDigit() && text[at + 1].isLetterOrDigit()
    }

    /** What stands between two places, with a new line between paragraphs. */
    fun passage(from: Int, to: Int): String {
        val out = StringBuilder()
        var at = from
        while (at < to) {
            val end = minOf(to, end(blockAt(at)))
            if (out.isNotEmpty()) out.append('\n')
            out.append(text, at, end)
            at = end
        }
        return out.toString().replace(PICTURE_MARK.toString(), "").replace(TAB, ' ').trim()
    }

    companion object {
        const val PICTURE_MARK = '\uFFFC'
        const val TAB = '\t'
    }
}
