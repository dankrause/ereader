package dev.personal.nooklauncher.system

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * For something others use over the Wi-Fi: keeps the Nook awake and the launcher in memory while they do. Begins with
 * the first [touch]. When nobody has used it for [idleMs], [onIdle] is told on the main thread, and has to [end] it.
 */
class WhileUsed(context: Context, name: String, private var idleMs: Long, service: Class<out Service>, private val onIdle: () -> Unit) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val awake = Awake(app, name, cpu = true)
    /** Does nothing itself. While it runs, Android doesn't clear the launcher away behind the reader. */
    private val stay = Intent(app, service)
    private val check = Runnable { checkIdle() }
    private var lastUse = 0L
    private var renewed = 0L
    private var going = false

    @Synchronized
    fun touch() {
        lastUse = SystemClock.elapsedRealtime()
        if (going && renewed > 0 && lastUse - renewed < RENEW_MS) return
        renewed = lastUse
        // A little longer, in case ending it fails: then the Nook still gets to sleep.
        awake.hold(idleMs + SPARE_MS)
        if (going) return
        going = true
        app.startService(stay)
        main.postDelayed(check, idleMs)
    }

    /** Another time from now on. */
    @Synchronized
    fun waitFor(ms: Long) {
        idleMs = ms
        if (!going) return
        // Not in vain a moment ago, so that the lock gets its new length too.
        renewed = 0
        main.removeCallbacks(check)
        main.postDelayed(check, ms)
        touch()
    }

    @Synchronized
    fun end() {
        if (!going) return
        going = false
        main.removeCallbacks(check)
        awake.release()
        app.stopService(stay)
    }

    private fun checkIdle() {
        val left = synchronized(this) {
            if (!going) return
            lastUse + idleMs - SystemClock.elapsedRealtime()
        }
        if (left > 0) main.postDelayed(check, left) else onIdle()
    }

    private companion object {
        const val RENEW_MS = 30_000L
        const val SPARE_MS = 2 * 60_000L
    }
}
