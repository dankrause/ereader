package dev.personal.nooklauncher.wikipedia

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.weight

/** The lines a summary has, also when it is shorter, so that the panel keeps its height with another match. */
private const val LINES = 6
/** Other matches below it. */
private const val OTHERS = 3

/** The first of these articles with its summary, and the next ones to choose from. [onPick] gets the number of one of them. */
fun LinearLayout.addSummary(articles: List<Article>, onClose: () -> Unit, onPick: (Int) -> Unit) {
    val shown = articles[0]
    val head = context.row()
    head.addView(context.label(shown.title, Type.BOOK, bold = true), weight())
    head.addView(context.link("Close", onClose), context.size(-2f, TARGET).margins(context, left = 16f))
    addView(head, context.size(-1f, TARGET))
    addText(shown.about, Type.TEXT, 2f, GREY)
    val summary = context.text(shown.summary.ifEmpty { "Wikipedia has no summary for this article." }, Type.MEDIUM, LINES)
    summary.minLines = LINES
    addView(summary, context.size(-1f, -2f).margins(context, top = 8f))
    val others = articles.drop(1).take(OTHERS)
    if (others.isNotEmpty()) {
        addText("Other matches", Type.LABEL, 12f, GREY)
        others.forEachIndexed { i, article ->
            addView(context.rule(), context.size(-1f, 1f).margins(context, top = if (i == 0) 6f else 0f))
            addView(match(article) { onPick(i + 1) }, context.size(-1f, TARGET))
        }
        addView(context.rule())
    }
    addText("From Wikipedia, CC BY-SA 4.0", Type.SMALL, 14f, GREY)
}

/** The title gets the space it needs; what the article is about, the rest. */
private fun LinearLayout.match(article: Article, onClick: () -> Unit): View {
    val line = context.row()
    val names = context.row()
    names.addView(context.label(article.title, Type.MEDIUM, bold = true))
    names.addView(context.label(article.about, Type.SMALL, color = GREY), weight().margins(context, left = 10f))
    line.addView(names, weight())
    line.addView(context.label("›", Type.LARGE).apply { gravity = Gravity.END }, context.size(20f, -2f))
    line.setOnClickListener { onClick() }
    return line
}
