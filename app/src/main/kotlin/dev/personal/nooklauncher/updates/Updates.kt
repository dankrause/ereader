package dev.personal.nooklauncher.updates

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
 * New versions of the launcher and the status bar app, from the releases on GitHub. It looks at most once a day, while
 * the launcher is on screen, and only fetches and installs one after a tap. Belongs to the main thread, unless something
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
    /** SuperSU may ask first, and Android takes a while to prepare a new version. */
    private const val INSTALL_MS = 4 * 60_000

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

    /** Ends with the launcher closed and opened again, or the Nook restarted; [problem] says why if not. */
    fun install() {
        val release = found ?: return
        if (step != Step.NONE) return
        val own = context.packageManager.getPackageInfo(context.packageName, 0).versionCode
        percent = 0
        go(Step.FETCHING) {
            awake.hold(AWAKE_MS)
            try {
                val launcher = release.launcher.takeIf { it.code > own }
                val all = listOfNotNull(launcher, release.bar)
                val total = all.sumOf { it.size }
                val files = all.map { build -> fetch(build, total, all.takeWhile { it !== build }.sumOf { it.size }) }
                all.zip(files).forEach { (build, file) -> check(file, if (build === launcher) context.packageName else BAR, build) }
                main.post {
                    step = Step.INSTALLING
                    listener?.invoke()
                }
                awake.hold(INSTALL_MS + AWAKE_MS)
                put(if (launcher == null) null else files.first(), if (release.bar == null) null else files.last())
            } finally {
                awake.release()
            }
        }
    }

    private fun folder() = File(context.filesDir, "updates")

    /** What has arrived is kept until the launcher starts again, and the next try goes on from there. */
    private fun fetch(build: Build, total: Long, before: Long): File {
        val folder = folder().apply { mkdirs() }
        val file = File(folder, "${build.sha256}.apk")
        if (build.size - file.length() > folder.usableSpace) throw Problem("Not enough space on the Nook.")
        var tries = 0
        while (file.length() < build.size) {
            val had = file.length()
            try {
                receive(build, file) { tell(((before + it) * 100 / total).toInt()) }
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

    /** Android checks the signature of the launcher itself. The status bar goes past it, straight into the system. */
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
            throw Problem("This version isn’t signed by the maker of this launcher, so it wasn’t installed.")
        }
    }

    /**
     * The status bar first, because Android closes the launcher to replace it; the commands go on without it. A new
     * status bar needs a restart: closing the old one while the Nook runs leaves the screen without one.
     */
    private fun put(launcher: File?, bar: File?) {
        val lines = arrayListOf("done=")
        if (bar != null) lines += "mount -o remount,rw /system && cat '${bar.path}' > $BAR_PATH.new && chmod 644 $BAR_PATH.new && " +
            "mv $BAR_PATH.new $BAR_PATH && sync && done=1; rm -f $BAR_PATH.new; mount -o remount,ro /system"
        // Android reads it as another user, who can't look into the launcher's own folder.
        if (launcher != null) lines += "cat '${launcher.path}' > $COPY && chmod 644 $COPY && pm install -r $COPY; rm -f $COPY"
        lines += "if [ \"\$done\" ]; then sync; reboot; sleep 30; else am start -n ${context.packageName}/.MainActivity; fi"
        val said = Root.run(lines.joinToString("; "), INSTALL_MS)
        // Only reached when Android didn't close the launcher.
        Log.w(TAG, "still here: $said")
        val refused = Regex("Failure \\[(\\w+)]").find(said)?.groupValues?.get(1)
        throw Problem(if (refused != null) "Android refused the new version: $refused" else "Not installed. If SuperSU asks, tap Grant.")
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

    private const val COPY = "/data/local/tmp/NookLauncher.apk"
}
