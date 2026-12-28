package dev.personal.nooklauncher.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.wifi.WifiManager

/**
 * Tells the first connection after Wi-Fi was turned on from one that only came back: when the connection drops, or the
 * Nook sleeps, Wi-Fi stays turned on. No Android here.
 */
class FirstConnection(private var wasOff: Boolean, private val keep: (Boolean) -> Unit) {
    fun turnedOff() = set(true)

    /** Whether this is the first connection since Wi-Fi was off. */
    fun connected(): Boolean = wasOff.also { set(false) }

    /** [keep] writes to the storage, so only when something changed. */
    private fun set(now: Boolean) {
        if (now == wasOff) return
        wasOff = now
        keep(now)
    }
}

/**
 * Calls [onStart] once Wi-Fi is connected after it was turned on. Listens only while the launcher is on screen. Android
 * repeats the latest state to whoever begins to listen, so what happened in another app counts when you come back.
 */
class WifiStart(private val context: Context, private val first: FirstConnection, private val onStart: () -> Unit) {
    private var listening = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // From the message and not from the Wi-Fi itself, which may be on again by now.
            val state = intent.getIntExtra(WifiManager.EXTRA_WIFI_STATE, WifiManager.WIFI_STATE_UNKNOWN)
            if (state == WifiManager.WIFI_STATE_DISABLED) first.turnedOff()
            else if (wifiIsOn(context) && online(context) && first.connected()) onStart()
        }
    }

    @Suppress("DEPRECATION")
    fun listen(on: Boolean) {
        if (on == listening) return
        listening = on
        if (!on) return context.unregisterReceiver(receiver)
        val filter = IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION)
        filter.addAction(ConnectivityManager.CONNECTIVITY_ACTION)
        context.registerReceiver(receiver, filter)
    }
}
