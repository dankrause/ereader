package dev.personal.nooklauncher.device

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.os.BatteryManager
import android.os.Environment
import android.provider.Settings
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Calendar
import java.util.Locale

/**
 * What the NOOK shows while it sleeps: pictures from a folder in turn, or the cover of the book being read.
 *
 * The stock app turns a picture into the system wallpaper, which the firmware shows during sleep. We only tell it
 * which file to use. The status bar app calls [next] after each wake, the launcher whenever the setting or the current
 * book changes. The settings are system settings, because the two apps share them. Call all of this off the main thread.
 */
object LockScreen {
    private const val TAG = "LockScreen"
    private const val KEY_COVERS = "nooklauncher_lock_cover"
    private const val KEY_COVER_FILE = "nooklauncher_lock_cover_file"
    private const val KEY_LAST = "nooklauncher_lock_last"
    private const val KEY_SHOWN = "nooklauncher_lock_shown"
    private const val KEY_DAILY = "nooklauncher_lock_daily"
    /** The day of the picture in [KEY_LAST]. */
    private const val KEY_DAY = "nooklauncher_lock_day"

    /** The stock app shows its own low-battery picture at or below this level, but not for pictures from a file. */
    private const val LOW_BATTERY = 5

    val folder get() = File(Environment.getExternalStorageDirectory(), "Lock screens")

    fun showsCover(context: Context) = Settings.System.getInt(context.contentResolver, KEY_COVERS, 0) == 1

    fun setShowsCover(context: Context, on: Boolean) {
        Settings.System.putInt(context.contentResolver, KEY_COVERS, if (on) 1 else 0)
    }

    /** The same picture all day, instead of another one after each sleep. */
    fun isDaily(context: Context) = Settings.System.getInt(context.contentResolver, KEY_DAILY, 0) == 1

    fun setDaily(context: Context, on: Boolean) {
        Settings.System.putInt(context.contentResolver, KEY_DAILY, if (on) 1 else 0)
    }

    /** The prepared full-screen cover, or null when no book is being read. */
    fun setCover(context: Context, file: File?) {
        Settings.System.putString(context.contentResolver, KEY_COVER_FILE, file?.path.orEmpty())
    }

    fun images(): List<File> = (folder.listFiles() ?: emptyArray())
        .filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase(Locale.US) in TYPES }
        .sortedBy { it.name.lowercase(Locale.US) }

    /** Puts the stock pictures in the folder. Only when there is no folder, so pictures you delete stay deleted. */
    fun createFolder(context: Context) {
        if (Environment.getExternalStorageState() != Environment.MEDIA_MOUNTED || folder.exists() || !folder.mkdirs()) return
        try {
            val stock = context.packageManager.getResourcesForApplication(Stock.PARTNER)
            val pictures = stock.obtainTypedArray(stock.getIdentifier("symbols_images_piper", "array", Stock.PARTNER))
            val files = (0 until pictures.length()).map { i ->
                File(folder, "Nook ${i + 1}.png").also { file ->
                    stock.openRawResource(pictures.getResourceId(i, 0)).use { from ->
                        FileOutputStream(file).use { from.copyTo(it) }
                    }
                }
            }
            pictures.recycle()
            // Without this a computer doesn't see the new files over USB.
            MediaScannerConnection.scanFile(context, files.map { it.path }.toTypedArray(), null, null)
        } catch (e: Exception) {
            Log.w(TAG, "could not copy the stock pictures", e)
        }
    }

    /** Sets the picture for the next sleep. */
    fun next(context: Context) {
        val cover = File(Settings.System.getString(context.contentResolver, KEY_COVER_FILE).orEmpty())
        when {
            batteryLow(context) -> showStock(context)
            showsCover(context) && cover.isFile -> show(context, cover)
            else -> nextImage(context)
        }
    }

    private fun nextImage(context: Context) {
        val images = images()
        val last = Settings.System.getString(context.contentResolver, KEY_LAST).orEmpty()
        val today = Calendar.getInstance().run { get(Calendar.YEAR) * 1000 + get(Calendar.DAY_OF_YEAR) }
        val stays = isDaily(context) && Settings.System.getInt(context.contentResolver, KEY_DAY, 0) == today
        val first = turn(images.map { it.name }, last, stays)
        // Normally the first one works. The rest are only tried when a file can't be read.
        for (i in images.indices) {
            val image = images[(first + i) % images.size]
            val ready = try {
                prepare(context, image)
            } catch (t: Throwable) {
                // Throwable on purpose: a huge picture can run out of memory, and must not take the status bar down.
                Log.w(TAG, "could not use ${image.name}", t)
                null
            } ?: continue
            Settings.System.putString(context.contentResolver, KEY_LAST, image.name)
            Settings.System.putInt(context.contentResolver, KEY_DAY, today)
            show(context, ready)
            return
        }
        showStock(context)
    }

    /** Which of the pictures comes after [last], in the order of their names, or [last] itself if it [stays] and is still there. */
    fun turn(names: List<String>, last: String, stays: Boolean): Int {
        val before = last.lowercase(Locale.US)
        val same = if (stays) names.indexOfFirst { it.lowercase(Locale.US) == before } else -1
        return if (same >= 0) same else names.indexOfFirst { it.lowercase(Locale.US) > before }.coerceAtLeast(0)
    }

    /** Pictures with exactly the screen's size are used as they are. Others are scaled to fill it. */
    private fun prepare(context: Context, image: File): File? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(image.path, bounds)
        if (bounds.outWidth == Pictures.SCREEN_WIDTH && bounds.outHeight == Pictures.SCREEN_HEIGHT) return image
        // Decoding and dithering takes seconds, so each picture is prepared once and the copy kept.
        val file = File(context.filesDir, preparedName(image))
        if (file.isFile) return file
        tidy(context, images())
        val picture = Pictures.decode(Pictures.SCREEN_WIDTH, Pictures.SCREEN_HEIGHT) { FileInputStream(image) } ?: return null
        Pictures.save(Pictures.screen(picture, fill = true), file)
        return file.takeIf { it.isFile }
    }

    /** Changes with the picture's contents, so a replaced file is prepared again. */
    private fun preparedName(image: File) = PREPARED + Integer.toHexString("${image.path}|${stamp(image)}".hashCode()) + ".png"

    private fun stamp(file: File) = "${file.length()}|${file.lastModified()}"

    /** Prepared copies of pictures that are gone or have changed. */
    private fun tidy(context: Context, images: List<File>) {
        val wanted = images.map { preparedName(it) }.toSet()
        context.filesDir.listFiles()?.forEach { if (it.name.startsWith(PREPARED) && it.name !in wanted) it.delete() }
    }

    /** Making a wallpaper of a picture is most of the work after a wake, so not again for the one that is already there. */
    private fun show(context: Context, file: File) {
        val shown = "${file.path}|${stamp(file)}"
        if (shown == Settings.System.getString(context.contentResolver, KEY_SHOWN)) return
        context.sendBroadcast(
            Intent("${Stock.PARTNER}.action.SCREEN_SAVER_FROM_SDCARD").setPackage(Stock.PARTNER).putExtra("EXTRA_SCREEN_SAVER_PATH", file.path)
        )
        Settings.System.putString(context.contentResolver, KEY_SHOWN, shown)
    }

    /** Sends the picture again next time, whatever it was. After a restart the stock app may have set its own. */
    fun forgetShown(context: Context) {
        Settings.System.putString(context.contentResolver, KEY_SHOWN, "")
    }

    /** The stock app picks: its next own picture, or the one that asks for charging. */
    fun showStock(context: Context) {
        forgetShown(context)
        context.sendBroadcast(
            Intent("${Stock.PARTNER}.action.SCREEN_SAVER_CATEGORY").setPackage(Stock.PARTNER).putExtra("EXTRA_SCREEN_SAVER_CATEGORY", "1")
        )
    }

    private fun batteryLow(context: Context): Boolean {
        val battery = context.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        return level <= LOW_BATTERY && battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) == 0
    }

    private const val PREPARED = "lock-"
    private val TYPES = setOf("png", "jpg", "jpeg", "bmp", "gif", "webp")
}
