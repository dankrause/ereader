package dev.personal.nooklauncher.books

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.device.LockScreen
import dev.personal.nooklauncher.device.Pictures
import dev.personal.nooklauncher.reader.SavedContents
import dev.personal.nooklauncher.settings.SettingsCopy
import org.json.JSONArray
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The library. `books` and `reader` are caches that can be rebuilt; `mine` holds your notes and marks, `labels` your
 * shelves and tags and `labelled` the books in them. Those are keyed by the book's identity rather than its path, and
 * are never cleaned up when a file disappears. `theirs` has the notes and highlights of members of the book club, kept in the same way.
 * `places`, `marks`, `words`, `answers` and `choices` are what our own reader keeps, by the key of the book too.
 * [clubBooks] are the copies of the online clubs in [clubFolder]. They are known in the same way, but aren't in the library.
 * All database work runs on one background thread. [books], [groups] and [status] only change on the main thread, where
 * [listener] is told.
 */
class BookStore private constructor(private val context: Context) : SQLiteOpenHelper(context, "library.db", null, 9) {
    /** The library and the copies of the clubs. */
    @Volatile private var all: List<Book> = emptyList()
        set(value) {
            field = value
            val (club, own) = value.partition { it.path.startsWith(clubFolder.path) }
            books = own
            clubBooks = club
        }
    @Volatile var books: List<Book> = emptyList()
        private set
    @Volatile var clubBooks: List<Book> = emptyList()
        private set
    /** Where the online clubs keep their books, by the checksum of the file. Out of sight of the scan and of a computer. */
    val clubFolder = File(context.filesDir, "clubs")
    /** The paths of those a club reads now, which count as books you are reading. */
    @Volatile var clubOpen: Set<String> = emptySet()
        private set
    /** All your shelves and tags, also the empty ones. */
    var groups: List<Group> = emptyList()
        private set
    /** Notes and highlights of members of the book club, by the key of the book. */
    @Volatile var theirs: Map<String, List<Theirs>> = emptyMap()
        private set
    /** What our own reader keeps, by the key of the book. */
    var readings: Map<String, Reading> = emptyMap()
        private set
    var status = ""
        private set
    var listener: (() -> Unit)? = null

    private val prefs = Prefs(context)
    /** Those the reader worked out. */
    private val contents = SavedContents(SavedContents.folder(context.cacheDir))
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "library").apply { priority = Thread.MIN_PRIORITY }
    }

    /** Changes made on the main thread, and those of them that are in the database. */
    private var asked = 0
    private var saved = 0

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "create table books (path text primary key, size integer, mtime integer, book_key text, title text," +
                " authors text, author_sort text, series text, details text, subjects text, language text, description text," +
                " cover text, people text)"
        )
        db.execSQL("create table mine (book_key text primary key, opened integer, finished integer, note text)")
        createLabels(db)
        createTheirs(db)
        createReadings(db)
        createAnswers(db)
    }

    /** What you wrote below notes of others, and what you chose for each book: see [Reading]. */
    private fun createAnswers(db: SQLiteDatabase) {
        db.execSQL("create table answers (book_key text, made integer, of text, words text, primary key (book_key, made))")
        db.execSQL("create table choices (book_key text primary key, ahead integer not null default 0, kept integer not null default 0, revised integer not null default 0)")
    }

    private fun createReadings(db: SQLiteDatabase) {
        db.execSQL("create table places (book_key text primary key, chapter integer, at integer, page integer, pages integer, heading text, own integer)")
        db.execSQL(
            "create table marks (book_key text, made integer, chapter integer, start integer, stop integer, words text, note text, page integer, heading text," +
                " only_me integer not null default 0, primary key (book_key, made))"
        )
        db.execSQL("create table words (book_key text, made integer, word text, chapter integer, at integer, page integer, primary key (book_key, made))")
    }

    private fun createTheirs(db: SQLiteDatabase) = db.execSQL(
        "create table theirs (member text, who text, book_key text, title text, authors text, note text, highlights text," +
            " stamp integer not null default 0, hidden integer not null default 0, spots text, primary key (member, book_key))"
    )

    /** [Kind] is stored by name. */
    private fun createLabels(db: SQLiteDatabase) {
        db.execSQL("create table labels (kind text, name text, primary key (kind, name))")
        db.execSQL("create table labelled (kind text, name text, book_key text, primary key (kind, name, book_key))")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 3) {
            for (column in listOf("language", "description", "cover")) db.execSQL("alter table books add column $column text")
            // Makes the next scan read every file again, to fill the new columns.
            db.execSQL("update books set mtime = -1")
        }
        if (oldVersion < 4) {
            // Without a value here, the next scan reads the file again.
            db.execSQL("alter table books add column people text")
            createLabels(db)
        }
        if (oldVersion < 5) createTheirs(db) else {
            if (oldVersion < 6) db.execSQL("alter table theirs add column highlights text")
            if (oldVersion < 8) {
                for (column in listOf("stamp", "hidden")) db.execSQL("alter table theirs add column $column integer not null default 0")
                db.execSQL("alter table theirs add column spots text")
            }
        }
        if (oldVersion < 7) createReadings(db) else if (oldVersion < 8) db.execSQL("alter table marks add column only_me integer not null default 0")
        if (oldVersion < 8) createAnswers(db)
        if (oldVersion < 9) {
            // Copies from the Nook's reader, from when books could open there.
            db.execSQL("drop table if exists reader")
            File(context.cacheDir, "rdb").deleteRecursively()
        }
    }

    /** Any book here, by its file. */
    fun find(path: String) = all.firstOrNull { it.path == path }

    /** The book being read, which may be a club's. */
    fun current(): Book? = reading(books, clubBooks, clubOpen).current()

    /** What comes after it, without those of the clubs. */
    fun upNext(): List<Book> = current().let { now -> books.upNext(prefs.startedOnly).filter { it.path != now?.path && it.key != now?.key } }

    /** Your own copy counts when there are two. */
    private fun reading(own: List<Book>, club: List<Book>, open: Set<String>) = own + club.filter { it.path in open && own.none { mine -> mine.key == it.key } }

    fun setClubOpen(paths: Set<String>) {
        if (paths == clubOpen) return
        clubOpen = paths
        listener?.invoke()
        work { updateLockScreen(load()) }
    }

    /** Shows the cached list, then looks for changed files. */
    fun refresh() = work {
        if (books.isEmpty()) publish()
        if (restore()) publish()
        scan()
        if (Backup.ready() && !Backup.file.exists()) backUp()
    }

    fun markOpened(book: Book) {
        val now = System.currentTimeMillis()
        saveMine(book, "opened", now) { it.copy(opened = now) }
    }

    fun setFinished(book: Book, finished: Boolean) =
        saveMine(book, "finished", if (finished) 1 else 0) { it.copy(finishedMark = finished) }

    fun setNote(book: Book, note: String) {
        saveMine(book, "note", note) { it.copy(note = note) }
        choose(book.key) { it }
    }

    // ---------- our own reader ----------

    fun reading(key: String) = readings[key] ?: Reading()

    /** Those made in our own reader, as the book club and the lists show them. */
    fun highlights(book: Book) = reading(book.key).highlights.map { Highlight(it.text, it.note, "${it.page}") }

    /** While you read: only the database hears about it, so that nothing is drawn or loaded again. */
    fun keepPlace(book: Book, place: ReadingPlace) = work { inTransaction { savePlace(it, book.key, place) } }

    /** When you leave the page: now the lists show it too. It is saved along with the next note or mark. */
    fun setPlace(book: Book, place: ReadingPlace) = change(book.key, false, { it.copy(place = place) }) { savePlace(it, book.key, place) }

    /** Adds a mark, or changes the one that was [made][Mark.made] at the same moment. */
    fun setMark(book: Book, mark: Mark) = change(book.key, true, others = !mark.isBookmark, now = { r -> r.copy(marks = (r.marks.filter { it.made != mark.made } + mark).sortedWith(ORDER)) }) {
        saveMark(it, book.key, mark)
    }

    fun removeMark(book: Book, mark: Mark) = change(book.key, true, others = !mark.isBookmark, now = { r -> r.copy(marks = r.marks.filter { it.made != mark.made }) }) {
        it.execSQL("delete from marks where book_key = ? and made = ?", arrayOf<Any>(book.key, mark.made))
    }

    /** Adds what you wrote below a note, or changes it. */
    fun setAnswer(book: Book, answer: Answer) = change(book.key, true, others = true, now = { r -> r.copy(answers = r.answers.filter { it.made != answer.made } + answer) }) {
        saveAnswer(it, book.key, answer)
    }

    fun removeAnswer(book: Book, made: Long) = change(book.key, true, others = true, now = { r -> r.copy(answers = r.answers.filter { it.made != made }) }) {
        it.execSQL("delete from answers where book_key = ? and made = ?", arrayOf<Any>(book.key, made))
    }

    /** Whether to show what others wrote further on, and whether to keep your annotations in this book to yourself. */
    fun setAhead(book: Book, on: Boolean) = setAhead(book.key, on)

    fun setKept(book: Book, on: Boolean) = setKept(book.key, on)

    /** Also for a book that is still on its way. */
    fun setAhead(key: String, on: Boolean) = choose(key) { it.copy(ahead = on) }

    fun setKept(key: String, on: Boolean) = if (reading(key).kept == on) Unit else choose(key) { it.copy(kept = on) }

    private fun choose(key: String, now: (Reading) -> Reading) = change(key, true, now, others = true) { }

    /** Looking a word up again moves it to the front. */
    fun addWord(book: Book, word: Word) = change(book.key, false, { r -> r.copy(words = listOf(word) + r.words.filter { it.word != word.word }) }) {
        it.execSQL("delete from words where book_key = ? and word = ?", arrayOf(book.key, word.word))
        saveWord(it, book.key, word)
    }

    fun removeWord(book: Book, word: Word) = change(book.key, true, { r -> r.copy(words = r.words.filter { it.made != word.made }) }) {
        it.execSQL("delete from words where book_key = ? and made = ?", arrayOf<Any>(book.key, word.made))
    }

    /** Adds what is missing here; what you did in our reader always stays. [opened] is when each book was last read. */
    fun addReadings(all: Map<String, Reading>, opened: Map<String, Long>) = work {
        inTransaction { db ->
            for ((key, reading) in all) saveMissing(db, key, reading)
            for ((key, time) in opened) {
                db.execSQL("insert or ignore into mine (book_key) values (?)", arrayOf(key))
                db.execSQL("update mine set opened = max(ifnull(opened, 0), ?) where book_key = ?", arrayOf<Any>(time, key))
            }
        }
        publish()
        backUp()
    }

    /** [others] may see it. The time only counts upwards, also when the clock was set back. */
    private fun change(key: String, backUp: Boolean, now: (Reading) -> Reading, others: Boolean = false, save: (SQLiteDatabase) -> Unit) {
        val new = now(reading(key)).let { if (others) it.copy(revised = maxOf(System.currentTimeMillis(), it.revised + 1)) else it }
        change(key, backUp, new) {
            save(it)
            if (others) saveChoices(it, key, new)
        }
    }

    private fun change(key: String, backUp: Boolean, new: Reading, save: (SQLiteDatabase) -> Unit) = edit({
        readings = readings + (key to new)
        all = all.map { if (it.key == key) it.at(new.place) else it }
    }, backUp, save)

    private fun Book.at(place: ReadingPlace?) = if (place == null) this else copy(page = place.page, pages = place.pages, heading = place.heading)

    private fun savePlace(db: SQLiteDatabase, key: String, p: ReadingPlace, how: String = "replace") =
        db.execSQL("insert or $how into places values (?, ?, ?, ?, ?, ?, ?)", arrayOf<Any>(key, p.chapter, p.at, p.page, p.pages, p.heading, if (p.own) 1 else 0))

    private fun saveMark(db: SQLiteDatabase, key: String, m: Mark, how: String = "replace") =
        db.execSQL("insert or $how into marks (book_key, made, chapter, start, stop, words, note, page, heading, only_me) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            arrayOf<Any>(key, m.made, m.chapter, m.from, m.to, m.text, m.note, m.page, m.heading, if (m.onlyMe) 1 else 0))

    private fun saveAnswer(db: SQLiteDatabase, key: String, a: Answer, how: String = "replace") =
        db.execSQL("insert or $how into answers values (?, ?, ?, ?)", arrayOf<Any>(key, a.made, a.to, a.text))

    private fun saveChoices(db: SQLiteDatabase, key: String, r: Reading, how: String = "replace") =
        db.execSQL("insert or $how into choices values (?, ?, ?, ?)", arrayOf<Any>(key, if (r.ahead) 1 else 0, if (r.kept) 1 else 0, r.revised))

    private fun saveWord(db: SQLiteDatabase, key: String, w: Word) =
        db.execSQL("insert or ignore into words values (?, ?, ?, ?, ?, ?)", arrayOf<Any>(key, w.made, w.word, w.chapter, w.at, w.page))

    private fun saveMissing(db: SQLiteDatabase, key: String, reading: Reading) {
        reading.place?.let {
            // A look at the cover is no place to keep.
            db.execSQL("delete from places where book_key = ? and chapter = 0 and at = 0", arrayOf(key))
            savePlace(db, key, it, "ignore")
        }
        val there = readings(db)[key] ?: Reading()
        // The same passage may have been marked in both readers.
        for (m in reading.marks) if (there.marks.none { it.chapter == m.chapter && it.from == m.from && it.to == m.to }) saveMark(db, key, m, "ignore")
        for (w in reading.words) if (there.words.none { it.word == w.word }) saveWord(db, key, w)
        for (a in reading.answers) saveAnswer(db, key, a, "ignore")
        if (reading.ahead || reading.kept || reading.revised != 0L) saveChoices(db, key, reading, "ignore")
    }

    private fun readings(db: SQLiteDatabase): Map<String, Reading> {
        val places = HashMap<String, ReadingPlace>()
        db.rawQuery("select book_key, chapter, at, page, pages, heading, own from places", null).forEachRow {
            places[it.getString(0)] = ReadingPlace(it.getInt(1), it.getInt(2), it.getInt(3), it.getInt(4), it.getString(5), it.getInt(6) != 0)
        }
        val marks = HashMap<String, ArrayList<Mark>>()
        db.rawQuery("select book_key, made, chapter, start, stop, words, note, page, heading, only_me from marks order by chapter, start, made", null).forEachRow {
            marks.getOrPut(it.getString(0)) { ArrayList() }
                .add(Mark(it.getLong(1), it.getInt(2), it.getInt(3), it.getInt(4), it.getString(5), it.getString(6), it.getInt(7), it.getString(8), it.getInt(9) != 0))
        }
        val words = HashMap<String, ArrayList<Word>>()
        db.rawQuery("select book_key, made, word, chapter, at, page from words order by made desc", null).forEachRow {
            words.getOrPut(it.getString(0)) { ArrayList() }.add(Word(it.getLong(1), it.getString(2), it.getInt(3), it.getInt(4), it.getInt(5)))
        }
        val answers = HashMap<String, ArrayList<Answer>>()
        db.rawQuery("select book_key, made, of, words from answers order by made", null).forEachRow {
            answers.getOrPut(it.getString(0)) { ArrayList() }.add(Answer(it.getLong(1), it.getString(2), it.getString(3)))
        }
        val choices = HashMap<String, Reading>()
        db.rawQuery("select book_key, ahead, kept, revised from choices", null).forEachRow {
            choices[it.getString(0)] = Reading(ahead = it.getInt(1) != 0, kept = it.getInt(2) != 0, revised = it.getLong(3))
        }
        return (places.keys + marks.keys + words.keys + answers.keys + choices.keys).associateWith {
            (choices[it] ?: Reading()).copy(place = places[it], marks = marks[it].orEmpty(), words = words[it].orEmpty(), answers = answers[it].orEmpty())
        }
    }

    /** Makes an empty shelf or tag. One that is there already stays as it is. */
    fun addGroup(group: Group) {
        if (groups.named(group.kind, group.name) != null) return
        edit({ groups = groups + group }) { addLabel(it, group) }
    }

    fun renameGroup(old: Group, name: String) {
        val new = Group(old.kind, name)
        if (new == old) return
        edit({
            groups = groups.map { if (it == old) new else it }
            all = all.map { b -> if (old in b.groups) b.copy(groups = b.groups.map { if (it == old) new else it }) else b }
        }) { db ->
            for (table in listOf("labels", "labelled")) {
                db.execSQL("update $table set name = ? where kind = ? and name = ?", arrayOf(name, old.kind.name, old.name))
            }
        }
    }

    /** The books stay. */
    fun removeGroup(group: Group) = edit({
        groups = groups - group
        all = all.map { if (group in it.groups) it.copy(groups = it.groups - group) else it }
    }) { db ->
        for (table in listOf("labels", "labelled")) {
            db.execSQL("delete from $table where kind = ? and name = ?", arrayOf(group.kind.name, group.name))
        }
    }

    /** Puts books, by key, on a shelf or takes them off; the same for a tag. Makes those that don't exist yet. */
    fun changeGroups(add: List<Pair<Group, String>>, remove: List<Pair<Group, String>>) {
        if (add.isEmpty() && remove.isEmpty()) return
        edit({
            groups = (groups + add.map { it.first }).distinct()
            all = all.map { b ->
                val now = (b.groups - remove.filter { it.second == b.key }.map { it.first }.toSet() + add.filter { it.second == b.key }.map { it.first }).distinct()
                if (now == b.groups) b else b.copy(groups = now)
            }
        }) { db ->
            for ((group, key) in add) {
                addLabel(db, group)
                db.execSQL("insert or ignore into labelled values (?, ?, ?)", arrayOf(group.kind.name, group.name, key))
            }
            for ((group, key) in remove) {
                db.execSQL("delete from labelled where kind = ? and name = ? and book_key = ?", arrayOf(group.kind.name, group.name, key))
            }
        }
    }

    // ---------- annotations of others ----------

    /** Keeps what somebody wrote, or their latest version of it; see [newer]. Can be called from any thread. */
    fun take(sets: List<Theirs>, direct: Boolean) = work {
        val known = theirs(readableDatabase).associateBy { Pair(it.member, it.key) }
        val changed = sets.mapNotNull { newer(known[Pair(it.member, it.key)], it, direct) }
        if (changed.isNotEmpty()) {
            inTransaction { db -> changed.forEach { saveTheirs(db, it) } }
            publish()
            backUp()
        }
    }

    fun hide(one: Theirs, hidden: Boolean) = edit({ changeTheirs(one) { it.copy(hidden = hidden) } }) {
        it.execSQL("update theirs set hidden = ? where member = ? and book_key = ?", arrayOf<Any>(if (hidden) 1 else 0, one.member, one.key))
    }

    /** Where the passages are in your copy. Can be worked out again, so it needs no copy on the storage. */
    fun setSpots(one: Theirs, spots: List<Spot>) = edit({ changeTheirs(one) { if (it.highlights == one.highlights) it.copy(spots = spots) else it } }, backUp = false) {
        it.execSQL("update theirs set spots = ? where member = ? and book_key = ? and stamp = ?", arrayOf<Any>(spots.toText(), one.member, one.key, one.stamp))
    }

    /** In one book, or in all of them. */
    fun forget(member: String, key: String? = null) = edit({
        theirs = theirs.mapValues { (book, all) -> all.filter { it.member != member || key != null && book != key } }.filterValues { it.isNotEmpty() }
    }) {
        if (key == null) it.execSQL("delete from theirs where member = ?", arrayOf(member))
        else it.execSQL("delete from theirs where member = ? and book_key = ?", arrayOf(member, key))
    }

    private fun changeTheirs(one: Theirs, change: (Theirs) -> Theirs) {
        theirs = theirs.mapValues { (key, all) -> if (key != one.key) all else all.map { if (it.member == one.member) change(it) else it } }
    }

    private fun saveTheirs(db: SQLiteDatabase, t: Theirs, how: String = "replace") = db.execSQL(
        "insert or $how into theirs (member, who, book_key, title, authors, note, highlights, stamp, hidden, spots) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        arrayOf<Any?>(t.member, t.who, t.key, t.title, t.authors, t.note, t.highlights.toJson().toString(), t.stamp, if (t.hidden) 1 else 0, t.spots?.toText())
    )

    private fun theirs(db: SQLiteDatabase): List<Theirs> {
        val all = ArrayList<Theirs>()
        db.rawQuery("select member, who, book_key, title, authors, note, highlights, stamp, hidden, spots from theirs order by who, title", null).forEachRow {
            all.add(
                Theirs(
                    it.getString(0), it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5), highlightsOf(it.getString(6)?.let { text -> JSONArray(text) }),
                    it.getLong(7), it.getInt(8) != 0, it.getString(9)?.let { text -> spotsOf(text) }
                )
            )
        }
        return all
    }

    private fun addLabel(db: SQLiteDatabase, group: Group) =
        db.execSQL("insert or ignore into labels values (?, ?)", arrayOf(group.kind.name, group.name))

    /** [now] makes the change in the lists at once, for the page that opens before the database is done. */
    private fun edit(now: () -> Unit, backUp: Boolean = true, save: (SQLiteDatabase) -> Unit) {
        now()
        asked++
        work {
            try {
                inTransaction(save)
            } finally {
                saved++
            }
            publish()
            if (backUp) backUp()
        }
    }

    private fun work(task: () -> Unit) = worker.execute {
        try {
            task()
        } catch (e: Exception) {
            Log.e(TAG, "Library update failed", e)
            publish("Library update failed: ${e.message}")
        }
    }

    private fun saveMine(book: Book, column: String, value: Any, change: (Book) -> Book) =
        // Opening a book is not worth a copy of its own; it is saved along with the next note or mark.
        edit({ all = all.map { if (it.key == book.key) change(it) else it } }, backUp = column != "opened") { db ->
            db.execSQL("insert or ignore into mine (book_key) values (?)", arrayOf(book.key))
            db.execSQL("update mine set $column = ? where book_key = ?", arrayOf<Any>(value, book.key))
        }

    /** Takes over the copy on the storage, once in the life of this database. What is here already wins. */
    private fun restore(): Boolean {
        if (prefs.restored || !Backup.ready()) return false
        val copy = Backup.read()
        takeIn(copy)
        // Only you bring settings back, by hand. Until then they stay in the copy.
        prefs.foundSettings = copy.settings?.toString()
        prefs.restored = true
        val found = copy.books.isNotEmpty() || copy.groups.isNotEmpty() || copy.theirs.isNotEmpty()
        if (found) Log.i(TAG, "restored ${copy.books.size} books and ${copy.groups.size} shelves and tags from the copy")
        return found
    }

    /** Takes the copy in again, for one you put there yourself. What is here stays, but its settings count. [then] says how it went. */
    fun restoreAgain(then: (String) -> Unit) = worker.execute {
        val words = try {
            if (!Backup.ready()) "The storage is in use by a computer. Disconnect the cable first."
            else if (!Backup.file.isFile) "There is no backup on the storage."
            else {
                val copy = Backup.read()
                takeIn(copy)
                copy.settings?.let { SettingsCopy.take(context, it) }
                prefs.restored = true
                publish()
                backUp()
                "Restored: ${count(copy.books.size, "book")}, ${count(copy.groups.size, "shelf or tag", "shelves and tags")}" + if (copy.settings == null) "." else ", settings and feeds. Catalogs with a login need it again."
            }
        } catch (e: Exception) {
            Log.w(TAG, "not restored", e)
            "The backup couldn’t be restored."
        }
        main.post { then(words) }
    }

    private fun count(n: Int, one: String, more: String = "${one}s") = "$n ${if (n == 1) one else more}"

    /** Whether the copy also has your settings, catalogs and feeds. */
    fun setBackupSettings(on: Boolean) {
        prefs.backupSettings = on
        prefs.foundSettings = null
        work { backUp() }
    }

    private var copied = ""

    /** After you were in the settings: a new copy, if they are in it and have changed. */
    fun settingsChanged() {
        if (prefs.backupSettings) work { if (SettingsCopy.of(context).toString() != copied) backUp() }
    }

    private fun takeIn(copy: Copy) {
        inTransaction { db ->
            for (group in copy.groups) addLabel(db, group)
            for (one in copy.theirs) saveTheirs(db, one, "ignore")
            for (mine in copy.books) {
                for (group in mine.groups) {
                    addLabel(db, group)
                    db.execSQL("insert or ignore into labelled values (?, ?, ?)", arrayOf(group.kind.name, group.name, mine.key))
                }
                mine.reading?.let { saveMissing(db, mine.key, it) }
                // Only on a shelf or tagged, without anything of its own.
                if (mine.opened == null && mine.finished == null && mine.note == null) continue

                db.execSQL("insert or ignore into mine (book_key) values (?)", arrayOf(mine.key))
                db.execSQL(
                    "update mine set opened = ifnull(opened, ?), finished = ifnull(finished, ?), note = ifnull(note, ?) where book_key = ?",
                    arrayOf<Any?>(mine.opened, mine.finished?.let { if (it) 1 else 0 }, mine.note, mine.key)
                )
            }
        }
    }

    private fun backUp() {
        try {
            // Never over a copy that hasn't been taken in yet.
            restore()
            if (!prefs.restored || !Backup.ready()) return
            val copy = copyOfMine()
            Backup.write(context, copy)
            copied = copy.settings.toString()
        } catch (e: Exception) {
            // The note itself is saved; the next change or start tries again.
            Log.w(TAG, "could not copy notes and marks", e)
        }
    }

    private fun copyOfMine(): Copy {
        val all = ArrayList<Mine>()
        val db = readableDatabase
        val labelled = labelled(db)
        val readings = readings(db)
        db.rawQuery(
            "select k.book_key, max(b.title), max(b.authors), m.opened, m.finished, m.note from" +
                " (select book_key from mine union select book_key from labelled union select book_key from places" +
                " union select book_key from marks union select book_key from words union select book_key from answers union select book_key from choices) k left join mine m on m.book_key = k.book_key" +
                " left join books b on b.book_key = k.book_key group by k.book_key order by 2", null
        ).forEachRow { c ->
            all.add(
                Mine(
                    c.getString(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), if (c.isNull(3)) null else c.getLong(3),
                    if (c.isNull(4)) null else c.getInt(4) != 0, c.getString(5), labelled[c.getString(0)].orEmpty(),
                    readings[c.getString(0)]
                )
            )
        }
        return Copy(all, labels(db), theirs(db), SettingsCopy.of(context))
    }

    // ---------- for the web page; not on the main thread ----------

    /** Your notes, marks, shelves and tags as text, as in [Backup]. */
    fun copyText(): String = worker.submit(Callable { Backup.encode(copyOfMine()) }).get()

    /** Waits until all changes so far are in [books]. False when that takes too long, as during a first scan. */
    fun settle(): Boolean {
        val done = CountDownLatch(1)
        worker.execute { main.post { done.countDown() } }
        return done.await(SETTLE_S, TimeUnit.SECONDS)
    }

    /** Takes in one new file without looking through all the others. */
    fun fileAdded(file: File): Book? {
        work {
            val row = Epub.parse(file).toRow()
            inTransaction { it.replaceOrThrow("books", null, row) }
            publish(countText())
        }
        return if (settle()) books.firstOrNull { it.path == file.path } else null
    }

    fun filesGone(paths: List<String>) {
        work {
            inTransaction { db -> paths.forEach { db.delete("books", "path = ?", arrayOf(it)) } }
            publish(countText())
        }
        settle()
    }

    private fun countText() = booksText(readableDatabase.compileStatement("select count(*) from books where path not like ?").use {
        it.bindString(1, clubFolder.path + "%")
        it.simpleQueryForLong().toInt()
    })

    fun fileMoved(book: Book, to: File): Book? {
        work {
            Covers.moved(context, book, book.copy(path = to.path))
            contents.moved(SavedContents.name(book.path, book.size, book.added), SavedContents.name(to))
            inTransaction { it.execSQL("update or replace books set path = ? where path = ?", arrayOf(to.path, book.path)) }
            publish()
        }
        return if (settle()) books.firstOrNull { it.path == to.path } else null
    }

    private fun scan() {
        if (Environment.getExternalStorageState() !in listOf(Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY)) {
            // Storage is shared with a computer. An empty scan now would wrongly clear the list.
            publish("Storage is in use by the computer")
            return
        }
        val start = System.currentTimeMillis()
        val known = HashMap<String, Pair<Long, Long>>()
        readableDatabase.rawQuery("select path, size, mtime, people from books", null).forEachRow {
            known[it.getString(0)] = Pair(if (it.isNull(3)) -1 else it.getLong(1), it.getLong(2))
        }
        val own = Epub.findAll(arrayOf(Environment.getExternalStorageDirectory(), File("/sdcard")))
        val files = own + clubFolder.listFiles().orEmpty().filter { it.name.endsWith(".epub") }
        val changed = files.filter { known[it.absolutePath] != Pair(it.length(), it.lastModified()) }
        var done = 0
        for (batch in changed.chunked(25)) {
            val parsed = batch.map { Epub.parse(it) }
            inTransaction { db -> parsed.forEach { db.replaceOrThrow("books", null, it.toRow()) } }
            done += batch.size
            // Publishing redraws the list, so on a first scan report progress only through the status line.
            publish("Reading book details, $done of ${changed.size}", reload = false)
        }
        val gone = known.keys - files.map { it.absolutePath }.toSet()
        inTransaction { db -> gone.forEach { db.delete("books", "path = ?", arrayOf(it)) } }
        Log.i(TAG, "scan: ${files.size} files, ${changed.size} read, ${gone.size} gone, ${System.currentTimeMillis() - start} ms")
        publish("${own.size} books")
        LockScreen.createFolder(context)
        if (changed.isNotEmpty() || gone.isNotEmpty()) {
            contents.keepOnly(files.map { SavedContents.name(it) }.toSet())
            Covers.prepareAll(context, load())
        }
    }

    private fun inTransaction(block: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            block(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun Epub.Info.toRow() = ContentValues().apply {
        val name = title.orEmpty()
        val people = peopleOf(authors, authorSort)
        put("path", path)
        put("size", size)
        put("mtime", mtime)
        put("book_key", bookKey(this@toRow))
        put("title", name)
        put("authors", authors.joinToString(", "))
        put("author_sort", fold(people.firstOrNull()?.sort.orEmpty()))
        put("people", people.joinToString("\n") { "${it.name}\t${it.sort}" })
        put("series", series?.let { s -> s + (seriesIndex?.let { " #" + it.removeSuffix(".0") } ?: "") })
        put("details", listOfNotNull(publisher, date?.take(4)?.takeIf { it > "0101" }).filter { it.isNotBlank() }.joinToString(" · "))
        put("subjects", subjects.joinToString(", "))
        put("language", language.orEmpty())
        put("description", description.orEmpty())
        put("cover", coverEntry)
    }

    private fun load(): List<Book> {
        val db = readableDatabase
        val labelled = labelled(db)
        val list = ArrayList<Book>()
        val places = readings(db)
        db.rawQuery(
            "select b.path, b.book_key, b.title, b.authors, b.author_sort, b.series, b.details, b.subjects, b.mtime," +
                " m.opened, m.finished, m.note, b.language, b.description, b.cover, b.size, b.people from books b left join mine m on m.book_key = b.book_key", null
        ).forEachRow { c ->
            val people = c.getString(16).orEmpty().split('\n').filter { '\t' in it }.map { Person(it.substringBefore('\t'), it.substringAfter('\t')) }
            list.add(
                Book(
                    path = c.getString(0), key = c.getString(1), title = c.getString(2),
                    authors = if (people.isEmpty()) c.getString(3) else people.joinToString(", ") { it.name },
                    authorSort = c.getString(4), series = c.getString(5), details = c.getString(6),
                    subjects = c.getString(7), added = c.getLong(8), opened = c.getLong(9),
                    page = 0, pages = 0,
                    finishedMark = if (c.isNull(10)) null else c.getInt(10) != 0, note = c.getString(11).orEmpty(),
                    language = c.getString(12).orEmpty(), description = c.getString(13).orEmpty(),
                    cover = c.getString(14), size = c.getLong(15),
                    people = people,
                    groups = labelled[c.getString(1)].orEmpty()
                ).at(places[c.getString(1)]?.place)
            )
        }
        return list
    }

    private fun labels(db: SQLiteDatabase): List<Group> {
        val all = ArrayList<Group>()
        db.rawQuery("select kind, name from labels order by kind, name", null).forEachRow { all.add(Group(Kind.valueOf(it.getString(0)), it.getString(1))) }
        return all
    }

    /** The shelves and tags of each book, by its key. */
    private fun labelled(db: SQLiteDatabase): Map<String, List<Group>> {
        val all = HashMap<String, MutableList<Group>>()
        db.rawQuery("select book_key, kind, name from labelled order by kind, name", null).forEachRow {
            all.getOrPut(it.getString(0)) { ArrayList() }.add(Group(Kind.valueOf(it.getString(1)), it.getString(2)))
        }
        return all
    }

    /** Hands the list to the main thread. Without a [message], the status line stays as it is. */
    private fun publish(message: String? = null, reload: Boolean = true) {
        val upTo = saved
        val fresh = if (reload) load() else null
        val labels = if (reload) labels(readableDatabase) else null
        val notes = if (reload) theirs(readableDatabase).groupBy { it.key } else null
        val own = if (reload) readings(readableDatabase) else null
        main.post {
            // A change made since then isn't in this list yet, but its own publish follows.
            if (fresh != null && labels != null && upTo == asked) {
                all = fresh
                groups = labels
                if (own != null) readings = own
                if (notes != null) theirs = notes
            }
            if (message != null) status = message
            listener?.invoke()
        }
        if (fresh != null) updateLockScreen(fresh)
    }

    /** Prepares the cover of the current book for the lock screen, when it isn't the one that is already there. */
    private fun updateLockScreen(books: List<Book>, force: Boolean = false) {
        if (!LockScreen.showsCover(context)) return
        val (club, own) = books.partition { it.path.startsWith(clubFolder.path) }
        val book = reading(own, club, clubOpen).current()
        val file = File(context.filesDir, "lock-cover.png")
        val name = File(context.filesDir, "lock-cover.txt")
        val wanted = book?.let { "${it.path}|${it.added}" }.orEmpty()
        val same = name.exists() && name.readText() == wanted
        if (same && !force) return
        if (book != null && !(same && file.exists())) Pictures.save(Covers.fullScreen(context, book), file)
        name.writeText(wanted)
        LockScreen.setCover(context, if (book == null) null else file)
        LockScreen.next(context)
    }

    /** Switches the lock screen between pictures in turn and the current cover, from the next sleep. */
    fun setLockScreenCover(on: Boolean) {
        LockScreen.setShowsCover(context, on)
        work { if (on) updateLockScreen(load(), force = true) else LockScreen.next(context) }
    }

    companion object {
        private const val TAG = "LIBRARY"
        private const val SETTLE_S = 60L
        private val ORDER = compareBy<Mark>({ it.chapter }, { it.from }, { it.made })

        @Volatile private var instance: BookStore? = null

        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: BookStore(context.applicationContext).also { instance = it }
        }
    }
}

/** Goes through all rows and closes the cursor, also when something fails. */
inline fun Cursor.forEachRow(row: (Cursor) -> Unit) = use { while (moveToNext()) row(this) }
