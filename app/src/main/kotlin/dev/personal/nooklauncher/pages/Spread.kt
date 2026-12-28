package dev.personal.nooklauncher.pages

/** Things of different [widths] in a row, with the same space between all of them and at both ends. No Android here. */
class Spread(widths: List<Float>, whole: Float) {
    val space = (whole - widths.sum()) / (widths.size + 1)

    /** The middle of each. */
    val middles = widths.indices.map { i -> space * (i + 1) + widths.take(i).sum() + widths[i] / 2 }

    /** Where one ends for the finger and the next begins: halfway between them. */
    private val ends = widths.indices.map { i -> middles[i] + widths[i] / 2 + space / 2 }

    fun at(x: Float) = ends.indexOfFirst { x < it }.let { if (it < 0) ends.size - 1 else it }
}
