package dev.personal.nooklauncher.reader

fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

/** An element of a web page, with what is in it: other ones, and text. */
class Node(val tag: String, private val inside: String) {
    val children = ArrayList<Any>()
    val classes: List<String> = if ("class" in inside) attribute("class")?.split(' ').orEmpty() else emptyList()

    fun attribute(name: String) = Markup.attribute(inside, name)

    fun find(wanted: (Node) -> Boolean): Node? {
        for (child in children) if (child is Node) (if (wanted(child)) child else child.find(wanted))?.let { return it }
        return null
    }

    /** Its text on one line. Lines and points of a list are [apart]. */
    fun text(apart: String = " "): String {
        val out = StringBuilder()
        collect(out, apart)
        return tidy(out.toString(), apart)
    }

    private fun collect(out: StringBuilder, apart: String) {
        for (child in children) {
            if (child is String) out.append(child) else if (child is Node) {
                val breaks = child.tag in APART
                if (breaks) out.append(BREAK)
                child.collect(out, apart)
                if (breaks) out.append(BREAK)
            }
        }
    }

    companion object {
        /** What stands on a line of its own, also inside a cell. */
        val APART = setOf("br", "li", "div", "p", "tr", "dd", "dt")
        private const val BREAK = '\u0001'

        private fun tidy(text: String, apart: String) = text.replace("\u2060", "").split(BREAK).map { it.replace(Regex("[\\s\\u00a0]+"), " ").trim() }.filter { it.isNotEmpty() }.joinToString(apart)
    }
}

/** A web page as a tree of [Node]s, without those that are [isLeftOut] and what is in them. No Android here. */
class Tree(source: String, private val isLeftOut: (Node) -> Boolean) : Markup(source, isWeb = true) {
    val root = Node("", "")
    private val stack = arrayListOf(root)
    /** How deep in the stack something begins that is left out, or -1. */
    private var out = -1

    init {
        run()
        settle(root)
    }

    override fun open(name: String, inside: String, empty: Boolean) {
        endBefore(name)
        val node = Node(name, inside)
        if (out < 0 && isLeftOut(node)) {
            if (!empty && name !in ALONE) {
                out = stack.size
                stack.add(node)
            }
            return
        }
        if (out < 0) stack.last().children.add(node)
        // Some pages are so deep that going through them would take too much memory. From there on it's all one level.
        if (!empty && name !in ALONE && stack.size < DEEPEST) stack.add(node)
    }

    /** HTML lets a paragraph and a point of a list end where the next one begins. */
    private fun endBefore(name: String) {
        if (out >= 0) return
        if (name in ENDS_PARAGRAPH && stack.last().tag == "p") stack.removeAt(stack.size - 1)
        if (name == "li") {
            val at = stack.indexOfLast { it.tag == "li" || it.tag == "ul" || it.tag == "ol" }
            if (at > 0 && stack[at].tag == "li") while (stack.size > at) stack.removeAt(stack.size - 1)
        }
    }

    override fun close(name: String) {
        val at = stack.indexOfLast { it.tag == name }
        if (at < 1) return
        while (stack.size > at) stack.removeAt(stack.size - 1)
        if (stack.size <= out) out = -1
    }

    override fun put(c: Char) {
        if (out >= 0) return
        val children = stack.last().children
        val last = children.lastOrNull()
        if (last is Letters) last.text.append(c) else children.add(Letters().also { it.text.append(c) })
    }

    /** Letter by letter only while reading; [settle] makes texts of them. */
    private class Letters {
        val text = StringBuilder()
    }

    private fun settle(node: Node) {
        for (i in node.children.indices) {
            val child = node.children[i]
            if (child is Letters) node.children[i] = child.text.toString() else if (child is Node) settle(child)
        }
    }

    private companion object {
        val ALONE = setOf("br", "img", "wbr", "hr", "link", "meta", "input", "col", "source", "track")
        val ENDS_PARAGRAPH = setOf("p", "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "li", "blockquote", "table", "article", "section", "footer")
        const val DEEPEST = 200
    }
}
