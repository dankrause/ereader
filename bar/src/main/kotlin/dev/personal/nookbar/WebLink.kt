package dev.personal.nookbar

import android.app.ActivityManager
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.personal.nooklauncher.device.LauncherPages
import dev.personal.nooklauncher.device.WebControl
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Web access, which runs in the launcher. Asks on a thread of its own, because the launcher may have to start first. */
class WebLink(private val context: Context) : WebControl {
    private val main = Handler(Looper.getMainLooper())
    private val place = Uri.parse("content://${LauncherPages.WEB}")
    private var show: ((Boolean, String) -> Unit)? = null
    private var worker: ExecutorService? = null

    private val changes = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) = ask(LauncherPages.WEB_ASK)
    }

    override fun follow(show: ((Boolean, String) -> Unit)?) {
        val before = this.show
        this.show = show
        if (show != null && before == null) {
            worker = Executors.newSingleThreadExecutor { task -> Thread(task, "web link") }
            context.contentResolver.registerContentObserver(place, false, changes)
            ask(LauncherPages.WEB_ASK)
        } else if (show == null && before != null) {
            context.contentResolver.unregisterContentObserver(changes)
            // What was asked for is still done.
            worker?.shutdown()
            worker = null
        }
    }

    override fun switch(on: Boolean) = ask(if (on) LauncherPages.WEB_ON else LauncherPages.WEB_OFF)

    private fun ask(what: String) {
        worker?.execute {
            val answer = try {
                // Web access is off when the launcher isn't there, and only to hear that it needn't start.
                if (what == LauncherPages.WEB_ASK && !launcherRuns()) null else context.contentResolver.call(place, what, null, null)
            } catch (e: RuntimeException) {
                Log.w("NookBar", "launcher not available", e)
                null
            }
            val on = answer?.getBoolean(LauncherPages.WEB_IS_ON) ?: false
            val words = answer?.getString(LauncherPages.WEB_WORDS) ?: if (what == LauncherPages.WEB_ON) "That didn’t work. Try again." else ""
            main.post { show?.invoke(on, words) }
        }
    }

    private fun launcherRuns() = (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager)
        .runningAppProcesses.orEmpty().any { it.processName == LauncherPages.PACKAGE }
}
