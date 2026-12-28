package dev.personal.nooklauncher.feeds

import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.backArrow
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.offOn
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.reader.FindScreen
import dev.personal.nooklauncher.reader.Link
import dev.personal.nooklauncher.reader.OpenBook
import dev.personal.nooklauncher.reader.PagesScreen
import dev.personal.nooklauncher.reader.Place
import dev.personal.nooklauncher.reader.Sheet
import dev.personal.nooklauncher.system.online
import dev.personal.nooklauncher.system.turnOnWifi
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.SwapToggle
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.textPainter
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight
import dev.personal.nooklauncher.web.Qr
import dev.personal.nooklauncher.web.QrView
import dev.personal.nooklauncher.wikipedia.Wikipedia
import kotlin.concurrent.thread

/**
 * An article of a feed, read like a book. [keys] are those of the list it was opened from, for the way to the next one.
 * Its files have to be ready, which [Feeds.read] sees to.
 */
class StoryScreen(host: MainActivity, private val keys: List<String>, private var key: String) : PagesScreen(host) {
    /** As it was when it was opened, for the time after its feed was removed. */
    private var known = Feeds.shelf.story(key)!!
    private val story get() = Feeds.shelf.story(key)?.also { known = it } ?: known
    override var open = bookOf()
    override val title get() = story.title
    override val tool = Tool.FEEDS
    override val hasOwn = false

    private fun bookOf() = OpenBook(host, Feeds.book(key).path, true, Feeds.folder(key)).also { listenToFailures(it) }

    // ---------- keeping the place ----------

    /** Read to its end, it begins again. */
    override fun lastPlace() = Place(story.chapter, story.at)

    override fun keep(s: Sheet, leaving: Boolean) = if (s.isLast) Feeds.setPlace(key, 0, 0) else Feeds.setPlace(key, s.number, s.page.start)

    override fun heading(s: Sheet) = story.source

    // ---------- pictures ----------

    override fun build(): View = super.build().also {
        page.keepsShapes = true
        watch()
    }

    override fun onReturn() {
        super.onReturn()
        watch()
    }

    override fun onLeave() {
        super.onLeave()
        Feeds.unwatch(key)
    }

    private fun watch() = Feeds.watch(key) { name ->
        val now = sheet ?: return@watch
        val files = now.page.images.map { it.file }
        // Once for all pictures of a page, and not under a panel.
        if (name in files && files.all { it in now.pictures || Feeds.hasPicture(key, it) }) renew()
    }

    private fun renew() {
        val now = sheet ?: return
        val shown = open
        open.renew(now.place) { new -> if (sheet === now && open === shown && isUp && (panel == Panel.NONE || panel == Panel.END)) arrived(new) }
    }

    // ---------- another article ----------

    private var isGoing = false

    /** The one before or after this in the list. After reading, those you have read already are passed over. */
    private fun beside(direction: Int, isNew: Boolean = false): Story? {
        val shelf = Feeds.shelf
        val at = keys.indexOf(key)
        if (at < 0) return null
        val rest = if (direction > 0) keys.drop(at + 1) else keys.take(at).reversed()
        return rest.asSequence().mapNotNull { shelf.story(it) }.firstOrNull { !isNew || !it.isRead }
    }

    private fun next() = beside(1, isNew = true) ?: beside(1)

    /** [say] shows what happens, as getting an article can take a while. */
    private fun go(to: Story, say: (String) -> Unit) {
        if (isGoing) return
        isGoing = true
        say(if (Feeds.getsFull(to)) "Getting…" else "Opening…")
        Feeds.read(to) { problem ->
            isGoing = false
            if (!host.shows(this)) return@read
            if (problem != null) say(problem) else change(to.key)
        }
    }

    private fun change(to: String) {
        sheet?.let { keep(it, leaving = true) }
        Feeds.unwatch(key)
        open.close()
        key = to
        known = Feeds.shelf.story(to) ?: known
        open = bookOf()
        startOver()
        host.reopen(this)
    }

    override fun besidePages(): Pair<View?, View?> {
        fun way(words: String, to: Story?): View? {
            if (to == null) return null
            lateinit var link: TextView
            link = host.link(words) { go(to) { link.update(it) } }
            return link
        }
        return Pair(way("‹ Previous article", beside(-1)), way("Next article ›", beside(1)))
    }

    // ---------- the end ----------

    private val isSummary get() = story.kind == StoryKind.SUMMARY && story.link.isNotEmpty()

    /** Below the text when there is room. Otherwise it comes with the next page turn. */
    override fun drew() {
        val s = sheet ?: return
        if (!s.isLast || panel != Panel.NONE) return
        val end = endStrip()
        end.measure(View.MeasureSpec.makeMeasureSpec(host.resources.displayMetrics.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        if (page.textEnd() + end.measuredHeight + host.dp(GAP) > host.resources.displayMetrics.heightPixels) return
        panel = Panel.END
        isOverText = false
        showOver(null, end)
    }

    /** Whether it lies over the end of the text, and a turn back uncovers that first. */
    private var isOverText = false

    override fun turn(direction: Int) = if (direction < 0 && panel == Panel.END && isOverText) closeOver() else super.turn(direction)

    private fun showEnd() {
        panel = Panel.END
        isOverText = true
        showOver(null, endStrip())
    }

    override fun pastEnd() {
        if (panel != Panel.END) return showEnd()
        val next = next() ?: return host.back()
        go(next) { words -> nextButton?.update(words) }
    }

    private var nextButton: TextView? = null

    private fun endStrip() = strip(false, lower = 16f, upper = 14f) {
        nextButton = null
        when {
            !isSummary -> next(this)
            story.isClosed -> phone(this)
            else -> summary(this)
        }
    }

    private fun next(box: LinearLayout) {
        val next = next()
        val line = host.row()
        if (next == null) box.addText("This was the last article of the list.", Type.ROW, 0f) else {
            box.addText(if (next.isRead) "Next article" else "Next new article", Type.SMALL, 0f, GREY)
            box.addView(host.text(next.title, Type.ROW, 2, bold = true), host.size(-1f, -2f).margins(host, top = 4f))
            box.addText(Lines.about(next, System.currentTimeMillis()), Type.SMALL, 3f, GREY)
            val button = host.mainButton("Read next") {}
            button.setOnClickListener { go(next) { button.update(it) } }
            nextButton = button
            line.addView(button, host.size(-2f, ACTION).margins(host, right = 8f))
        }
        if (!story.isSaved) {
            lateinit var save: TextView
            save = host.button("Save this one") {
                Feeds.setSaved(key, true)
                save.update("Saved")
            }
            line.addView(save, host.size(-2f, ACTION).margins(host, right = 8f))
        }
        line.addView(host.button("Back to the list") { host.back() }, host.size(-2f, ACTION))
        box.addView(line, host.size(-1f, ACTION).margins(host, top = 14f))
    }

    private fun summary(box: LinearLayout) {
        val isHere = online(host)
        lateinit var words: TextView
        lateinit var get: TextView
        fun fetch() {
            if (isGoing) return
            isGoing = true
            get.update("Getting the article…")
            val now = story
            Feeds.getFull(now) { problem ->
                isGoing = false
                if (!host.shows(this) || key != now.key) return@getFull
                if (problem == null) return@getFull go(story) { words.update(it) }
                // Its website doesn't give it, so the phone has to.
                if (story.isClosed) return@getFull if (panel == Panel.END) showEnd() else Unit
                get.update("Get the full article")
                words.update(problem)
            }
        }
        if (isHere) {
            get = host.mainButton("Get the full article") { fetch() }
            box.addView(get, host.size(-2f, ACTION))
            words = host.text("This feed sends only a summary. The article is at ${Address.site(story.link)}.", Type.SMALL, 2, color = GREY)
            box.addView(words, host.size(-1f, -2f).margins(host, top = 10f))
            Feeds.shelf.feed(story.feed)?.let { feed ->
                box.addView(host.offOn("Always get full articles from this feed", "Opening one then takes a few seconds and needs Wi-Fi.", feed.getsFull) { Feeds.setFull(feed.address, it) }, host.size(-1f, -2f).margins(host, top = 14f))
            }
            return
        }
        words = host.text("The rest of this article needs Wi-Fi, and the Nook is not connected.", Type.TEXT, 2)
        box.addView(words)
        val line = host.row()
        get = host.mainButton("Turn on Wi-Fi and get it") {
            turnOnWifi(host)
            get.update("Turning on Wi-Fi…")
            thread(name = "waiting for Wi-Fi") {
                Wikipedia.waitForWifi(host) { host.shows(this@StoryScreen) }
                host.runOnUiThread { if (host.shows(this@StoryScreen)) fetch() }
            }
        }
        line.addView(get, host.size(-2f, ACTION))
        if (story.isWanted) line.addView(host.label("It comes when there is Wi-Fi.", Type.SMALL, color = GREY), weight().margins(host, left = 12f))
        else {
            lateinit var later: TextView
            later = host.button("Get it later") {
                Feeds.getLater(key)
                later.update("Saved for later")
            }
            line.addView(later, host.size(-2f, ACTION).margins(host, left = 8f))
        }
        box.addView(line, host.size(-1f, ACTION).margins(host, top = 12f))
        box.addText("“Get it later” saves it, and fetches the rest the next time you open Feeds with Wi-Fi on.", Type.SMALL, 10f, GREY, 2)
    }

    private fun phone(box: LinearLayout) {
        val line = host.row()
        val words = host.column()
        words.addView(host.label("Read the full article on your phone", Type.ROW, bold = true))
        words.addText("Its website doesn’t give the Nook more than this. Point the phone’s camera at the code.", Type.TEXT, 6f, lines = 3)
        words.addText(Address.shown(story.link), Type.SMALL, 10f, GREY, 3)
        line.addView(words, weight())
        code(story.link)?.let { line.addView(it, host.size(QR, QR).margins(host, left = 20f)) }
        box.addView(line)
    }

    private fun code(link: String): View? = Address.plain(link).takeIf { it.toByteArray().size <= Qr.MOST }?.let { QrView(host, Qr.encode(it)) }

    // ---------- links ----------

    /** The link turns black at once, which says that something is on its way. */
    override fun follow(link: Link, x: Float) {
        if (!link.to.startsWith("http")) return beside(x)
        val range = link.start until link.end
        choose(range)
        val title = article(link.to)
        if (title == null || !online(host)) return showLink(range, link.to)
        panel = Panel.WIKIPEDIA
        Wikipedia.summary(host, title, false) { found, _ ->
            if (!host.shows(this) || panel != Panel.WIKIPEDIA || chosen != range) return@summary
            if (found.isEmpty()) showLink(range, link.to) else showSummary(range, found)
        }
    }

    /** The title of the article when a link leads to the English Wikipedia. */
    private fun article(link: String) = ARTICLE.find(link)?.groupValues?.get(1)?.let { Uri.decode(it).replace('_', ' ') }?.takeIf { ':' !in it }

    private fun showLink(range: IntRange, link: String) {
        panel = Panel.LINK
        showNear(range, LOW) {
            val head = host.row()
            head.addView(host.label(passage(range).replace('\n', ' '), Type.LARGE, bold = true), weight())
            head.addView(host.link("Close") { closeOver() }, host.size(-2f, TARGET).margins(host, left = 16f))
            addView(head, host.size(-1f, TARGET))
            addText(Address.shown(link), Type.TEXT, 2f, GREY, 2)
            val words = host.text(if (online(host)) "The Nook can fetch this page and show its text as an article." else "The Nook is not connected to Wi-Fi. You can save the page, and it comes later.", Type.MEDIUM, 3)
            addView(words, host.size(-1f, -2f).margins(host, top = 8f))
            val line = host.row()
            val open = host.mainButton(OPEN) {}
            open.setOnClickListener { openPage(link, open, words) }
            line.addView(open, host.size(-2f, ACTION))
            lateinit var save: TextView
            save = host.button(if (Feeds.isSavedPage(link)) "Saved" else "Save for later") {
                Feeds.savePage(link)
                save.update("Saved")
            }
            line.addView(save, host.size(-2f, ACTION).margins(host, left = 8f))
            line.addView(View(host), weight())
            line.addView(host.link("Web address ›") { host.open(AddressScreen(host, link)) }, host.size(-2f, TARGET))
            addView(line, host.size(-1f, ACTION).margins(host, top = 14f))
        }
    }

    private fun openPage(link: String, button: TextView, words: TextView) {
        if (button.text != OPEN) return
        button.update("Opening…")
        fun failed(problem: String) {
            button.update(OPEN)
            words.update(problem)
        }
        Feeds.openPage(link) { page, problem ->
            if (page == null) return@openPage failed(problem.orEmpty())
            if (!host.shows(this) || !button.isAttachedToWindow) return@openPage
            Feeds.read(page) { wrong ->
                if (!host.shows(this) || !button.isAttachedToWindow) return@read
                if (wrong != null) failed(wrong) else host.open(StoryScreen(host, listOf(page.key), page.key))
            }
        }
    }

    // ---------- controls ----------

    override fun choices(range: IntRange) = listOf(host.button("Find in article") { find(passage(range).take(MOST_FIND)) })

    private fun find(words: String) = host.open(FindScreen(host, this, open, title, words, "article"))

    override fun titleStrip(s: Sheet) = strip(true, lower = 8f, upper = STATUS + 4f) {
        val top = host.row()
        top.addView(host.backArrow { host.back() }, host.size(42f, 44f).apply { setMargins(-host.dp(12f), 0, 0, 0) })
        val names = host.column()
        names.addView(host.label(story.title, Type.LARGE, bold = true))
        names.addText(Lines.about(story, System.currentTimeMillis()), Type.SMALL, 2f, GREY)
        top.addView(names, weight().margins(host, right = 12f))
        top.addView(SwapToggle(host, story.isSaved, host.textPainter("Save", Type.LABEL)) { on -> Feeds.setSaved(key, on) }, host.size(90f, TARGET))
        addView(top, host.size(-1f, 44f))
        addView(links(), host.size(-1f, TARGET))
    }

    private fun links(): LinearLayout {
        val line = host.row()
        lateinit var mark: TextView
        mark = host.link(markWords()) {
            Feeds.setRead(key, !story.isRead)
            mark.update(markWords())
        }
        val all = listOfNotNull(
            host.link("Find ›") { find("") }, host.link("Font and size ›") { showText() }, mark.takeIf { story.feed.isNotEmpty() },
            host.link("Web address ›") { host.open(AddressScreen(host, story.link)) }.takeIf { story.link.isNotEmpty() }
        )
        all.forEachIndexed { i, link ->
            if (i > 0) line.addView(View(host), weight())
            line.addView(link, host.size(-2f, TARGET))
        }
        return line
    }

    private fun markWords() = if (story.isRead) "Mark as new" else "Marked as new"

    private companion object {
        /** Between the end of the text and what lies below it. */
        const val GAP = 10f
        const val QR = 132f
        const val OPEN = "Open page"
        val ARTICLE = Regex("^https?://en\\.(?:m\\.)?wikipedia\\.org/wiki/([^?#]+)")
    }
}

/** The address of an article, with a code to open it on a phone. */
class AddressScreen(host: MainActivity, private val link: String) : Screen(host) {
    override val tool = Tool.FEEDS

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Web address", { host.back() }))
        val plain = Address.plain(link)
        if (plain.toByteArray().size <= Qr.MOST) {
            screen.addView(QrView(host, Qr.encode(plain)), host.size(QR, QR).margins(host, top = 20f).apply { gravity = Gravity.CENTER_HORIZONTAL })
            screen.addText("Point a phone’s camera at the code to open the page there.", Type.MEDIUM, 20f, lines = 2)
        } else screen.addText("This address is too long for a code. Type it on a phone or computer.", Type.MEDIUM, 20f, lines = 2)
        screen.addView(host.text(plain, Type.TEXT, 8, color = GREY), host.size(-1f, -2f).margins(host, top = 12f))
        return screen
    }

    private companion object {
        const val QR = 260f
    }
}
