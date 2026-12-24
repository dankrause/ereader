package dev.personal.nooklauncher.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.books.Filter
import dev.personal.nooklauncher.books.Sort
import dev.personal.nooklauncher.books.current
import dev.personal.nooklauncher.device.LockScreen
import dev.personal.nooklauncher.device.Stock
import dev.personal.nooklauncher.pages.Screen
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.confirmButton
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.LightStepper
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.ON_OFF
import dev.personal.nooklauncher.ui.Stepper
import dev.personal.nooklauncher.ui.SwapGroup
import dev.personal.nooklauncher.ui.TARGET
import dev.personal.nooklauncher.ui.Tabs
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.WifiSwitch
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.link
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.onOff
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.textPainter
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight
import dev.personal.nooklauncher.updates.UpdateScreen
import dev.personal.nooklauncher.updates.Updates
import dev.personal.nooklauncher.updates.words
import dev.personal.nooklauncher.web.WebAccess
import dev.personal.nooklauncher.web.WebScreen
import java.util.Date
import java.util.TimeZone
import kotlin.concurrent.thread
import kotlin.math.abs

/** Shared pieces of the settings pages. */
abstract class SettingsPage(host: MainActivity) : Screen(host) {
    protected fun LinearLayout.section(title: String) {
        addView(host.label(title, Type.ROW, bold = true).apply { gravity = Gravity.CENTER_VERTICAL },
            host.size(-1f, 20f).margins(host, top = if (childCount == 0) 13f else 30f))
    }

    protected fun LinearLayout.item(view: View, top: Float = 8f) =
        addView(view, host.size(-1f, TARGET).margins(host, top = top))

    protected fun LinearLayout.note(text: String): TextView {
        val view = host.label(text, Type.SMALL, color = GREY).apply { maxLines = 3 }
        addView(view, host.size(-1f, -2f).margins(host, top = 6f))
        return view
    }

    protected fun setting(name: String, control: View, width: Float): View {
        val r = host.row()
        r.addView(host.label(name, Type.LABEL), weight())
        r.addView(control, host.size(width, TARGET))
        return r
    }

    protected fun toggle(name: String, on: Boolean, onChange: (Boolean) -> Unit): View {
        return setting(name, onOff(host, on, onChange), ON_OFF)
    }

    /** Runs slow work off the main thread, then hands its result back, unless you have left the page by then. */
    protected fun <T> background(work: () -> T, done: (T) -> Unit) {
        thread(name = "settings") {
            val result = work()
            host.runOnUiThread { if (host.shows(this)) done(result) }
        }
    }
}

/** Settings, on three tabs: the device itself, the launcher, and reading. */
class SettingsScreen(host: MainActivity) : SettingsPage(host) {
    private var tab = 0
    private var scanNote: TextView? = null
    private var webNote: TextView? = null
    private var webButton: TextView? = null
    private var updateNote: TextView? = null
    private lateinit var area: FrameLayout

    override val tool = Tool.SETTINGS

    override fun build(): View {
        area = FrameLayout(host)
        fill()
        val screen = host.page()
        screen.addView(host.header("Settings"))
        val tabs = host.row()
        tabs.addView(Tabs(host, listOf("Device", "Launcher", "Reading"), tab) {
            if (it != tab) {
                tab = it
                host.change(area) { fill() }
            }
        }, host.size(-2f, -1f))
        screen.addView(tabs, host.size(-1f, TARGET))
        screen.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f).margins(host, top = 2f))
        return screen
    }

    private fun fill() {
        scanNote = null
        webNote = null
        webButton = null
        updateNote = null
        val columns = host.row()
        columns.gravity = Gravity.TOP
        val sides = when (tab) {
            0 -> listOf(screenAndWifi(), clock())
            1 -> listOf(libraryAndLock(), system())
            else -> listOf(tapping(), host.column())
        }
        sides.forEachIndexed { i, side -> columns.addView(side, weight().margins(host, left = if (i == 0) 0f else 32f)) }
        area.removeAllViews()
        area.addView(columns)
    }

    private fun screenAndWifi() = host.column().apply {
        section("Screen")
        item(setting("Frontlight", LightStepper(host), STEPPER))
        item(setting("Turn off after", Stepper(host, timeoutText(timeout())) { stepTimeout(it) }, STEPPER))

        section("Page changes")
        item(setting("Full flash every", Stepper(host, flashText()) { stepFlash(it) }, STEPPER))
        item(toggle("Blank before drawing", prefs.blankFirst) { prefs.blankFirst = it })

        section("Wi-Fi")
        item(setting("Wi-Fi", WifiSwitch(host), ON_OFF))
        item(host.button("Choose network") { chooseNetwork() })
    }

    private fun clock() = host.column().apply {
        section("Date and time")
        val clock = note(clockText())
        lateinit var network: SwapGroup
        network = onOff(host, Clock.isAutomatic(host)) { on ->
            background({ Clock.setAutomatic(on) }) { ok ->
                if (!ok) {
                    network.show(if (on) 0 else 1)
                    clock.update("Could not change this setting")
                }
            }
        }
        item(setting("Set from the network", network, ON_OFF))
        item(toggle("24-hour clock", DateFormat.is24HourFormat(host)) { on ->
            Settings.System.putString(host.contentResolver, Settings.System.TIME_12_24, if (on) "24" else "12")
            clock.update(clockText())
            host.refreshStatus()
        })
        item(setting("Time zone", host.link(Zones.city(TimeZone.getDefault().id) + " ›") { host.open(ZoneScreen(host)) }.apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
        }, 130f))
        val buttons = host.row()
        buttons.addView(host.button("Sync now") {
            clock.update("Asking the time server…")
            background({ Clock.sync(host) }) { clock.update(it) }
        }.tight(), weight(1f, host.dp(TARGET)))
        buttons.addView(host.button("Set by hand") { host.open(ClockScreen(host)) }.tight(),
            weight(1f, host.dp(TARGET)).margins(host, left = 8f))
        item(buttons)
    }

    private fun libraryAndLock() = host.column().apply {
        section("Library opens on")
        item(SwapGroup(host, Filter.values().map { it.label }, prefs.filter.ordinal) { prefs.filter = Filter.values()[it] })
        item(SwapGroup(host, Sort.WHOLE.map { it.label }, prefs.sort.ordinal) { prefs.sort = Sort.WHOLE[it] })

        section("Lock screen")
        val lock = note(lockText())
        lock.maxLines = 4
        item(SwapGroup(host, listOf("Pictures", "Current book"), if (LockScreen.showsCover(host)) 1 else 0) {
            store.setLockScreenCover(it == 1)
            lock.update(lockText())
        })

        section("Books")
        scanNote = note(store.status)
        item(host.button("Look for new books") { store.refresh() })

        section("Web access")
        webNote = note(webText())
        webButton = host.button(webAction()) {
            WebAccess.start(host)
            host.open(WebScreen(host))
        }.also { item(it) }
    }

    private fun tapping() = host.column().apply {
        section("Tapping the sides of a page")
        lateinit var tapping: TextView
        item(SwapGroup(host, listOf("Back and forward", "Both forward").map { host.textPainter(it) }, listOf(1.2f, 1f), if (prefs.bothForward) 1 else 0) {
            prefs.bothForward = it == 1
            tapping.nextUpdate { tapping.update(tapText()) }
        })
        tapping = note(tapText())
    }

    private fun tapText() = if (prefs.bothForward) "Swipe to go back" else "The middle shows the controls"

    private fun system() = host.column().apply {
        section("Home button")
        val home = note(homeText())
        item(host.button("Clear default launcher") {
            host.packageManager.clearPackagePreferredActivities(host.packageName)
            home.update(homeText())
        })

        section("Status bar")
        if (StockBar.canReplace(host)) {
            val replaced = StockBar.isReplaced(host)
            val bar = note(if (replaced) "Ours everywhere" else "Stock bar in the reader")
            item(host.confirmButton(if (replaced) "Use the stock bar (restarts)" else "Use ours everywhere (restarts)", "Tap again to restart the Nook") {
                bar.update("Restarting the Nook…")
                background({ StockBar.replace(host, !replaced) }) { bar.update("Not switched. If SuperSU asks, tap Grant.") }
            }.tight())
        } else {
            note("The status bar app is not installed")
        }

        section("Updates")
        updateNote = note(updateText())
        item(host.button("Versions and updates") { host.open(UpdateScreen(host)) })
    }

    private fun TextView.tight() = apply { setPadding(0, 0, 0, 0) }

    private fun lockText(): String {
        if (LockScreen.showsCover(host)) {
            val book = store.books.current()
            return if (book != null) "The cover of the book you’re reading: ${book.title}"
            else "The cover of the book you’re reading. No book is started, so the pictures show for now."
        }
        val count = LockScreen.images().size
        return when (count) {
            0 -> "No pictures in the “${LockScreen.folder.name}” folder, so the Nook’s own ones show"
            1 -> "1 picture from the “${LockScreen.folder.name}” folder"
            else -> "$count pictures in turn, from the “${LockScreen.folder.name}” folder"
        }
    }

    override fun onBooks() {
        scanNote?.update(store.status)
    }

    private fun updateText() = Updates.found.let { if (it == null) "Version ${Updates.launcherName}" else "New: ${it.words()}" }

    override fun onUpdates() {
        updateNote?.update(updateText())
    }

    private fun webText() = if (WebAccess.on) "On. The Nook stays awake" else "Add books from a phone or computer"

    private fun webAction() = if (WebAccess.on) "Show the address" else "Turn on"

    override fun onWeb() {
        webNote?.update(webText())
        webButton?.update(webAction())
    }

    private fun timeout() = Settings.System.getInt(host.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 300_000)

    private fun stepTimeout(direction: Int): String {
        val current = timeout()
        val nearest = TIMEOUTS.indices.minByOrNull { abs(TIMEOUTS[it] - current) } ?: 0
        val next = TIMEOUTS[(nearest + direction).coerceIn(0, TIMEOUTS.size - 1)]
        Settings.System.putInt(host.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, next)
        return timeoutText(next)
    }

    private fun timeoutText(ms: Int) = if (ms < 60_000) "${ms / 1000} s" else "${ms / 60_000} min"

    private fun flashText() = when (prefs.flashEvery) {
        0 -> "Never"
        1 -> "1 page"
        else -> "${prefs.flashEvery} pages"
    }

    private fun stepFlash(direction: Int): String {
        val i = maxOf(0, FLASHES.indexOf(prefs.flashEvery))
        prefs.flashEvery = FLASHES[(i + direction).coerceIn(0, FLASHES.size - 1)]
        return flashText()
    }

    private fun clockText(): String {
        val now = Date()
        return DateFormat.getMediumDateFormat(host).format(now) + ", " + DateFormat.getTimeFormat(host).format(now)
    }

    private fun homeText(): String {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val current = host.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
        return when (current?.activityInfo?.packageName) {
            host.packageName -> "Opens this launcher"
            null, "android" -> "Asks which launcher to use"
            else -> "Opens the stock launcher"
        }
    }

    private fun chooseNetwork() {
        val stock = Intent("nook.net.wifi.PICK_WIFI_NETWORK")
            .setComponent(ComponentName(Stock.PARTNER, "${Stock.PARTNER}.wifi.WifiPickerActivity"))
        for (intent in listOf(stock, Intent(Settings.ACTION_WIFI_SETTINGS))) {
            try {
                host.startActivity(intent)
                return
            } catch (e: RuntimeException) {
                // not available to us, try the plain Android one
            }
        }
    }

    private companion object {
        const val STEPPER = 132f
        val TIMEOUTS = intArrayOf(15_000, 30_000, 60_000, 120_000, 300_000, 600_000, 1_800_000)
        val FLASHES = intArrayOf(0, 1, 2, 3, 6, 10, 15, 20, 25, 30, 40, 50)
    }
}
