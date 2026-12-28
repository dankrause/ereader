package dev.personal.nooklauncher.web

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.books.BookStore
import dev.personal.nooklauncher.device.LauncherPages
import dev.personal.nooklauncher.device.WebState
import dev.personal.nooklauncher.system.HttpServer
import dev.personal.nooklauncher.system.WhileUsed
import dev.personal.nooklauncher.system.ownAddress
import java.io.IOException
import java.security.SecureRandom
import java.util.Locale
import kotlin.concurrent.thread

/**
 * The web page for managing books from a phone or computer. It only runs after you turn it on, and turns itself off
 * when nobody has used it for a while. Until then it keeps the Nook awake; afterwards nothing of it is left running.
 */
@SuppressLint("StaticFieldLeak") // the application context
object WebAccess {
    private const val TAG = "WebAccess"
    /** Minutes without use, to choose from. */
    val IDLE = listOf(5, 15, 30, 60)
    /** So many wrong codes bring a new one, and so many in all turn web access off. */
    private const val TRIES = 5
    private const val MOST_TRIES = 20

    private val main = Handler(Looper.getMainLooper())
    private val random = SecureRandom()
    private val changes = Uri.parse("content://${LauncherPages.WEB}")
    private var app: Context? = null
    private var server: HttpServer? = null
    private var api: WebApi? = null
    private var use: WhileUsed? = null
    private val sessions = HashSet<String>()
    private var wrong = 0

    /** Why it is off, when that wasn't your doing. */
    @Volatile var message = ""
        private set
    @Volatile var code = ""
        private set
    val on get() = server != null
    val connected get() = synchronized(this) { sessions.size }

    /** Called on the main thread when anything above changes. */
    var listener: (() -> Unit)? = null

    /** Null while there is no Wi-Fi. */
    fun address(): String? {
        val port = server?.port ?: return null
        return ownAddress()?.let { "$it:$port" }
    }

    /** For the quick settings, with words that fit in one line. */
    fun state(): WebState {
        val isOn = on
        val address = address()
        val words = when {
            !isOn -> message.ifEmpty { "Add books from a phone or computer" }
            address == null -> "Needs a Wi-Fi connection"
            else -> "$address, code $code"
        }
        return WebState(isOn, words, isOn && address != null)
    }

    @Synchronized
    fun start(from: Context) {
        if (on) return
        val app = from.applicationContext
        this.app = app
        // Turned on from the status bar app, the launcher may only just have started.
        BookStore.get(app).run { if (books.isEmpty()) refresh() }
        message = ""
        wrong = 0
        sessions.clear()
        newCode()
        val api = WebApi(app)
        this.api = api
        try {
            server = HttpServer(8080..8089) { api.answer(it) }
        } catch (e: IOException) {
            Log.w(TAG, "can't start", e)
            message = "Web access couldn’t start. Try again in a minute."
            changed()
            return
        }
        val prefs = Prefs(app)
        use = WhileUsed(app, "web access", prefs.webIdle * 60_000L, WebService::class.java) { stop("Web access turned off after ${prefs.webIdle} minutes without use.") }
        touch()
        Log.i(TAG, "on, port ${server?.port}")
        changed()
    }

    @Synchronized
    fun stop(why: String = "") {
        val old = server ?: return
        server = null
        message = why
        code = ""
        sessions.clear()
        // Not on the main thread: closing sockets counts as network use there.
        val api = api
        this.api = null
        thread(name = "web off") {
            old.close()
            api?.close()
        }
        use?.end()
        use = null
        Log.i(TAG, "off. $why")
        changed()
    }

    /** Counts from now when it is on. */
    @Synchronized
    fun turnOffAfter(context: Context, minutes: Int) {
        Prefs(context).webIdle = minutes
        use?.waitFor(minutes * 60_000L)
    }

    /** Someone is using the page, so the time starts again. */
    @Synchronized
    fun touch() {
        use?.touch()
    }

    @Synchronized
    fun knows(session: String?) = on && session != null && session in sessions

    /** A new session for the right code, null for a wrong one. */
    @Synchronized
    fun enter(typed: String): String? {
        if (!on) return null
        if (typed == code) {
            wrong = 0
            val session = ByteArray(16).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
            sessions.add(session)
            touch()
            changed()
            return session
        }
        wrong++
        if (wrong >= MOST_TRIES) stop("Web access turned off after too many wrong codes.")
        else if (wrong % TRIES == 0) {
            newCode()
            changed()
        }
        return null
    }

    private fun newCode() {
        code = "%04d".format(Locale.US, random.nextInt(10_000))
    }

    private fun changed() {
        main.post { listener?.invoke() }
        // For the status bar app.
        app?.contentResolver?.notifyChange(changes, null)
    }
}

/** See [WhileUsed]. */
class WebService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    // Not brought back by Android: a page nobody turned on must not come up by itself.
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY

    override fun onDestroy() {
        WebAccess.stop()
        super.onDestroy()
    }
}
