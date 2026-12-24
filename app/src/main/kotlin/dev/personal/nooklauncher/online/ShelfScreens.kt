package dev.personal.nooklauncher.online

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.HighlightsScreen
import dev.personal.nooklauncher.books.dayText
import dev.personal.nooklauncher.club.objects
import dev.personal.nooklauncher.device.EInk
import dev.personal.nooklauncher.pages.TextScreen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.ui.BLACK
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.WHITE
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.pageCount
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.weight
import java.util.Locale
import org.json.JSONObject

private fun people(count: Int) = if (count == 1) "1 person" else "$count people"

/** "4 of 5 stars from 4 people"; empty without ratings. */
private fun ratingText(b: ClubBook): String {
    val all = b.ratings.values.filter { it > 0 }
    if (all.isEmpty()) return ""
    return String.format(Locale.US, "%.1f", all.average()).removeSuffix(".0") + " of 5 stars from ${people(all.size)}"
}

/** The books a club has finished. */
class ShelfScreen(host: MainActivity, clubId: String) : InClubPage(host, clubId) {
    override val title = "Club shelf"
    private var page = 0
    override fun more(club: OnlineClub) = page
    override fun words(club: OnlineClub) = "${club.name} · " + if (club.shelf.size == 1) "1 finished book" else "${club.shelf.size} finished books"

    override fun LinearLayout.fill(club: OnlineClub) {
        if (club.shelf.isEmpty()) return addText("A book goes here when the club has finished it, with what you wrote about it.", Type.TEXT, 14f, GREY, 2)
        val pages = pageCount(club.shelf.size, ROWS)
        page = page.coerceIn(0, pages - 1)
        rows(club.shelf.drop(page * ROWS).take(ROWS)) { b ->
            val open = { host.open(FinishedScreen(host, clubId, b.id)) }
            book(club, b, 60f, 86f, 10f, end = host.link("Open ›") { open() }) {
                grey(listOf("Finished ${pastDay(b.ended, now)}", ratingText(b)).filter { it.isNotEmpty() }.joinToString(" · "), 5f, 1)
                grey(if (uid !in b.members) "Before you joined. You can read what they wrote." else if (b.marks == 0) "No annotations" else if (b.marks == 1) "1 annotation" else "${b.marks} annotations", 3f, 1)
            }
            (getChildAt(childCount - 1)).setOnClickListener { open() }
            addView(View(host), host.size(-1f, 10f))
        }
        bottom(*turnLink(page, pages) {
            page = it
            redraw()
        })
    }

    override fun turn(direction: Int) {
        if (page + direction !in 0 until pageCount(club?.shelf?.size ?: 0, ROWS)) return
        page += direction
        redraw()
    }

    private companion object {
        const val ROWS = 4
    }
}

/** Such as "November 2 to December 20". */
private fun span(from: Long, to: Long): String {
    val days = listOf(dayText(from), dayText(to))
    return if (days[0] == days[1]) "read ${days[0].replace("Today", "today")}" else "${days[0]} to ${days[1].replace("Today", "today")}"
}

/** A finished book: what everybody thought of it, and what stays. */
class FinishedScreen(host: MainActivity, clubId: String, private val book: String) : InClubPage(host, clubId) {
    override val title get() = club?.book(book)?.title ?: "A finished book"
    private var said = ""
    private var page = 0

    override fun words(club: OnlineClub) = club.name + club.book(book)?.let { " · ${span(it.started, it.ended)}" }.orEmpty()

    override fun more(club: OnlineClub) = club.book(book)?.let { b -> listOf(Online.copy(club, b)?.path, Online.similar(club, b)?.path, Online.loading[b.hash], Online.sets(club, b).map { it.stamp }, said, page) }

    override fun LinearLayout.fill(club: OnlineClub) {
        val b = club.shelf.firstOrNull { it.id == book } ?: return addText("This book isn’t on the club shelf any more.", Type.TEXT, 14f)
        file(club, b)
        section("Ratings", 12f)
        if (uid in b.members) {
            val line = host.row()
            line.addView(host.label("Yours", Type.TEXT, bold = true), weight())
            line.addView(Stars(host, b.ratings[uid] ?: 0) { stars -> Online.act("rate", club) { put("book", b.id).put("stars", stars) } }, host.size(150f, TARGET))
            addView(line, host.size(-1f, TARGET).margins(host, top = 6f))
        }
        val others = b.ratings.filter { it.key != uid && it.value > 0 }.entries.toList()
        val pages = pageCount(others.size, ROWS)
        page = page.coerceIn(0, pages - 1)
        for ((who, stars) in others.drop(page * ROWS).take(ROWS)) {
            val line = host.row()
            line.addView(host.label(club.name(who), Type.TEXT), weight())
            line.addView(Stars(host, stars, null), host.size(150f, 26f))
            addView(line, host.size(-1f, 28f))
        }
        if (b.ratings.isEmpty()) grey(if (uid in b.members) "Tap a star. Nobody else has yet." else "Nobody rated it.", 6f)
        for (link in turnLink(page, pages) {
            page = it
            redraw()
        }) addView(link, host.size(-2f, TARGET))
        section("What stays", 14f)
        val copy = Online.copy(club, b)
        val sets = Online.sets(club, b)
        val notes = sets.filter { it.note.isNotEmpty() }.map { Pair(it.who, it.note) } + listOfNotNull(copy?.note?.takeIf { it.isNotEmpty() }?.let { Pair("You", it) })
        val marked = sets.sumOf { it.marked } + (copy?.let { store.highlights(it).size } ?: 0)
        person("Annotations", if (copy == null && b.marks > 0) "They show once the book is on this Nook" else if (marked == 0) "None" else if (marked == 1) "1" else "$marked", 46f) {
            if (copy != null && marked > 0) end(host.link("Open ›") { host.open(HighlightsScreen(host, copy)) })
        }
        addView(host.rule())
        person("Notes about the book", if (notes.isEmpty()) "None" else "${notes.size}", 46f) {
            if (notes.isNotEmpty()) end(host.link("Open ›") { host.open(TextScreen(host, "Notes", notes.joinToString("\n\n") { "${it.first}: ${it.second}" }, Tool.CLUB)) })
        }
        addView(host.rule())
        person("How it was chosen", if (b.wasChosen) "With the votes and comments" else "By the curator, without a vote", 46f) { end(host.link("Open ›") { host.open(StoryScreen(host, clubId, book)) }) }
        addView(host.rule())
        if (copy != null && uid in b.members) choice("Share my annotations", "With this club, for this book", Online.reads(clubId, book).shares == true && !store.reading(copy.key).kept, 12f) { Online.share(club, b, it) }
        else if (uid !in b.members) grey("The club read this before you joined. You can read what they wrote, but what you write isn’t added.", 12f)
    }

    private fun LinearLayout.file(club: OnlineClub, b: ClubBook) {
        val copy = Online.copy(club, b)
        val clubs = Online.clubCopy(b)
        val similar = Online.similar(club, b)
        val all = ArrayList<Pair<View, Float>>()
        if (copy != null) all.add(Pair(host.mainButton("Read") { host.read(copy) }, 100f))
        if (clubs != null && copy === clubs) all.add(Pair(host.button("Add to library") {
            Online.addToLibrary(copy) {
                said = it
                if (host.shows(this@FinishedScreen)) look()
            }
        }, 130f))
        if (clubs != null) all.add(Pair(host.confirmButton("Remove the club’s copy", "Tap again to remove") { Online.removeCopy(b) }, 170f))
        if (copy == null && similar != null) all.add(Pair(host.mainButton("Use my copy") { Online.useOwn(club, b, similar) }, 130f))
        if (copy == null && b.isThere && Online.loading[b.hash] == null) all.add(Pair(if (similar == null) host.mainButton("Get the book") { Online.getNow(club, b) } else host.button("Get the club’s") { Online.getNow(club, b) }, 130f))
        if (all.isNotEmpty()) buttons(8f, *all.toTypedArray())
        grey(when {
            said.isNotEmpty() -> said
            Online.loading[b.hash] != null -> "Getting the book, ${Online.loading[b.hash]}%"
            copy != null -> "What the club wrote shows in the book, and stays as it was."
            similar != null -> "You have “${similar.title}” by ${similar.authors}."
            b.isThere -> "The club keeps the file for 30 days after the end."
            else -> "The club doesn’t keep the file any more. With a copy of your own in the library, you can still see what was written."
        }, 8f, 2)
    }

    override fun onLeave() = Online.looked(clubId, book)

    private companion object {
        const val ROWS = 4
    }
}

/** Five stars. A tap on the last one that is black takes them away. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class Stars(context: Context, private var stars: Int, onPick: ((Int) -> Unit)?) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BLACK
        strokeWidth = context.dp(1f).toFloat()
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    init {
        contentDescription = "$stars of 5 stars"
        if (onPick != null) setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                val at = (event.x / (width / 5f)).toInt().coerceIn(0, 4) + 1
                stars = if (at == stars) 0 else at
                contentDescription = "$stars of 5 stars"
                EInk.invalidate(this, EInk.DU)
                onPick(stars)
            }
            true
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(WHITE)
        val cell = width / 5f
        val radius = minOf(cell, height.toFloat()) * 0.38f
        for (i in 0 until 5) {
            path.reset()
            for (k in 0 until 10) {
                val r = if (k % 2 == 0) radius else radius * 0.45f
                val angle = Math.PI * (k / 5.0 - 0.5)
                val x = cell * (i + 0.5f) + r * Math.cos(angle).toFloat()
                val y = height / 2f + r * Math.sin(angle).toFloat()
                if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            paint.style = if (i < stars) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
            canvas.drawPath(path, paint)
        }
    }
}

/** How a finished book was chosen, and what else was decided while the club read it. */
class StoryScreen(host: MainActivity, clubId: String, private val book: String) : InClubPage(host, clubId) {
    override val title = "How it was chosen"
    private var story: JSONObject? = null
    private var why = ""
    private var asked = false
    override fun words(club: OnlineClub) = "${club.book(book)?.title.orEmpty()} · ${club.name}"
    override fun more(club: OnlineClub) = listOf(story != null, why)

    override fun build(): View {
        val club = club
        val b = club?.book(book)
        if (!asked && club != null && b != null) {
            asked = true
            Online.story(club, b) { found, problem ->
                story = found
                why = problem
                if (host.shows(this)) look()
            }
        }
        return super.build()
    }

    override fun LinearLayout.fill(club: OnlineClub) {
        val story = story ?: return addText(why.ifEmpty { "One moment…" }, Type.TEXT, 14f, lines = 2)
        val how = story.optJSONObject("how")?.let { Decision(it) }
        val by = story.optJSONObject("book")?.text("by").orEmpty()
        section("The choice", 4f, *if (how == null) emptyArray() else arrayOf<View>(host.link("Open ›") { host.open(DecisionScreen(host, clubId, how.id, how)) }))
        if (how == null) addText("${club.name(by)} chose it as the curator.", Type.TEXT, 8f)
        else addText("${if (how.books.size == 1) "One book" else "${how.books.size} books"} in the vote, ${how.voted} of ${how.of} voted, ${if (how.comments.size == 1) "1 comment" else "${how.comments.size} comments"}.", Type.TEXT, 8f, lines = 2)
        val goal = Goal.of(story.optJSONObject("target"))
        section("While you read it", 18f)
        if (goal != null) addText("The target at the end: ${goalText(goal).replaceFirstChar { it.lowercase() }}", Type.TEXT, 8f)
        val decided = story.optJSONArray("decided").objects().map { Decision(it) }
        if (decided.isEmpty()) addText("Nothing else was decided.", Type.TEXT, 8f, GREY)
        rows(decided.takeLast(ROWS)) { d ->
            // With the title of this book, and not of the one the club reads now.
            person(changeText(d.kind, d.goal, d.to, d.who, club.book(book)?.title.orEmpty()) { club.name(it) }, "${outcomeText(d)} · ${pastDay(d.at, now)}", 52f)
        }
    }

    private companion object {
        const val ROWS = 7
    }
}
