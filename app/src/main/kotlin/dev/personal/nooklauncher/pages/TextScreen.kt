package dev.personal.nooklauncher.pages

import android.view.View
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.ui.MeasuredBox
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.nextUpdate

/** All of a long text, page by page. */
class TextScreen(host: MainActivity, private val title: String, private val text: String, override val tool: Tool) : Screen(host) {
    private var pages: List<String> = emptyList()
    private var page = 0
    private var view: TextView? = null
    private lateinit var pager: PagerBar
    private lateinit var area: MeasuredBox

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header(title, { host.back() }))
        area = MeasuredBox(host) { paginate(it) }
        pager = PagerBar(host) { turn(it) }
        screen.addPages(area, pager, top = 8f)
        return screen
    }

    /** Splits the text at line ends, so a page never cuts through a line. */
    private fun paginate(height: Int) {
        val shown = host.text(text, Type.MEDIUM, Int.MAX_VALUE, 1.2f).apply { ellipsize = null }
        area.removeAllViews()
        area.addView(shown)
        view = shown
        // The text has to be laid out once to know where its lines break.
        shown.post {
            val layout = shown.layout ?: return@post
            val found = ArrayList<String>()
            var first = 0
            while (first < layout.lineCount) {
                var last = first
                while (last + 1 < layout.lineCount && layout.getLineBottom(last + 1) - layout.getLineTop(first) <= height) last++
                found.add(text.substring(layout.getLineStart(first), layout.getLineEnd(last)).trim('\n'))
                first = last + 1
            }
            pages = found
            page = page.coerceIn(0, maxOf(0, found.size - 1))
            if (found.size > 1) shown.text = found[page]
            pager.show(page, maxOf(1, found.size))
        }
    }

    override fun turn(direction: Int) {
        val target = page + direction
        if (target !in pages.indices) return
        page = target
        host.change(area) {
            view?.text = pages[page]
            pager.nextUpdate { pager.show(page, pages.size) }
        }
    }
}
