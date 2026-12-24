package dev.personal.nooklauncher.reader

/** An element as far as a style sheet cares. */
class Element(val tag: String, val classes: List<String>, val id: String?)

/** A typeface that comes with the book. */
class BookFont(val family: String, val bold: Boolean, val italic: Boolean, val file: String)

/**
 * The style sheets of a book, reduced to what this reader can use. Selectors can name tags, classes, ids and what they
 * are inside of; any other kind is left out. A chapter with styles of its own adds them to those of the book, its [base].
 * No Android here.
 */
class Css(private val base: Css? = null) {
    /** One word of a selector, such as "p.first". */
    private class Part(val tag: String?, val classes: List<String>, val id: String?) {
        fun fits(e: Element) = (tag == null || tag == e.tag) && (id == null || id == e.id) && classes.all { it in e.classes }
    }

    private class Rule(val parts: List<Part>, val direct: List<Boolean>, val weight: Int, val order: Int, val values: Map<String, String>)

    /** By the most telling part of the last word: ".class", "#id", the tag, or "*". */
    private val rules = HashMap<String, MutableList<Rule>>()
    private var count: Int = base?.count ?: 0
    val fonts: ArrayList<BookFont> = ArrayList(base?.fonts ?: emptyList<BookFont>())

    /** [file] turns an address in the sheet into the name of an entry. */
    fun add(sheet: String, file: (String) -> String = { it }) = block(COMMENT.replace(sheet, ""), file)

    private fun block(text: String, file: (String) -> String) {
        var i = 0
        while (true) {
            val open = text.indexOf('{', i)
            if (open < 0) return
            // An @import or @charset before it ends in ";".
            val head = text.substring(i, open).substringAfterLast(';').trim()
            var depth = 1
            var end = open + 1
            while (end < text.length && depth > 0) {
                if (text[end] == '{') depth++ else if (text[end] == '}') depth--
                end++
            }
            val body = text.substring(open + 1, maxOf(open + 1, if (depth == 0) end - 1 else end))
            when {
                head.startsWith("@font-face") -> font(declarations(body), file)
                head.startsWith("@media") -> if ("print" !in head && "amzn" !in head) block(body, file)
                head.startsWith("@") -> Unit
                else -> declarations(body).filterKeys { it in USED }.takeIf { it.isNotEmpty() }?.let { values ->
                    head.split(',').forEach { rule(it.trim(), values) }
                }
            }
            i = end
        }
    }

    private fun font(values: Map<String, String>, file: (String) -> String) {
        val family = values["font-family"]?.let { families(it).firstOrNull() } ?: return
        val source = values["src"]?.let { ADDRESS.find(it) }?.groupValues?.get(1) ?: return
        fonts.add(BookFont(family, isBold(values["font-weight"].orEmpty()), values["font-style"].let { it == "italic" || it == "oblique" }, file(source)))
    }

    private fun rule(selector: String, values: Map<String, String>) {
        val parts = ArrayList<Part>()
        val direct = ArrayList<Boolean>()
        var child = false
        for (word in selector.replace(">", " > ").split(' ', '\n', '\t', '\r').filter { it.isNotEmpty() }) {
            if (word == ">") {
                child = true
                continue
            }
            if (!WORD.matches(word)) return
            val names = NAME.findAll(word).map { it.value }.toList()
            parts.add(
                Part(
                    names.firstOrNull { it[0] != '.' && it[0] != '#' && it != "*" }?.lowercase(),
                    names.filter { it[0] == '.' }.map { it.substring(1) }, names.firstOrNull { it[0] == '#' }?.substring(1)
                )
            )
            direct.add(child)
            child = false
        }
        val last = parts.lastOrNull() ?: return
        val weight = parts.sumOf { (if (it.id != null) 10_000 else 0) + 100 * it.classes.size + if (it.tag != null) 1 else 0 }
        val key = last.id?.let { "#$it" } ?: last.classes.firstOrNull()?.let { ".$it" } ?: last.tag ?: "*"
        rules.getOrPut(key) { ArrayList() }.add(Rule(parts, direct, weight, count++, values))
    }

    /** What the sheets say about the last of [path], in the order in which it applies. */
    fun of(path: List<Element>): List<Map<String, String>> {
        val e = path[path.size - 1]
        val found = ArrayList<Rule>()
        fun look(key: String) {
            base?.rules?.get(key)?.forEach { if (fits(it, path)) found.add(it) }
            rules[key]?.forEach { if (fits(it, path)) found.add(it) }
        }
        look("*")
        look(e.tag)
        e.classes.forEach { look(".$it") }
        e.id?.let { look("#$it") }
        if (found.size > 1) found.sortWith(compareBy<Rule> { it.weight }.thenBy { it.order })
        return found.map { it.values }
    }

    private fun fits(rule: Rule, path: List<Element>): Boolean {
        var at = path.size - 1
        if (!rule.parts.last().fits(path[at])) return false
        for (i in rule.parts.size - 2 downTo 0) {
            at--
            if (!rule.direct[i + 1]) while (at >= 0 && !rule.parts[i].fits(path[at])) at--
            if (at < 0 || !rule.parts[i].fits(path[at])) return false
        }
        return true
    }

    companion object {
        private val COMMENT = Regex("(?s)/\\*.*?\\*/|<!--|-->")
        private val WORD = Regex("(\\*|[\\w-]+)?([.#][\\w-]+)*")
        private val NAME = Regex("[.#]?[\\w-]+|\\*")
        private val ADDRESS = Regex("url\\(\\s*[\"']?([^\"')]+)")
        private val USED = setOf(
            "font-size", "font-style", "font-weight", "font-family", "font-variant", "text-align", "text-indent", "text-transform", "text-decoration", "line-height",
            "letter-spacing", "color", "display", "float", "list-style", "list-style-type", "vertical-align", "page-break-before", "page-break-after",
            "border-top", "border-bottom", "width", "margin-top", "margin-bottom", "margin-left", "margin-right", "padding-top", "padding-bottom", "padding-left", "padding-right"
        )
        private val SIDES = listOf("top", "right", "bottom", "left")

        /** The declarations of a rule or a style attribute. Those that set several sides at once are taken apart. */
        fun declarations(body: String): Map<String, String> {
            val all = LinkedHashMap<String, String>()
            for (one in body.split(';')) {
                val colon = one.indexOf(':')
                if (colon < 0) continue
                val name = one.substring(0, colon).trim().lowercase()
                val value = one.substring(colon + 1).replace("!important", "").trim()
                if (value.isEmpty()) continue
                when (name) {
                    "margin", "padding" -> {
                        val sizes = value.lowercase().split(Regex("\\s+"))
                        // One value is for all sides, two are for top and side, three leave out the left.
                        SIDES.forEachIndexed { i, side -> all["$name-$side"] = sizes.getOrNull(i) ?: sizes.getOrNull(i - 2) ?: sizes[0] }
                    }
                    "border" -> for (side in listOf("top", "bottom")) all["border-$side"] = value.lowercase()
                    "font" -> font(value, all)
                    // The names of fonts and files keep their capitals.
                    "font-family", "src" -> all[name] = value
                    else -> all[name] = value.lowercase()
                }
            }
            return all
        }

        /** "italic bold 1.2em/1.5 Georgia, serif" */
        private fun font(value: String, all: MutableMap<String, String>) {
            val m = Regex("(.*?)(?:^|\\s)([\\d.]+(?:em|%|px|pt|rem))(?:/([\\d.]+\\S*))?\\s+(.+)").matchEntire(value) ?: return
            val (before, size, line, family) = m.destructured
            for (word in before.lowercase().split(' ')) when {
                word == "italic" || word == "oblique" -> all["font-style"] = "italic"
                word == "small-caps" -> all["font-variant"] = word
                isBold(word) -> all["font-weight"] = "bold"
            }
            all["font-size"] = size.lowercase()
            if (line.isNotEmpty()) all["line-height"] = line.lowercase()
            all["font-family"] = family
        }

        fun isBold(weight: String) = weight == "bold" || weight == "bolder" || (weight.toIntOrNull() ?: 0) >= 600

        fun families(value: String) = value.split(',').map { it.trim().trim('"', '\'').lowercase() }.filter { it.isNotEmpty() }

        /** A length in em. [whole] is what 100% stands for, and what a bare number counts. Null when it isn't a length. */
        fun length(value: String?, whole: Float): Float? {
            val m = LENGTH.matchEntire(value ?: return null) ?: return null
            val n = m.groupValues[1].toFloatOrNull() ?: return null
            return when (m.groupValues[2]) {
                "em", "rem" -> n
                "ex" -> n / 2
                "%" -> n / 100 * whole
                "px" -> n / 16
                "pt" -> n / 12
                "in" -> n * 6
                "cm" -> n * 2.36f
                "mm" -> n * 0.236f
                "" -> if (n == 0f) 0f else n * whole
                else -> null
            }
        }

        private val LENGTH = Regex("([+-]?[\\d.]+)\\s*(\\w+|%)?")

        /** How bright a colour is, from 0 for black to 255. Null for one that isn't known. */
        fun brightness(colour: String): Int? {
            NAMED[colour]?.let { return it }
            val rgb = if (colour.startsWith("#") && colour.length == 7) (0..2).map { colour.substring(1 + 2 * it, 3 + 2 * it).toIntOrNull(16) ?: return null }
            else if (colour.startsWith("#") && colour.length == 4) (1..3).map { (colour.substring(it, it + 1).toIntOrNull(16) ?: return null) * 17 }
            else if (colour.startsWith("rgb(")) Regex("\\d+").findAll(colour).map { it.value.toInt() }.toList().takeIf { it.size == 3 } ?: return null
            else return null
            return (rgb[0] * 30 + rgb[1] * 59 + rgb[2] * 11) / 100
        }

        private val NAMED = mapOf("black" to 0, "white" to 255, "gray" to 128, "grey" to 128, "dimgray" to 105, "darkgray" to 169, "silver" to 192, "red" to 76, "blue" to 29, "navy" to 14, "green" to 75, "maroon" to 38)
    }
}
