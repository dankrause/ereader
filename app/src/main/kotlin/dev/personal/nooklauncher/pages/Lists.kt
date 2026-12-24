package dev.personal.nooklauncher.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import dev.personal.nooklauncher.books.Book
import dev.personal.nooklauncher.books.CoverSize
import dev.personal.nooklauncher.books.Covers
import dev.personal.nooklauncher.books.LetterGroup
import dev.personal.nooklauncher.ui.BLACK
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.SwapGroup
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.textPainter
import dev.personal.nooklauncher.ui.weight

/** What pages with a list of books or names share. */

/** Covers in a list with one book per row. */
fun Context.listCover() = CoverSize(dp(52f), dp(76f))

/** A book in such a list. What goes at the end of the row is added by the page. */
fun Context.bookRow(cover: View, title: String, authors: String, more: String): LinearLayout {
    val line = row()
    val stand = FrameLayout(this)
    stand.addView(cover, FrameLayout.LayoutParams(cover.layoutParams.width, cover.layoutParams.height, Gravity.CENTER))
    line.addView(stand, size(52f, -1f))
    val names = column()
    names.addView(text(title, Type.ROW, 2, bold = true))
    names.addText(authors, Type.LABEL, 4f)
    names.addText(more, Type.SMALL, 3f, GREY)
    line.addView(names, weight().margins(this, left = 15f, right = 10f))
    return line
}

/** Buttons above the pager that jump to a part of an alphabetical list. The one for the page in view is black. */
@SuppressLint("ViewConstructor")
class LetterStrip(context: Context, private val onJump: (Int) -> Unit) : FrameLayout(context) {
    private var groups: List<LetterGroup> = emptyList()
    private var buttons: SwapGroup? = null
    /** The last one tapped and the page it led to, which may begin with the end of the group before it. */
    private var tapped: LetterGroup? = null
    private var tappedAt = -1

    init {
        visibility = View.GONE
    }

    fun isOther(all: List<LetterGroup>) = all != groups

    /** Takes no space without groups. */
    fun show(all: List<LetterGroup>, firstItem: Int) {
        visibility = if (all.isEmpty()) View.GONE else View.VISIBLE
        val tap = tapped
        if (tap != null && tappedAt < 0) tappedAt = firstItem
        val selected = if (tap != null && tappedAt == firstItem && tap in all) all.indexOf(tap)
        else {
            tapped = null
            maxOf(0, all.indexOfLast { it.start <= firstItem })
        }
        if (all == groups) {
            buttons?.show(selected)
            return
        }
        groups = all
        removeAllViews()
        buttons = if (all.isEmpty()) null else SwapGroup(context, all.map { context.textPainter(it.label, Type.LABEL) }, all.map { 1f }, selected) {
            tapped = all[it]
            tappedAt = -1
            onJump(all[it].start)
        }.also { addView(it, LayoutParams(MATCH, MATCH)) }
    }

    companion object {
        const val MOST = 9
        const val HEIGHT = 32f
        /** Between the list and the buttons. */
        const val GAP = 6f
    }
}

/** The "•••" at the end of a row, reaching into the margin. */
fun Context.dots(onClick: () -> Unit) = View(this).apply {
    background = Dots(dp(1f).toFloat())
    layoutParams = size(40f, -1f).apply { rightMargin = -dp(10f) }
    setOnClickListener { onClick() }
}

private class Dots(private val unit: Float) : ColorDrawable(0) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BLACK }

    override fun draw(canvas: Canvas) {
        for (i in -1..1) canvas.drawCircle(bounds.exactCenterX() + 6 * i * unit, bounds.exactCenterY(), 2 * unit, paint)
    }
}

fun Context.coverView(book: Book, box: CoverSize) = ImageView(this).apply {
    val cover = Covers.get(context, book, box)
    setImageBitmap(cover)
    scaleType = ImageView.ScaleType.FIT_XY
    layoutParams = LinearLayout.LayoutParams(cover.width, cover.height)
}

/** A row in a list, and its height in dp. */
class ListRow(val height: Float, val view: () -> View)

/** As many rows on each page as fit in full. */
fun List<ListRow>.intoPages(room: Float): List<List<ListRow>> {
    val pages = ArrayList<ArrayList<ListRow>>()
    var left = 0f
    for (row in this) {
        if (row.height > left) {
            pages.add(ArrayList())
            left = room
        }
        pages[pages.size - 1].add(row)
        left -= row.height
    }
    return pages
}
