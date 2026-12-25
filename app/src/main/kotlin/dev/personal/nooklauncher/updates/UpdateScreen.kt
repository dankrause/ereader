package dev.personal.nooklauncher.updates

import android.content.Intent
import android.provider.Settings
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.momentText
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addSubtitle
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.ON_OFF
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.OnOff
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight

/** The versions on this Nook, and the way to a newer one. */
class UpdateScreen(host: MainActivity) : Screen(host) {
    private lateinit var area: FrameLayout
    private lateinit var state: TextView
    /** What the area was built for. */
    private var shown: List<Any?> = emptyList()

    override val tool = Tool.SETTINGS

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Updates", { host.back() }))
        screen.addSubtitle("Launcher ${Updates.launcherName}" + Updates.barName?.let { " · Status bar $it" }.orEmpty())
        val daily = host.row()
        daily.addView(host.label("Look for new versions once a day", Type.LABEL), weight())
        daily.addView(OnOff(host, Updates.looks) { Updates.looks = it }, host.size(ON_OFF, TARGET))
        screen.addView(daily, host.size(-1f, TARGET).margins(host, top = 18f))
        state = host.label(stateText(), Type.TEXT).apply { maxLines = 3 }
        screen.addView(state, host.size(-1f, 60f).margins(host, top = 24f))
        area = FrameLayout(host)
        fill()
        screen.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
        return screen
    }

    private fun now() = listOf(Updates.found, Updates.step == Updates.Step.NONE, Updates.isAllowed)

    private fun fill() {
        shown = now()
        val release = Updates.found
        val idle = Updates.step == Updates.Step.NONE
        val column = host.column()
        if (idle) {
            val buttons = host.row()
            if (release != null) buttons.addView(host.mainButton("Install") { Updates.install() }, host.size(120f, TARGET).margins(host, right = 12f))
            buttons.addView(host.button("Look now") { Updates.look() }, host.size(120f, TARGET))
            column.addView(buttons, host.size(-1f, TARGET))
        }
        if (release != null) {
            if (release.launcher != null && !Updates.isAllowed) {
                column.addText("Android doesn’t allow this yet. Open its security settings and turn on “Unknown sources”.", Type.TEXT, 16f, lines = 2)
                column.addView(host.button("Open security settings") { host.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }, host.size(200f, TARGET).margins(host, top = 8f))
            }
            column.addText(how(release), Type.LABEL, 16f, GREY, 4)
            if (release.news.isNotEmpty()) {
                column.addView(host.label("What is new", Type.ROW, bold = true), host.size(-1f, -2f).margins(host, top = 28f))
                column.addText(release.news, Type.TEXT, 8f, lines = 16)
            }
        }
        area.removeAllViews()
        area.addView(column)
    }

    private fun how(release: Release) = when {
        release.launcher == null -> "The status bar is a part of the system, so SuperSU asks: tap Grant within 10 seconds. Then the Nook restarts."
        else -> "Android asks once more. When it is done, tap Open. If Android asks for the home app, choose Nook Launcher, then Always." +
            if (release.bar != null) " The status bar comes after that, on this page." else ""
    } + " Your books, notes and settings stay."

    private fun stateText() = when (Updates.step) {
        Updates.Step.LOOKING -> "Looking…"
        Updates.Step.FETCHING -> "Downloading, ${Updates.percent}%"
        Updates.Step.INSTALLING -> "Installing. When SuperSU asks, tap Grant."
        Updates.Step.NONE -> {
            val release = Updates.found
            when {
                Updates.problem.isNotEmpty() -> Updates.problem
                release != null -> "New: ${release.words()}"
                Updates.looked == 0L -> "Not looked yet"
                else -> "This is the latest version. Last looked ${momentText(host, Updates.looked)}"
            }
        }
    }

    override fun onUpdates() {
        if (!::state.isInitialized) return
        state.update(stateText())
        if (shown != now()) host.change(area) { fill() }
    }
}

/** The versions in it, for people. */
fun Release.words() = listOfNotNull(launcher?.let { "launcher ${it.name}" }, bar?.let { "status bar ${it.name}" }).joinToString(" and ")
