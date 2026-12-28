package dev.personal.nooklauncher.feeds

import dev.personal.nooklauncher.reader.ArticleHeading
import dev.personal.nooklauncher.reader.Node
import dev.personal.nooklauncher.reader.escape

/** A picture of an article: what it is called here, and where it is. */
class WebPicture(val name: String, val address: String)

/** An article in simple HTML that our reader understands, in parts of a moderate size. */
class PageText(val parts: List<String>, val contents: List<ArticleHeading>, val pictures: List<WebPicture>, val words: Int)

/**
 * Writes what [MainText] found as a [PageText]: paragraphs, headings, lists, tables, pictures and links.
 * [base] is the address the links and pictures begin at. No Android here.
 */
class PageWriter(private val base: String, private val title: String, private val below: String, private val highest: Int = HIGH) {
    /** A paragraph or something else that stands on its own. [depth] is that of a heading, or -1. */
    private class Piece(val html: String, val words: Int, val depth: Int = -1, val text: String = "")

    private val pieces = ArrayList<Piece>()
    private val pictures = ArrayList<WebPicture>()
    /** The first paragraph after a heading or a picture isn't indented. */
    private var first = true

    /** [lead] is a picture for an article that has none. */
    fun write(node: Node, lead: String? = null): PageText {
        blocks(node)
        if (pictures.isEmpty() && lead != null) address(lead)?.let { pieces.add(0, Piece(image(it, 0, 0), 0)) }
        val parts = arrayListOf(StringBuilder("<h1>${escape(title)}</h1>\n" + if (below.isEmpty()) "" else "<p class=\"a\">${escape(below)}</p>\n"))
        val contents = arrayListOf(ArticleHeading(title, 0, 0, "s0"))
        parts[0].insert("<h1".length, " id=\"s0\"")
        val left = withoutEmptyHeadings()
        left.forEachIndexed { i, piece ->
            if (parts.last().length > PART && (piece.depth >= 0 || parts.last().length > 2 * PART)) parts.add(StringBuilder())
            if (piece.depth < 0) parts.last().append(piece.html) else {
                contents.add(ArticleHeading(piece.text, piece.depth, parts.size - 1, "s${i + 1}"))
                parts.last().append("<h${piece.depth + 2} id=\"s${i + 1}\">${piece.html}</h${piece.depth + 2}>\n")
            }
        }
        return PageText(parts.map { it.toString() }, contents, pictures, left.sumOf { it.words })
    }

    /** One with nothing below it is what a menu or an advertisement left behind. So is the title, said once more. */
    private fun withoutEmptyHeadings(): List<Piece> {
        val out = ArrayList<Piece>()
        for (piece in pieces.reversed()) {
            val after = out.lastOrNull()
            if (piece.depth >= 0 && (after == null || after.depth in 0..piece.depth || same(piece.text, title))) continue
            out.add(piece)
        }
        out.reverse()
        // The line below the title is often there twice.
        return if (out.isNotEmpty() && out[0].depth < 0 && same(out[0].text, title)) out.drop(1) else out
    }

    private fun same(a: String, b: String) = a.filter { it.isLetterOrDigit() }.equals(b.filter { it.isLetterOrDigit() }, true)

    // ---------- blocks ----------

    private fun blocks(node: Node) {
        val loose = StringBuilder()
        fun flush() {
            paragraph(loose.toString())
            loose.setLength(0)
        }
        for ((i, child) in node.children.withIndex()) {
            if (child is Node && isBlock(child)) {
                flush()
                block(child)
            } else if (child is Node && child.tag == "br" && (node.children.getOrNull(i + 1) as? Node)?.tag == "br") {
                // Two breaks in a row are how old pages begin a paragraph.
                flush()
            } else if (loose.isNotEmpty() || !(child is Node && child.tag == "br")) inline(child, loose)
        }
        flush()
    }

    private fun isBlock(node: Node): Boolean = node.tag in BLOCKS || node.tag == "img" || node.children.any { it is Node && isBlock(it) }

    private fun paragraph(html: String, kind: String? = null) {
        val text = html.replace(SPACES, " ").trim().removeSuffix("<br/>").trim()
        val plain = text.replace(TAGS, " ").replace(SPACES, " ").trim()
        if (plain.none { it.isLetterOrDigit() }) return
        val name = kind ?: if (first) "f" else null
        add(if (name == null) "<p>$text</p>\n" else "<p class=\"$name\">$text</p>\n", plain)
        first = kind != null
    }

    private fun add(html: String, plain: String) = pieces.add(Piece(html, words(plain), text = plain))

    private fun words(text: String) = text.split(' ').count { it.isNotEmpty() }

    private fun block(node: Node) {
        when (node.tag) {
            "h1", "h2", "h3", "h4", "h5", "h6" -> heading(node)
            "ul", "ol", "dl" -> if (node.find { it.tag == "img" || it.tag == "table" || it.tag == "figure" } != null) blocks(node) else {
                val html = list(node)
                val text = node.text()
                if (text.any { it.isLetterOrDigit() }) add(html, text)
                first = true
            }
            "li", "dd", "dt" -> blocks(node)
            "blockquote" -> {
                val from = pieces.size
                first = true
                blocks(node)
                if (pieces.size > from) {
                    pieces[from] = pieces[from].let { Piece("<blockquote>" + it.html, it.words, text = it.text) }
                    pieces[pieces.size - 1] = pieces.last().let { Piece(it.html + "</blockquote>\n", it.words, text = it.text) }
                }
                first = true
            }
            "pre" -> {
                val text = StringBuilder().also { asTyped(node, it) }.toString().trim('\n')
                if (text.isNotBlank()) add("<pre>${escape(text)}</pre>\n", text)
                first = true
            }
            "table" -> table(node)
            "figure" -> figure(node)
            "img", "picture" -> picture(node, "")
            "figcaption" -> paragraph(inlineOf(node), "c")
            "iframe", "video" -> film(node)
            "audio" -> paragraph("(A recording, which is only on the website.)", "n")
            "hr" -> Unit
            else -> blocks(node)
        }
    }

    private fun heading(node: Node) {
        node.find { it.tag == "img" }?.let { picture(it, "") }
        val text = node.text()
        if (text.none { it.isLetterOrDigit() }) return
        // A whole paragraph in large letters is no heading.
        if (text.length > MOST_HEADING) return paragraph(inlineOf(node))
        pieces.add(Piece(escape(text), words(text), (node.tag[1] - '2').coerceIn(0, 2), text))
        first = true
    }

    private fun list(node: Node): String {
        val out = StringBuilder("<${node.tag}>")
        for (item in node.children) if (item is Node) {
            if (item.tag !in ITEMS) {
                if (item.tag in LISTS) out.append(list(item).trimEnd())
                continue
            }
            val text = StringBuilder()
            val below = StringBuilder()
            fun look(node: Node) {
                for (child in node.children) if (child is Node && child.tag in LISTS) below.append(list(child).trimEnd())
                else if (child is Node && child.tag in LINES) {
                    // Several paragraphs in one point stay lines of it.
                    if (text.isNotBlank()) text.append("<br/>")
                    look(child)
                } else inline(child, text)
            }
            look(item)
            val html = text.toString().replace(SPACES, " ").trim()
            if (html.replace(TAGS, "").isBlank() && below.isEmpty()) continue
            out.append("<${item.tag}>").append(html).append(below).append("</${item.tag}>")
        }
        return out.append("</${node.tag}>\n").toString()
    }

    /** Each row becomes a line, with a dot between its cells. Tables that only arrange a page are read through. */
    private fun table(node: Node) {
        val rows = ArrayList<List<Node>>()
        fun look(from: Node) {
            for (child in from.children) if (child is Node) {
                if (child.tag == "tr") rows.add(child.children.filterIsInstance<Node>().filter { it.tag == "td" || it.tag == "th" }) else if (child.tag != "td") look(child)
            }
        }
        look(node)
        val isLayout = rows.all { it.size < 2 } || node.find { it.tag == "table" || it.tag == "p" || it.tag == "img" || it.tag == "h2" } != null
        if (isLayout) return rows.forEach { row -> row.forEach { blocks(it) } }
        node.find { it.tag == "caption" }?.let { paragraph(inlineOf(it), "h") }
        for (row in rows) {
            val cells = row.map { inlineOf(it) }
            val html = cells.filter { it.isNotEmpty() }.joinToString(" · ")
            if (html.isNotEmpty()) add("<div class=\"r ${if (row.all { it.tag == "th" }) "b" else "l"}\">$html</div>\n", html.replace(TAGS, ""))
        }
        first = true
    }

    private fun asTyped(node: Node, to: StringBuilder) {
        for (child in node.children) if (child is String) to.append(child) else if (child is Node) {
            if (child.tag == "br") to.append('\n') else asTyped(child, to)
        }
    }

    // ---------- pictures ----------

    private fun figure(node: Node) {
        val caption = node.find { it.tag == "figcaption" }
        val before = pieces.size
        fun look(from: Node) {
            for (child in from.children) if (child is Node && child !== caption) {
                if (child.tag == "img") picture(child, "") else if (child.tag in listOf("table", "blockquote", "pre", "iframe", "video", "p", "ul")) block(child) else look(child)
            }
        }
        look(node)
        if (caption != null && pieces.size > before) paragraph(inlineOf(caption), "c")
        first = true
    }

    private fun film(node: Node) {
        val address = node.attribute("src").orEmpty() + node.attribute("data-src").orEmpty()
        if (node.tag == "video" || FILMS.any { it in address }) paragraph("(A video, which is only on the website.)", "n")
    }

    /** One of the web page. Icons, faces of authors and pictures that only count visitors are left out. */
    private fun picture(node: Node, caption: String) {
        val img = (if (node.tag == "img") node else node.find { it.tag == "img" }) ?: return
        val width = number(img, "width")
        val height = number(img, "height")
        if (width in 1 until SMALLEST || height in 1 until SMALLEST) return
        if (img.classes.any { SMALL.containsMatchIn(it) }) return
        val address = source(img)?.let { address(it) } ?: return
        if (pictures.size >= MOST || pictures.any { it.address == address }) return
        pieces.add(Piece(image(address, width, height), 0))
        first = true
        // A comic says its best line there.
        val more = img.attribute("title")?.trim().orEmpty()
        if (caption.isEmpty() && words(more) > FEW) paragraph(escape(more), "c")
    }

    private fun number(node: Node, name: String) = node.attribute(name)?.trim()?.removeSuffix("px")?.toIntOrNull() ?: 0

    private fun address(link: String): String? {
        if (link.startsWith("data:") || link.substringBefore('?').endsWith(".svg", true)) return null
        return FeedReader.resolve(base, link)?.takeIf { it.startsWith("http") }
    }

    /** Many pages only name a picture for real once it scrolls into view. */
    private fun source(img: Node): String? {
        for (name in listOf("srcset", "data-srcset", "data-lazy-srcset")) img.attribute(name)?.let { best(it) }?.let { return it }
        return listOf("data-src", "data-lazy-src", "data-original", "src").mapNotNull { img.attribute(it)?.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("data:") }
    }

    /** The smallest one that fills the width of the page, or else the largest. */
    private fun best(set: String): String? {
        val all = Regex("(\\S+)\\s+(\\d+)w").findAll(set).map { it.groupValues[1].trimStart(',') to it.groupValues[2].toInt() }.filter { !it.first.startsWith("data:") }.toList()
        return (all.filter { it.second >= ENOUGH }.minByOrNull { it.second } ?: all.maxByOrNull { it.second })?.first
    }

    /** Its size goes in its name. When the page doesn't say it, it is a guess until the picture is here. */
    private fun image(address: String, width: Int, height: Int): String {
        val known = width > 0 && height > 0
        val (w, h) = if (known) sized(width, height, highest) else sized(WIDE, (WIDE * GUESS).toInt(), highest)
        val name = "p${pictures.size}-${w}x$h"
        pictures.add(WebPicture(name, address))
        return "<div class=\"i\"><img src=\"$name\"/></div>\n"
    }

    // ---------- words ----------

    private fun inlineOf(node: Node): String = StringBuilder().also { to -> node.children.forEach { inline(it, to) } }.toString().replace(SPACES, " ").trim()

    private fun inline(item: Any, to: StringBuilder) {
        if (item is String) {
            to.append(escape(item).replace("\u2060", ""))
            return
        }
        val node = item as? Node ?: return
        when (node.tag) {
            "br" -> to.append("<br/>")
            "img", "iframe", "video", "audio" -> Unit
            "a" -> {
                val target = node.attribute("href")?.takeIf { !it.startsWith("#") }?.let { FeedReader.resolve(base, it) }
                val inside = inlineOf(node)
                val isLink = target != null && inside.replace(TAGS, "").isNotBlank()
                // The spaces around the words belong beside the link.
                if (starts(node)) to.append(' ')
                to.append(if (isLink) "<a href=\"${escape(target)}\">$inside</a>" else inside)
                if (ends(node)) to.append(' ')
            }
            else -> {
                if (node.tag in LINES && to.isNotBlank()) to.append(' ')
                val tag = node.tag.takeIf { it in KEPT }
                if (tag != null) to.append("<$tag>")
                node.children.forEach { inline(it, to) }
                if (tag != null) to.append("</$tag>")
                if (node.tag in LINES) to.append(' ')
            }
        }
    }

    private fun starts(node: Node) = (node.children.firstOrNull() as? String)?.firstOrNull()?.isWhitespace() == true

    private fun ends(node: Node) = (node.children.lastOrNull() as? String)?.lastOrNull()?.isWhitespace() == true

    companion object {
        /** A file of the article ends at the next heading after this many letters, or a while later without one. */
        private const val PART = 24_000
        /** The size of a picture in the reader, where a page is 488 wide with ordinary margins. */
        private const val WIDE = 488
        const val HIGH = 380
        /** For one below which there is still something to choose. */
        const val LOWER = 260
        /** For one that is all there is. */
        const val PAGE = 560

        /** How large a picture of this size is in the reader. */
        fun sized(width: Int, height: Int, highest: Int): Pair<Int, Int> {
            val scale = minOf(1f, WIDE.toFloat() / width, highest.toFloat() / height)
            return Pair(maxOf(1, (width * scale).toInt()), maxOf(1, (height * scale).toInt()))
        }

        private const val GUESS = 0.66f
        private const val SMALLEST = 80
        private const val MOST = 40
        /** The screen is 1072 wide. */
        private const val ENOUGH = 900
        private const val FEW = 4
        private const val MOST_HEADING = 200
        private val SPACES = Regex("[ \\t\\r\\n\\u00a0]+")
        private val TAGS = Regex("<[^>]*>")
        private val SMALL = Regex("avatar|emoji|icon|logo|gravatar|wp-smiley|tracking|pixel", RegexOption.IGNORE_CASE)
        private val FILMS = listOf("youtube", "youtu.be", "vimeo", "dailymotion", "video")
        private val LISTS = setOf("ul", "ol", "dl")
        private val ITEMS = setOf("li", "dt", "dd")
        private val LINES = setOf("p", "div", "section", "li", "dt", "dd", "tr", "td", "h2", "h3", "h4", "h5", "h6")
        private val KEPT = setOf("i", "b", "em", "strong", "sup", "sub", "code", "cite", "small")
        private val BLOCKS = setOf(
            "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "dl", "li", "dt", "dd", "blockquote", "table", "figure", "figcaption", "pre", "hr", "section", "article", "main", "header",
            "footer", "aside", "center", "picture", "iframe", "video", "audio", "address", "details", "summary", "tr", "td", "th", "tbody", "thead"
        )
    }
}
