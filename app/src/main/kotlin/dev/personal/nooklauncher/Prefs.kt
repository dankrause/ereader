package dev.personal.nooklauncher

import android.content.Context
import dev.personal.nooklauncher.books.Filter
import dev.personal.nooklauncher.books.Sort

/** Launcher settings. */
class Prefs(context: Context) {
    private val store = context.applicationContext.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    var filter: Filter
        get() = Filter.values()[store.getInt("filter", Filter.READING.ordinal)]
        set(v) = store.edit().putInt("filter", v.ordinal).apply()

    var sort: Sort
        get() = Sort.values()[store.getInt("sort", Sort.RECENT.ordinal)]
        set(v) = store.edit().putInt("sort", v.ordinal).apply()

    /** The Library shows covers side by side, or one book per row. */
    var grid: Boolean
        get() = store.getBoolean("grid", true)
        set(v) = store.edit().putBoolean("grid", v).apply()

    /** The catalogs as JSON; null until the first change, and then the built-in ones show. */
    var catalogs: String?
        get() = store.getString("catalogs", null)
        set(v) = store.edit().putString("catalogs", v).apply()

    /** What catalogs say about themselves, as JSON by address. Apart from the list, which stays as built in until you change it. */
    var catalogsAbout: String?
        get() = store.getString("catalogsAbout", null)
        set(v) = store.edit().putString("catalogsAbout", v).apply()

    /** The book club: the random number that stands for this Nook, and the name others see. */
    var clubId: String?
        get() = store.getString("clubId", null)
        set(v) = store.edit().putString("clubId", v).apply()

    var clubName: String?
        get() = store.getString("clubName", null)
        set(v) = store.edit().putString("clubName", v).apply()

    /** Look for other Nooks whenever the launcher is on screen, not only on the Book club page. */
    var clubLooks: Boolean
        get() = store.getBoolean("clubLooks", true)
        set(v) = store.edit().putBoolean("clubLooks", v).apply()

    /** The Nooks you connected with as JSON, with the keys that belong to them. */
    var members: String?
        get() = store.getString("members", null)
        set(v) = store.edit().putString("members", v).apply()

    /** The numbers of Nooks you had before, whose annotations you got back from a member. */
    var clubFormer: Set<String>
        get() = store.getStringSet("clubFormer", null).orEmpty().toSet()
        set(v) = store.edit().putStringSet("clubFormer", v).apply()

    /** Those you read a book together with, with their keys; see [dev.personal.nooklauncher.club.Circles]. */
    var circles: String?
        get() = store.getString("circles", null)
        set(v) = store.edit().putString("circles", v).apply()

    /** Your account for the clubs, as JSON without the password; see [dev.personal.nooklauncher.online.Account]. */
    var account: String?
        get() = store.getString("account", null)
        set(v) = store.edit().putString("account", v).apply()

    /** The numbers of accounts that were signed in here, to know what you wrote. */
    var accountIds: Set<String>
        get() = store.getStringSet("accountIds", null).orEmpty().toSet()
        set(v) = store.edit().putStringSet("accountIds", v).apply()

    /** Exchange with the online clubs while the launcher is on screen, and show their books on the home page. */
    var clubsOnline: Boolean
        get() = store.getBoolean("clubsOnline", true)
        set(v) = store.edit().putBoolean("clubsOnline", v).apply()

    var clubsHome: Boolean
        get() = store.getBoolean("clubsHome", true)
        set(v) = store.edit().putBoolean("clubsHome", v).apply()

    /** A computer with a stand-in for the online service, for tests. */
    val serviceTest: String? get() = store.getString("serviceTest", null)

    /** The mailbox was at another service before 0.54, with a key somebody typed in. Nothing of that is needed any more. */
    fun forgetOldMailbox() {
        if (store.contains("mailbox")) store.edit().remove("mailbox").remove("mailState").remove("mailLooked").remove("mailOff").apply()
    }

    /** You turned the online mailbox off. [dev.personal.nooklauncher.club.Mailbox] owns this and the next ones. */
    var mailOff: Boolean
        get() = store.getBoolean("mailOff", false)
        set(v) = store.edit().putBoolean("mailOff", v).apply()

    var mailState: String?
        get() = store.getString("mailState", null)
        set(v) = store.edit().putString("mailState", v).apply()

    var mailLooked: Long
        get() = store.getLong("mailLooked", 0)
        set(v) = store.edit().putLong("mailLooked", v).apply()

    /** Addresses of books that somebody still has to put in. */
    var mailWants: Set<String>
        get() = store.getStringSet("mailWants", null).orEmpty().toSet()
        set(v) = store.edit().putStringSet("mailWants", v).apply()

    /** The secrets of invitations nobody has used yet, each with its time. */
    var mailLetters: Set<String>
        get() = store.getStringSet("mailLetters", null).orEmpty().toSet()
        set(v) = store.edit().putStringSet("mailLetters", v).apply()

    /** Another mailbox than the one built in, for tests. */
    val mailHome: String? get() = store.getString("mailHome", null)

    /** The pass of the mailbox, from the last build that had it: builds from GitHub come without. */
    var mailPass: String
        get() = store.getString("mailPass", null).orEmpty()
        set(v) = store.edit().putString("mailPass", v).apply()

    /** Look for new versions once a day. [dev.personal.nooklauncher.updates.Updates] owns this and the next ones. */
    var updateLooks: Boolean
        get() = store.getBoolean("updateLooks", true)
        set(v) = store.edit().putBoolean("updateLooks", v).apply()

    var updateLooked: Long
        get() = store.getLong("updateLooked", 0)
        set(v) = store.edit().putLong("updateLooked", v).apply()

    /** What the last look brought, as it came. */
    var updateFound: String?
        get() = store.getString("updateFound", null)
        set(v) = store.edit().putString("updateFound", v).apply()

    /** Another place for new versions than the one built in, for tests. */
    val updateHome: String? get() = store.getString("updateHome", null)

    /** When to look for new articles: 0 when Feeds is opened, 1 on every page, 2 only by hand. [dev.personal.nooklauncher.feeds.Feeds] owns this and the next ones. */
    var feedsWhen: Int
        get() = store.getInt("feedsWhen", 0)
        set(v) = store.edit().putInt("feedsWhen", v).apply()

    /** Get the pictures of new articles before you open them. */
    var feedsPictures: Boolean
        get() = store.getBoolean("feedsPictures", false)
        set(v) = store.edit().putBoolean("feedsPictures", v).apply()

    /** The same for full articles, of feeds where you always want them. */
    var feedsFull: Boolean
        get() = store.getBoolean("feedsFull", false)
        set(v) = store.edit().putBoolean("feedsFull", v).apply()

    /** New articles came while you were on another page. */
    var feedsDot: Boolean
        get() = store.getBoolean("feedsDot", false)
        set(v) = store.edit().putBoolean("feedsDot", v).apply()

    /** Other Nooks you have seen on the Book club page, by number. */
    var clubSeen: Set<String>
        get() = store.getStringSet("clubSeen", null).orEmpty().toSet()
        set(v) = store.edit().putStringSet("clubSeen", v).apply()

    /** Full-screen flash after this many page changes; 0 is never. */
    var flashEvery: Int
        get() = store.getInt("flashEvery", 20)
        set(v) = store.edit().putInt("flashEvery", v).apply()

    /** Go through white before drawing a new page. */
    var blankFirst: Boolean
        get() = store.getInt("blankMode", 1) != 0
        set(v) = store.edit().putInt("blankMode", if (v) 1 else 0).apply()

    /** The copy of notes and marks on the storage has been read; until then it must not be replaced. See [Backup]. */
    var restored: Boolean
        get() = store.getBoolean("restored", false)
        set(v) = store.edit().putBoolean("restored", v).apply()

    // ---------- our own reader ----------

    /** A tap at the left side of a page goes on as well, for reading with one hand. */
    var bothForward: Boolean
        get() = store.getBoolean("bothForward", false)
        set(v) = store.edit().putBoolean("bothForward", v).apply()

    /** The name of the font for reading, its size in dp, and the choices for lines and margins from narrow to wide. */
    var textFont: String
        get() = store.getString("textFont", null) ?: "Malabar"
        set(v) = store.edit().putString("textFont", v).apply()

    var textSize: Int
        get() = store.getInt("textSize", 18)
        set(v) = store.edit().putInt("textSize", v).apply()

    var textLines: Int
        get() = store.getInt("textLines", 1)
        set(v) = store.edit().putInt("textLines", v).apply()

    var textMargins: Int
        get() = store.getInt("textMargins", 1)
        set(v) = store.edit().putInt("textMargins", v).apply()

    /** Lines of the same length, instead of a ragged right edge. */
    var textEven: Boolean
        get() = store.getBoolean("textEven", true)
        set(v) = store.edit().putBoolean("textEven", v).apply()
}
