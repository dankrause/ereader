package dev.personal.nooklauncher.settings

import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.current
import dev.personal.nooklauncher.device.LockScreen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.ui.LightStepper
import dev.personal.nooklauncher.ui.ON_OFF
import dev.personal.nooklauncher.ui.OnOff
import dev.personal.nooklauncher.ui.StatusBar
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight
import dev.personal.nooklauncher.updates.UpdateScreen
import dev.personal.nooklauncher.updates.Updates
import dev.personal.nooklauncher.updates.words
import java.util.Date
import java.util.TimeZone

/** The light, how pages change, and what shows while the Nook sleeps. */
class ScreenOptionsScreen(host: MainActivity, tool: Tool? = Tool.SETTINGS) : SettingsPage(host, tool) {
    override fun build(): View = titled("Screen").apply { addView(columns(light(), lock())) }

    private fun light() = host.column().apply {
        section("Light and sleep")
        item(setting("Frontlight", LightStepper(host), STEPPER))
        item(setting("Turn off after", steps(Words.TIMEOUTS, Words::timeout, { Settings.System.getInt(host.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 300_000) }) {
            Settings.System.putInt(host.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, it)
        }, STEPPER))
        section("Page changes")
        item(setting("Full flash every", steps(Words.FLASHES, Words::flash, { prefs.flashEvery }) { prefs.flashEvery = it }, STEPPER))
        item(toggle("Blank before drawing", prefs.blankFirst) { prefs.blankFirst = it })
        item(host.button("Clear the screen now") { host.flash() })
    }

    private fun lock() = host.column().apply {
        section("Lock screen")
        lateinit var about: TextView
        item(group(listOf("Pictures", "Current book"), if (LockScreen.showsCover(host)) 1 else 0) {
            store.setLockScreenCover(it == 1)
            about.update(lockText())
        })
        about = note(lockText(), lines = 4)
        // The place of the longest text, so that nothing below moves.
        about.minLines = 4
        choice("Next picture", listOf("Every time", "Once a day"), if (LockScreen.isDaily(host)) 1 else 0, 8f, listOf(1f, 1f)) { LockScreen.setDaily(host, it == 1) }
    }

    private fun lockText(): String {
        if (LockScreen.showsCover(host)) {
            val book = store.current()
            return if (book != null) "The cover of the book you’re reading: ${book.title}"
            else "The cover of the book you’re reading. No book is started, so the pictures show for now."
        }
        return when (val count = LockScreen.images().size) {
            0 -> "No pictures in the “${LockScreen.folder.name}” folder, so the Nook’s own ones show"
            1 -> "1 picture from the “${LockScreen.folder.name}” folder"
            else -> "$count pictures in turn, from the “${LockScreen.folder.name}” folder"
        }
    }
}

class ClockOptionsScreen(host: MainActivity, tool: Tool? = Tool.SETTINGS) : SettingsPage(host, tool) {
    private lateinit var clock: TextView

    override fun build(): View = titled("Date and time").apply { addView(columns(setting(), looks())) }

    private fun setting() = host.column().apply {
        section("Set the clock")
        clock = note(clockText())
        lateinit var network: OnOff
        network = OnOff(host, Clock.isAutomatic(host)) { on ->
            background({ Clock.setAutomatic(on) }) { ok ->
                if (!ok) {
                    network.show(!on)
                    clock.update("Could not change this setting")
                }
            }
        }
        item(setting("Set from the network", network, ON_OFF))
        val buttons = host.row()
        buttons.addView(host.button("Sync now") {
            clock.update("Asking the time server…")
            background({ Clock.sync(host) }) { clock.update(it) }
        }.tight(), weight(1f, host.dp(TARGET)))
        buttons.addView(host.button("Set by hand") { host.open(ClockScreen(host, tool)) }.tight(), weight(1f, host.dp(TARGET)).margins(host, left = 8f))
        item(buttons)
        item(setting("Time zone", host.link(Zones.city(TimeZone.getDefault().id) + " ›") { host.open(ZoneScreen(host, tool)) }.apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
        }, 130f))
    }

    private fun looks() = host.column().apply {
        section("How it looks")
        item(toggle("24-hour clock", DateFormat.is24HourFormat(host)) { on ->
            Settings.System.putString(host.contentResolver, Settings.System.TIME_12_24, if (on) "24" else "12")
            clock.update(clockText())
            host.refreshStatus()
        })
        choice("Status bar shows", listOf("Time", "Day and time"), if (StatusBar.showsDay(host)) 1 else 0) {
            StatusBar.setShowsDay(host, it == 1)
            host.refreshStatus()
        }
    }

    private fun clockText() = Date().let { DateFormat.getMediumDateFormat(host).format(it) + ", " + DateFormat.getTimeFormat(host).format(it) }
}

/** New versions, the copy of your notes, and how this page of the Nook belongs to the rest of it. */
class SystemScreen(host: MainActivity, tool: Tool? = Tool.SETTINGS) : SettingsPage(host, tool) {
    private lateinit var state: TextView
    private lateinit var look: TextView

    override fun build(): View = titled("Updates and system").apply { addView(columns(updates(), backup())) }

    private fun updates() = host.column().apply {
        section("Updates")
        note("Version ${Updates.launcherName}" + Updates.barName?.let { " · status bar $it" }.orEmpty())
        // The place of two lines, so that nothing below moves.
        state = note(UpdateScreen.stateText(host), 2f, 2).apply { minLines = 2 }
        item(toggle("Look once a day", Updates.looks) { Updates.looks = it })
        look = host.button(lookText()) { if (Updates.found == null) Updates.look() else host.open(UpdateScreen(host, tool)) }
        item(look)

        section("Status bar")
        if (!StockBar.canReplace(host)) note("The status bar app is not installed") else {
            val replaced = StockBar.isReplaced(host)
            val bar = note(if (replaced) "Ours everywhere" else "Stock bar in the reader")
            item(host.confirmButton(if (replaced) "Use the stock bar (restarts)" else "Use ours everywhere (restarts)", "Tap again to restart the Nook") {
                bar.update("Restarting the Nook…")
                background({ StockBar.replace(host, !replaced) }) { bar.update("Not switched. If SuperSU asks, tap Grant.") }
            }.tight())
        }
    }

    private fun lookText() = if (Updates.found == null) "Look now" else "See what is new ›"

    override fun onUpdates() {
        if (!::state.isInitialized) return
        state.update(UpdateScreen.stateText(host))
        look.update(lookText())
    }

    private fun backup() = host.column().apply {
        section("Backup")
        val about = note(if (prefs.foundSettings == null) COPY else FOUND, lines = 4)
        about.minLines = 4
        val settings = OnOff(host, prefs.backupSettings) { store.setBackupSettings(it) }
        item(setting("Settings and feeds too", settings, ON_OFF))
        item(host.confirmButton("Restore from the backup", "Tap again to restore", stays = true) {
            about.update("Restoring…")
            store.restoreAgain {
                if (!host.shows(this@SystemScreen)) return@restoreAgain
                about.update(it)
                settings.show(prefs.backupSettings)
            }
        }.tight())

        section("Home button")
        val home = note(homeText())
        item(host.button("Ask me again") {
            host.packageManager.clearPackagePreferredActivities(host.packageName)
            home.update(homeText())
        })
    }

    private fun homeText(): String {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val current = host.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
        return when (current?.activityInfo?.packageName) {
            host.packageName -> "Opens this home page"
            null, "android" -> "Asks which home page to open"
            else -> "Opens the Nook’s original home page"
        }
    }

    private companion object {
        const val FOUND = "Your notes are back from the backup. It also has your settings and feeds: “Restore” brings those back."
        const val COPY = "Notes, marks, shelves and tags are written to “Notes and marks” after each change."
    }
}
