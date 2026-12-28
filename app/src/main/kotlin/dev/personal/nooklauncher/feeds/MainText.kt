package dev.personal.nooklauncher.feeds

import dev.personal.nooklauncher.reader.Node
import dev.personal.nooklauncher.reader.Tree

/**
 * Finds the article in a web page, and what in it is no part of it: menus, buttons, advertising and links to other
 * articles. Goes by how much text there is, how much of that is links, and by the names websites give their parts, in
 * the way of Mozilla's Readability. No Android here.
 */
class MainText(html: String) {
    private val root = Tree(html, ::isLeftOut).root
    private val body = root.find { it.tag == "body" } ?: root

    /** How many letters an element has, how many of them in links, and how many links. */
    private class Size(val text: Int, val linked: Int, val links: Int) {
        val share get() = if (text == 0) 0f else linked.toFloat() / text
    }

    private val sizes = HashMap<Node, Size>()
    private val whole = sizeOf(body).text

    /** The headline a page gives itself, for articles that didn't come from a feed. */
    val title: String by lazy {
        fun meta(name: String) = root.find { it.tag == "meta" && (it.attribute("property") == name || it.attribute("name") == name) }?.attribute("content")?.trim()
        meta("og:title")?.takeIf { it.isNotEmpty() } ?: body.find { it.tag == "h1" }?.text()?.takeIf { it.isNotEmpty() } ?: root.find { it.tag == "title" }?.text().orEmpty()
    }

    /** The picture a page names for others to show, or null. */
    val picture: String? by lazy {
        root.find { it.tag == "meta" && it.attribute("property") == "og:image" }?.attribute("content")?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun sizeOf(node: Node): Size {
        var text = 0
        var linked = 0
        var links = 0
        for (child in node.children) if (child is String) text += child.count { !it.isWhitespace() } else if (child is Node) {
            val inside = sizeOf(child)
            text += inside.text
            linked += inside.linked
            links += inside.links
        }
        if (node.tag == "a") {
            linked = text
            links = 1
        }
        return Size(text, linked, links).also { sizes[node] = it }
    }

    private fun size(node: Node) = sizes[node] ?: sizeOf(node)

    // ---------- finding it ----------

    /** What a feed sends is the article already, but some send the menus of their website along. */
    fun ofFeed(): Node = tidied(body, "div")

    /** The article of a web page. Its text can be too short to be one, which is for others to judge. */
    fun ofPage(): Node {
        val scores = LinkedHashMap<Node, Float>()
        fun look(node: Node, above: List<Node>) {
            if (isClutter(node)) return
            val own = node.tag in TEXTS || node.tag == "div" && node.children.any { it is String && it.count { c -> !c.isWhitespace() } > LOOSE }
            val size = size(node)
            if (own && size.text >= SHORT) {
                val score = (1 + commas(node) + minOf(size.text / 100f, 3f)) * (1 - size.share)
                above.takeLast(LEVELS).reversed().forEachIndexed { i, parent ->
                    scores[parent] = (scores[parent] ?: weight(parent)) + score / if (i == 0) 1f else if (i == 1) 2f else i * 3f
                }
            }
            for (child in node.children) if (child is Node) look(child, above + node)
        }
        look(body, emptyList())
        val rated = scores.mapValues { (node, score) -> score * (1 - size(node).share) }
        val best = rated.maxByOrNull { it.value } ?: return tidied(body, "div")
        // The article may be in several pieces, with advertising between them, so this goes up to what holds nearly all of it.
        val all = prose(body)
        var found = best.key
        while (prose(found) < all * NEARLY) found = parentOf(found) ?: break
        return tidied(found, "div")
    }

    private val proses = HashMap<Node, Int>()

    /** The letters of an element that are in whole sentences: long paragraphs that aren't mostly links. */
    private fun prose(node: Node): Int = proses.getOrPut(node) {
        if (isClutter(node)) 0 else if (node.tag in TEXTS) size(node).let { if (it.text >= LONG && it.share < 0.3f) it.text else 0 }
        else node.children.sumOf { if (it is Node) prose(it) else if (it.toString().length > LONG) it.toString().length else 0 }
    }

    private fun weight(node: Node) = when (node.tag) {
        "article", "main" -> 10f
        "div", "section" -> 5f
        "blockquote", "pre", "td" -> 3f
        "ul", "ol", "dl", "form", "address" -> -3f
        "th", "h1", "h2", "h3", "h4", "h5", "h6" -> -5f
        else -> 0f
    } + if (GOOD.containsMatchIn(named(node))) 15f else 0f

    private fun commas(node: Node): Int = node.children.sumOf { child -> if (child is String) child.count { it in ",，、;" } else if (child is Node) commas(child) else 0 }

    private fun parentOf(wanted: Node): Node? {
        fun look(node: Node): Node? {
            for (child in node.children) if (child is Node) if (child === wanted) return node else look(child)?.let { return it }
            return null
        }
        return look(root)
    }

    // ---------- leaving out the rest ----------

    private fun tidied(node: Node, tag: String): Node = Node(tag, "").also { it.children.addAll(node.children.mapNotNull { child -> if (child is Node) kept(child) else child }) }

    private fun kept(node: Node): Node? {
        if (isClutter(node) || isMenu(node)) return null
        // Pictures and tables are read with their attributes; nothing in them is worth a look.
        if (node.tag in WHOLES) return node
        val left = node.children.mapNotNull { child -> if (child is Node) kept(child) else child }
        node.children.clear()
        node.children.addAll(left)
        return node
    }

    /** Named like something beside the article. A part with much of the text of the page is never taken for that. */
    private fun isClutter(node: Node): Boolean {
        if (node.tag in OUT_BESIDE) return size(node).text < whole * MUCH || node.tag == "nav"
        val names = named(node)
        if (names.isEmpty() || node.tag in listOf("body", "html", "article", "main")) return false
        return CLUTTER.containsMatchIn(names) && size(node).text < whole * MUCH
    }

    private fun named(node: Node) = (listOf(node.attribute("id").orEmpty(), node.attribute("role").orEmpty(), node.attribute("data-component").orEmpty()) + node.classes).joinToString(" ").trim()

    /** Little but links, and several of them. */
    private fun isMenu(node: Node): Boolean {
        val size = size(node)
        if (node.tag !in MENUS || size.links < 2) return false
        val each = size.text / size.links
        return size.share > 0.7f && each < 60 || size.share > 0.45f && size.links > 5 && each < 30
    }

    companion object {
        private val OUT = setOf(
            "script", "style", "noscript", "template", "button", "select", "input", "textarea", "svg", "object", "embed", "dialog", "link", "canvas", "map"
        )
        private val OUT_BESIDE = setOf("nav", "aside", "footer", "form")
        private val TEXTS = setOf("p", "pre", "td", "blockquote", "li")
        private val MENUS = setOf("ul", "ol", "div", "section", "p", "table", "header", "dl")
        private val WHOLES = setOf("picture", "math")
        /** In letters. */
        private const val SHORT = 25
        private const val LOOSE = 60
        private const val LEVELS = 4
        private const val LONG = 80
        private const val NEARLY = 0.85f
        private const val MUCH = 0.4f

        private val GOOD = Regex("article[-_]?(body|content|text)|(entry|post|story|page)[-_]?(content|body|text)|articleBody|\\bprose\\b", RegexOption.IGNORE_CASE)
        private val CLUTTER = Regex(
            "(^|[\\s_-])(ads?|advert\\w*|sponsor\\w*|promo\\w*|share|sharing|social|sharedaddy|newsletter\\w*|subscri\\w+|signup|sign-up|related\\w*|recommend\\w*|recirc\\w*|read-?more|more-(from|on|stories)|" +
                "comments?|respond|breadcrumbs?|cookies?|consent|sidebar|menu|navigation|navbar|nav|toolbar|pagination|pager|popup|modal|overlay|outbrain|taboola|tags?|" +
                "post-tags|author-(bio|box|info)|print|skip-link|screen-reader-text|sr-only|visually-hidden|visuallyhidden|complementary|contentinfo|banner|secondary-navigation|jp-relatedposts|feedback|donate|donation\\w*|" +
                "topics|most-read|trending|disclaimer-ad|audio-player|player|playlist|follow-us|site-(header|footer)|metadata|undownloaded-image|hidden)([\\s_-]|$)", RegexOption.IGNORE_CASE
        )

        private fun isLeftOut(node: Node): Boolean {
            if (node.tag in OUT) return true
            if (node.attribute("hidden") != null) return true
            return node.attribute("style")?.replace(" ", "")?.contains("display:none") == true || node.attribute("aria-hidden") == "true" && node.tag != "img"
        }
    }
}
