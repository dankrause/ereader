package dev.personal.nooklauncher.system

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager

/**
 * Keeps the Wi-Fi at full speed and, with [cpu], the Nook awake. The only place that may do so, because a lock that is
 * forgotten empties the battery overnight: this one always ends by itself, unless it is renewed.
 */
class Awake(context: Context, name: String, cpu: Boolean) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val end = Runnable { release() }
    private val power = if (!cpu) null else (app.getSystemService(Context.POWER_SERVICE) as PowerManager)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nooklauncher:$name").apply { setReferenceCounted(false) }

    @Suppress("DEPRECATION")
    private val wifi = (app.getSystemService(Context.WIFI_SERVICE) as WifiManager)
        .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "nooklauncher:$name").apply { setReferenceCounted(false) }

    /** From now on for [ms]. Without [cpu] that clock stands still while the Nook sleeps, so then also [release] it before. */
    @Synchronized
    fun hold(ms: Long) {
        // A Wi-Fi lock has no time limit of its own. The Nook stays awake a little longer, to be there when it ends.
        power?.acquire(ms + MARGIN_MS)
        wifi.acquire()
        main.removeCallbacks(end)
        main.postDelayed(end, ms)
    }

    @Synchronized
    fun release() {
        main.removeCallbacks(end)
        if (wifi.isHeld) wifi.release()
        power?.let { if (it.isHeld) it.release() }
    }

    private companion object {
        const val MARGIN_MS = 5000L
    }
}

/**
 * Lets messages to everyone on the network through, which many Wi-Fi chips drop to save power. Doesn't keep anything
 * awake, but every such message is work, so this ends by itself too. [release] it when the launcher leaves the screen.
 */
class Ears(context: Context, name: String) {
    private val main = Handler(Looper.getMainLooper())
    private val end = Runnable { release() }

    @Suppress("DEPRECATION")
    private val lock = (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
        .createMulticastLock("nooklauncher:$name").apply { setReferenceCounted(false) }

    @Synchronized
    fun hold(ms: Long) {
        lock.acquire()
        main.removeCallbacks(end)
        main.postDelayed(end, ms)
    }

    @Synchronized
    fun release() {
        main.removeCallbacks(end)
        if (lock.isHeld) lock.release()
    }
}
