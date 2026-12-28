package dev.personal.nooklauncher.reader

/**
 * Goes through the tags and the text of HTML or XML. Books are full of small mistakes, so nothing here is an error:
 * what isn't understood is taken for text or left out. No Android here.
 */
abstract class Markup(
    private val source: String,
    /** A page from the web, where the value of an attribute often has a ">" in it. */
    private val isWeb: Boolean = false,
    /** Whether names keep what is before a ":", as in "media:title". */
    private val prefixes: Boolean = false
) {
    /** [inside] is what stands between the name and the ">", see [attribute]. */
    protected abstract fun open(name: String, inside: String, empty: Boolean)
    protected abstract fun close(name: String)
    protected abstract fun put(c: Char)

    protected fun run(from: Int = 0) {
        val n = source.length
        var i = from
        while (i < n) {
            val c = source[i]
            if (c == '<') {
                i = tag(i, n)
            } else if (c == '&') {
                i = entity(i, n)
            } else {
                put(c)
                i++
            }
        }
    }

    private fun after(end: String, from: Int) = source.indexOf(end, from).let { if (it < 0) source.length else it + end.length }

    private fun tag(at: Int, n: Int): Int {
        if (source.startsWith("<!--", at)) return after("-->", at + 4)
        if (source.startsWith("<![CDATA[", at)) {
            val end = after("]]>", at)
            for (i in at + 9 until maxOf(at + 9, end - 3)) put(source[i])
            return end
        }
        val end = if (isWeb) endOf(at) else source.indexOf('>', at)
        if (end < 0) return n
        val closing = at + 1 < n && source[at + 1] == '/'
        val begin = if (closing) at + 2 else at + 1
        var stop = begin
        while (stop < end && (source[stop].isLetterOrDigit() || source[stop] == ':')) stop++
        if (stop == begin) {
            // A lone "<" in the text; "<!" and "<?" say nothing we need.
            if (closing || source[begin] == '!' || source[begin] == '?') return end + 1
            put('<')
            return at + 1
        }
        val name = source.substring(begin, stop).let { if (prefixes) it else it.substringAfterLast(':') }.lowercase()
        if (closing) {
            close(name)
            return end + 1
        }
        val empty = source[end - 1] == '/'
        open(name, source.substring(stop, if (empty) maxOf(stop, end - 1) else end), empty)
        if (!empty && name in SKIPPED) {
            close(name)
            // A script can have the end of other elements in its texts.
            val over = source.indexOf("</$name", end, ignoreCase = true).let { if (it < 0) source.indexOf("</", end) else it }
            return after(">", if (over < 0) n else over)
        }
        return end + 1
    }

    /** The ">" of a tag that isn't between quotes. A quote that never ends doesn't count. */
    private fun endOf(at: Int): Int {
        var i = at
        while (i < source.length) {
            val c = source[i]
            if (c == '>') return i
            if ((c == '"' || c == '\'') && source[i - 1] == '=') i = source.indexOf(c, i + 1).takeIf { it in 0..i + MOST_VALUE } ?: return source.indexOf('>', at)
            i++
        }
        return -1
    }

    private fun entity(at: Int, n: Int): Int {
        var end = at + 1
        while (end < n && end - at <= MOST_ENTITY && (source[end].isLetterOrDigit() || source[end] == '#')) end++
        val code = if (end < n && source[end] == ';') codeOf(source.substring(at + 1, end)) else null
        if (code == null) {
            put('&')
            return at + 1
        }
        for (c in Character.toChars(code)) put(c)
        return end + 1
    }

    companion object {
        private const val MOST_ENTITY = 10
        private const val MOST_VALUE = 50_000
        private val SKIPPED = setOf("script", "style")

        /** The value of an attribute, with its entities resolved. */
        fun attribute(inside: String, name: String): String? {
            var at = -1
            while (true) {
                at = inside.indexOf(name, at + 1, ignoreCase = true)
                if (at < 0) return null
                // "id" is also in "idref", and in "xml:id" it does count.
                if (at > 0 && !inside[at - 1].isWhitespace() && inside[at - 1] != ':') continue
                var i = at + name.length
                while (i < inside.length && inside[i].isWhitespace()) i++
                if (i >= inside.length || inside[i] != '=') continue
                i++
                while (i < inside.length && inside[i].isWhitespace()) i++
                val quote = inside.getOrNull(i) ?: return null
                if (quote != '"' && quote != '\'') return inside.substring(i).takeWhile { !it.isWhitespace() }
                val end = inside.indexOf(quote, i + 1).let { if (it < 0) inside.length else it }
                return plain(inside.substring(i + 1, end))
            }
        }

        private fun plain(text: String): String {
            if ('&' !in text) return text
            return Regex("&(#?\\w+);").replace(text) { m -> codeOf(m.groupValues[1])?.let { String(Character.toChars(it)) } ?: m.value }
        }

        private fun codeOf(name: String): Int? {
            val code = when {
                name.startsWith("#x") || name.startsWith("#X") -> name.substring(2).toIntOrNull(16)
                name.startsWith("#") -> name.substring(1).toIntOrNull()
                else -> NAMES[name]
            }
            return code?.takeIf { it in 1..0x10FFFF }?.let { WINDOWS[it] ?: it }
        }

        /** In order from 160 to 255. */
        private const val LATIN = "nbsp iexcl cent pound curren yen brvbar sect uml copy ordf laquo not shy reg macr deg plusmn sup2 sup3 acute micro para middot cedil sup1 " +
            "ordm raquo frac14 frac12 frac34 iquest Agrave Aacute Acirc Atilde Auml Aring AElig Ccedil Egrave Eacute Ecirc Euml Igrave Iacute Icirc Iuml ETH Ntilde " +
            "Ograve Oacute Ocirc Otilde Ouml times Oslash Ugrave Uacute Ucirc Uuml Yacute THORN szlig agrave aacute acirc atilde auml aring aelig ccedil egrave eacute " +
            "ecirc euml igrave iacute icirc iuml eth ntilde ograve oacute ocirc otilde ouml divide oslash ugrave uacute ucirc uuml yacute thorn yuml"

        private val NAMES = LATIN.split(' ').mapIndexed { i, name -> name to 160 + i }.toMap() + mapOf(
            "amp" to 38, "lt" to 60, "gt" to 62, "quot" to 34, "apos" to 39, "mdash" to 8212, "ndash" to 8211, "lsquo" to 8216, "rsquo" to 8217, "sbquo" to 8218,
            "ldquo" to 8220, "rdquo" to 8221, "bdquo" to 8222, "hellip" to 8230, "bull" to 8226, "dagger" to 8224, "Dagger" to 8225, "prime" to 8242, "Prime" to 8243,
            "ensp" to 8194, "emsp" to 8195, "thinsp" to 8201, "zwnj" to 8204, "zwj" to 8205, "trade" to 8482, "euro" to 8364, "OElig" to 338, "oelig" to 339,
            "Scaron" to 352, "scaron" to 353, "Yuml" to 376, "fnof" to 402, "circ" to 710, "tilde" to 732, "minus" to 8722, "larr" to 8592, "uarr" to 8593,
            "rarr" to 8594, "darr" to 8595, "hearts" to 9829, "clubs" to 9827, "spades" to 9824, "diams" to 9830, "lsaquo" to 8249, "rsaquo" to 8250, "frasl" to 8260
        )

        /** Numbers that mean something else in the old Windows alphabet, which is where they come from. */
        private val WINDOWS = mapOf(133 to 8230, 145 to 8216, 146 to 8217, 147 to 8220, 148 to 8221, 149 to 8226, 150 to 8211, 151 to 8212, 153 to 8482)
    }
}
