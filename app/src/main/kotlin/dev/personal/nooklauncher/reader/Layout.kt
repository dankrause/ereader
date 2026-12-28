package dev.personal.nooklauncher.reader

import dev.personal.nooklauncher.reader.Chapter.Companion.PICTURE_MARK
import dev.personal.nooklauncher.reader.Chapter.Companion.TAB

/** Knows how wide letters are. The layout asks it instead of Android, so that it can be tested on a computer. */
interface Ruler {
    /** The first [count] of [chars], drawn in a look of the chapter with this number. */
    fun width(chars: CharArray, count: Int, chapter: Chapter, look: Int): Float
}

/** The room for the text in pixels, and the reader's text settings. [em] is the size of the font, [line] the height of a line. */
data class Shape(val width: Float, val height: Float, val em: Float, val line: Float, val even: Boolean, val paragraphs: Paragraphs = Paragraphs.BOOK)

/** What is on one page, from [start] up to [end] in the text of the chapter. Doesn't change once it is made. */
class Page(val start: Int) {
    var end = start
        internal set

    /** A word or a part of one, or a picture in a line of text. [y] is the line the letters stand on. */
    class Piece(val from: Int, val to: Int, val look: Int, val width: Float, val hyphen: Boolean) {
        var x = 0f
            internal set
        var y = 0f
            internal set
        internal var spaceBefore = 0f
    }

    class Line(val top: Float, val height: Float, val pieces: List<Piece>) {
        val from get() = pieces.first().from
        val to get() = pieces.last().to
        val bottom get() = top + height
    }

    class Image(val at: Int, val file: String, val x: Float, val y: Float, val width: Float, val height: Float)

    /** A line across, as between two scenes. */
    class Stroke(val x: Float, val y: Float, val width: Float)

    val lines = ArrayList<Line>()
    val images = ArrayList<Image>()
    val strokes = ArrayList<Stroke>()
}

/** Breaks a chapter into lines and pages. For one thread. No Android here. */
class Layout(private val ruler: Ruler, private val shape: Shape, private val hyphens: Hyphens) {
    // A small array to measure from: Android 4.4 copies the whole text for each call that gets a String.
    private var chars = CharArray(200)

    private fun width(ch: Chapter, from: Int, to: Int, look: Int): Float {
        if (to - from > chars.size) chars = CharArray(2 * (to - from))
        ch.text.toCharArray(chars, 0, from, to)
        return ruler.width(chars, to - from, ch, look)
    }

    private fun width(ch: Chapter, c: Char, look: Int): Float {
        chars[0] = c
        return ruler.width(chars, 1, ch, look)
    }

    private var usualOf: Chapter? = null
    private var usual = 0f

    private fun above(ch: Chapter, block: Int): Float {
        if (usualOf !== ch) usual = shape.paragraphs.usual(ch)
        usualOf = ch
        return shape.paragraphs.above(ch, block, usual)
    }

    private var spaceOf: Chapter? = null
    private val spaces = HashMap<Int, Float>()

    private fun space(ch: Chapter, look: Int): Float {
        if (spaceOf !== ch) spaces.clear()
        spaceOf = ch
        return spaces.getOrPut(look) { width(ch, ' ', look) }
    }

    /** The page that begins at a place, which has to be the start of a line. */
    fun page(ch: Chapter, start: Int) = fill(ch, start, shape.height, ch.text.length)

    /** With more [height] than a page and an end at [until], this also serves to find out where lines begin. */
    private fun fill(ch: Chapter, start: Int, height: Float, until: Int): Page {
        val page = Page(start)
        var y = 0f
        var at = start
        var block = ch.blockAt(start)
        // A heading at the bottom of a page moves on with what it belongs to.
        var headings = -1
        var linesBefore = 0
        var imagesBefore = 0
        fun full(at: Int): Page {
            page.end = at
            if (headings > start) {
                page.end = headings
                while (page.lines.size > linesBefore) page.lines.removeAt(page.lines.size - 1)
                while (page.images.size > imagesBefore) page.images.removeAt(page.images.size - 1)
            }
            return page
        }
        while (block < ch.blocks.size && at < until) {
            val b = ch.blocks[block]
            val end = ch.end(block)
            val isStart = at == b.start
            if (isStart && b.newPage && at > start) {
                page.end = at
                return page
            }
            if (isStart && b.kind == Kind.HEADING) {
                if (headings < 0) {
                    headings = at
                    linesBefore = page.lines.size
                    imagesBefore = page.images.size
                }
            } else if (b.kind != Kind.HEADING && !isStart) headings = -1
            val left = b.left * shape.em
            val width = maxOf(shape.width - left - b.right * shape.em, shape.width / 3)
            if (isStart) {
                var above = above(ch, block) * shape.em
                if (b.rule != Rule.NONE) above = maxOf(above, if (b.stops.isEmpty()) shape.line else shape.line * ROWS)
                // At the top of a page the space would only look like a mistake, except where a chapter or a forced page begins.
                if (y > 0 || (at == 0 || b.newPage) && b.kind != Kind.PICTURE || b.rule != Rule.NONE && at > start) {
                    if (b.rule != Rule.NONE && y + above < height) {
                        val long = if (b.rule == Rule.SHORT) width / 4 else width
                        page.strokes.add(Page.Stroke(left + (width - long) / 2, y + above / 2, long))
                    }
                    y += above
                }
            }
            if (b.kind == Kind.PICTURE) {
                val picture = ch.pictures.getValue(b.start)
                // As large as the book has it, but never wider or higher than the page.
                val scale = minOf(PICTURE_SCALE, width / picture.width, shape.height / picture.height)
                val h = picture.height * scale
                if (y + h > height + 1 && at > start) return full(at)
                val w = picture.width * scale
                page.images.add(Page.Image(b.start, picture.file, left + (width - w) / 2, y, w, h))
                y += h
                at = end
            } else {
                var first = isStart
                while (at < end && at < until) {
                    val next = line(ch, at, end, width, if (first) shape.paragraphs.indent(ch, block) * shape.em else column(ch, b, at), b)
                    val h = lineHeight(ch, b)
                    if (y + h > height && at > start) return full(at)
                    place(ch, page, b, left, y, h)
                    y += h
                    at = next
                    first = false
                }
            }
            if (b.kind != Kind.HEADING) headings = -1
            block++
        }
        page.end = at
        return page
    }

    // ---------- one line ----------

    private val pieces = ArrayList<Page.Piece>()
    private var room = 0f
    private var used = 0f
    private var indent = 0f
    private var isFull = false

    private fun lineHeight(ch: Chapter, b: Block): Float {
        var most = 0f
        for (piece in pieces) {
            val look = ch.looks[piece.look]
            if (look.raise == 0 && look.size > most) most = look.size
        }
        if (most == 0f) most = 1f
        return if (b.lines > 0f) b.lines * most * shape.em else shape.line * if (most > 1f) 1 + (most - 1) * 0.85f else most
    }

    /** Where the column of a table begins that a place is in, so that its next line stays below it. */
    private fun column(ch: Chapter, b: Block, at: Int): Float {
        if (b.stops.isEmpty()) return 0f
        val tabs = (b.start until at).count { ch.text[it] == TAB }
        return if (tabs == 0) 0f else b.stops[minOf(tabs, b.stops.size) - 1] * shape.em
    }

    private fun breaksAfter(c: Char) = c == '—' || c == '–' || c == '-' || c == '/'

    /** Fills [pieces] with the words for one line, and returns where the next one begins. */
    private fun line(ch: Chapter, from: Int, end: Int, width: Float, indent: Float, b: Block): Int {
        val t = ch.text
        pieces.clear()
        room = width
        this.indent = indent
        isFull = false
        var x = indent
        var at = from
        while (at < end) {
            var s = at
            while (s < end && (t[s] == ' ' || t[s] == TAB)) s++
            if (s >= end) {
                at = end
                break
            }
            val look = ch.look(s)
            var e = s + 1
            if (t[s] != PICTURE_MARK) {
                while (e < end && t[e] != ' ' && t[e] != TAB && t[e] != PICTURE_MARK && ch.look(e) == look && !(e - s > 1 && breaksAfter(t[e - 1]) && t[e].isLetterOrDigit())) e++
            }
            var space = if (s > at && pieces.isNotEmpty()) space(ch, look) else 0f
            // A column that is wider than expected pushes the next one on.
            if (s > at && b.stops.isNotEmpty() && t[s - 1] == TAB) space = maxOf(space, column(ch, b, s) - x)
            val wide = if (t[s] == PICTURE_MARK) inLine(ch, s) else width(ch, s, e, look)
            if (x + space + wide > width) {
                val broken = if (b.kind == Kind.HEADING || b.align == Align.CENTRE) null else hyphenate(ch, s, e, look, width - x - space, space(ch, look) * LOOSE)
                if (broken != null) {
                    broken.spaceBefore = space
                    pieces.add(broken)
                    used = x + space + broken.width
                    isFull = true
                    return broken.to
                }
                if (pieces.isEmpty()) return tooWide(ch, s, e, look, width - x)
                isFull = true
                return unlessInside(ch, s, at)
            }
            pieces.add(Page.Piece(s, e, look, wide, false).apply { spaceBefore = space })
            x += space + wide
            at = e
        }
        used = x
        // The spaces between two blocks belong to the first.
        return at
    }

    /** The line ends before [next]. When that is in the middle of a word of several looks, the whole word moves on. */
    private fun unlessInside(ch: Chapter, next: Int, last: Int): Int {
        var begin = next
        if (next == last && !breaksAfter(ch.text[next - 1])) {
            var k = pieces.size - 1
            while (k > 0 && pieces[k].spaceBefore == 0f && !breaksAfter(ch.text[pieces[k].from - 1])) k--
            if (k > 0) {
                begin = pieces[k].from
                while (pieces.size > k) pieces.removeAt(pieces.size - 1)
            }
        }
        used = indent + pieces.sumOf { (it.width + it.spaceBefore).toDouble() }.toFloat()
        return begin
    }

    /** As much of a word as fits in [room], when leaving it out would make the line loose. */
    private fun hyphenate(ch: Chapter, from: Int, to: Int, look: Int, room: Float, loose: Float): Page.Piece? {
        if (room < loose || ch.looks[look].upper) return null
        val t = ch.text
        var s = from
        while (s < to && !t[s].isLetter()) s++
        var e = s
        while (e < to && t[e].isLetter()) e++
        // A name is easier to read in one piece, but a word at the start of a sentence can't be told from one.
        if (e - s < SHORTEST) return null
        // What follows in another look belongs to the word too.
        if (e == to && to < t.length && t[to].isLetter()) return null
        for (point in hyphens.points(t.substring(s, e)).reversed()) {
            val wide = width(ch, from, s + point, look) + width(ch, '-', look)
            if (wide <= room) return Page.Piece(from, s + point, look, wide, true)
        }
        return null
    }

    /** One word wider than the line, such as an address: cut where it has to be. */
    private fun tooWide(ch: Chapter, from: Int, to: Int, look: Int, room: Float): Int {
        var e = from + 1
        if (ch.text[from] != PICTURE_MARK) while (e < to && width(ch, from, e + 1, look) <= room) e++
        pieces.add(Page.Piece(from, e, look, if (ch.text[from] == PICTURE_MARK) inLine(ch, from) else width(ch, from, e, look), false))
        used = indent + pieces[0].width
        return e
    }

    /** A picture among words is as high as they are. */
    private fun inLine(ch: Chapter, at: Int): Float {
        val picture = ch.pictures.getValue(at)
        return minOf(shape.em * picture.width / picture.height, shape.width / 2)
    }

    private fun place(ch: Chapter, page: Page, b: Block, left: Float, top: Float, height: Float) {
        if (pieces.isEmpty()) return
        val align = if (b.stops.isNotEmpty()) Align.LEFT else if (b.align == Align.DEFAULT) if (shape.even) Align.EVEN else Align.LEFT else b.align
        val rest = room - used
        val gaps = pieces.count { it.spaceBefore > 0 }
        val stretch = if (align == Align.EVEN && isFull && gaps > 0) rest / gaps else 0f
        var x = left + indent + when (align) {
            Align.CENTRE -> (rest + indent) / 2 - indent
            Align.RIGHT -> rest
            else -> 0f
        }
        val base = top + height * BASELINE
        for (piece in pieces) {
            if (piece.spaceBefore > 0) x += piece.spaceBefore + stretch
            piece.x = x
            piece.y = base - ch.looks[piece.look].raise * shape.em * 0.33f
            x += piece.width
            if (ch.text[piece.from] == PICTURE_MARK) {
                val file = ch.pictures.getValue(piece.from).file
                page.images.add(Page.Image(piece.from, file, piece.x, base - shape.em * 0.85f, piece.width, shape.em))
            }
        }
        page.lines.add(Page.Line(top, height, ArrayList(pieces)))
    }

    // ---------- finding places ----------

    /** The start of the line a place is in, or with [after] of the first line that begins there or later. */
    fun lineAt(ch: Chapter, place: Int, after: Boolean = false): Int {
        val block = ch.blockAt(place)
        val b = ch.blocks[block]
        if (place <= b.start || b.kind == Kind.PICTURE) return b.start
        val starts = fill(ch, b.start, Float.MAX_VALUE, minOf(place + 1, ch.end(block))).run { lines.map { it.from } + end }
        if (!after) return starts.last { it <= place || it == starts[0] }
        val next = starts.firstOrNull { it >= place } ?: b.start
        return if (next < ch.text.length) next else starts.last { it < ch.text.length }
    }

    /** The start of the page that ends at [end], for turning back. */
    fun before(ch: Chapter, end: Int): Int {
        if (end <= 0) return 0
        // Far enough back for more than a page, whatever is on it.
        var from = ch.blockAt(end - 1)
        val enough = 2 * shape.width * shape.height / (shape.em * shape.line * 0.45f)
        while (from > 0 && !ch.blocks[from].newPage && (end - ch.blocks[from].start < enough)) from--
        val flow = fill(ch, ch.blocks[from].start, Float.MAX_VALUE, end)
        // A forced start in between cuts the flow short; then the last part counts.
        if (flow.end < end) return lastPart(ch, flow.end, end)
        return firstFit(ch, flow, end)
    }

    private fun lastPart(ch: Chapter, from: Int, end: Int): Int {
        var start = from
        while (true) {
            val flow = fill(ch, start, Float.MAX_VALUE, end)
            if (flow.end >= end || flow.end <= start) return firstFit(ch, flow, end)
            start = flow.end
        }
    }

    private fun firstFit(ch: Chapter, flow: Page, end: Int): Int {
        val starts = (flow.lines.map { it.from } + flow.images.filter { ch.blocks[ch.blockAt(it.at)].kind == Kind.PICTURE }.map { it.at }).sorted()
        // The page reaches further the later it begins, so half of what is left can go each time.
        var low = 0
        var high = starts.size - 1
        while (low < high) {
            val middle = (low + high) / 2
            if (page(ch, starts[middle]).end >= end) high = middle else low = middle + 1
        }
        return starts.getOrElse(low) { flow.start }
    }

    private companion object {
        /** Pixels on the panel for one of a picture, which books make for screens with half as many. */
        const val PICTURE_SCALE = 2f
        /** Between two rows of a table with a line, in lines of text. */
        const val ROWS = 0.35f
        /** Where the letters stand in the height of a line. */
        const val BASELINE = 0.77f
        /** A word is broken when more than this many spaces would stay empty. */
        const val LOOSE = 5f
        const val SHORTEST = 6
    }
}
