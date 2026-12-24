package dev.personal.nooklauncher.online

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.CoverSize
import dev.personal.nooklauncher.books.momentText
import dev.personal.nooklauncher.catalogs.Entry
import dev.personal.nooklauncher.catalogs.WebCovers
import dev.personal.nooklauncher.club.TogetherPage
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.coverView
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.scriptSection
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.SwapGroup
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight

/** What the pages of the online clubs share. */
abstract class OnlinePage(host: MainActivity) : TogetherPage(host) {
    protected val uid get() = Online.uid
    /** For a dot of a second: the clock of the service. */
    protected val now get() = Online.now

    protected fun LinearLayout.section(title: String, top: Float, vararg links: View) = addView(host.scriptSection(title, *links), host.size(-1f, 36f).margins(host, top = top))

    /** Rows with a line between them. */
    protected fun <T> LinearLayout.rows(all: List<T>, row: (T) -> Unit) = all.forEachIndexed { i, one ->
        if (i > 0) addView(host.rule())
        row(one)
    }

    protected fun LinearLayout.grey(text: String, top: Float, lines: Int = 3) = addText(text, Type.SMALL, top, GREY, lines)

    /** Buttons beside each other, as wide as they say. */
    protected fun LinearLayout.buttons(top: Float, vararg all: Pair<View, Float>) {
        val line = host.row()
        all.forEachIndexed { i, (view, width) -> line.addView(view, host.size(width, ACTION).margins(host, left = if (i == 0) 0f else 10f)) }
        addView(line, host.size(-1f, ACTION).margins(host, top = top))
    }

    /** For the end of a row. */
    protected fun LinearLayout.end(view: View, width: Float = -2f, gap: Float = 14f) = addView(view, host.size(width, TARGET).margins(host, left = gap))

    /** What belongs at the bottom of the page. The round button of the toolbar rises above it. */
    protected fun LinearLayout.bottom(vararg links: View) {
        addView(View(host), LinearLayout.LayoutParams(MATCH, 0, 1f))
        val line = host.row()
        links.forEachIndexed { i, link -> line.addView(link, host.size(-2f, TARGET).margins(host, left = if (i == 0) 0f else 22f)) }
        addView(line, host.size(-1f, TARGET).apply { bottomMargin = host.dp(14f) })
    }

    /** One choice out of two or more, below its name. */
    protected fun LinearLayout.options(labels: List<String>, selected: Int, width: Float, top: Float, onPick: (Int) -> Unit) =
        addView(SwapGroup(host, labels, selected, onPick), host.size(width, TARGET).margins(host, top = top))

    /** The next page of a list that is only a part of this one. Null when everything fits. */
    protected fun turnLink(page: Int, pages: Int, to: (Int) -> Unit): Array<View> =
        if (pages <= 1) emptyArray() else arrayOf(host.link("Page ${page + 1} of $pages ›") { to((page + 1) % pages) })

    /** The cover of a book somebody put forward: from your copy, or from the service. */
    protected fun coverOf(club: String, clubId: String, entry: Entry, copy: Book?, box: CoverSize, code: String = ""): View {
        // As wide as the box, so that the words beside covers line up.
        if (copy != null) return host.coverView(copy, box).apply { layoutParams = LinearLayout.LayoutParams(box.width, box.height) }
        val url = Online.coverUrl(club, clubId, code)
        val view = ImageView(host)
        view.scaleType = ImageView.ScaleType.FIT_START
        view.setImageBitmap(WebCovers.now(entry, url, box))
        view.layoutParams = LinearLayout.LayoutParams(box.width, box.height)
        if (isIn) WebCovers.load(host, listOf(url), box, Online.catalog, { true }) { any ->
            if (any && host.shows(this)) view.setImageBitmap(WebCovers.now(entry, url, box))
        }
        return view
    }

    private val isIn get() = Online.isIn

    protected fun box(width: Float, height: Float) = CoverSize(host.dp(width), host.dp(height))

    /** A book with its cover, and what [more] adds below its name. */
    protected fun LinearLayout.book(club: OnlineClub, b: ClubBook, width: Float, height: Float, top: Float, big: Boolean = false, end: View? = null, more: LinearLayout.() -> Unit = {}) {
        val line = host.row()
        if (big) line.gravity = Gravity.TOP
        line.addView(coverOf(club.id, b.id, b.entry, Online.copy(club, b), box(width, height)))
        val words = host.column()
        words.addView(host.text(b.title, if (big) Type.LARGE else Type.ROW, if (big) 2 else 1, bold = true))
        words.addText(b.authors, if (big) Type.MEDIUM else Type.LABEL, if (big) 5f else 2f)
        words.more()
        line.addView(words, weight().margins(host, left = 16f))
        if (end != null) line.addView(end, host.size(-2f, TARGET).margins(host, left = 12f))
        addView(line, host.size(-1f, height).margins(host, top = top))
    }

    protected fun metText() = when {
        Online.isBusy -> "Exchanging…"
        !Online.isOn -> "Exchanging online is off"
        Online.problem.isNotEmpty() -> Online.problem
        Online.met == 0L -> "Nothing exchanged yet"
        else -> "Up to date ${momentText(host, Online.met).replace("today, ", "at ")}"
    }
}

/** A page that shows what is there now, and draws itself again when that changes. */
abstract class LivePage(host: MainActivity) : OnlinePage(host) {
    protected lateinit var area: FrameLayout
    private lateinit var subtitle: TextView
    private var shown: Any? = null

    protected abstract val title: String
    protected abstract fun words(): String
    /** Everything the page depends on, to compare. */
    protected abstract fun state(): Any?
    protected abstract fun LinearLayout.fill()

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header(title, { host.back() }))
        subtitle = screen.addSubtitle(words())
        area = FrameLayout(host)
        screen.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
        draw()
        return screen
    }

    private fun draw() {
        shown = state()
        val column = host.column()
        column.fill()
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    protected fun redraw() {
        subtitle.update(words())
        host.change(area) { draw() }
    }

    protected open fun look() {
        if (!::area.isInitialized) return
        if (state() != shown) redraw() else subtitle.update(words())
    }

    override fun onClub() = look()

    override fun onBooks() = look()
}

/** A page about one club. It says so when you aren't in it any more. */
abstract class InClubPage(host: MainActivity, protected val clubId: String) : LivePage(host) {
    protected val club get() = Online.find(clubId)

    protected open fun more(club: OnlineClub): Any? = null
    protected open fun words(club: OnlineClub) = club.name
    protected abstract fun LinearLayout.fill(club: OnlineClub)

    override fun words() = club?.let { words(it) }.orEmpty()

    override fun state(): Any? = club?.let { listOf(it.raw, more(it)) }

    override fun LinearLayout.fill() {
        val club = club
        if (club == null) addText("You aren’t in this club any more.", Type.TEXT, 14f) else fill(club)
    }

    protected val OnlineClub.isMine get() = curator == uid

    protected fun OnlineClub.name(who: String) = nameOf(who, uid)

    protected fun kindText(club: OnlineClub) = if (club.isCurated) "Curated club" else "Round Table club"

    /** As a title. */
    protected fun OnlineClub.change(p: Proposal) = changeText(p.kind, p.goal, p.to, p.who, current?.title.orEmpty()) { name(it) }

    protected fun goalLine(club: OnlineClub, b: ClubBook): String {
        val copy = Online.copy(club, b)
        val at = if (copy == null || copy.page == 0) "" else if (copy.finished) "you have finished" else "you are at ${copy.percent}%"
        return listOf(if (club.goal == null) "" else goalText(club.goal), at).filter { it.isNotEmpty() }.joinToString(" · ").replaceFirstChar { it.uppercase() }
    }

    /** Where the file of a book is. */
    protected fun fileLine(club: OnlineClub, b: ClubBook): String {
        val percent = Online.loading[b.hash]
        return when {
            percent != null -> if (b.to == uid && b.isWaiting) "Sending the book to the club…" else "Getting the book, $percent%"
            uid in b.out -> "You sit this one out."
            Online.copy(club, b) != null -> if (b.isWaiting && b.to == uid) "Goes to the club with the next connection." else "On this Nook."
            b.isThere -> if (Online.similar(club, b) != null) "You may have this book already." else "Comes with the next connection."
            b.isWaiting && b.asks -> "Nobody has sent the file yet."
            b.isWaiting && b.to == uid -> "The club waits for your file, but it isn’t on this Nook any more."
            b.isWaiting -> "Waiting for ${club.name(b.to)} to send the file."
            else -> "The club doesn’t keep the file any more."
        }
    }
}
