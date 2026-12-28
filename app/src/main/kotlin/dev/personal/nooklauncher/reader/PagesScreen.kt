package dev.personal.nooklauncher.reader

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.passages
import dev.personal.nooklauncher.club.Club
import dev.personal.nooklauncher.pages.MarginReach
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Toolbar
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.system.turnOnWifi
import dev.personal.nooklauncher.system.wifiIsOn
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.LightStepper
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.PAGE
import dev.personal.nooklauncher.ui.Stepper
import dev.personal.nooklauncher.ui.SwapGroup
import dev.personal.nooklauncher.ui.SwapToggle
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.WHITE
import dev.personal.nooklauncher.ui.WRAP
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.outline
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.textPainter
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight
import dev.personal.nooklauncher.wikipedia.Article
import dev.personal.nooklauncher.wikipedia.ArticleScreen
import dev.personal.nooklauncher.wikipedia.Articles
import dev.personal.nooklauncher.wikipedia.KeptArticle
import dev.personal.nooklauncher.wikipedia.Wikipedia
import dev.personal.nooklauncher.wikipedia.addSummary

/**
 * Text in pages, on the whole screen: what reading a book and reading an article have in common. Swipe or tap the sides to
 * turn the page, tap the middle for the controls, and hold a word to look it up. The page itself never moves: controls and
 * panels lie over it.
 */
abstract class PagesScreen(host: MainActivity) : Screen(host) {
    /** What is being read. */
    protected abstract val open: OpenBook
    protected abstract val title: String
    /** Text in its own style instead of plain. */
    protected open var own = false
    /** Whether there is a style of its own to choose. */
    protected open val hasOwn = true
    /** What the parts between two headings are called: "Chapter". */
    protected open val part = "Chapter"

    private lateinit var root: FrameLayout
    protected lateinit var page: PageView
        private set
    private var above: View? = null
    private var below: View? = null
    protected var sheet: Sheet? = null
    protected var isUp = false
        private set

    /** A place to show when this page comes back to the front. */
    private var wanted: Place? = null
    /** Where a jump began, to offer the way back. */
    private var from: Sheet? = null
    private var turnsSince = 0
    private var turnsUnsaved = 0
    protected var saved: Place? = null
    /** Still without a page from the book. One that is here may be a moment away from being drawn. */
    private var waiting = false

    /** Which letters are chosen, and the word it began with. */
    protected var chosen = IntRange.EMPTY
        private set
    private var firstWord = IntRange.EMPTY
    private var controls = false

    override val fillsScreen = true

    // ---------- what each kind adds ----------

    /** Where reading goes on. */
    protected abstract fun lastPlace(): Place

    /** Keeps the place, now and then while reading, and with [leaving] for the last time. */
    protected abstract fun keep(s: Sheet, leaving: Boolean)

    protected open fun marked(s: Sheet) = Marks(false, emptyList(), emptyMap())

    protected open fun heading(s: Sheet) = s.heading

    protected abstract fun titleStrip(s: Sheet): View

    /** A tap on something of its own, beside links. True when that was it. */
    protected open fun tappedOwn(s: Sheet, x: Float, y: Float, near: Int?) = false

    /** The same for holding. */
    protected open fun heldOwn(at: Int) = false

    /** A tap on the bookmark, which comes before everything on the page. */
    protected open fun tappedMark(s: Sheet, x: Float, y: Float) = false

    protected open fun follow(link: Link, x: Float) = open.follow(link.to) { if (it != null) jumped(it) else beside(x) }

    /** A word was looked up in the dictionary, and is there. */
    protected open fun lookedUp(word: String, s: Sheet, range: IntRange) = Unit

    /** The buttons for chosen words that come before the one for Wikipedia. */
    protected abstract fun choices(range: IntRange): List<TextView>

    /** From the panel with its summary. This page lies under the article then. */
    protected open fun openArticle(article: KeptArticle) = host.open(ArticleScreen(host, article, title))

    /** A page turn after the last page. */
    protected open fun pastEnd() = showControls()

    /** What the controls have at both sides of the page number, when that isn't a part back and a part on. */
    protected open fun besidePages(): Pair<View?, View?>? = null

    /** The way back at the bottom of the controls, when no jump began on another page. */
    protected open fun wayBack(): View? = null

    override fun build(): View {
        root = FrameLayout(host)
        page = PageView(host, ::tapped, ::held)
        root.addView(page, FrameLayout.LayoutParams(MATCH, MATCH))
        above = null
        below = null
        controls = false
        panel = Panel.NONE
        isUp = false
        waiting = true
        chosen = IntRange.EMPTY
        open.use(style())
        open.goOn()
        val now = sheet
        val place = wanted
        wanted = null
        if (now != null && place == null) draw(now) else {
            if (now != null) from = now
            open.show(place ?: lastPlace()) {
                if (from?.pageNumber == it.pageNumber) from = null
                arrived(it)
            }
            // Large books take a moment the first time.
            root.postDelayed({ if (waiting && host.shows(this)) say("Opening “$title”…") }, SLOW_MS)
        }
        return root
    }

    private fun style(): TextStyle {
        val screen = host.resources.displayMetrics
        val size = host.dp(prefs.textSize.toFloat()).toFloat()
        val width = screen.widthPixels - 2 * host.dp(MARGINS[prefs.textMargins])
        val height = screen.heightPixels - host.dp(PageView.TOP) - host.dp(PageView.BOTTOM)
        return TextStyle(prefs.textFont, size, Math.round(size * LINES[prefs.textLines]).toFloat(), width.toFloat(), height.toFloat(), prefs.textEven, own)
    }

    protected fun listenToFailures(to: OpenBook) {
        to.failed = { failed(it) }
    }

    // ---------- showing a page ----------

    private fun footer(s: Sheet) = from?.let { "‹ Back to page ${it.pageNumber}" } ?: heading(s)

    private var drawn = ""

    protected fun showPage(s: Sheet) {
        val marks = marked(s)
        drawn = marks.state
        page.show(s, marks, footer(s), chosen)
    }

    protected fun draw(s: Sheet) {
        waiting = false
        sheet = s
        isUp = true
        showPage(s)
        drew()
    }

    /** A page is on the screen. */
    protected open fun drew() = Unit

    /** Draws the page again if your marks or those of others on it have changed. */
    protected fun marksChanged() {
        val s = sheet ?: return
        if (isUp && marked(s).state != drawn) page.nextUpdate { sheet?.let { showPage(it) } }
    }

    /** Begins again with something else, without the way back to where a jump began. */
    protected fun startOver() {
        sheet = null
        from = null
        saved = null
        turnsSince = 0
        turnsUnsaved = 0
    }

    /** A new page from the book's thread. */
    protected fun arrived(s: Sheet) {
        if (!host.shows(this)) {
            sheet = s
            return
        }
        waiting = false
        clearMessage()
        // A passage stays within its chapter.
        if (!chosen.isEmpty() && s.number != sheet?.number) closeOver()
        // Pictures leave ghosts, plain text doesn't.
        val isPlain = s.page.images.isEmpty() && sheet?.page?.images?.isEmpty() != false
        fun redraw() {
            draw(s)
            // They say which page it is.
            if (controls) showControls()
        }
        if (isPlain) host.turnPage(page) { redraw() } else host.change(page) { redraw() }
    }

    private var message: View? = null

    private fun say(text: String) {
        clearMessage()
        val label = host.text(text, Type.MEDIUM, 6)
        label.gravity = Gravity.CENTER
        message = label
        root.addView(label, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER).apply { setMargins(host.dp(PAGE), 0, host.dp(PAGE), 0) })
    }

    private fun clearMessage() {
        message?.let { root.removeView(it) }
        message = null
    }

    private fun failed(reason: String) {
        if (isUp || !host.shows(this)) return
        clearMessage()
        val box = host.column()
        box.addView(host.text("“$title” can’t be opened here.", Type.MEDIUM, 3, bold = true))
        box.addText(reason, Type.SMALL, 8f, GREY, 4)
        val buttons = host.row()
        buttons.addView(host.mainButton("Back") { host.back() }, weight(1f, host.dp(TARGET)))
        box.addView(buttons, host.size(-1f, TARGET).margins(host, top = 20f))
        message = box
        root.addView(box, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER).apply { setMargins(host.dp(PAGE), 0, host.dp(PAGE), 0) })
        showOver(null, null)
    }

    // ---------- turning ----------

    override fun turn(direction: Int) {
        val now = sheet ?: return
        if (panel == Panel.TEXT || !isUp) return
        if (direction > 0 && now.isLast || direction < 0 && now.isFirst) {
            // Past the last page there is only what you can do next.
            if (direction > 0) pastEnd()
            return
        }
        if (controls || panel != Panel.NONE && panel != Panel.CHOOSE) closeOver()
        open.turn(now, direction) {
            if (sheet !== now) return@turn
            if (from != null && ++turnsSince > TURNS_BACK) from = null
            arrived(it)
            Club.pageTurned()
            if (++turnsUnsaved >= TURNS_KEPT) {
                turnsUnsaved = 0
                keep(sheet!!, leaving = false)
            }
        }
    }

    override fun onLeave() {
        open.stopSearch()
        open.rest()
        val now = sheet ?: return
        if (saved == now.place) return
        saved = now.place
        turnsUnsaved = 0
        keep(now, leaving = true)
    }

    override fun onReturn() = open.goOn()

    override fun onClose() = open.close()

    /** Goes there from another page of the launcher, which this one lies under. */
    fun goTo(place: Place, pages: Int = 1) {
        wanted = place
        turnsSince = 0
        host.back(pages)
    }

    protected fun jumped(s: Sheet) {
        if (from == null || turnsSince > 0) from = sheet
        turnsSince = 0
        if (from?.pageNumber == s.pageNumber) from = null
        arrived(s)
    }

    // ---------- touch ----------

    private fun tapped(x: Float, y: Float) {
        val now = sheet ?: return
        if (!isUp) return
        // The space between two words counts too.
        val near = page.placeAt(x, y, exact = false)
        when {
            panel == Panel.TEXT -> return
            panel == Panel.WORD || panel == Panel.CHOOSE -> return moveEnd(x, y)
            controls || panel != Panel.NONE && panel != Panel.END -> return closeOver()
        }
        if (tappedMark(now, x, y)) return
        val back = from
        if (back != null && y > page.height - host.dp(PageView.BOTTOM) && x < page.width / 2) {
            from = null
            return open.show(back.place) { arrived(it) }
        }
        val link = page.placeAt(x, y, exact = true)?.let { now.chapter.linkAt(it) } ?: near?.let { now.chapter.linkAt(it) }
        if (link != null) return follow(link, x)
        if (tappedOwn(now, x, y, near)) return
        beside(x)
    }

    /** Whether a point is in the part of the page where a tap doesn't turn it. */
    protected fun isMiddle(x: Float) = x > page.width * SIDE && x < page.width * (1 - SIDE)

    protected fun beside(x: Float) {
        if (x < page.width * SIDE) turn(if (prefs.bothForward) 1 else -1)
        else if (x > page.width * (1 - SIDE)) turn(1)
        else showControls()
    }

    private fun held(x: Float, y: Float) {
        val now = sheet ?: return
        if (!isUp || controls || panel == Panel.TEXT) return
        val at = page.placeAt(x, y, exact = false) ?: return
        if (heldOwn(at)) return
        val word = now.chapter.wordAt(at)
        if (word.isEmpty()) return
        firstWord = word
        choose(word)
        showWord(now.chapter.text.substring(word.first, word.last + 1), word)
    }

    protected fun choose(range: IntRange) {
        chosen = range
        page.select(range)
    }

    /** With a word chosen, a tap on another one makes a passage of it. Beside the text it ends. */
    private fun moveEnd(x: Float, y: Float) {
        val now = sheet ?: return
        val word = page.placeAt(x, y, exact = false)?.let { now.chapter.wordAt(it) }
        if (word == null || word.isEmpty()) return closeOver()
        // A sentence takes its full stop along, and the quotes around it.
        val text = now.chapter.text
        val end = now.chapter.end(now.chapter.blockAt(word.first))
        var last = word.last
        while (word.first > firstWord.first && last + 1 < end && text[last + 1] in ".,;:!?…”’)") last++
        choose(minOf(firstWord.first, word.first)..maxOf(firstWord.last, last))
        showChoice()
    }

    // ---------- what lies over the page ----------

    protected enum class Panel { NONE, GO_TO, TEXT, WORD, CHOOSE, MARK, WIKIPEDIA, LINK, END }

    protected var panel = Panel.NONE

    /** Replaces what lies over the page, without the page itself being drawn again. */
    protected fun showOver(top: View?, bottom: View?, bars: Boolean = false) {
        above?.let { root.removeView(it) }
        below?.let { root.removeView(it) }
        above = top
        below = bottom
        top?.let { root.addView(it, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP)) }
        bottom?.let { root.addView(it, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM)) }
        host.showBars(bars)
    }

    fun closeControls() {
        if (isUp && (controls || panel != Panel.NONE)) closeOver()
    }

    protected fun closeOver() {
        controls = false
        panel = Panel.NONE
        if (!chosen.isEmpty()) choose(IntRange.EMPTY)
        showOver(null, null)
    }

    /** A white strip with a line towards the page. Taps on it don't reach the page. */
    protected fun strip(atTop: Boolean, lower: Float, upper: Float, fill: LinearLayout.() -> Unit): View {
        val box = host.column()
        box.setBackgroundColor(WHITE)
        box.isClickable = true
        val inside = MarginReach(host)
        inside.setPadding(host.dp(PAGE), host.dp(upper), host.dp(PAGE), host.dp(lower))
        inside.fill()
        if (!atTop) box.addView(host.rule())
        box.addView(inside)
        if (atTop) box.addView(host.rule())
        return box
    }

    private fun showControls() {
        val s = sheet ?: return
        controls = true
        panel = Panel.NONE
        if (!chosen.isEmpty()) choose(IntRange.EMPTY)
        showOver(titleStrip(s), pageStrip(s), bars = true)
    }

    private fun pageStrip(s: Sheet) = strip(false, lower = Toolbar.HEIGHT - Toolbar.RISE + 10f, upper = 0f) {
        val where = host.row()
        val beside = besidePages()
        val (back, on) = beside ?: Pair(host.link("‹ $part") { open.chapter(s, -1) { jumped(it) } }, host.link("$part ›") { open.chapter(s, 1) { jumped(it) } })
        val wide = if (beside == null) 80f else 130f
        where.addView(back ?: View(host), host.size(wide, TARGET))
        val left = when (if (beside == null) s.left else null) {
            null -> ""
            0 -> " · last page of this ${part.lowercase()}"
            else -> " · ${s.left} left in this ${part.lowercase()}"
        }
        where.addView(host.label("Page ${s.pageNumber} of ${s.pages}$left", Type.LABEL).apply { gravity = Gravity.CENTER }, weight())
        (on as? TextView)?.gravity = Gravity.CENTER_VERTICAL or Gravity.END
        where.addView(on ?: View(host), host.size(wide, TARGET))
        addView(where, host.size(-1f, TARGET))
        // Short things need no jumps.
        if (beside == null) addJumps(s)
        val last = host.row()
        last.addView(host.label("Light", Type.LABEL), host.size(46f, -2f))
        last.addView(LightStepper(host), host.size(132f, TARGET))
        last.addView(View(host), weight())
        val way = from?.let { back ->
            host.link("‹ Back to page ${back.pageNumber}") {
                from = null
                open.show(back.place) { arrived(it) }
            }
        } ?: wayBack()
        way?.let { last.addView(it, host.size(-2f, TARGET).margins(host, right = 20f)) }
        last.addView(host.link("Go to page ›") { showGoTo() }, host.size(-2f, TARGET))
        addView(last, host.size(-1f, TARGET).margins(host, top = 10f))
    }

    private fun LinearLayout.addJumps(s: Sheet) {
        val names = (0..9).map { if (it == 0) "Start" else "${it}0%" }
        addView(SwapGroup(host, names.map { host.textPainter(it) }, names.map { 1f }, ((s.pageNumber - 1) * 10 / maxOf(1, s.pages)).coerceIn(0, 9)) {
            open.show(1 + s.pages * it / 10) { sheet -> jumped(sheet) }
        }, host.size(-1f, TARGET))
    }

    // ---------- going to a page ----------

    private fun showGoTo() {
        val s = sheet ?: return
        controls = false
        panel = Panel.GO_TO
        var typed = ""
        lateinit var number: TextView
        lateinit var chapter: TextView
        fun type(new: String) {
            typed = new
            number.update("$typed|")
            val wanted = typed.toIntOrNull() ?: return chapter.update("")
            open.headingOf(wanted) { name -> if (typed == new) chapter.nextUpdate { if (typed == new) chapter.update(name) } }
        }
        fun digit(value: Int) {
            val new = "$typed$value".trimStart('0')
            if (new.isNotEmpty() && new.toInt() <= s.pages) type(new)
        }
        val pad = NumberPad(host, ::digit, { if (typed.isNotEmpty()) type(typed.dropLast(1)) }) {
            typed.toIntOrNull()?.let { wanted ->
                closeOver()
                open.show(wanted) { jumped(it) }
            }
        }
        val bottom = strip(false, lower = Toolbar.HEIGHT - Toolbar.RISE + 10f, upper = 10f) {
            val line = host.row()
            val left = host.column()
            left.addView(host.label("Go to page", Type.ROW, bold = true), host.size(-1f, -2f).margins(host, top = 4f))
            number = host.label("|", Type.LARGE).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = host.outline()
                setPadding(host.dp(10f), 0, host.dp(10f), 0)
            }
            left.addView(number, host.size(110f, 44f).margins(host, top = 14f))
            left.addText("of ${s.pages}", Type.LABEL, 10f, GREY)
            chapter = host.text("", Type.LABEL, 2, color = GREY)
            left.addView(chapter, host.size(-1f, -2f).margins(host, top = 4f))
            left.addView(View(host), LinearLayout.LayoutParams(MATCH, 0, 1f))
            left.addView(host.link("Cancel") { showControls() }, host.size(-2f, TARGET))
            line.addView(left, weight(1f, MATCH).margins(host, right = 28f))
            line.addView(pad, host.size(NumberPad.WIDTH, NumberPad.HEIGHT))
            addView(line, host.size(-1f, NumberPad.HEIGHT))
        }
        showOver(titleStrip(s), bottom, bars = true)
    }

    // ---------- text settings ----------

    protected fun showText() = open.faces { faces ->
        if (!host.shows(this)) return@faces
        controls = false
        panel = Panel.TEXT
        val anchor = sheet?.place ?: return@faces
        fun changed() {
            open.use(style())
            open.show(anchor) { arrived(it) }
        }
        showOver(null, textPanel(faces) { changed() })
    }

    private fun textPanel(faces: List<Face>, changed: () -> Unit): View {
        lateinit var panelView: View
        panelView = strip(false, lower = 14f, upper = 8f) {
            val head = host.row()
            head.addView(host.label("Font and size", Type.ROW, bold = true))
            if (hasOwn) head.addView(SwapGroup(host, listOf("Plain", "Book’s own style").map { host.textPainter(it) }, listOf(1f, 1f), if (own) 1 else 0) {
                own = it == 1
                saved = null
                changed()
                panelView.nextUpdate { showOver(null, textPanel(faces, changed)) }
            }, host.size(220f, TARGET).margins(host, left = 18f))
            head.addView(View(host), weight())
            head.addView(host.link("Done") { closeOver() }, host.size(-2f, TARGET))
            addView(head, host.size(-1f, TARGET))
            if (own) ownSettings(changed) else plainSettings(faces, changed)
        }
        return panelView
    }

    private fun LinearLayout.ownSettings(changed: () -> Unit) {
        val line = host.row()
        line.addView(half("Size", sizeStepper(changed)), weight())
        line.addView(half("Margins", choice(listOf("Small", "Normal", "Large"), prefs.textMargins) {
            prefs.textMargins = it
            changed()
        }), weight().margins(host, left = 32f))
        addView(line, host.size(-1f, TARGET).margins(host, top = 10f))
        addText("Fonts, lines and the right edge come from the book. Where it asks for no font of its own, you see yours, ${prefs.textFont}.", Type.LABEL, 12f, lines = 2)
        addText("The style is for this book only. Size and margins are for every book.", Type.SMALL, 8f, GREY, 2)
    }

    private fun LinearLayout.plainSettings(faces: List<Face>, changed: () -> Unit) {
        val shown = with(Faces) { faces.named(prefs.textFont) }
        val buttons = ArrayList<SwapToggle>()
        // Your own fonts take the last places when there are more than fit.
        val some = if (faces.size <= FONTS) faces else (faces.take(STOCK_FONTS) + faces.drop(STOCK_FONTS).takeLast(FONTS - STOCK_FONTS)).distinct()
        some.chunked(FONTS_IN_ROW).forEachIndexed { r, names ->
            val line = host.row()
            names.forEachIndexed { i, face ->
                val one = SwapToggle(host, face === shown, fontPainter(face)) {
                    val me = buttons[r * FONTS_IN_ROW + i]
                    buttons.forEach { b -> b.show(b === me) }
                    prefs.textFont = face.name
                    changed()
                }
                buttons.add(one)
                line.addView(one, weight(1f, host.dp(TARGET)).margins(host, left = if (i == 0) 0f else 8f))
            }
            repeat(FONTS_IN_ROW - names.size) { line.addView(View(host), weight(1f, host.dp(TARGET)).margins(host, left = 8f)) }
            addView(line, host.size(-1f, TARGET).margins(host, top = if (r == 0) 6f else 8f))
        }
        val first = host.row()
        first.addView(half("Size", sizeStepper(changed)), weight())
        first.addView(half("Lines", choice(listOf("Close", "Normal", "Wide"), prefs.textLines) {
            prefs.textLines = it
            changed()
        }), weight().margins(host, left = 32f))
        addView(first, host.size(-1f, TARGET).margins(host, top = 14f))
        val second = host.row()
        second.addView(half("Margins", choice(listOf("Small", "Normal", "Large"), prefs.textMargins) {
            prefs.textMargins = it
            changed()
        }), weight())
        second.addView(half("Right edge", width = 150f, control = choice(listOf("Even", "Ragged"), if (prefs.textEven) 0 else 1) {
            prefs.textEven = it == 0
            changed()
        }), weight().margins(host, left = 32f))
        addView(second, host.size(-1f, TARGET).margins(host, top = 12f))
        addText((if (hasOwn) "For every book." else "For every book and article.") + " Put more fonts in the “Fonts” folder.", Type.SMALL, 10f, GREY)
    }

    private fun half(name: String, control: View, width: Float = 172f): View {
        val line = host.row()
        line.addView(host.label(name, Type.LABEL), weight())
        line.addView(control, host.size(width, TARGET))
        return line
    }

    private fun choice(names: List<String>, selected: Int, onPick: (Int) -> Unit) = SwapGroup(host, names.map { host.textPainter(it) }, names.map { 1f }, selected, onPick)

    private fun sizeStepper(changed: () -> Unit) = Stepper(host, "${prefs.textSize}") {
        val now = prefs.textSize
        val new = (now + it * if (now + it > LARGE_SIZE) 2 else 1).coerceIn(SMALLEST, LARGEST)
        if (new != now) {
            prefs.textSize = new
            changed()
        }
        "$new"
    }

    private fun fontPainter(face: Face) = { canvas: Canvas, paint: Paint, w: Float, h: Float ->
        host.textPainter("", Type.TEXT)(canvas, paint, w, h)
        paint.typeface = face.regular
        while (paint.measureText(face.name) > w - host.dp(8f)) paint.textSize *= 0.95f
        canvas.drawText(face.name, w / 2, h / 2 - (paint.ascent() + paint.descent()) / 2, paint)
        paint.typeface = Typeface.SANS_SERIF
        Unit
    }

    // ---------- words and passages ----------

    /** Over the part of the page that is further from what it is about. */
    protected fun showNear(range: IntRange, lowest: Float, fill: LinearLayout.() -> Unit) {
        val low = page.areas(range.first, range.last + 1).lastOrNull()?.let { it.bottom > page.height * lowest } ?: false
        controls = false
        if (low) showOver(strip(true, lower = 12f, upper = 10f, fill = fill), null) else showOver(null, strip(false, lower = 16f, upper = 10f, fill = fill))
    }

    private fun showWord(word: String, range: IntRange) {
        val s = sheet ?: return
        open.look(word) { entries ->
            if (!host.shows(this) || chosen != range) return@look
            panel = Panel.WORD
            if (entries.isNotEmpty()) lookedUp(word, s, range)
            showNear(range, LOW) {
                val head = host.row()
                head.gravity = Gravity.BOTTOM
                head.addView(host.label(entries.firstOrNull()?.word ?: word, Type.BOOK, bold = true))
                head.addView(host.label(entries.firstOrNull()?.sound?.let { if (it.isEmpty()) "" else "/$it/" }.orEmpty(), Type.LABEL, color = GREY), weight().margins(host, left = 10f))
                head.addView(host.link("Cancel") { closeOver() }, host.size(-2f, TARGET))
                addView(head, host.size(-1f, TARGET))
                if (entries.isEmpty()) addText("This word isn’t in the dictionary.", Type.MEDIUM, 6f)
                meanings(entries)
                actions(range)
            }
        }
    }

    /** The most common meaning of each kind first, then others while there is room. */
    private fun LinearLayout.meanings(entries: List<Entry>) {
        var room = MOST_MEANINGS
        for ((i, entry) in entries.withIndex()) {
            if (room <= 0) break
            val others = entries.size - i - 1
            val count = minOf(entry.senses.size, maxOf(1, room - others))
            addText(if (entry.word == entries[0].word) entry.kind else "${entry.word}, ${entry.kind}", Type.TEXT, 6f, GREY)
            entry.senses.take(count).forEachIndexed { k, sense ->
                addText((if (entry.senses.size > 1) "${k + 1}. " else "") + sense.meaning, Type.MEDIUM, 2f, lines = 3)
                if (k == 0 && sense.example.isNotEmpty()) addText("“${sense.example}”", Type.TEXT, 2f, GREY, 2)
                if (k == 0 && sense.similar.isNotEmpty()) addText("Similar: ${sense.similar}", Type.TEXT, 2f, GREY)
            }
            room -= count
        }
    }

    private fun showChoice() {
        panel = Panel.CHOOSE
        val count = words(chosen)
        showNear(chosen, LOW_CHOICE) {
            val head = host.row()
            head.addView(host.label("$count ${if (count == 1) "word" else "words"}. Tap another word to move the end.", Type.LABEL, color = GREY), weight())
            head.addView(host.link("Cancel") { closeOver() }, host.size(-2f, TARGET))
            addView(head, host.size(-1f, TARGET))
            actions(chosen)
        }
    }

    private fun words(range: IntRange) = passage(range).split(' ', '\n').count { word -> word.any { it.isLetterOrDigit() } }

    protected fun passage(range: IntRange) = sheet?.chapter?.passage(range.first, range.last + 1).orEmpty()

    private fun LinearLayout.actions(range: IntRange) {
        val line = host.row()
        val wikipedia = host.button(WIKIPEDIA) {}
        wikipedia.setOnClickListener { lookUp(range, wikipedia, this) }
        (choices(range) + wikipedia).forEachIndexed { i, button -> line.addView(button, weight(1f, host.dp(TARGET)).margins(host, left = if (i == 0) 0f else 8f)) }
        addView(line, host.size(-1f, TARGET).margins(host, top = 12f))
    }

    // ---------- Wikipedia ----------

    /** What came of the last look, below the buttons. */
    private var notice: View? = null

    /** The button says that it is looking. The summary takes the panel's place when it is here; a problem goes below the buttons. */
    protected fun lookUp(range: IntRange, button: TextView, box: LinearLayout, wait: Boolean = false) {
        if (button.text != WIKIPEDIA) return
        button.update("Looking…")
        val words = passage(range).replace('\n', ' ')
        Wikipedia.look(host, words, wait) { found, problem ->
            // Closed or replaced in the meantime.
            if (!host.shows(this) || !button.isAttachedToWindow) return@look
            if (found.isNotEmpty()) return@look showSummary(range, found)
            button.update(WIKIPEDIA)
            notice?.let { box.removeView(it) }
            val line = host.row()
            line.addView(host.text(problem ?: "Wikipedia has nothing for “${words.shortened()}”. Try fewer or other words.", Type.TEXT, 2), weight())
            if (problem != null && !wifiIsOn(host)) line.addView(host.button("Turn on Wi-Fi") {
                turnOnWifi(host)
                lookUp(range, button, box, wait = true)
            }, host.size(-2f, TARGET).margins(host, left = 12f))
            line.minimumHeight = host.dp(TARGET)
            notice = line
            box.addView(line, host.size(-1f, -2f).margins(host, top = 10f))
        }
    }

    private fun String.shortened() = if (length <= MOST_FIND) this else take(MOST_FIND).trimEnd() + "…"

    protected fun showSummary(range: IntRange, articles: List<Article>) {
        panel = Panel.WIKIPEDIA
        showNear(range, LOW) {
            // The two change places, so that the way back is where the finger is.
            addSummary(articles, { closeOver() }, Articles.find(host, articles[0].title)?.isSaved == true, { article, done ->
                Articles.open(host, article.title) { kept, problem ->
                    // Unless the panel was closed in the meantime.
                    if (done(problem) && kept != null && host.shows(this@PagesScreen)) openArticle(kept)
                }
            }, { article, done ->
                Articles.open(host, article.title) { kept, problem ->
                    if (kept != null) Articles.setSaved(host, kept.id, true)
                    done(problem)
                }
            }) { i -> showSummary(range, articles.toMutableList().also { it[0] = articles[i]; it[i] = articles[0] }) }
        }
    }

    protected companion object {
        val MARGINS = listOf(14f, 24f, 48f)
        val LINES = listOf(1.28f, 1.44f, 1.68f)
        const val STATUS = 32f
        /** The part of the width at each side that turns the page. */
        const val SIDE = 0.3f
        /** The way back goes away after this many pages. */
        const val TURNS_BACK = 10
        const val TURNS_KEPT = 10
        const val SLOW_MS = 1000L
        const val SMALLEST = 12
        const val LARGE_SIZE = 24
        const val LARGEST = 40
        const val FONTS = 12
        const val FONTS_IN_ROW = 4
        const val STOCK_FONTS = 7
        const val MOST_MEANINGS = 4
        const val MOST_FIND = 60
        const val WIKIPEDIA = "Wikipedia"
        /** A word lower than this part of the page has its panel at the top. */
        const val LOW = 0.5f
        const val LOW_CHOICE = 0.82f
    }
}
