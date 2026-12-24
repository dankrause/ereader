package dev.personal.nooklauncher.club

import android.view.View
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.ofPerson
import dev.personal.nooklauncher.catalogs.Catalog
import dev.personal.nooklauncher.catalogs.Entry
import dev.personal.nooklauncher.catalogs.Feed
import dev.personal.nooklauncher.catalogs.FeedScreen
import dev.personal.nooklauncher.catalogs.Owned
import dev.personal.nooklauncher.ui.Tabs

/** A member's books, like a page of a catalog. A book stays under "New to me" until you come here again. */
class ClubBooksScreen(host: MainActivity, private val member: Member, private val shelf: Shelf, private val new: List<Entry>) :
    FeedScreen(host, Catalog(shelf.name, Shelf.home(member.id)), Feed("", ofPerson(shelf.name, "books"), if (new.isEmpty()) shelf.books.orEmpty() else new, null, null), shelf.name) {
    private var tab = if (new.isEmpty()) 1 else 0

    private val noted = shelf.books.orEmpty().filter { shelf.offeredFor(it) != null }

    override fun details(entry: Entry) = ClubBookScreen(host, catalog, entry, member, shelf.offeredFor(entry))

    override fun above(): View = Tabs(host, listOfNotNull("New to me", "All", "Annotated".takeIf { noted.isNotEmpty() }), tab) {
        tab = it
        list(if (it == 0) new else if (it == 1) shelf.books.orEmpty() else noted)
    }

    companion object {
        fun open(host: MainActivity, member: Member, shelf: Shelf, owned: Owned) = host.open(ClubBooksScreen(host, member, shelf, shelf.new { owned.find(it) != null }))
    }
}
