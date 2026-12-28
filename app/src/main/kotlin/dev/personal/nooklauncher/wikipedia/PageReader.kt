package dev.personal.nooklauncher.wikipedia

import dev.personal.nooklauncher.reader.Markup
import java.net.URLDecoder

/** A picture of an article: what it is called here, on Wikipedia, and what stands below it. */
class ArticlePicture(val name: String, val file: String, val caption: String)

/** A line of the box at the side of a page. Without a [value] it is a heading, without a [name] a text on its own. */
class Fact(val name: String, val value: String, val picture: String? = null)

/** A heading, and the part of the article it is in. */
class ArticleHeading(val title: String, val depth: Int, val part: Int, val anchor: String)

/** What is left of a page of Wikipedia: simple HTML that our reader understands, in parts of a moderate size. */
class ArticleText(val parts: List<String>, val contents: List<ArticleHeading>, val facts: List<Fact>, val pictures: List<ArticlePicture>)

/**
 * Turns the HTML of a page of Wikipedia into an [ArticleText]. Notes, links for editing, boxes that lead elsewhere and
 * links out of Wikipedia are left out. The box at the side becomes facts. Tables are written by [TableWriter], formulas
 * by [Formula]. No Android here.
 */
class PageReader(private val html: String, private val title: String, private val about: String) {
    /** An element, with what is in it: other ones, and text. */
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
    }

    private class Tree(source: String) : Markup(source) {
        val root = Node("", "")
        private val stack = arrayListOf(root)
        /** How deep in the stack something begins that is left out, or -1. */
        private var out = -1

        init {
            run()
        }

        override fun open(name: String, inside: String, empty: Boolean) {
            val node = Node(name, inside)
            if (out < 0 && isLeftOut(node)) {
                if (!empty && name !in ALONE) {
                    out = stack.size
                    stack.add(node)
                }
                return
            }
            if (out < 0) stack.last().children.add(node)
            if (!empty && name !in ALONE) stack.add(node)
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

        fun settle(node: Node = root): Node {
            for (i in node.children.indices) {
                val child = node.children[i]
                if (child is Letters) node.children[i] = child.text.toString() else if (child is Node) settle(child)
            }
            return node
        }

        private fun isLeftOut(node: Node) = node.tag in OUT_TAGS || node.classes.any { it in OUT } ||
            node.attribute("style")?.replace(" ", "")?.contains("display:none") == true
    }

    private class Section(val title: String, val depth: Int) {
        val html = StringBuilder()
    }

    private val sections = arrayListOf(Section(INTRODUCTION, 0))
    private val out get() = sections[sections.size - 1].html
    private val facts = ArrayList<Fact>()
    private val pictures = ArrayList<ArticlePicture>()
    private val names = HashMap<String, String>()
    /** The first paragraph after a heading or a picture isn't indented. */
    private var first = true

    fun read(): ArticleText {
        blocks(Tree(html).settle())
        val left = ArrayList<Section>()
        var skipped = -1
        for ((i, section) in sections.withIndex()) {
            if (skipped >= 0 && section.depth > skipped) continue
            skipped = -1
            if (i > 0 && section.title.lowercase() in OUT_SECTIONS) skipped = section.depth
            else if (i == 0 || !isEmpty(i)) left.add(section)
        }
        val parts = arrayListOf(StringBuilder("<h1>${escape(title)}</h1>\n" + if (about.isEmpty()) "" else "<p class=\"a\">${escape(about)}</p>\n"))
        lead?.let { parts[0].append(it) }
        val contents = ArrayList<ArticleHeading>()
        left.forEachIndexed { i, section ->
            if (i > 0 && section.depth == 0 && parts.last().length > PART) parts.add(StringBuilder())
            val name = "s$i"
            contents.add(ArticleHeading(section.title, section.depth, parts.size - 1, name))
            if (i > 0) (2 + minOf(2, section.depth)).let { parts.last().append("<h$it id=\"$name\">${escape(section.title)}</h$it>\n") }
            parts.last().append(section.html)
        }
        return ArticleText(parts.map { it.toString() }, contents, facts, pictures)
    }

    /** Neither text of its own nor in the smaller ones below it. */
    private fun isEmpty(at: Int): Boolean {
        if (sections[at].html.isNotBlank()) return false
        return (at + 1 until sections.size).takeWhile { sections[it].depth > sections[at].depth }.all { sections[it].html.isBlank() }
    }

    // ---------- blocks ----------

    /** Text that stands in no paragraph of its own is collected until the next block begins. */
    private fun blocks(node: Node) {
        val loose = StringBuilder()
        fun flush() {
            val text = loose.toString().trim()
            loose.setLength(0)
            if (Regex("<[^>]*>").replace(text, "").isNotBlank()) paragraph(text)
        }
        for (child in node.children) {
            if (child is Node && isBlock(child)) {
                flush()
                block(child)
            } else inline(child, loose)
        }
        flush()
    }

    private fun isBlock(node: Node): Boolean = node.tag in BLOCKS || node.tag == "math" && node.attribute("display") == "block" ||
        node.tag !in CELLS && (isPicture(node) || node.children.any { it is Node && isBlock(it) })

    private fun paragraph(text: String, kind: String? = null) {
        val name = kind ?: if (first) "f" else null
        out.append(if (name == null) "<p>" else "<p class=\"$name\">").append(text).append("</p>\n")
        first = kind != null
    }

    private fun block(node: Node) {
        val classes = node.classes
        when {
            "hatnote" in classes -> if (sections.size > 1) inlineOf(node).let { if (it.isNotEmpty()) paragraph(it, "n") }
            "infobox" in classes -> infobox(node)
            "clade" in classes || "timeline-wrapper" in classes -> paragraph("(A diagram that can’t be shown here.)", "n")
            "tsingle" in classes || "gallerybox" in classes || node.tag == "figure" || isPicture(node) -> figure(node)
            "thumbcaption" in classes || node.tag == "caption" -> inlineOf(node).let { if (it.isNotEmpty()) paragraph(it, "c") }
            "gallery" in classes -> node.children.forEach { if (it is Node) block(it) }
            node.tag == "table" -> if ("wikitable" in classes) {
                out.append(TableWriter(node, ::cellOf).write())
                first = true
            } else blocks(node)
            node.tag.length == 2 && node.tag[0] == 'h' && node.tag[1] in '1'..'6' -> heading(node)
            node.tag == "p" -> if (node.children.any { it is Node && isBlock(it) }) blocks(node) else inlineOf(node).let { if (it.isNotEmpty()) paragraph(it) }
            node.tag == "math" -> {
                paragraph(Formula.write(node), "m")
            }
            node.tag in LISTS -> list(node)
            node.tag == "blockquote" -> {
                out.append("<blockquote>")
                first = true
                blocks(node)
                out.append("</blockquote>\n")
                first = true
            }
            node.tag == "pre" -> out.append("<pre>").append(escape(node.children.joinToString("") { if (it is Node) it.text("\n") else it.toString() })).append("</pre>\n")
            node.tag == "hr" -> Unit
            else -> blocks(node)
        }
    }

    private fun heading(node: Node) {
        val words = node.text()
        if (words.isEmpty()) return
        sections.add(Section(words, maxOf(0, node.tag[1] - '2')))
        first = true
    }

    private fun list(node: Node) {
        out.append("<${node.tag}>")
        for (item in node.children) if (item is Node) {
            if (item.tag !in ITEMS) {
                block(item)
                continue
            }
            // What is below a point, such as another list, follows its text.
            val (below, beside) = item.children.partition { it is Node && isBlock(it) && it.tag != "div" && it.tag != "p" }
            val text = StringBuilder().also { to -> beside.forEach { inline(it, to) } }.toString().trim()
            if (text.isEmpty() && below.isEmpty()) continue
            out.append("<${item.tag}>").append(text)
            below.forEach { block(it as Node) }
            out.append("</${item.tag}>")
        }
        out.append("</${node.tag}>\n")
        first = true
    }

    // ---------- pictures ----------

    /** Small ones, such as flags among the words, say nothing in black and white. */
    private fun isPicture(node: Node) = node.tag == "img" && "mw-file-element" in node.classes &&
        (node.attribute("width")?.toIntOrNull() ?: 0) >= SMALLEST && (node.attribute("height")?.toIntOrNull() ?: 0) >= SMALLEST

    private fun figure(node: Node) {
        val caption = node.find { it.tag == "figcaption" || "thumbcaption" in it.classes || "gallerytext" in it.classes }
        val name = pictureIn(node, caption?.text().orEmpty()) ?: return
        out.append(image(name))
        caption?.let { inlineOf(it) }?.let { if (it.isNotEmpty()) paragraph(it, "c") }
        first = true
    }

    private fun image(name: String) = "<div class=\"i\"><img src=\"$name\"/></div>\n"

    /** The name of the first picture in there. The same one is only kept once. */
    private fun pictureIn(node: Node, caption: String): String? {
        val img = (if (isPicture(node)) node else node.find { isPicture(it) }) ?: return null
        val file = fileOf(node) ?: fileOf(img.attribute("src").orEmpty()) ?: return null
        return names.getOrPut(file) {
            val width = img.attribute("data-file-width")?.toIntOrNull() ?: img.attribute("width")!!.toInt()
            val shape = img.attribute("height")!!.toFloat() / img.attribute("width")!!.toInt()
            // A drawing can be as large as we like; a photograph gets no better than it is.
            var w = if (file.endsWith(".svg", true)) WIDE else minOf(WIDE, maxOf(width, SMALLEST))
            if (w * shape > HIGH) w = maxOf(1, (HIGH / shape).toInt())
            val name = "p${pictures.size}-${w}x${maxOf(1, (w * shape).toInt())}"
            pictures.add(ArticlePicture(name, file, caption))
            name
        }
    }

    private fun fileOf(node: Node) = (if (node.tag == "a") node else node.find { it.tag == "a" && "mw-file-description" in it.classes })
        ?.attribute("href")?.substringAfter("/wiki/File:", "")?.takeIf { it.isNotEmpty() }?.let { decode(it) }

    /** From an address such as ".../thumb/3/3c/Name.jpg/250px-Name.jpg". */
    private fun fileOf(address: String): String? {
        val path = address.substringBefore('?').split('/')
        val thumb = path.indexOf("thumb")
        return (if (thumb >= 0) path.getOrNull(thumb + 3) else path.lastOrNull())?.takeIf { it.isNotEmpty() }?.let { decode(it) }
    }

    // ---------- the box at the side ----------

    /** The first picture of the box, which the article begins with. */
    private var lead: String? = null

    private fun infobox(box: Node) {
        /** One that waits for its caption in the next row. */
        var waiting: Node? = null
        fun add(picture: Node, caption: String) {
            val name = pictureIn(picture, caption) ?: return
            if (lead == null && sections.size == 1) lead = image(name) + if (caption.isEmpty()) "" else "<p class=\"c\">${escape(caption)}</p>\n"
            else facts.add(Fact("", caption, name))
        }
        rows(box) { row ->
            val cells = row.children.filterIsInstance<Node>().filter { it.tag in CELLS }
            val nested = cells.singleOrNull()?.find { it.tag == "table" }
            val texts = cells.map { it.text("\n") }
            val before = waiting
            waiting = null
            when {
                nested != null -> infobox(nested)
                cells.isEmpty() || cells.any { "infobox-above" in it.classes } -> Unit
                cells.size == 1 -> {
                    val picture = cells[0].find { isPicture(it) }
                    val isHeading = cells[0].tag == "th" || "infobox-header" in cells[0].classes
                    if (before != null) add(before, if (isHeading || picture != null) "" else texts[0])
                    when {
                        picture != null -> if (texts[0].isEmpty()) waiting = cells[0] else add(cells[0], texts[0].replace('\n', ' '))
                        texts[0].isEmpty() || before != null && !isHeading -> Unit
                        isHeading -> if (texts[0].lowercase().substringBefore('\n') != title.lowercase()) facts.add(Fact(texts[0].replace('\n', ' '), ""))
                        else -> facts.add(Fact("", texts[0]))
                    }
                }
                else -> {
                    before?.let { add(it, "") }
                    val value = texts.drop(1).filter { it.isNotEmpty() }.joinToString("\n")
                    if (value.isNotEmpty()) facts.add(Fact(texts[0].trimEnd(':').replace('\n', ' '), value))
                }
            }
        }
        waiting?.let { add(it, "") }
        // A heading with nothing below it.
        for (i in facts.indices.reversed()) {
            val next = facts.getOrNull(i + 1)
            if (isHeading(facts[i]) && (next == null || isHeading(next))) facts.removeAt(i)
        }
    }

    private fun isHeading(fact: Fact) = fact.value.isEmpty() && fact.picture == null

    private fun rows(node: Node, each: (Node) -> Unit) {
        for (child in node.children) if (child is Node) if (child.tag == "tr") each(child) else if (child.tag in ROW_GROUPS) rows(child, each)
    }

    // ---------- words ----------

    private fun inlineOf(node: Node): String = StringBuilder().also { to -> node.children.forEach { inline(it, to) } }.toString().replace(SPACES, " ").trim()

    /** On one line, whatever is in it. */
    private fun cellOf(node: Node): String = StringBuilder().also { to -> node.children.forEach { inline(it, to, true) } }.toString().replace(SPACES, " ").trim(' ', ',')

    private fun inline(item: Any, to: StringBuilder, inCell: Boolean = false) {
        if (item is String) {
            to.append(escape(item).replace("\u2060", ""))
            return
        }
        val node = item as? Node ?: return
        if (node.tag == "br" && !inCell) {
            to.append("<br/>")
            return
        }
        if (node.tag in APART) {
            // Several lines in a cell of a table or a point of a list.
            val inside = StringBuilder().also { inside -> node.children.forEach { inline(it, inside, inCell) } }.toString()
            val text = to.trimEnd()
            if (text.isNotEmpty() && text.last() !in ",;:.(>–—-") to.append(", ") else to.append(' ')
            to.append(inside)
            return
        }
        val tag = when {
            node.tag == "math" -> {
                to.append(Formula.write(node))
                return
            }
            node.tag == "a" -> {
                val target = target(node)
                if (target != null) to.append("<a href=\"$SCHEME${escape(target)}\">")
                node.children.forEach { inline(it, to, inCell) }
                if (target != null) to.append("</a>")
                return
            }
            else -> node.tag.takeIf { it in KEPT }
        }
        if (tag != null) to.append("<$tag>")
        node.children.forEach { inline(it, to, inCell) }
        if (tag != null) to.append("</$tag>")
    }

    /** The article a link leads to, or null for anything else. */
    private fun target(a: Node): String? {
        val href = a.attribute("href") ?: return null
        if (!href.startsWith("/wiki/")) return null
        val name = decode(href.removePrefix("/wiki/").substringBefore('#').substringBefore('?')).replace('_', ' ')
        return name.takeIf { it.isNotEmpty() && it.substringBefore(':', "").lowercase() !in SPACES_OF_ITS_OWN }
    }

    companion object {
        /** Goes before the title of an article in a link. */
        const val SCHEME = "wiki:"
        const val INTRODUCTION = "Introduction"
        /** A file of the article ends at the next large heading after this many letters. */
        private const val PART = 24_000
        /** The size of a picture in the reader, where a page is 488 wide with ordinary margins. */
        private const val WIDE = 488
        private const val HIGH = 380
        private const val SMALLEST = 80
        private const val BREAK = '\u0001'
        private val SPACES = Regex("[ \\t\\r\\n]+")

        private val ALONE = setOf("br", "img", "wbr", "hr", "link", "meta", "input", "col", "source", "track")
        private val OUT_TAGS = setOf("style", "script", "link", "meta", "video", "audio", "annotation", "annotation-xml", "input", "noscript")
        private val OUT = setOf(
            "navbox", "navbox-styles", "vertical-navbox", "sidebar", "reflist", "references", "mw-references-wrap", "reference", "mw-editsection", "noprint", "metadata", "ambox",
            "shortdescription", "sistersitebox", "side-box", "portalbox", "portal-bar", "toc", "mw-empty-elt", "mw-cite-backlink", "authority-control", "ext-phonos", "haudio", "listen",
            "geo-inline-hidden", "geo-nondefault", "infobox-navbar", "navbar", "mw-kartographer-container", "sortkey"
        )
        private val OUT_SECTIONS = setOf("references", "external links", "notes", "footnotes", "citations", "sources", "explanatory notes", "notes and references", "references and notes")
        private val LISTS = setOf("ul", "ol", "dl")
        private val ITEMS = setOf("li", "dt", "dd")
        private val CELLS = setOf("td", "th")
        private val ROW_GROUPS = setOf("tbody", "thead", "tfoot")
        private val BLOCKS = setOf(
            "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "dl", "blockquote", "table", "figure", "pre", "hr", "section", "caption", "center", "aside", "tr", "tbody", "thead"
        )
        /** What stands on a line of its own, also inside a cell. */
        private val APART = setOf("br", "li", "div", "p", "tr", "dd", "dt")
        private val KEPT = setOf("i", "b", "em", "strong", "sup", "sub", "code", "cite", "small")
        private val SPACES_OF_ITS_OWN = setOf(
            "file", "image", "help", "category", "special", "wikipedia", "portal", "template", "talk", "user", "module", "draft", "mediawiki", "wp", "timedtext"
        )

        fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

        /** The words of a piece of HTML, on one line. */
        fun plain(html: String) = Tree(html).settle().text()

        private fun decode(name: String) = try {
            URLDecoder.decode(name.replace("+", "%2B"), "UTF-8")
        } catch (e: IllegalArgumentException) {
            name
        }

        private fun tidy(text: String, apart: String) = text.replace("\u2060", "").split(BREAK).map { it.replace(Regex("[\\s\\u00a0]+"), " ").trim() }.filter { it.isNotEmpty() }.joinToString(apart)
    }
}
