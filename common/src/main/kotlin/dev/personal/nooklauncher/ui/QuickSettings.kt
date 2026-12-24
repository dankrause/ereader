package dev.personal.nooklauncher.ui

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import dev.personal.nooklauncher.device.EInk
import dev.personal.nooklauncher.device.Frontlight
import dev.personal.nooklauncher.device.WebControl

/**
 * Light, Wi-Fi and web access, on a white strip below the status bar. The launcher puts it over its page, the status
 * bar app over other apps. Every part also follows changes made elsewhere, such as holding the Nook button.
 */
@SuppressLint("ViewConstructor")
class QuickSettings(context: Context, private val web: WebControl, onSettings: (() -> Unit)?) : LinearLayout(context) {
    private val inside = context.column()
    private val wifiText = context.label("", Type.SMALL, color = GREY)
    private val webText = context.label("", Type.SMALL, color = GREY)
    private val webSwitch = onOff(context, false) { web.switch(it) }
    private var closing = false

    init {
        orientation = VERTICAL
        setBackgroundColor(WHITE)
        // Taps between the controls don't reach what lies below.
        isClickable = true
        inside.setPadding(context.dp(SIDE), context.dp(EDGE), context.dp(SIDE), context.dp(EDGE))
        val light = context.row()
        light.addView(LightStepper(context), context.size(STEPPER, TARGET))
        line("Light", light, LightSwitch(context), 0f)
        line("Wi-Fi", wifiText, WifiSwitch(context) { wifiText.update(it) }, GAP)
        line("Web access", webText, webSwitch, GAP)
        if (onSettings != null) {
            val last = context.row()
            last.addView(View(context), weight())
            last.addView(context.button("All settings", onSettings), context.size(-2f, TARGET))
            inside.addView(last, context.size(-1f, TARGET).margins(context, top = GAP))
        }
        addView(inside)
        addView(context.rule())
    }

    private fun line(name: String, middle: View, switch: View, top: Float) {
        val line = context.row()
        line.addView(context.label(name, Type.LABEL, bold = true), context.size(NAME, -2f))
        line.addView(middle, weight())
        line.addView(switch, context.size(ON_OFF, TARGET).margins(context, left = 12f))
        inside.addView(line, context.size(-1f, TARGET).margins(context, top = top))
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        web.follow(if (visibility != VISIBLE) null else { on, words ->
            webSwitch.show(if (on) 1 else 0)
            webText.update(words)
        })
    }

    /** Goes white before [gone] takes it away, because covers below it would show its text through. */
    fun close(gone: () -> Unit) {
        if (closing) return
        closing = true
        inside.visibility = INVISIBLE
        EInk.invalidate(this, EInk.GC16)
        postDelayed(gone, BLANK_MS)
    }

    private companion object {
        const val NAME = 92f
        const val STEPPER = 132f
        const val GAP = 8f
        /** Around all of the controls: above and below, and at the sides. */
        const val EDGE = 24f
        const val SIDE = 40f
    }
}

/** How long the panel needs to go white. */
const val BLANK_MS = 350L

/** The width of a choice of Off and On. */
const val ON_OFF = 78f

/** Both words always show, so it is clear which one is active, and a tap is a pure swap of black and white. */
fun onOff(context: Context, on: Boolean, onChange: (Boolean) -> Unit) = SwapGroup(context, OFF_ON, if (on) 1 else 0) { onChange(it == 1) }

private val OFF_ON = listOf("Off", "On")

/** Hears about every change of the light, whoever makes it. */
private class LightWatch(private val context: Context, private val onChange: () -> Unit) : ContentObserver(Handler(Looper.getMainLooper())) {
    private var watching = false

    /** Only while the control is on screen. Catches up when it comes back. */
    fun watch(on: Boolean) {
        if (on == watching) return
        watching = on
        if (on) {
            context.contentResolver.registerContentObserver(Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS), false, this)
            onChange()
        } else context.contentResolver.unregisterContentObserver(this)
    }

    override fun onChange(selfChange: Boolean) = onChange()
}

private fun lightText(context: Context) = Frontlight.percent(context).let { if (it == 0) "Off" else "$it%" }

/** The level of the light in steps of 5 percent, down to off. */
@SuppressLint("ViewConstructor")
class LightStepper(context: Context) : Stepper(context, lightText(context), {
    Frontlight.step(context, it)
    lightText(context)
}) {
    private val light = LightWatch(context) { show(lightText(context)) }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        light.watch(visibility == VISIBLE)
    }
}

/** The light off, or on at the level it had. */
@SuppressLint("ViewConstructor")
class LightSwitch(context: Context) : SwapGroup(context, OFF_ON, if (Frontlight.isOn(context)) 1 else 0, { Frontlight.switch(context, it == 1) }) {
    private val light = LightWatch(context) { show(if (Frontlight.isOn(context)) 1 else 0) }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        light.watch(visibility == VISIBLE)
    }
}

/** [onText] gets what there is to say about the connection. */
@SuppressLint("ViewConstructor")
@Suppress("DEPRECATION")
class WifiSwitch(context: Context, private val onText: (String) -> Unit = {}) :
    SwapGroup(context, OFF_ON, if (isOn(wifi(context))) 1 else 0, { wifi(context).isWifiEnabled = it == 1 }) {
    private var listening = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    private fun refresh() {
        val wifi = wifi(context)
        show(if (isOn(wifi)) 1 else 0)
        val info = if (wifi.isWifiEnabled) wifi.connectionInfo else null
        onText(when {
            !isOn(wifi) -> ""
            info == null || info.networkId == -1 || info.ipAddress == 0 -> "Not connected yet"
            else -> "Connected to ${info.ssid.removeSurrounding("\"")}"
        })
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        val on = visibility == VISIBLE
        if (on == listening) return
        listening = on
        if (!on) return context.unregisterReceiver(receiver)
        val filter = IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION)
        filter.addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
        context.registerReceiver(receiver, filter)
        refresh()
    }

    private companion object {
        fun wifi(context: Context) = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

        /** It takes a few seconds to come on, and the switch shouldn't jump back until then. */
        fun isOn(wifi: WifiManager) = wifi.wifiState == WifiManager.WIFI_STATE_ENABLED || wifi.wifiState == WifiManager.WIFI_STATE_ENABLING
    }
}
