package dev.personal.nooklauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** Wait this long before touching a second area, or Android merges both into one big e-ink update. */
const val NEXT_UPDATE_MS = 250L

/** Changes this view in an update of its own, after the one that is under way. A view that isn't on screen yet is part of that one. */
fun View.nextUpdate(change: () -> Unit) {
    if (width == 0) change() else postDelayed(change, NEXT_UPDATE_MS)
}

fun pageCount(items: Int, perPage: Int) = maxOf(1, (items + perPage - 1) / perPage)

/** Previous, "Page n of m", Next. Stays the same height when there is only one page, so the layout never jumps. */
@SuppressLint("ViewConstructor")
class PagerBar(context: Context, private val what: String = "Page", onTurn: (Int) -> Unit) : LinearLayout(context) {
    private val previous = context.link("‹ Previous") { onTurn(-1) }
    private val next = context.link("Next ›") { onTurn(1) }.apply {
        gravity = Gravity.CENTER_VERTICAL or Gravity.END
    }
    private val position: TextView = context.label("", Type.LABEL).apply { gravity = Gravity.CENTER }

    init {
        gravity = Gravity.CENTER_VERTICAL
        addView(previous, context.size(110f, TARGET))
        addView(position, weight())
        addView(next, context.size(110f, TARGET))
        show(0, 1)
    }

    /** [more]: there are further pages that haven't been loaded yet. */
    fun show(page: Int, count: Int, more: Boolean = false) {
        position.update(if (count > 1 || more) "$what ${page + 1} of $count${if (more) "+" else ""}" else "")
        previous.visibility = if (page > 0) View.VISIBLE else View.INVISIBLE
        next.visibility = if (page < count - 1 || more) View.VISIBLE else View.INVISIBLE
    }
}

/** Reports its height once it is known, for screens that fit their rows to the space. */
@SuppressLint("ViewConstructor")
class MeasuredBox(context: Context, private val onHeight: (Int) -> Unit) : FrameLayout(context) {
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Not during layout: adding views there would be ignored.
        if (h != oldh) post { onHeight(h) }
    }
}
