package dev.personal.nooklauncher.web

import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.device.Stock
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addText
import dev.personal.nooklauncher.pages.offOn
import dev.personal.nooklauncher.settings.SettingsPage
import dev.personal.nooklauncher.settings.Words
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.ON_OFF
import dev.personal.nooklauncher.ui.OnOff
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.WifiSwitch
import dev.personal.nooklauncher.ui.button
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.margins
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight

/** The Wi-Fi, and the web page for a phone or computer: on or off, what it may do, and where to find it. */
class WebScreen(host: MainActivity, tool: Tool? = Tool.SETTINGS) : SettingsPage(host, tool) {
    private lateinit var area: FrameLayout
    private lateinit var switch: OnOff
    private var shown = ""

    override fun build(): View {
        val screen = titled("Wi-Fi and web access")
        screen.addView(columns(wifi(), access()))
        area = FrameLayout(host)
        screen.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
        fill()
        return screen
    }

    private fun wifi() = host.column().apply {
        section("Wi-Fi")
        var state: TextView? = null
        var words = ""
        item(setting("Wi-Fi", WifiSwitch(host) {
            words = it.ifEmpty { "Turned off" }
            state?.update(words)
            // The address below depends on it.
            onWeb()
        }, ON_OFF))
        state = note(words)
        item(host.button("Choose network") { chooseNetwork() })
        place("When it is turned on", Words.wifiStart(prefs.wifiUpdates, prefs.wifiClub, prefs.wifiFollows), START, size = Type.MEDIUM) { host.open(WifiStartScreen(host, tool)) }
    }

    private fun access() = host.column().apply {
        section("Web access")
        switch = OnOff(host, WebAccess.on) { if (it) WebAccess.start(host) else WebAccess.stop() }
        item(setting("Web access", switch, ON_OFF))
        item(setting("Turns off after", steps(WebAccess.IDLE, { "$it min" }, { prefs.webIdle }) { WebAccess.turnOffAfter(host, it) }, STEPPER))
        choice("A browser may", listOf("Change everything", "Only add books"), if (prefs.webAddsOnly) 1 else 0) { prefs.webAddsOnly = it == 1 }
    }

    override fun onWeb() {
        if (!::area.isInitialized) return
        switch.show(WebAccess.on)
        // Only when something on the page is different: every redraw is an e-ink update.
        if (state() != shown) host.change(area) { fill() }
    }

    private fun state() = listOf(WebAccess.on, WebAccess.address(), WebAccess.code, WebAccess.connected, WebAccess.message).joinToString("|")

    private fun fill() {
        shown = state()
        val column = host.column()
        column.section("From a phone or computer", 30f)
        if (WebAccess.on) column.on() else column.off()
        area.removeAllViews()
        area.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun LinearLayout.off() {
        if (WebAccess.message.isNotEmpty()) addText(WebAccess.message, Type.TEXT, 8f, lines = 2)
        note("Turn on web access to add, rename and delete books in a browser on the same Wi-Fi. The address and a QR code to scan then show here. The Nook stays awake while it is on, which uses the battery.", 8f, 4)
    }

    private fun LinearLayout.on() {
        val address = WebAccess.address()
        if (address == null) addText("The Nook is not connected to Wi-Fi. Turn it on above, or choose a network.", Type.TEXT, 8f, lines = 2) else {
            val line = host.row()
            line.gravity = Gravity.TOP
            // The code is behind the "#", which a browser keeps to itself.
            line.addView(QrView(host, Qr.encode("http://$address/#${WebAccess.code}")), host.size(QR, QR))
            val text = host.column()
            text.addText("Scan this, or type the address in a browser on the same Wi-Fi:", Type.LABEL, 0f, GREY, 3)
            text.addView(host.label(address, Type.LARGE, bold = true), host.size(-1f, -2f).margins(host, top = 8f))
            text.addText("Then enter this code:", Type.LABEL, 14f, GREY)
            text.addView(host.label(WebAccess.code.toList().joinToString(" "), Type.TITLE, bold = true), host.size(-1f, -2f).margins(host, top = 4f))
            line.addView(text, weight().margins(host, left = 24f))
            addView(line, host.size(-1f, -2f).margins(host, top = 12f))
            val count = WebAccess.connected
            addText(if (count == 0) "No browser connected yet" else if (count == 1) "1 browser connected" else "$count browsers connected", Type.TEXT, 14f)
        }
        note("The Nook stays awake while web access is on, which uses the battery.")
    }

    private fun chooseNetwork() {
        val stock = Intent("nook.net.wifi.PICK_WIFI_NETWORK").setComponent(ComponentName(Stock.PARTNER, "${Stock.PARTNER}.wifi.WifiPickerActivity"))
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
        const val QR = 170f
        const val START = 50f
    }
}

/** What to look for at once when Wi-Fi is turned on. */
class WifiStartScreen(host: MainActivity, tool: Tool? = Tool.SETTINGS) : SettingsPage(host, tool) {
    override fun build(): View {
        val screen = titled("When Wi-Fi is turned on")
        screen.note("Looks at once for what is on here. A connection that only dropped and came back doesn’t count. If you turn Wi-Fi on in another app, it looks when you are back.", 18f)
        fun choice(name: String, why: String, on: Boolean, set: (Boolean) -> Unit) =
            screen.addView(host.offOn(name, why, on, set), host.size(-1f, -2f).margins(host, top = 18f))
        choice("Updates", "Says when there is a new version. You still install it yourself.", prefs.wifiUpdates) { prefs.wifiUpdates = it }
        choice("Book club", "Your clubs, the online mailbox and Nooks nearby, unless you turned them off.", prefs.wifiClub) { prefs.wifiClub = it }
        choice("Lists you follow", "New books in catalogs, even if Catalogs looks “Only when I ask”.", prefs.wifiFollows) { prefs.wifiFollows = it }
        return screen
    }
}
