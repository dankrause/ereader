package dev.personal.nooklauncher.pages

import android.view.View
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.BookStore
import dev.personal.nooklauncher.books.CoverSize

/** One full page between the status bar and the toolbar. */
abstract class Screen(protected val host: MainActivity) {
    protected val store = BookStore.get(host)
    protected val prefs = Prefs(host)

    /** The toolbar icon to mark while this page is open. */
    open val tool: Tool? = null

    /** Uses the whole screen. The status bar and the toolbar are away then, until the page asks for them with [MainActivity.showBars]. */
    open val fillsScreen = false

    /** Builds a fresh view; called each time the screen comes to the front. */
    abstract fun build(): View

    /** The covers [build] is about to show. They are loaded first, so the page appears in one e-ink update. */
    open fun covers(): List<Pair<Book, CoverSize>> = emptyList()

    /** The library changed. */
    open fun onBooks() = Unit

    /** A download moved on, finished or failed. */
    open fun onDownloads() = Unit

    /** Web access was turned on or off, or a browser connected. */
    open fun onWeb() = Unit

    /** Something changed in the book club, or the launcher came back to the front. */
    open fun onClub() = Unit

    /** A new version was found or is on its way, or the launcher came back to the front. */
    open fun onUpdates() = Unit

    /** Something changed in the lists of feeds and articles. */
    open fun onFeeds() = Unit

    /** Something changed on the pages of catalogs you follow. */
    open fun onFollows() = Unit

    /** The launcher came back to the front, or the Nook woke up. The view is still the one from before. */
    open fun onReturn() = Unit

    /** Turns the page: -1 or 1. */
    open fun turn(direction: Int) = Unit

    /** A swipe down the screen by [way] dp, or up when it is negative. False when it means nothing here. */
    open fun swipe(way: Float) = false

    /** Leaving the screen or the app: save what's unsaved. */
    open fun onLeave() = Unit

    /** It won't come back. */
    open fun onClose() = Unit
}
