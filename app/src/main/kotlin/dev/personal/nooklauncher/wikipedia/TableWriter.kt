package dev.personal.nooklauncher.wikipedia

import dev.personal.nooklauncher.reader.Node
import dev.personal.nooklauncher.reader.escape

/**
 * Writes a table for a narrow page. One whose columns are short stays a table, with a place where each column begins;
 * in others each row becomes a block, with the names of the columns in front of what is in them. No Android here.
 */
class TableWriter(private val table: Node, private val inline: (Node) -> String) {
    private class Cell(val html: String, val text: String, val isHead: Boolean, val across: Int)

    private val rows = ArrayList<List<Cell?>>()
    private val out = StringBuilder()

    fun write(): String {
        table.children.filterIsInstance<Node>().firstOrNull { it.tag == "caption" }?.let { caption ->
            inline(caption).let { if (it.isNotEmpty()) out.append("<p class=\"h\">$it</p>\n") }
        }
        read()
        val columns = rows.maxOfOrNull { it.size } ?: return ""
        if (columns > MOST_COLUMNS) return out.append("<p class=\"n\">(A table with $columns columns, too wide to show here.)</p>\n").toString()
        val heads = rows.takeWhile { row -> row.all { it == null || it.isHead } }.let { if (it.size == rows.size) it.take(1) else it }
        val body = rows.drop(heads.size)
        val wide = (0 until columns).map { c -> rows.maxOf { row -> row.getOrNull(c)?.takeIf { it.across == 1 }?.text?.length ?: 0 } }
        if (columns <= FEW_COLUMNS && wide.dropLast(1).sumOf { it + GAP } <= NARROW && wide.last() <= LAST) small(heads, body, wide) else blocks(heads, body, columns)
        return out.append("<p class=\"e\"></p>\n").toString()
    }

    /** Cells that reach over several rows or columns are repeated in each row, and once in the row for its columns. */
    private fun read() {
        val lines = ArrayList<Node>()
        fun look(node: Node) {
            for (child in node.children) if (child is Node) if (child.tag == "tr") lines.add(child) else if (child.tag in listOf("tbody", "thead", "tfoot")) look(child)
        }
        look(table)
        /** For each column, a cell from above and for how many more rows it goes on. */
        val hanging = HashMap<Int, Pair<Cell, Int>>()
        for (line in lines) {
            val row = ArrayList<Cell?>()
            fun above() {
                while (true) {
                    val (cell, left) = hanging[row.size] ?: return
                    if (left <= 1) hanging.remove(row.size) else hanging[row.size] = Pair(cell, left - 1)
                    row.add(cell)
                }
            }
            for (node in line.children) {
                if (node !is Node || node.tag != "td" && node.tag != "th") continue
                above()
                val across = (node.attribute("colspan")?.toIntOrNull() ?: 1).coerceIn(1, MOST_SPAN)
                val down = (node.attribute("rowspan")?.toIntOrNull() ?: 1).coerceIn(1, MOST_SPAN)
                val cell = Cell(inline(node), node.text(", "), node.tag == "th", across)
                repeat(across) { i ->
                    val here = if (i == 0 || cell.isHead) cell else null
                    if (down > 1 && here != null) hanging[row.size] = Pair(here, down - 1)
                    row.add(here)
                }
            }
            above()
            if (row.any { it != null && it.text.isNotEmpty() }) rows.add(row)
        }
    }

    // ---------- as a table ----------

    private fun small(heads: List<List<Cell?>>, body: List<List<Cell?>>, wide: List<Int>) {
        var at = 0f
        val stops = wide.dropLast(1).joinToString(",") { width ->
            at += (width + GAP) * LETTER
            "%.2f".format(java.util.Locale.ROOT, at)
        }
        // A name for several columns or rows of names stands where it begins.
        heads.forEachIndexed { r, row -> line(row.mapIndexed { i, cell -> if (cell == null || i > 0 && cell === row[i - 1] || r > 0 && cell === heads[r - 1].getOrNull(i)) "" else cell.html }, stops, "r b") }
        for (row in body) line(row.map { it?.html.orEmpty() }, stops, "r l")
    }

    private fun line(cells: List<String>, stops: String, kind: String) {
        val filled = cells.dropLastWhile { it.isEmpty() }
        if (filled.isEmpty()) return
        out.append("<div class=\"$kind\"" + (if (stops.isEmpty()) "" else " data-stops=\"$stops\"") + ">").append(filled.joinToString("<tab/>")).append("</div>\n")
    }

    // ---------- as blocks ----------

    private fun blocks(heads: List<List<Cell?>>, body: List<List<Cell?>>, columns: Int) {
        val names = (0 until columns).map { c -> heads.mapNotNull { it.getOrNull(c)?.text }.filter { it.isNotEmpty() }.distinct().joinToString(", ").let { if (it.length > MOST_NAME) it.take(MOST_NAME).trimEnd() + "…" else it } }
        val stop = "%.2f".format(java.util.Locale.ROOT, ((names.maxOfOrNull { minOf(it.length, WIDEST_NAME) } ?: 0) + GAP) * LETTER)
        for (row in body) {
            val filled = row.indices.filter { row[it]?.text?.isNotEmpty() == true }
            if (filled.isEmpty()) continue
            val start = filled[0]
            // A number alone says little, so what follows it joins it.
            val second = filled.getOrNull(1)?.takeIf { row[start]!!.text.length <= SHORT && row[it]!!.text.length <= MOST_NAME }
            out.append("<p class=\"t\">").append(row[start]!!.html).append(if (second == null) "" else " · " + row[second]!!.html).append("</p>\n")
            for (c in filled) if (c != start && c != second) {
                if (names[c].isEmpty()) out.append("<div class=\"r\">").append(row[c]!!.html).append("</div>\n")
                else line(listOf(escape(names[c]), row[c]!!.html), stop, "r")
            }
        }
    }

    private companion object {
        const val MOST_COLUMNS = 14
        const val FEW_COLUMNS = 10
        const val MOST_SPAN = 50
        // In letters: how wide all but the last column may be together, the last one, and the space between two.
        const val NARROW = 40
        const val LAST = 44
        const val GAP = 2
        /** The width of an average letter in a table, in em of the reader's own size. */
        const val LETTER = 0.45f
        const val SHORT = 4
        const val MOST_NAME = 40
        const val WIDEST_NAME = 16
    }
}
