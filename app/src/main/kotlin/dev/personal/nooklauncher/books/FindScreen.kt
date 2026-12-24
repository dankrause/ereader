package dev.personal.nooklauncher.books

import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.field
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.hideKeyboard
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.showKeyboard
import dev.personal.nooklauncher.ui.ACTION
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight

/** Searches your own books. Only on request: results that change with every letter would keep the screen busy. */
class FindScreen(host: MainActivity) : Screen(host) {
    private var words = ""
    private lateinit var field: EditText
    private lateinit var message: TextView

    override val tool = Tool.LIBRARY

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Search", { host.back() }))
        message = screen.addSubtitle(HINT)
        field = host.field(words, InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEARCH) { find() }
        val line = host.row()
        // Typing replaces the last search; a tap in the field keeps it.
        field.selectAll()
        line.addView(field, weight(1f, host.dp(ACTION)))
        line.addView(host.mainButton("Search") { find() }, host.size(90f, ACTION).margins(host, left = 10f))
        screen.addView(line, host.size(-1f, ACTION).margins(host, top = 10f))
        field.showKeyboard()
        return screen
    }

    private fun find() {
        words = field.text.toString().trim()
        if (words.isEmpty()) return
        val scope = Scope.Found(words)
        if (store.books.any { scope.has(it) }) host.open(LibraryScreen(host, scope))
        else message.update("Nothing found for “$words”.")
    }

    override fun onLeave() {
        if (!::field.isInitialized) return
        words = field.text.toString()
        field.hideKeyboard()
    }

    private companion object {
        const val HINT = "Titles, authors, series, subjects, shelves, tags and your notes"
    }
}
