package dev.personal.nooklauncher.wikipedia

/** Writes a formula in one line of text, with raised and lowered letters: "x = (−b ± √(b² − 4ac)) / 2a". No Android here. */
object Formula {
    fun write(math: PageReader.Node): String = Regex(" {2,}").replace(row(math), " ").trim()

    private fun parts(node: PageReader.Node) = node.children.filterIsInstance<PageReader.Node>()

    private fun row(node: PageReader.Node): String {
        val out = StringBuilder()
        for (child in parts(node)) {
            // A sign at the beginning or after another one belongs to what follows it.
            val sign = child.tag == "mo" && child.text() in SIGNS && out.isNotBlank() && out.trimEnd().last() !in "(=,"
            if (sign) out.append(' ')
            out.append(one(child))
            if (sign) out.append(' ')
        }
        return out.toString()
    }

    private fun one(node: PageReader.Node): String {
        val inside = parts(node)
        fun part(i: Int) = inside.getOrNull(i)?.let { one(it) }.orEmpty().trim()
        return when (node.tag) {
            "mi" -> PageReader.escape(node.text()).let { if (it.length == 1 && it[0].isLetter()) "<i>$it</i>" else it }
            "mn", "mo" -> PageReader.escape(node.text())
            "mtext" -> " " + PageReader.escape(node.text()) + " "
            "mspace" -> " "
            "msup" -> part(0) + "<sup>${part(1)}</sup>"
            "msub" -> part(0) + "<sub>${part(1)}</sub>"
            "msubsup", "munderover" -> part(0) + "<sub>${part(1)}</sub><sup>${part(2)}</sup>"
            "munder" -> part(0) + "<sub>${part(1)}</sub>"
            // Mostly an arrow or a line over a letter.
            "mover" -> part(0) + part(1)
            "mfrac" -> bracketed(part(0)) + "/" + bracketed(part(1))
            "msqrt" -> "√" + bracketed(row(node).trim())
            "mroot" -> "<sup>${part(1)}</sup>√" + bracketed(part(0))
            "mtr" -> inside.joinToString(" ") { one(it).trim() }
            "mtable" -> inside.joinToString("; ") { one(it) }
            else -> row(node)
        }
    }

    /** Brackets around anything longer than one number or letter. */
    private fun bracketed(text: String): String {
        val plain = Regex("<[^>]*>|&\\w+;").replace(text, "")
        return if (plain.length > 1 && plain.any { !it.isDigit() }) "($text)" else text
    }

    private val SIGNS = setOf("=", "+", "−", "-", "±", "∓", "×", "<", ">", "≤", "≥", "≠", "≈", "≡", "→", "∈", "⋅")
}
