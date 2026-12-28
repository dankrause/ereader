package dev.personal.nooklauncher.pages

/**
 * The places in a bar with a round button of this [radius] in the middle and as many icons on each side, [count] things in all.
 * From the end of the bar to the edge of the button, the middles of the icons are the same [step] apart. No Android here.
 */
class Spread(private val count: Int, radius: Float, whole: Float) {
    private val side = count / 2
    val step = (whole / 2 - radius) / (side + 1)

    /** The middle of each. */
    val middles = (0 until count).map { i -> if (i < side) step * (i + 1) else if (i == side) whole / 2 else whole - step * (count - i) }

    /** Where one ends for the finger and the next begins: halfway between them, and halfway to the edge of the button. */
    private val ends = (0 until count).map { i -> middles[i] + if (i == side) radius + step / 2 else step / 2 }

    fun at(x: Float) = ends.indexOfFirst { x < it }.let { if (it < 0) count - 1 else it }
}
