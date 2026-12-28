package dev.personal.nooklauncher.reader

/** What a tap does by where it is on a page, and what is written below the text. No Android here. */
object Touch {
    /** The part of the width at each side that turns the page: the edges only, normal, most of it. */
    val SIDES = listOf(0.2f, 0.3f, 0.4f)

    enum class Zone { LEFT, MIDDLE, RIGHT }

    fun side(choice: Int) = SIDES.getOrElse(choice) { SIDES[1] }

    fun zone(x: Float, width: Float, choice: Int): Zone {
        val side = side(choice)
        return if (x < width * side) Zone.LEFT else if (x > width * (1 - side)) Zone.RIGHT else Zone.MIDDLE
    }

    /** How many steps of the light a swipe is worth, up for more. [way] is in dp, down the screen. */
    fun light(way: Float) = (-way / LIGHT_STEP).toInt()

    private const val LIGHT_STEP = 40f
}

object Footer {
    const val CHAPTER = 0
    const val PAGE = 1
    const val NOTHING = 2

    fun left(choice: Int, heading: String) = if (choice == CHAPTER) heading else ""

    /** [clock] is the time and the battery, or empty. */
    fun right(choice: Int, page: Int, pages: Int, clock: String) =
        listOf(clock, if (choice == NOTHING) "" else "Page $page of $pages").filter { it.isNotEmpty() }.joinToString(" · ")

    /** Without anything below it, the text gets the room. */
    fun isEmpty(choice: Int, clock: Boolean) = choice == NOTHING && !clock
}

/** How plain text shows where a paragraph begins. */
enum class Paragraphs {
    BOOK, INDENT, GAP;

    private fun isParagraph(b: Block) = b.kind == Kind.TEXT && b.stops.isEmpty() && b.indent >= 0 && !b.goesOn && b.align in listOf(Align.DEFAULT, Align.EVEN, Align.LEFT)

    private fun follows(ch: Chapter, block: Int) = block > 0 && ch.blocks[block - 1].kind == Kind.TEXT

    /** The usual space between two paragraphs of a chapter. More than that means something, as between two scenes. */
    fun usual(ch: Chapter) = ch.blocks.indices.filter { isParagraph(ch.blocks[it]) && follows(ch, it) }
        .groupBy { ch.blocks[it].above }.maxByOrNull { it.value.size }?.key ?: 0f

    /** The first line of a block, in em. */
    fun indent(ch: Chapter, block: Int): Float {
        val b = ch.blocks[block]
        if (this == BOOK || !isParagraph(b)) return b.indent
        return if (this == INDENT && follows(ch, block)) INDENTED else 0f
    }

    /** The space above a block, in em. */
    fun above(ch: Chapter, block: Int, usual: Float): Float {
        val b = ch.blocks[block]
        if (this == BOOK || !isParagraph(b) || !follows(ch, block)) return b.above
        return maxOf(0f, b.above - usual) + if (this == GAP) BETWEEN else 0f
    }

    private companion object {
        const val INDENTED = 1.5f
        const val BETWEEN = 0.8f
    }
}
