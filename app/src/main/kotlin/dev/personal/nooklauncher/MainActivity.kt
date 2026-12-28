package dev.personal.nooklauncher

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.BookStore
import dev.personal.nooklauncher.books.CoverSize
import dev.personal.nooklauncher.books.Covers
import dev.personal.nooklauncher.books.HomeScreen
import dev.personal.nooklauncher.books.LibraryScreen
import dev.personal.nooklauncher.books.current
import dev.personal.nooklauncher.catalogs.CatalogsScreen
import dev.personal.nooklauncher.catalogs.Downloads
import dev.personal.nooklauncher.catalogs.Follows
import dev.personal.nooklauncher.catalogs.Net
import dev.personal.nooklauncher.club.Club
import dev.personal.nooklauncher.club.ClubScreen
import dev.personal.nooklauncher.device.EInk
import dev.personal.nooklauncher.device.LauncherPages
import dev.personal.nooklauncher.device.WebControl
import dev.personal.nooklauncher.device.WebState
import dev.personal.nooklauncher.feeds.Feeds
import dev.personal.nooklauncher.feeds.FeedsScreen
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.Toolbar
import dev.personal.nooklauncher.reader.ReaderScreen
import dev.personal.nooklauncher.settings.SettingsScreen
import dev.personal.nooklauncher.system.FirstConnection
import dev.personal.nooklauncher.system.WifiStart
import dev.personal.nooklauncher.ui.BLANK_MS
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.QuickSettings
import dev.personal.nooklauncher.ui.StatusBar
import dev.personal.nooklauncher.ui.WHITE
import dev.personal.nooklauncher.ui.WRAP
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.updates.Updates
import dev.personal.nooklauncher.web.WebAccess
import dev.personal.nooklauncher.web.WebScreen
import dev.personal.nooklauncher.wikipedia.WikipediaScreen
import kotlin.math.abs

/** The launcher: our status bar on top, the toolbar below, and a stack of screens with Home at the bottom. */
class MainActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var body: FrameLayout
    private lateinit var status: StatusBar
    private lateinit var toolbar: Toolbar
    private lateinit var prefs: Prefs
    private lateinit var wifiStart: WifiStart
    private val stack = ArrayList<Screen>()
    private var turns = 0
    private var pending: Change? = null
    private var flashOwed = false
    /** Another app was in front, or the Nook slept. */
    private var wasAway = false
    private var started = false
    private var pausedAt = 0L
    /** The quick settings, on a see-through view that catches the taps beside them. */
    private var quick: FrameLayout? = null
    private var onQuickWeb: ((WebState) -> Unit)? = null
    private var downX = 0f
    private var downY = 0f

    private val storage = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = BookStore.get(context).refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        Club.prepare(this)
        Updates.prepare(this)
        Feeds.prepare(this)
        Follows.prepare(this)
        wifiStart = WifiStart(this, FirstConnection(prefs.wifiWasOff) { prefs.wifiWasOff = it }) { lookEverywhere() }
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.setWindowAnimations(0)
        window.setBackgroundDrawable(ColorDrawable(WHITE))
        // The keyboard covers the lower half; the note editor stays above it, so nothing has to move.
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)

        // The bars lie over the page, so that one that fills the screen doesn't move when they come and go.
        root = FrameLayout(this)
        root.setBackgroundColor(WHITE)
        status = StatusBar(this, null) { if (quick == null) openQuick() else closeQuick() }
        status.onMinute = {
            Club.minute()
            Updates.minute()
            Feeds.minute()
        }
        body = FrameLayout(this)
        root.addView(body, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(status, FrameLayout.LayoutParams(MATCH, dp(STATUS)))
        toolbar = Toolbar(this) { use(it) }
        root.addView(toolbar, FrameLayout.LayoutParams(MATCH, dp(Toolbar.HEIGHT), Gravity.BOTTOM))
        setContentView(root)

        registerReceiver(storage, IntentFilter(Intent.ACTION_MEDIA_MOUNTED).apply { addDataScheme("file") })
        BookStore.get(this).refresh()
        stack.add(HomeScreen(this))
        pageFor(intent)?.let { stack.add(it) }
        toolbar.open = stack.last().tool
        draw(stack.last())
    }

    override fun onDestroy() {
        unregisterReceiver(storage)
        stack.forEach { it.onClose() }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // The Nook button always leads to Home, "Library" in our status bar to the book list.
        goTo(pageFor(intent))
    }

    private fun pageFor(intent: Intent) = when (intent.action) {
        LauncherPages.LIBRARY -> LibraryScreen(this)
        LauncherPages.SETTINGS -> SettingsScreen(this)
        LauncherPages.WEB_PAGE -> WebScreen(this)
        else -> null
    }

    override fun onStart() {
        super.onStart()
        started = true
        Net.inFront = true
        listen()
        wifiStart.listen(true)
    }

    override fun onResume() {
        super.onResume()
        // Hides the system status bar; the launcher draws its own at the top of its page.
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LOW_PROFILE or View.SYSTEM_UI_FLAG_FULLSCREEN
        status.refresh()
        BookStore.get(this).listener = { updatePage() }
        Downloads.get(this).listener = { if (pageIsUp()) stack.last().onDownloads() }
        WebAccess.listener = {
            showQuickWeb()
            if (pageIsUp()) stack.last().onWeb()
        }
        Club.listener = { onClub() }
        Updates.listener = { onUpdates() }
        Feeds.listener = { onFeeds() }
        Follows.listener = { if (pageIsUp()) stack.last().onFollows() }
        Club.pageOpen = stack.last().tool == Tool.CLUB
        Feeds.isPageOpen = stack.last().tool == Tool.FEEDS
        // Catches up on what changed while the launcher was in the background or the Nook asleep.
        updatePage()
        if (pageIsUp()) {
            stack.last().onDownloads()
            stack.last().onWeb()
            stack.last().onFollows()
            stack.last().onReturn()
        }
        onClub()
        onUpdates()
        onFeeds()
        showQuickWeb()
        // Holding the Nook button for the light covers the launcher for a moment, without drawing anything.
        val brief = !wasAway && pausedAt > 0 && SystemClock.uptimeMillis() - pausedAt < BRIEF_MS
        wasAway = false
        if (!brief) flashSoon()
    }

    override fun onPause() {
        stack.last().onLeave()
        BookStore.get(this).listener = null
        Downloads.get(this).listener = null
        WebAccess.listener = null
        Club.listener = null
        Updates.listener = null
        Feeds.listener = null
        Follows.listener = null
        Club.pageOpen = false
        Feeds.isPageOpen = false
        pausedAt = SystemClock.uptimeMillis()
        super.onPause()
    }

    override fun onStop() {
        wasAway = true
        // Also when the Nook goes to sleep: nothing of ours may keep it busy then.
        started = false
        removeQuick()
        Net.inFront = false
        listen()
        wifiStart.listen(false)
        super.onStop()
    }

    /**
     * The status bar has nothing to do while a book fills the screen, so its clock doesn't wake the Nook either. The book
     * club goes on, and [ReaderScreen] tells it now and then that you still read.
     */
    private fun listen() {
        val on = started && status.visibility == View.VISIBLE
        status.listen(on)
        Club.inFront = started
        if (on) {
            Updates.minute()
            Feeds.minute()
        }
    }

    /** Wi-Fi was turned on. Looks for what you chose, however long ago the last look was. */
    private fun lookEverywhere() {
        if (prefs.wifiUpdates) Updates.look()
        if (prefs.wifiClub) Club.lookEverywhere()
        if (prefs.wifiFollows) Follows.look()
    }

    /** For a page that uses the whole screen: puts the status bar and the toolbar over it, or takes them away. */
    fun showBars(on: Boolean) {
        val now = if (on) View.VISIBLE else View.INVISIBLE
        if (status.visibility == now) return
        status.visibility = now
        toolbar.visibility = now
        listen()
    }

    // ---------- quick settings ----------

    private val quickWeb = object : WebControl {
        override fun follow(show: ((WebState) -> Unit)?) {
            onQuickWeb = show
            showQuickWeb()
        }

        override fun switch(on: Boolean) = if (on) WebAccess.start(this@MainActivity) else WebAccess.stop()
    }

    private fun showQuickWeb() {
        onQuickWeb?.invoke(WebAccess.state())
    }

    /** No way to all settings here: the toolbar has it. */
    private fun openQuick() {
        val around = FrameLayout(this)
        around.addView(QuickSettings(this, quickWeb, { openWeb() }, null), FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        around.setOnClickListener { closeQuick() }
        quick = around
        root.addView(around, FrameLayout.LayoutParams(MATCH, MATCH).apply { topMargin = dp(STATUS) })
    }

    /** Above the page that is open, so that the arrow leads back to it. */
    private fun openWeb() {
        if (stack.last() is WebScreen) return closeQuick()
        removeQuick()
        open(WebScreen(this, stack.last().tool))
    }

    private fun closeQuick() {
        val open = quick ?: return
        if (!prefs.blankFirst) return removeQuick()
        (open.getChildAt(0) as QuickSettings).close { if (quick === open) removeQuick() }
    }

    private fun removeQuick() {
        quick?.let { root.removeView(it) }
        quick = null
    }

    private fun onClub() {
        showBadges()
        if (pageIsUp()) stack.last().onClub()
    }

    private fun onUpdates() {
        showBadges()
        if (pageIsUp()) stack.last().onUpdates()
    }

    private fun onFeeds() {
        showBadges()
        if (pageIsUp()) stack.last().onFeeds()
    }

    private fun showBadges() {
        toolbar.badges = setOfNotNull(Tool.CLUB.takeIf { Club.badge }, Tool.FEEDS.takeIf { Feeds.badge }, Tool.SETTINGS.takeIf { Updates.found != null })
    }

    // ---------- navigation ----------

    private fun use(tool: Tool) {
        when (tool) {
            Tool.LIBRARY -> if ((stack.last() as? LibraryScreen)?.isWhole != true) goTo(LibraryScreen(this))
            Tool.WIKIPEDIA -> if ((stack.last() as? WikipediaScreen)?.isInside != false) goTo(WikipediaScreen(this))
            Tool.CATALOGS -> if (stack.last() !is CatalogsScreen) goTo(CatalogsScreen(this))
            Tool.SETTINGS -> if (stack.last() !is SettingsScreen) goTo(SettingsScreen(this))
            Tool.OPEN_BOOK -> BookStore.get(this).current()?.let { read(it) }
            Tool.FEEDS -> if (stack.last() !is FeedsScreen) goTo(FeedsScreen(this))
            Tool.CLUB -> if (stack.last() !is ClubScreen) goTo(ClubScreen(this))
        }
    }

    /** Opens a page straight above Home, or Home itself. */
    private fun goTo(screen: Screen?) {
        removeQuick()
        while (stack.size > 1) remove()
        screen?.let { stack.add(it) }
        show(stack.last())
    }

    private fun remove() = stack.removeAt(stack.size - 1).run {
        onLeave()
        onClose()
    }

    fun open(screen: Screen) {
        stack.last().onLeave()
        stack.add(screen)
        show(screen)
    }

    /** Whether this page is the one on screen, for work that finishes later. */
    fun shows(screen: Screen) = stack.last() === screen && pageIsUp()

    fun back(pages: Int = 1) {
        if (stack.size == 1) return
        repeat(minOf(pages, stack.size - 1)) { remove() }
        show(stack.last())
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = if (quick != null) closeQuick() else back()

    fun read(book: Book) {
        BookStore.get(this).markOpened(book)
        // The book is already open below, or it is the page on top.
        val open = stack.lastOrNull { it is ReaderScreen && it.path == book.path }
        if (open == null) open(ReaderScreen(this, book.path)) else {
            back(stack.size - 1 - stack.indexOf(open))
            (open as ReaderScreen).closeControls()
        }
    }

    /** After a change to the clock settings. */
    fun refreshStatus() = status.refresh()

    /** Builds the page in view again, when what it shows has changed in more than one place. */
    fun reopen(screen: Screen) {
        if (shows(screen)) show(screen)
    }

    private fun show(screen: Screen) {
        toolbar.open = screen.tool
        Club.pageOpen = screen.tool == Tool.CLUB
        Feeds.isPageOpen = screen.tool == Tool.FEEDS
        change(body, { screen.covers() }) { draw(screen) }
    }

    private fun draw(screen: Screen) {
        body.removeAllViews()
        (body.layoutParams as FrameLayout.LayoutParams).setMargins(0, if (screen.fillsScreen) 0 else dp(STATUS), 0, if (screen.fillsScreen) 0 else dp(Toolbar.HEIGHT))
        showBars(!screen.fillsScreen)
        body.addView(screen.build(), FrameLayout.LayoutParams(MATCH, MATCH))
        body.requestLayout()
    }

    // ---------- e-ink ----------

    /** False from the moment a page is opened until it is built; until then its views don't exist. */
    private fun pageIsUp() = pending?.area !== body

    /** A page that isn't up yet will be built from the latest list anyway. */
    private fun updatePage() {
        if (pageIsUp()) stack.last().onBooks()
    }

    private class Change(val area: View, val covers: () -> List<Pair<Book, CoverSize>>, val redraw: () -> Unit)

    /**
     * Replaces what an area shows. Black going straight to grey leaves ghosts, so the area is blanked first; every
     * few changes the whole panel flashes instead. A newer change replaces one that is still waiting.
     */
    fun change(area: View, covers: () -> List<Pair<Book, CoverSize>> = { emptyList() }, redraw: () -> Unit) {
        // A whole page on its way is built from the latest state anyway, and this area is about to disappear.
        // The same goes for a smaller area inside one that is on its way.
        val before = pending?.area
        if (before != null && before !== area && generateSequence(area.parent) { it.parent }.any { it === before }) return
        val change = Change(area, covers, redraw)
        pending = change
        if (prefs.flashEvery > 0 && ++turns >= prefs.flashEvery) {
            turns = 0
            flashOwed = true
        }
        val start = SystemClock.uptimeMillis()
        val blank = !flashOwed && prefs.blankFirst
        if (blank) {
            area.visibility = View.INVISIBLE
            EInk.invalidate(area, EInk.GC16)
        }
        // The other way around: the change this one replaces won't come to show its area again.
        if (before !== area) before?.visibility = View.VISIBLE
        // Loading the covers uses the time the panel needs to go blank.
        Covers.prepare(this, covers()) {
            val left = if (blank) start + BLANK_MS - SystemClock.uptimeMillis() else 0
            if (left > 0) body.postDelayed({ finish(change) }, left) else finish(change)
        }
    }

    /**
     * For a page of text in place of another, which needs no blank step. Every few pages the whole panel flashes, as in
     * [change]. Android sends this to the panel as one update.
     */
    fun turnPage(area: View, redraw: () -> Unit) {
        if (prefs.flashEvery > 0 && ++turns >= prefs.flashEvery) {
            turns = 0
            flashOwed = true
        }
        redraw()
        if (flashOwed) flashSoon() else EInk.invalidate(area, EInk.AUTO)
    }

    /** Clears what older pages left behind on the panel. */
    fun flash() = flashSoon()

    private fun finish(change: Change) {
        if (pending !== change) return
        pending = null
        change.redraw()
        change.area.visibility = View.VISIBLE
        if (flashOwed) flashSoon() else EInk.invalidate(change.area, EInk.AUTO)
    }

    /** Full flash, once the new content has been laid out. */
    private fun flashSoon() {
        // A page that is still on its way flashes when it is there.
        flashOwed = true
        if (pending != null) return
        flashOwed = false
        body.post { EInk.invalidate(window.decorView, EInk.FULL_FLASH) }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) {
            downX = event.rawX
            downY = event.rawY
        }
        if (event.action == MotionEvent.ACTION_UP && quick == null) {
            val dx = event.rawX - downX
            val dy = event.rawY - downY
            val isDown = abs(dy) > dp(80f) && abs(dy) > 2 * abs(dx)
            if (isDown && pageIsUp() && stack.last().swipe(dy / resources.displayMetrics.density)) {
                cancelTouch(event)
                return true
            }
            if (abs(dx) > dp(80f) && abs(dx) > 2 * abs(dy)) {
                cancelTouch(event)
                if (pageIsUp()) stack.last().turn(if (dx < 0) 1 else -1)
                return true
            }
        }
        return super.dispatchTouchEvent(event)
    }

    /** So that the row under the finger doesn't count it as a tap. */
    private fun cancelTouch(event: MotionEvent) {
        val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
    }

    private companion object {
        /** Away for less than this, nothing can have been drawn over the page. */
        const val BRIEF_MS = 1000L
        const val STATUS = 32f
    }
}
