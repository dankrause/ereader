package dev.personal.nooklauncher.pages

import android.annotation.SuppressLint
import android.content.Context
import android.text.Layout
import android.text.StaticLayout
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.device.cutToLines
import dev.personal.nooklauncher.ui.BLACK
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update

/**
 * Texts above buttons, in a column of fixed height. When all of it together is too tall, the texts give up lines, so
 * that the buttons at the bottom always have their place.
 */
@SuppressLint("ViewConstructor")
class FittedColumn(context: Context) : LinearLayout(context) {
    private class Giving(val view: TextView, val value: String, val most: Int, val least: Int, val rank: Int)

    private val giving = ArrayList<Giving>()

    init {
        orientation = VERTICAL
    }

    /** Adds a text of up to [most] lines, unless it is empty. The highest [rank] gives up lines first, until [least] are left. */
    fun addGiving(value: String, size: Float, top: Float, most: Int, least: Int, rank: Int, color: Int = BLACK, bold: Boolean = false) {
        if (value.isEmpty()) return
        val view = context.text(value, size, most, bold = bold, color = color)
        addView(view, context.size(-1f, -2f).margins(context, top = top))
        giving.add(Giving(view, value, most, least, rank))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) fit(widthMeasureSpec, MeasureSpec.getSize(heightMeasureSpec))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** Counts from the texts themselves, not from what they show now, so that lines come back when there is room again. */
    private fun fit(widthSpec: Int, height: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        var room = height
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE || giving.any { it.view === child }) continue
            measureChildWithMargins(child, widthSpec, 0, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), 0)
            val place = child.layoutParams as LayoutParams
            room -= child.measuredHeight + place.topMargin + place.bottomMargin
        }
        val wanted = giving.map {
            val lines = StaticLayout(it.value, it.view.paint, width, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false).lineCount
            TextLines(minOf(lines, it.most), it.least, it.view.lineHeight, (it.view.layoutParams as LayoutParams).topMargin, it.rank)
        }
        linesThatFit(wanted, room).forEachIndexed { i, lines ->
            val view = giving[i].view
            // Only what differs, because each of these asks for a new layout.
            val shown = if (lines == 0) View.GONE else View.VISIBLE
            if (view.visibility != shown) view.visibility = shown
            if (lines == 0) return@forEachIndexed
            if (view.maxLines != lines) view.maxLines = lines
            view.update(cutToLines(giving[i].value, view.paint, width, lines))
        }
    }
}

/** A text that takes [lines] and can do with [least]. The gap above it goes with its last line. */
class TextLines(val lines: Int, val least: Int, val lineHeight: Int, val gap: Int, val rank: Int)

/** How many lines each text keeps so that all fit in [room]. The highest rank gives up all it can before the next one does. */
fun linesThatFit(texts: List<TextLines>, room: Int): List<Int> {
    val kept = texts.map { it.lines }.toIntArray()
    fun height() = texts.indices.sumOf { if (kept[it] == 0) 0 else kept[it] * texts[it].lineHeight + texts[it].gap }
    for (i in texts.indices.sortedByDescending { texts[it].rank }) {
        while (kept[i] > texts[i].least && height() > room) kept[i]--
    }
    return kept.toList()
}
