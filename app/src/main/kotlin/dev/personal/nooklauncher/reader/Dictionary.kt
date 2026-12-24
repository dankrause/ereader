package dev.personal.nooklauncher.reader

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.text.Normalizer
import java.util.Locale
import java.util.zip.Inflater

/** One meaning of a word. */
class Sense(val meaning: String, val example: String, val similar: String)

/** A word as one kind of word, such as a noun, with its meanings, the most common first. */
class Entry(val word: String, val kind: String, val sound: String, val senses: List<Sense>)

/**
 * The words of Open English WordNet, made by tools/dictionary.py. The file begins with "NLD1", the length of the index
 * and the number of blocks. The index has the first word of each block and its size. A block is compressed text with
 * 100 words, one per line: the word and its entries. Only the block with the word is unpacked. No Android here.
 *
 * [read] gives a part of the file: where it begins, and how many bytes.
 */
class Dictionary(private val read: (Int, Int) -> ByteArray) {
    private val first: Array<String>
    private val starts: IntArray

    init {
        val head = DataInputStream(read(0, HEAD).inputStream())
        head.skipBytes(4)
        val length = head.readInt()
        val count = head.readInt()
        val index = DataInputStream(read(HEAD, length).inputStream())
        starts = IntArray(count + 1)
        starts[0] = HEAD + length
        first = Array(count) { i -> index.readUTF().also { starts[i + 1] = starts[i] + index.readInt() } }
    }

    /** Everything about a word, also when it stands there as a plural or in the past. Empty when it isn't known. */
    fun find(word: String): List<Entry> {
        for (one in guesses(word)) {
            val line = line(one) ?: continue
            val found = entries(line)
            if (found.isNotEmpty()) return found
        }
        return emptyList()
    }

    private fun line(key: String): String? {
        val at = first.binarySearch(key).let { if (it >= 0) it else -it - 2 }
        if (at < 0) return null
        val inflater = Inflater()
        val out = StringBuilder()
        try {
            inflater.setInput(read(starts[at], starts[at + 1] - starts[at]))
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (!inflater.finished()) {
                val n = inflater.inflate(buffer)
                if (n == 0) break
                bytes.write(buffer, 0, n)
            }
            out.append(bytes.toString("UTF-8"))
        } finally {
            inflater.end()
        }
        return out.lineSequence().firstOrNull { it.startsWith(key + ENTRY) }
    }

    private fun entries(line: String, deeper: Boolean = true): List<Entry> {
        val all = ArrayList<Entry>()
        for (group in line.split(ENTRY).drop(1)) {
            val parts = group.split(PART)
            // "went" only says which word it is a form of.
            if (parts[0] == "=") {
                if (deeper) line(fold(parts[2]))?.let { all.addAll(entries(it, false)) }
                continue
            }
            all.add(Entry(parts[2], parts[0], parts[1], parts.drop(3).map { it.split(FIELD).let { (meaning, example, similar) -> Sense(meaning, example, similar) } }))
        }
        return all
    }

    companion object {
        private const val HEAD = 12
        private const val ENTRY = '\u001e'
        private const val PART = '\u001f'
        private const val FIELD = '\u001d'

        private val ENDINGS = listOf(
            "ies" to "y", "ves" to "f", "ves" to "fe", "es" to "", "s" to "", "ied" to "y", "ed" to "", "ed" to "e", "ing" to "", "ing" to "e", "ier" to "y", "iest" to "y",
            "er" to "", "er" to "e", "est" to "", "est" to "e", "ily" to "y", "ly" to "", "n’t" to ""
        ).map { (a, b) -> a.replace('’', '\'') to b }

        /** Small letters without accents, as the words are stored. */
        fun fold(word: String) = Normalizer.normalize(word.lowercase(Locale.US).replace('’', '\''), Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }

        /** The word itself, then what it may be a form of. */
        fun guesses(word: String): List<String> {
            val w = fold(word).trim().removeSuffix("'s").removeSuffix("'")
            val out = arrayListOf(w)
            fun bare(w: String) {
                for ((end, instead) in ENDINGS) if (w.endsWith(end) && w.length - end.length >= 2) {
                    val stem = w.dropLast(end.length) + instead
                    out.add(stem)
                    // "stopped" is from "stop".
                    if (instead.isEmpty() && stem.length > 3 && stem[stem.length - 1] == stem[stem.length - 2]) out.add(stem.dropLast(1))
                }
            }
            bare(w)
            if ('-' in w) {
                out.add(w.replace("-", ""))
                out.add(w.replace('-', ' '))
                out.add(w.substringAfterLast('-'))
                bare(w.substringAfterLast('-'))
            }
            return out.distinct()
        }
    }
}
