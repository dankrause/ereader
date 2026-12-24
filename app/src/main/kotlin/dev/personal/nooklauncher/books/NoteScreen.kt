package dev.personal.nooklauncher.books

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.StillCursorEditText
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.hideKeyboard
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.showKeyboard
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.size

/** Edits a note, of a book or of a passage in it. Leaving in any way saves it, except "Discard changes". */
class NoteScreen(
    host: MainActivity, private val subtitle: String, private var saved: String, override val tool: Tool? = Tool.LIBRARY, private val title: String = "My note", private val save: (String) -> Unit
) : Screen(host) {
    private var discard = false
    private lateinit var editor: EditText

    override fun build(): View {
        editor = StillCursorEditText(host).apply {
            setText(saved)
            setSelection(saved.length)
            gravity = Gravity.TOP
            setPadding(host.dp(12f), host.dp(10f), host.dp(12f), host.dp(10f))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setHorizontallyScrolling(false)
        }
        val screen = host.page()
        screen.addView(host.header(title, { host.back() }, host.link("Discard changes") {
            discard = true
            host.back()
        }))
        screen.addSubtitle(subtitle)
        // Fixed height: the stock keyboard covers the rest.
        screen.addView(editor, host.size(-1f, EDITOR_HEIGHT))
        editor.showKeyboard()
        return screen
    }

    override fun onLeave() {
        // Left again before the page was even drawn.
        if (!::editor.isInitialized) return
        editor.hideKeyboard()
        val text = editor.text.toString().trim()
        if (discard || text == saved) return
        saved = text
        save(text)
    }

    private companion object {
        const val EDITOR_HEIGHT = 338f
    }
}

