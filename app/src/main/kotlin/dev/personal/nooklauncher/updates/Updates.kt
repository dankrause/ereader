package dev.personal.nooklauncher.updates

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import dev.personal.nooklauncher.Prefs
import dev.personal.nooklauncher.R
import dev.personal.nooklauncher.catalogs.Net
import dev.personal.nooklauncher.catalogs.Problem
import dev.personal.nooklauncher.system.Awake
import dev.personal.nooklauncher.system.Root
import dev.personal.nooklauncher.system.hex
import dev.personal.nooklauncher.system.online
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.math.abs
import org.json.JSONException

/**
 * New versions of the launcher and the status bar app, from the releases on GitHub. It looks at most once a day, or
 * when Wi-Fi is turned on, while the launcher is on screen, and only fetches and installs one after a tap. Belongs to the main thread, unless something
 * says otherwise.
 */
@SuppressLint("StaticFieldLeak") // the application context
object Updates {
    private const val TAG = "Updates"
    private const val BAR = "dev.personal.nookbar"
    /** Where tools/install-bar.sh puts it. */
    private const val BAR_PATH = "/system/priv-app/NookBar.apk"
    private const val DAY_MS = 24 * 3_600_000L
    /** After a look that came to nothing. */
    private const val PAUSE_MS = 60 * 60_000L
    /** Longer than all tries of a download that gets nowhere. One that moves on renews it. */
    private const val AWAKE_MS = 5 * 60_000L
    private const val RENEW_MS = 60_000L
    private const val TRIES = 6
    /** The Wi-Fi comes and goes, usually within half a minute. */
    private const val WAIT_MS = 5000L
    private const val TELL_MS = 2500L
    /** SuperSU asks first. */
    private const val INSTALL_MS = 60_000

    enum class Step { NONE, LOOKING, FETCHING, INSTALLING }

    private lateinit var context: Context
    private lateinit var prefs: Prefs
    private lateinit var home: String
    private lateinit var awake: Awake
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "updates").apply { priority = Thread.MIN_PRIORITY } }
    private var last = -PAUSE_MS

    var step = Step.NONE
        private set
    var percent = 0
        private set
    /** Why the last look or installation came to nothing. */
    var problem = ""
        private set
    /** The release that is newer than what is installed. */
    var found: Release? = null
        private set
    /** On the clock of the wall, for people. */
    val looked get() = prefs.updateLooked

    /** Called when anything here changes. */
    var listener: (() -> Unit)? = null

    fun prepare(from: Context) {
        if (::context.isInitialized) return
        context = from.applicationContext
        prefs = Prefs(context)
        home = (prefs.updateHome ?: context.getString(R.string.updates)).trimEnd('/')
        awake = Awake(context, "update", cpu = true)
        // Whatever is left there has been installed, or never will be.
        worker.execute { folder().deleteRecursively() }
        found = try {
            prefs.updateFound?.let { mine(Release.parse(it)) }
        } catch (e: JSONException) {
            null // from another version of the launcher; the next look brings it again
        }
    }

    var looks: Boolean
        get() = prefs.updateLooks
        set(value) {
            prefs.updateLooks = value
        }

    val launcherName: String get() = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    /** Null without our status bar app. */
    val barName: String? get() = bar()?.versionName

    // ---------- looking ----------

    /** From the clock of the status bar, and when the launcher appears. */
    fun minute() {
        // The clock may have been set back, so a time that lies ahead counts as long ago.
        val due = abs(System.currentTimeMillis() - looked) > DAY_MS && SystemClock.elapsedRealtime() - last > PAUSE_MS
        if (looks && due && step == Step.NONE && online(context)) look()
    }

    fun look() {
        if (step != Step.NONE) return
        last = SystemClock.elapsedRealtime()
        go(Step.LOOKING) {
            val json = Net.get(context, "$home/update.json", null).use {
                if (it.code() == 404) throw Problem("There’s no release to download.")
                Net.check(it, null)
                it.body()!!.string()
            }
            val release = try {
                Release.parse(json)
            } catch (e: JSONException) {
                throw Problem("The list of versions can’t be read.")
            }
            main.post {
                prefs.updateFound = json
                prefs.updateLooked = System.currentTimeMillis()
                found = mine(release)
            }
        }
    }

    private fun mine(release: Release) = release.newer(context.packageManager.getPackageInfo(context.packageName, 0).versionCode, bar()?.versionCode)

    /** Only where our script put it: another place is not ours to write to. */
    private fun bar() = try {
        context.packageManager.getPackageInfo(BAR, 0).takeIf { it.applicationInfo?.sourceDir == BAR_PATH }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    // ---------- installing ----------

    /** Whether Android lets the launcher hand it a new version: "Unknown sources" in its settings. */
    val isAllowed get() = Settings.Global.getInt(context.contentResolver, Settings.Global.INSTALL_NON_MARKET_APPS, 0) == 1

    /**
     * The launcher first, through Android's own installer, which asks once more. The status bar app is a part of the
     * system, so it needs root and a restart. When both are new, it is offered again afterwards.
     */
    fun install() {
        val release = found ?: return
        val build = release.launcher ?: release.bar ?: return
        if (step != Step.NONE) return
        percent = 0
        go(Step.FETCHING) {
            awake.hold(AWAKE_MS)
            try {
                val file = fetch(build)
                check(file, if (build === release.launcher) context.packageName else BAR, build)
                if (build === release.launcher) main.post { hand(file) } else {
                    main.post {
                        step = Step.INSTALLING
                        listener?.invoke()
                    }
                    awake.hold(INSTALL_MS + AWAKE_MS)
                    replaceBar(file)
                }
            } finally {
                awake.release()
            }
        }
    }

    private fun folder() = File(context.filesDir, "updates")

    /** What has arrived is kept until the launcher starts again, and the next try goes on from there. */
    private fun fetch(build: Build): File {
        val folder = folder().apply { mkdirs() }
        val file = File(folder, "${build.sha256}.apk")
        if (build.size - file.length() > folder.usableSpace) throw Problem("Not enough space on the Nook.")
        var tries = 0
        while (file.length() < build.size) {
            val had = file.length()
            try {
                receive(build, file) { tell((it * 100 / build.size).toInt()) }
            } catch (e: Problem) {
                if (online(context)) throw e
                if (++tries >= TRIES) throw e
                SystemClock.sleep(WAIT_MS)
            } catch (e: IOException) {
                if (file.length() > had) tries = 0
                if (++tries >= TRIES) throw e
                Log.i(TAG, "broke off at ${file.length()}: $e")
                SystemClock.sleep(WAIT_MS)
            }
        }
        if (file.length() != build.size || sha256(file) != build.sha256) {
            file.delete()
            throw Problem("The download was damaged. Try again.")
        }
        return file
    }

    private fun receive(build: Build, file: File, tell: (Long) -> Unit) {
        val had = file.length()
        val headers = mapOf("Accept-Encoding" to "identity") + if (had > 0) mapOf("Range" to "bytes=$had-") else emptyMap()
        Net.get(context, "$home/${build.file}", null, headers).use { response ->
            Net.check(response, null)
            val from = if (response.code() == 206) had else 0
            var done = from
            var told = 0L
            var renewed = SystemClock.uptimeMillis()
            FileOutputStream(file, from > 0).use { out ->
                val input = response.body()!!.byteStream()
                val buffer = ByteArray(32_768)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    done += n
                    if (done > build.size) throw Problem("The download was damaged. Try again.")
                    out.write(buffer, 0, n)
                    val now = SystemClock.uptimeMillis()
                    if (now - renewed > RENEW_MS) {
                        renewed = now
                        awake.hold(AWAKE_MS)
                    }
                    if (now - told > TELL_MS) {
                        // Every new number is an e-ink update, so not too often.
                        told = now
                        tell(done)
                    }
                }
            }
            if (done < build.size) throw IOException("ended early, $done of ${build.size}")
        }
    }

    /** Android checks the signature of the launcher itself, but not of the status bar, which goes straight into the system. */
    @Suppress("DEPRECATION")
    @SuppressLint("PackageManagerGetSignatures") // all of them are compared
    private fun check(file: File, name: String, build: Build) {
        val packages = context.packageManager
        val new = packages.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNATURES)
        val own = packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
        val right = new != null && new.packageName == name && new.versionCode == build.code &&
            own != null && own.isNotEmpty() && new.signatures?.toList() == own.toList()
        if (!right) {
            file.delete()
            throw Problem("This version doesn’t come from the maker of the one you have, so it wasn’t installed.")
        }
    }

    /** Android closes the launcher when it replaces it, and offers to open the new one. */
    @SuppressLint("SetWorldReadable") // the installer is another user, and there is nothing secret in it
    private fun hand(file: File) {
        // You have left meanwhile, so nothing may come up now. It needn't be fetched again.
        if (!Net.inFront) return fail("Downloaded. Tap Install to go on.")
        folder().setExecutable(true, false)
        file.setReadable(true, false)
        val installer = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.fromFile(file), "application/vnd.android.package-archive")
        try {
            context.startActivity(installer.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            fail("Android’s installer is missing on this Nook.")
        }
    }

    /** Closing the old one while the Nook runs leaves the screen without a status bar, so the Nook restarts. */
    private fun replaceBar(file: File) {
        val said = Root.run(
            "mount -o remount,rw /system && cat '${file.path}' > $BAR_PATH.new && chmod 644 $BAR_PATH.new && " +
                "mv $BAR_PATH.new $BAR_PATH && sync && reboot && sleep 30; rm -f $BAR_PATH.new; mount -o remount,ro /system", INSTALL_MS
        )
        // Only reached when the Nook didn't restart.
        Log.w(TAG, "still here: $said")
        throw Problem("Not installed. The status bar needs SuperSU: tap Install again, then Grant when it asks.")
    }

    // ---------- the rest ----------

    private fun go(first: Step, work: () -> Unit) {
        step = first
        problem = ""
        listener?.invoke()
        worker.execute {
            val wrong = try {
                work()
                ""
            } catch (t: Throwable) {
                Log.w(TAG, "$first failed", t)
                Net.describe(t)
            }
            main.post {
                step = Step.NONE
                problem = wrong
                listener?.invoke()
            }
        }
    }

    private fun fail(why: String) {
        problem = why
        listener?.invoke()
    }

    private fun tell(now: Int) = main.post {
        percent = now.coerceIn(0, 99)
        listener?.invoke()
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(32_768)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().hex()
    }
}
