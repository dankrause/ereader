package dev.personal.nooklauncher.club

import android.text.InputType
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.scriptSection
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.pageCount
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update

/** Who is in a club besides you, for a line of text. */
fun Group.othersText(most: Int = 4) = namesText(present.filter { it.id != Club.id }.map { it.person }, most)

/** One of your book clubs: what it reads, and who is in it. */
class GroupScreen(host: MainActivity, private val id: String) : TogetherPage(host) {
    private lateinit var area: FrameLayout
    private var shown = ""
    private var readPage = 0
    private var page = 0

    private fun group() = Groups.find(id)?.takeIf { it.part(Club.id) == Part.JOINED }

    override fun build(): View {
        val screen = host.page()
        val group = group()
        screen.addView(host.header(group?.name ?: "Book club", { host.back() }))
        if (group == null) {
            screen.addText("You aren’t in this club any more.", Type.TEXT, 12f)
            return screen
        }
        area = FrameLayout(host)
        screen.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val links = host.row()
        links.addView(host.link("Invite people ›") { host.open(GroupInviteScreen(host, id)) }, host.size(-2f, TARGET))
        links.addView(host.link("Change the name ›") { host.open(GroupNameScreen(host, id)) }, host.size(-2f, TARGET).margins(host, left = 26f))
        links.addView(host.link("Leave ›") { host.open(GroupLeaveScreen(host, id)) }, host.size(-2f, TARGET).margins(host, left = 26f))
        screen.addView(links, host.size(-1f, TARGET).apply { bottomMargin = host.dp(14f) })
        fill(group)
        return screen
    }

    private fun others(group: Group) = group.present.filter { it.id != Club.id }

    private fun state(group: Group) = listOf(readPage, page, group.name, others(group).map { it.name + detail(it) }, Groups.readings(id).map { it.id + it.part(Club.id) + text(it) }).joinToString("|")

    private fun fill(group: Group) {
        shown = state(group)
        val column = host.column()
        val reads = Groups.readings(id)
        val pages = pageCount(reads.size, READS)
        readPage = readPage.coerceIn(0, pages - 1)
        val links = ArrayList<View>()
        if (pages > 1) links.add(host.link("Page ${readPage + 1} of $pages ›") {
            readPage = (readPage + 1) % pages
            host.change(area) { fill(group) }
        })
        links.add(host.link("Read a book ›") { pick(group) })
        column.addView(host.scriptSection("Reading", *links.toTypedArray()), host.size(-1f, 36f).margins(host, top = 6f))
        if (reads.isEmpty()) column.addText("Nothing yet. Pick one of your books, and everybody in the club can get it and read along.", Type.TEXT, 8f, GREY, 2)
        reads.drop(readPage * READS).take(READS).forEachIndexed { i, circle ->
            if (i > 0) column.addView(host.rule())
            val invited = circle.part(Club.id) == Part.INVITED
            val open = { host.open(if (invited) InvitationScreen(host, circle.id) else CircleScreen(host, circle.id)) }
            column.person(circle.book.title, text(circle), ROW) {
                if (invited) addView(host.mainButton("Look") { open() }, host.size(92f, TARGET)) else {
                    addView(host.link("Open ›") { open() }, host.size(-2f, TARGET))
                    setOnClickListener { open() }
                }
            }
        }
        val people = others(group)
        val all = pageCount(people.size, PEOPLE)
        page = page.coerceIn(0, all - 1)
        val turn = if (all > 1) arrayOf<View>(host.link("Page ${page + 1} of $all ›") { turnTo((page + 1) % all) }) else emptyArray()
        column.addView(host.scriptSection("People", *turn), host.size(-1f, 36f).margins(host, top = 20f))
        if (people.isEmpty()) column.addText("Only you so far.", Type.TEXT, 8f, GREY)
        people.drop(page * PEOPLE).take(PEOPLE).forEachIndexed { i, one ->
            if (i > 0) column.addView(host.rule())
            column.person(one.person, detail(one), ROW)
        }
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun text(circle: Circle): String {
        val reading = circle.readers.filter { it.part == Part.JOINED && it.id != Club.id }.map { it.person }
        if (circle.part(Club.id) == Part.INVITED) return if (reading.isEmpty()) "New" else "New · ${namesText(reading, 4)} ${if (reading.size == 1) "reads" else "read"} it"
        val new = Together.news(circle).values.sum()
        return (if (reading.isEmpty()) "Only you so far" else "You and ${namesText(reading, 4)}") + if (new == 0) "" else if (new == 1) " · 1 new annotation" else " · $new new annotations"
    }

    private fun detail(one: Reader) = when {
        one.part == Part.INVITED -> "Invited, not answered yet"
        Club.nook(one.id) != null -> "Here now"
        else -> "In the club"
    }

    private fun pick(group: Group) = host.open(PickScreen(host, "Read a book") { host.open(ReadTogetherScreen(host, it, club = group)) })

    private fun turnTo(to: Int) {
        page = to
        group()?.let { host.change(area) { fill(it) } }
    }

    override fun turn(direction: Int) {
        val all = pageCount(group()?.let { others(it).size } ?: 0, PEOPLE)
        if (page + direction in 0 until all) turnTo(page + direction)
    }

    override fun onBooks() = onClub()

    override fun onClub() {
        val group = group() ?: return
        if (::area.isInitialized && state(group) != shown) host.change(area) { fill(group) }
    }

    private companion object {
        const val READS = 4
        const val PEOPLE = 4
        const val ROW = 50f
    }
}

/** Somebody asks you into a club. */
class GroupInvitationScreen(host: MainActivity, private val id: String) : TogetherPage(host) {
    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Invitation", { host.back() }))
        val group = Groups.find(id)
        if (group == null || group.part(Club.id) != Part.INVITED) {
            screen.addText("This invitation has been answered.", Type.TEXT, 12f)
            return screen
        }
        val from = group.find(group.from)?.person ?: "Somebody"
        screen.addSubtitle("From $from")
        screen.addText(group.name, Type.BOOK, 18f, lines = 2)
        screen.addText("With ${group.othersText(8)}", Type.TEXT, 10f, lines = 3)
        screen.addText("You see which books the club reads, and decide about each whether to read along. The people in it see your name.", Type.LABEL, 18f, GREY, 3)
        val buttons = host.row()
        buttons.addView(host.mainButton("Join") {
            Groups.join(id)
            host.back()
            host.open(GroupScreen(host, id))
        }, host.size(140f, ACTION))
        buttons.addView(host.button("No, thanks") {
            Groups.leave(id)
            host.back()
        }, host.size(130f, ACTION).margins(host, left = 10f))
        screen.addView(buttons, host.size(-1f, ACTION).margins(host, top = 26f))
        return screen
    }
}

/** Names a new club, or another name for one of yours. */
class GroupNameScreen(host: MainActivity, private val id: String? = null) :
    ClubFieldScreen(host, if (id == null) "New club" else "Name of the club", "Everybody in the club sees it.", "Name", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) {
    override val start get() = id?.let { Groups.find(it)?.name }.orEmpty()
    override val action = if (id == null) "Begin" else "Save"

    override fun use(text: String) {
        if (text.isBlank()) return say("Give it a name first.")
        if (id != null) {
            Groups.rename(id, text)
            return host.back()
        }
        val new = Groups.begin(text)
        host.back()
        host.open(GroupScreen(host, new))
        if (Club.members.all.isNotEmpty()) host.open(GroupInviteScreen(host, new))
    }
}

/** Asks members into a club. */
class GroupInviteScreen(host: MainActivity, private val id: String) : TogetherPage(host) {
    private val guests = Club.members.all.filter { Groups.find(id)?.part(it.id) == Part.LEFT }.map { Guest(it.id, it.name) }
    private val chosen = HashSet<String>()
    private lateinit var go: TextView

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Invite people", { host.back() }))
        screen.addSubtitle(Groups.find(id)?.name.orEmpty())
        if (guests.isEmpty()) screen.addText(if (Club.members.all.isEmpty()) "You haven’t connected with anybody yet." else "Everybody you are connected with is invited already.", Type.TEXT, 14f, lines = 2)
        else {
            val list = GuestList(host, guests.map { Choice(it.id, personOfGuest(it), if (Club.nook(it.id) != null) "Here now" else "Not here") }, { it.id in chosen }) { choice, on ->
                if (on) chosen.add(choice.id) else chosen.remove(choice.id)
                go.update(goText())
            }
            screen.addView(list.view, host.size(-1f, list.height))
            go = host.mainButton(goText()) { go() }
            screen.addView(go, host.size(220f, ACTION).margins(host, top = 24f))
        }
        screen.addText("Somebody far away gets an invitation as a text. Write it on the Nook’s web page, under “Nook”.", Type.LABEL, 20f, GREY, 2)
        return screen
    }

    private fun goText() = invitesText(chosen.size)

    private fun go() {
        if (chosen.isEmpty()) return
        Groups.invite(id, guests.filter { it.id in chosen })
        host.back()
    }
}

/** The way out of a club. */
class GroupLeaveScreen(host: MainActivity, private val id: String) : TogetherPage(host) {
    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Leave", { host.back() }))
        screen.addSubtitle(Groups.find(id)?.name.orEmpty())
        screen.addText("You also stop reading the club’s books together. Everybody keeps what they have: they your annotations, and you the books and theirs. Your other clubs hear nothing of it.", Type.TEXT, 16f, lines = 4)
        screen.addView(host.confirmButton("Leave the club", "Tap again to leave") {
            Groups.leave(id)
            host.back(2)
        }, host.size(200f, TARGET).margins(host, top = 24f))
        return screen
    }
}
