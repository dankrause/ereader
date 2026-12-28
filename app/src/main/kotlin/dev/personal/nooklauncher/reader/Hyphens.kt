package dev.personal.nooklauncher.reader

import android.content.Context

/** Where English words may be broken, by the public TeX patterns. For one thread at a time. */
class Hyphens(lines: Sequence<String>) {
    private val patterns = HashMap<String, ByteArray>()
    private val known = HashMap<String, IntArray>()

    init {
        for (line in lines) {
            val letters = line.filter { !it.isDigit() }
            if (letters.isEmpty()) continue
            val points = ByteArray(letters.length + 1)
            var k = 0
            for (c in line) if (c.isDigit()) points[k] = (c - '0').toByte() else k++
            patterns[letters] = points
        }
    }

    /** At least three letters stay on the line and three go to the next. */
    fun points(word: String): IntArray {
        if (known.size > MOST_KNOWN) known.clear()
        return known.getOrPut(word) {
            val w = "." + word.lowercase() + "."
            val points = ByteArray(w.length + 1)
            for (i in w.indices) for (j in i + 1..minOf(w.length, i + LONGEST)) {
                val hit = patterns[w.substring(i, j)] ?: continue
                for (k in hit.indices) if (hit[k] > points[i + k]) points[i + k] = hit[k]
            }
            (3..word.length - 3).filter { points[it + 1] % 2 == 1 }.toIntArray()
        }
    }

    companion object {
        /** Breaks no words. */
        val NONE = Hyphens(emptySequence())

        /** The patterns that come with the launcher. Not on the main thread. */
        fun load(context: Context) = context.assets.open("reader/hyphens.txt").bufferedReader().useLines { Hyphens(it) }

        private const val LONGEST = 9
        private const val MOST_KNOWN = 3000
    }
}
