package dev.personal.nooklauncher.reader

import dev.personal.nooklauncher.reader.Chapter.Companion.PICTURE_MARK

/**
 * Turns a file of a book into a [Chapter]. The plain look follows the Nook's reader: the book's sizes, indents, margins
 * and lines stay, but the font, the height of a line, the right edge and black are the reader's (a heading may be grey),
 * and there are no small or forced capitals. With [own] those are the book's as well. Anything that would float, overlap
 * or sit in columns becomes ordinary text either way. No Android here.
 */
class ChapterReader(
    private val html: String, private val css: Css, private val own: Boolean,
    /** Turns a link into the name of an entry, keeping what follows a "#". */
    private val file: (String) -> String,
    /** Null for one that can't be shown. */
    private val picture: (String) -> Picture?
) : Markup(html) {
    /** What an element passes on to what is in it. */
    private class Open(val element: Element) {
        var italic = false
        var bold = false
        var size = 1f
        var family: String? = null
        var grey = 0
        var upper = false
        var smallCaps = false
        var raise = 0
        var spacing = 0f
        var underlined = false
        var align = Align.DEFAULT
        var indent = 0f
        var lines = 0f
        var left = 0f
        var right = 0f
        var heading = false
        var hidden = false
        var bullets = true
        var asTyped = false
        /** Code and the like, which keeps its even letters in the plain look too. */
        var typed = false
        var items = 0

        // Only for the element itself.
        var below = 0f
        var lineBelow = false
        var breakAfter = false
        var linkFrom = -1
        var link = ""
        var stops = emptyList<Float>()

        fun inside(element: Element) = Open(element).also {
            it.italic = italic
            it.bold = bold
            it.size = size
            it.family = family
            it.grey = grey
            it.upper = upper
            it.smallCaps = smallCaps
            it.raise = raise
            it.spacing = spacing
            it.underlined = underlined
            it.align = align
            it.indent = indent
            it.lines = lines
            it.left = left
            it.right = right
            it.heading = heading
            it.hidden = hidden
            it.bullets = bullets
            it.asTyped = asTyped
            it.typed = typed
        }
    }

    /** A block as the book has it, before it is known what is ordinary in this chapter. */
    private class Raw(val start: Int, val end: Int, val from: Open, val above: Float, val gap: Boolean, val rule: Rule, val newPage: Boolean, val afterBreak: Boolean) {
        val length get() = end - start
    }

    private val text = StringBuilder(html.length / 2)
    private var look = ByteArray(html.length / 2 + 16)
    private val looks = ArrayList<Look>()
    private val numbers = HashMap<Look, Int>()
    private val raws = ArrayList<Raw>()
    private val stack = ArrayList<Open>()
    private val path = ArrayList<Element>()
    private val pictures = HashMap<Int, Picture>()
    private val links = ArrayList<Link>()
    private val anchors = HashMap<String, Int>()

    /** Where the block that is being read began. */
    private var begin = 0
    private var above = 0f
    private var gap = false
    private var rule = Rule.NONE
    private var newPage = false
    private var afterBreak = false
    /** Goes before the next letter: the bullet of a list, or what keeps two cells of a table apart. */
    private var before = ""

    private var numbered: Open? = null
    private var number = 0
    private var numberSmall = 0

    fun read(): Chapter {
        stack.add(Open(Element("", emptyList(), null)))
        run(html.indexOf("<body").let { if (it < 0) 0 else it })
        block()
        val blocks = finish()
        return Chapter(text.toString(), blocks, looks, look, pictures, links, anchors.mapValues { minOf(it.value, maxOf(0, text.length - 1)) })
    }

    override fun put(c: Char) {
        val top = stack[stack.size - 1]
        if (top.hidden) return
        if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
            if (c == '\n' && top.asTyped && (afterBreak || text.length > begin)) block(afterBreak = true)
            if (text.length > begin && text[text.length - 1] != ' ' && text[text.length - 1] != Chapter.TAB) append(' ', top)
            return
        }
        // Where a word may break is worked out here, and the other two take no space.
        if (c == '\u00ad' || c == '\u200b' || c == '\ufeff') return
        if (before.isNotEmpty() && c != NBSP) {
            val mark = before
            before = ""
            mark.forEach { append(it, top) }
        }
        append(c, top)
    }

    private fun append(c: Char, top: Open) {
        if (text.length == look.size) look = look.copyOf(look.size * 2)
        if (numbered !== top) {
            numbered = top
            number = numberOf(lookOf(top, false))
            numberSmall = if (own && top.smallCaps) numberOf(lookOf(top, true)) else number
        }
        look[text.length] = (if (c.isLowerCase()) numberSmall else number).toByte()
        text.append(c)
    }

    private fun lookOf(o: Open, small: Boolean): Look {
        val lifted = if (o.raise != 0) RAISED else 1f
        if (!own) return Look(o.italic, o.bold, (o.size * lifted).coerceIn(0.6f, 3f), if (o.typed) "monospace" else null, if (o.heading) o.grey else 0, raise = o.raise, underlined = o.underlined)
        val size = (o.size * lifted * if (small) SMALL_CAPS else 1f).coerceIn(0.6f, 3f)
        return Look(o.italic, o.bold, size, o.family, o.grey, o.upper || small, o.raise, o.spacing, o.underlined)
    }

    /** There is room for 127 different looks in a chapter; more than that are drawn as the first. */
    private fun numberOf(look: Look) = numbers[look] ?: if (looks.size > Byte.MAX_VALUE) 0 else looks.size.also {
        looks.add(look)
        numbers[look] = it
    }

    override fun open(name: String, inside: String, empty: Boolean) {
        if (name == "br") return block(afterBreak = true)
        // Not HTML: only the articles we write ourselves have these.
        if (name == "tab") {
            while (text.length > begin && text[text.length - 1] == ' ') text.setLength(text.length - 1)
            return append(Chapter.TAB, stack[stack.size - 1])
        }
        val isBlock = name in BLOCKS
        if (isBlock) block()
        val element = Element(name, attribute(inside, "class")?.split(' ', '\n', '\t')?.filter { it.isNotEmpty() }.orEmpty(), attribute(inside, "id"))
        val at = maxOf(begin, text.length)
        element.id?.let { anchors[it] = at }
        if (name == "a") attribute(inside, "name")?.let { anchors[it] = at }
        when (name) {
            "img", "image" -> return picture(attribute(inside, "src") ?: attribute(inside, "href") ?: return)
            "hr" -> {
                if (rule == Rule.NONE) rule = if (isShort(element, inside)) Rule.SHORT else Rule.FULL
                return
            }
            in ALONE -> return
        }
        val parent = stack[stack.size - 1]
        val o = parent.inside(element)
        path.add(element)
        natural(o)
        val values = LinkedHashMap<String, String>()
        DEFAULTS.of(path).forEach { values.putAll(it) }
        css.of(path).forEach { values.putAll(it) }
        attribute(inside, "style")?.let { values.putAll(Css.declarations(it)) }
        if (values.isNotEmpty()) style(o, parent, values, isBlock)
        if (isBlock && STOPS in inside) o.stops = attribute(inside, STOPS)?.split(',')?.mapNotNull { it.toFloatOrNull() }.orEmpty()
        when (name) {
            "li" -> if (o.bullets && !o.hidden) before = if (stack.lastOrNull { it.element.tag == "ol" || it.element.tag == "ul" }?.element?.tag == "ol") "${++parent.items}. " else "• "
            "td", "th" -> if (text.length > begin) before = "· "
            "a" -> attribute(inside, "href")?.let {
                o.linkFrom = text.length
                o.link = it
            }
        }
        if (empty) {
            path.removeAt(path.size - 1)
            if (isBlock) leave(o)
        } else stack.add(o)
    }

    /** A line across the page is full width unless the book says otherwise. */
    private fun isShort(hr: Element, inside: String): Boolean {
        val values = HashMap<String, String>()
        css.of(path + hr).forEach { values.putAll(it) }
        attribute(inside, "style")?.let { values.putAll(Css.declarations(it)) }
        return Css.length(values["width"] ?: attribute(inside, "width"), WIDTH)?.let { it < WIDTH * 0.7f } == true
    }

    private fun natural(o: Open) {
        when (o.element.tag) {
            "h1", "h2", "h3", "h4", "h5", "h6" -> o.heading = true
            "pre" -> o.asTyped = true
        }
        if (o.element.tag in TYPED) o.typed = true
    }

    override fun close(name: String) {
        // One that was never opened. A missing end tag closes along with what it is in.
        val at = stack.indexOfLast { it.element.tag == name }
        if (at < 1) return
        while (stack.size > at) {
            val o = stack[stack.size - 1]
            if (o.element.tag in BLOCKS) block()
            if (o.linkFrom in 0 until text.length) links.add(Link(o.linkFrom, text.length, link(o.link)))
            stack.removeAt(stack.size - 1)
            path.removeAt(path.size - 1)
            if (o.element.tag in BLOCKS) leave(o)
        }
    }

    private fun leave(o: Open) {
        above = maxOf(above, o.below)
        if (o.lineBelow) rule = Rule.FULL
        if (o.breakAfter) newPage = true
    }

    private fun link(to: String) = if (Regex("^[a-z]{3,}:").containsMatchIn(to)) to else file(to)

    private fun style(o: Open, parent: Open, values: Map<String, String>, isBlock: Boolean) {
        // Every other length counts in the size of the element itself.
        values["font-size"]?.let { value ->
            o.size = when (value) {
                "small", "smaller" -> parent.size * 0.85f
                "x-small", "xx-small" -> 0.7f
                "medium" -> 1f
                "large", "larger" -> parent.size * 1.2f
                "x-large" -> 1.5f
                "xx-large" -> 2f
                else -> Css.length(value, parent.size)?.let {
                    if (value.endsWith("em") && !value.endsWith("rem") || value.endsWith("ex")) it * parent.size else it
                } ?: o.size
            }
        }
        fun length(name: String, whole: Float = WIDTH) = values[name]?.let { value ->
            Css.length(value, whole)?.let { if (value.endsWith("em") && !value.endsWith("rem") || value.endsWith("ex")) it * o.size else it }
        }
        for ((name, value) in values) when (name) {
            "font-style" -> o.italic = value == "italic" || value == "oblique"
            "font-weight" -> o.bold = Css.isBold(value)
            "font-variant" -> o.smallCaps = "small-caps" in value
            "font-family" -> o.family = familyOf(value)
            "text-transform" -> o.upper = value == "uppercase"
            "text-decoration" -> o.underlined = "underline" in value && o.element.tag != "a"
            "letter-spacing" -> o.spacing = (length(name) ?: 0f).coerceIn(0f, 0.5f)
            "color" -> Css.brightness(value)?.let { o.grey = minOf(it, PALEST) }
            "text-align" -> o.align = when (value) {
                "center" -> Align.CENTRE
                "right", "end" -> Align.RIGHT
                "left", "start" -> Align.LEFT
                "justify" -> Align.EVEN
                else -> o.align
            }
            "text-indent" -> length(name)?.let { o.indent = it }
            "line-height" -> o.lines = Css.length(value, 1f)?.coerceIn(1f, 2.5f) ?: 0f
            "display" -> if (value == "none") o.hidden = true
            "list-style", "list-style-type" -> o.bullets = "none" !in value
            "vertical-align" -> o.raise = when (value) {
                "super" -> 1
                "sub" -> -1
                else -> if (o.element.tag == "sup" || o.element.tag == "sub") o.raise else 0
            }
            // A large first letter would hang beside the text. Without that, it is like the others.
            "float" -> if (!isBlock && value != "none") o.size = 1f
        }
        if (!isBlock) return
        // The room around the page is the reader's.
        if (!own && (o.element.tag == "body" || o.element.tag == "html")) return
        length("margin-left")?.let { o.left = parent.left + it }
        length("margin-right")?.let { o.right = parent.right + it }
        length("padding-left")?.let { o.left += it }
        length("padding-right")?.let { o.right += it }
        val top = (length("margin-top") ?: 0f) + (length("padding-top") ?: 0f)
        above = maxOf(above, top)
        val below = listOfNotNull(length("margin-bottom"), length("padding-bottom"))
        if (below.isNotEmpty()) o.below = below.sum()
        fun line(side: String) = values["border-$side"]?.let { "none" !in it && !it.startsWith("0") } == true
        if (line("top")) rule = Rule.FULL
        if (values.containsKey("border-bottom")) o.lineBelow = line("bottom")
        if (values["page-break-before"] == "always") newPage = true
        if (values["page-break-after"] == "always") o.breakAfter = true
    }

    /** One that comes with the book, or one of the two kinds that mean something. Otherwise the reader's own. */
    private fun familyOf(value: String) = Css.families(value).firstNotNullOfOrNull { name ->
        if (css.fonts.any { it.family == name }) name else if (name == "sans-serif" || name == "monospace") name else null
    }

    private fun picture(source: String) {
        val top = stack[stack.size - 1]
        if (top.hidden) return
        val found = picture.invoke(file(source).substringBefore('#')) ?: return
        pictures[text.length] = found
        append(PICTURE_MARK, top)
    }

    /** Ends the block that is being read. */
    private fun block(afterBreak: Boolean = false) {
        val top = stack[stack.size - 1]
        while (text.length > begin && text[text.length - 1] == ' ') text.setLength(text.length - 1)
        if ((begin until text.length).all { text[it] == NBSP || text[it] == ' ' }) {
            // An empty paragraph is how some books leave a space, and so is a break with nothing before it.
            if (text.length > begin || afterBreak) gap = true
            text.setLength(begin)
            // A break right at the end of a paragraph changes nothing.
            this.afterBreak = afterBreak
            return
        }
        raws.add(Raw(begin, text.length, top, above, gap, rule, newPage, this.afterBreak))
        begin = text.length
        above = 0f
        gap = false
        rule = Rule.NONE
        newPage = false
        before = ""
        this.afterBreak = afterBreak
    }

    // ---------- what each block becomes ----------

    private fun finish(): List<Block> {
        // What most of the text has is the ordinary size and distance here.
        fun usual(of: (Raw) -> Float) = raws.filter { !it.from.heading }.groupBy(of).maxByOrNull { (_, all) -> all.sumOf { it.length } }?.key
        val size = usual { it.from.size } ?: 1f
        // Some books make all their text a little smaller or larger, but how large it is, is the reader's setting.
        val by = if (size in 0.6f..1.7f && text.length > ENOUGH) 1 / size else 1f
        if (by != 1f) scale(by)
        val out = ArrayList<Block>()
        for (raw in raws) {
            val kind = kindOf(raw, size)
            if (!own && kind == Kind.TEXT) firstLetter(raw)
            out.add(blockOf(raw, kind, by))
        }
        if (out.isEmpty()) out.add(Block(0, Kind.TEXT))
        return out
    }

    private fun kindOf(raw: Raw, size: Float): Kind {
        val o = raw.from
        if (raw.length == 1 && text[raw.start] == PICTURE_MARK) return Kind.PICTURE
        if (o.heading) return Kind.HEADING
        if (raw.length >= SHORT) return Kind.TEXT
        val letters = (raw.start until raw.end).filter { text[it].isLetterOrDigit() }
        if (letters.isEmpty()) return Kind.CENTRED
        if (o.size / size >= LARGER || letters.all { looks[look[it].toInt()].bold }) return Kind.HEADING
        return if (o.align == Align.CENTRE) Kind.CENTRED else Kind.TEXT
    }

    private fun scale(by: Float) {
        for (i in looks.indices) looks[i] = looks[i].let { it.copy(size = (it.size * by).coerceIn(0.6f, 3f)) }
    }

    private fun blockOf(raw: Raw, kind: Kind, by: Float): Block {
        val o = raw.from
        val align = when {
            kind == Kind.PICTURE -> Align.CENTRE
            own || o.align == Align.CENTRE || o.align == Align.RIGHT -> o.align
            kind == Kind.HEADING -> Align.LEFT
            else -> Align.DEFAULT
        }
        val most = WIDTH / 3
        return Block(
            raw.start, kind, align, if (raw.afterBreak) 0f else (o.indent * by).coerceIn(-3f, most), minOf(raw.above * by, MOST_ABOVE) + if (raw.gap) 1f else 0f,
            (o.left * by).coerceIn(0f, most), (o.right * by).coerceIn(0f, most), if (own) o.lines else 0f, raw.newPage, raw.rule, o.stops, raw.afterBreak
        )
    }

    /** A large first letter is often bold; on its own in plain text that only looks odd. */
    private fun firstLetter(raw: Raw) {
        fun bold(i: Int) = looks[look[i].toInt()].bold
        val end = (raw.start until raw.end).firstOrNull { !bold(it) } ?: return
        if (end - raw.start !in 1..2) return
        for (i in raw.start until end) look[i] = numberOf(looks[look[i].toInt()].copy(bold = false)).toByte()
    }

    private companion object {
        const val STOPS = "data-stops"
        const val NBSP = '\u00a0'
        /** The width of a page in em, for sizes the book gives in percent of it. */
        const val WIDTH = 27f
        const val MOST_ABOVE = 6f
        /** Of the text for people, a grey any paler is hard to read on the panel. */
        const val PALEST = 120
        const val RAISED = 0.7f
        const val SMALL_CAPS = 0.8f
        /** A heading is shorter than this, and this much larger than the text. */
        const val SHORT = 80
        const val LARGER = 1.15f
        /** With less text than this, such as on a title page, there is no telling what is ordinary. */
        const val ENOUGH = 1000
        val TYPED = setOf("code", "pre", "tt", "kbd", "samp")
        val ALONE = setOf("meta", "link", "input", "col", "wbr", "source", "param", "area", "base")
        val BLOCKS = setOf(
            "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "blockquote", "tr", "table", "tbody", "thead", "ul", "ol", "dl", "dt", "dd", "hr", "section", "article",
            "body", "pre", "figure", "figcaption", "aside", "center", "header", "footer", "nav", "main", "caption", "address", "title"
        )

        /** How things look when the book says nothing about them. */
        val DEFAULTS = Css().apply {
            add(
                "i, em, cite, dfn, var, address { font-style: italic } b, strong, th { font-weight: bold } u, ins { text-decoration: underline }" +
                    " h1 { font-size: 2em } h2 { font-size: 1.5em } h3 { font-size: 1.17em } h5 { font-size: 0.83em } h6 { font-size: 0.75em }" +
                    " h1, h2, h3, h4, h5, h6 { font-weight: bold; margin: 1em 0 }" +
                    " p, ul, ol, dl, pre, figure { margin-top: 1em; margin-bottom: 1em } li ul, li ol { margin-top: 0; margin-bottom: 0 }" +
                    " ul, ol { padding-left: 1.5em } dd { margin-left: 2em } blockquote { margin: 1em 2em } center { text-align: center }" +
                    " sup { vertical-align: super } sub { vertical-align: sub } small { font-size: 0.85em } big { font-size: 1.2em }" +
                    " code, pre, tt, kbd, samp { font-family: monospace } title { display: none }"
            )
        }
    }
}
