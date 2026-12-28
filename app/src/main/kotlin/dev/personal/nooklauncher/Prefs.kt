package dev.personal.nooklauncher

import android.content.Context
import dev.personal.nooklauncher.books.Filter
import dev.personal.nooklauncher.books.Sort

/** Launcher settings. */
class Prefs(context: Context) {
    private val store = context.applicationContext.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    /** Some of the settings by their names, those you have changed, for the copy on the storage. */
    fun named(names: List<String>): Map<String, Any?> = store.all.filterKeys { it in names }

    /** Puts them back. */
    fun takeNamed(all: Map<String, Any?>) {
        val edit = store.edit()
        for ((name, value) in all) when (value) {
            is Boolean -> edit.putBoolean(name, value)
            is Int -> edit.putInt(name, value)
            is String -> edit.putString(name, value)
        }
        edit.apply()
    }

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

    /** “Up next” on the home page leaves out books you haven’t opened yet. */
    var startedOnly: Boolean
        get() = store.getBoolean("startedOnly", false)
        set(v) = store.edit().putBoolean("startedOnly", v).apply()

    /** The catalogs as JSON; null until the first change, and then the built-in ones show. */
    var catalogs: String?
        get() = store.getString("catalogs", null)
        set(v) = store.edit().putString("catalogs", v).apply()

    /** What catalogs say about themselves, as JSON by address. Apart from the list, which stays as built in until you change it. */
    var catalogsAbout: String?
        get() = store.getString("catalogsAbout", null)
        set(v) = store.edit().putString("catalogsAbout", v).apply()

    /** Catalogs also list the books you already have. */
    var showOwned: Boolean
        get() = store.getBoolean("showOwned", true)
        set(v) = store.edit().putBoolean("showOwned", v).apply()

    /** When to look for new books on the pages you follow: 0 when Catalogs is opened, 1 only by hand. [dev.personal.nooklauncher.catalogs.Follows] owns this. */
    var followsWhen: Int
        get() = store.getInt("followsWhen", 0)
        set(v) = store.edit().putInt("followsWhen", v).apply()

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

    /** What somebody you connect with may see at first: 0 nothing, 1 your books, 2 your annotations too. */
    var friendSees: Int
        get() = store.getInt("friendSees", 1)
        set(v) = store.edit().putInt("friendSees", v).apply()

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

    /** Look at once when Wi-Fi is turned on: for a new version, in the Book club, and on the pages of catalogs you follow. */
    var wifiUpdates: Boolean
        get() = store.getBoolean("wifiUpdates", false)
        set(v) = store.edit().putBoolean("wifiUpdates", v).apply()

    var wifiClub: Boolean
        get() = store.getBoolean("wifiClub", false)
        set(v) = store.edit().putBoolean("wifiClub", v).apply()

    var wifiFollows: Boolean
        get() = store.getBoolean("wifiFollows", false)
        set(v) = store.edit().putBoolean("wifiFollows", v).apply()

    /** Wi-Fi was off when last seen, and hasn't connected since. [dev.personal.nooklauncher.system.FirstConnection] owns this. */
    var wifiWasOff: Boolean
        get() = store.getBoolean("wifiWasOff", false)
        set(v) = store.edit().putBoolean("wifiWasOff", v).apply()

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

    /** How many days articles stay that you haven’t saved. */
    var feedsKeep: Int
        get() = store.getInt("feedsKeep", 30)
        set(v) = store.edit().putInt("feedsKeep", v).apply()

    /** New articles came while you were on another page. */
    var feedsDot: Boolean
        get() = store.getBoolean("feedsDot", false)
        set(v) = store.edit().putBoolean("feedsDot", v).apply()

    /** Articles of Wikipedia come with their pictures. */
    var wikiPictures: Boolean
        get() = store.getBoolean("wikiPictures", true)
        set(v) = store.edit().putBoolean("wikiPictures", v).apply()

    /** How many of the articles you read last open without Wi-Fi, besides those you saved. */
    var wikiKeep: Int
        get() = store.getInt("wikiKeep", 10)
        set(v) = store.edit().putInt("wikiKeep", v).apply()

    /** Web access turns itself off after this many minutes without use. */
    var webIdle: Int
        get() = store.getInt("webIdle", 15)
        set(v) = store.edit().putInt("webIdle", v).apply()

    /** A browser may add books and take copies, but change nothing. */
    var webAddsOnly: Boolean
        get() = store.getBoolean("webAddsOnly", false)
        set(v) = store.edit().putBoolean("webAddsOnly", v).apply()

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

    /** The copy on the storage also holds settings, catalogs without their logins, and feeds. */
    var backupSettings: Boolean
        get() = store.getBoolean("backupSettings", false)
        set(v) = store.edit().putBoolean("backupSettings", v).apply()

    /** The settings a new launcher found in the copy. They stay in it until you restore them or choose anew. */
    var foundSettings: String?
        get() = store.getString("foundSettings", null)
        set(v) = store.edit().putString("foundSettings", v).apply()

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

    /** Break long words at the end of a line. */
    var textHyphens: Boolean
        get() = store.getBoolean("textHyphens", true)
        set(v) = store.edit().putBoolean("textHyphens", v).apply()

    /** How a new paragraph begins: 0 as the book has it, 1 with an indent, 2 after a gap. */
    var textParagraphs: Int
        get() = store.getInt("textParagraphs", 0)
        set(v) = store.edit().putInt("textParagraphs", v).apply()

    /** Books you open for the first time show their own style. */
    var ownStyle: Boolean
        get() = store.getBoolean("ownStyle", false)
        set(v) = store.edit().putBoolean("ownStyle", v).apply()

    /** How much of a page turns it, from the edges only to most of it. See [dev.personal.nooklauncher.reader.Touch]. */
    var tapSides: Int
        get() = store.getInt("tapSides", 1)
        set(v) = store.edit().putInt("tapSides", v).apply()

    /** A swipe up or down on a page sets the light. */
    var swipeLight: Boolean
        get() = store.getBoolean("swipeLight", false)
        set(v) = store.edit().putBoolean("swipeLight", v).apply()

    /** Below the text: 0 chapter and page, 1 only the page, 2 nothing. */
    var textFoot: Int
        get() = store.getInt("textFoot", 0)
        set(v) = store.edit().putInt("textFoot", v).apply()

    /** Time and battery below the text too. */
    var textClock: Boolean
        get() = store.getBoolean("textClock", false)
        set(v) = store.edit().putBoolean("textClock", v).apply()

    /** Keep the words you look up in the list of the book. */
    var keepWords: Boolean
        get() = store.getBoolean("keepWords", true)
        set(v) = store.edit().putBoolean("keepWords", v).apply()
}
