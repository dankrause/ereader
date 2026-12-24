package dev.personal.nooklauncher.catalogs

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.personal.nooklauncher.books.BitmapCache
import dev.personal.nooklauncher.books.CoverSize
import dev.personal.nooklauncher.books.Covers
import dev.personal.nooklauncher.device.Pictures
import dev.personal.nooklauncher.system.md5
import java.io.File
import java.util.concurrent.Executors

/** Covers from catalogs, in 16 greys. The files are kept in the cache folder, the newest 300. */
object WebCovers {
    private const val MAX_FILES = 300
    private const val MAX_BYTES = 6_000_000L
    private val memory = BitmapCache(5_000_000)
    private val main = Handler(Looper.getMainLooper())
    private val loaders = Executors.newFixedThreadPool(3) { Thread(it, "web covers").apply { priority = Thread.MIN_PRIORITY } }

    /** The cover when it is there already, otherwise a plain one with the title. */
    fun now(entry: Entry, url: String?, size: CoverSize): Bitmap =
        url?.let { memory[key(it, size)] } ?: Covers.plain(entry.title, entry.by, size.width, size.height)

    fun has(url: String, size: CoverSize) = memory[key(url, size)] != null

    /** Loads covers, then calls [done] once with whether any arrived. [wanted] is asked before each one. */
    fun load(context: Context, urls: List<String>, size: CoverSize, catalog: Catalog, wanted: () -> Boolean, done: (Boolean) -> Unit) {
        val missing = urls.distinct().filter { !has(it, size) }
        if (missing.isEmpty()) return
        val app = context.applicationContext
        var left = missing.size
        var any = false
        for (url in missing) loaders.execute {
            val cover = if (wanted()) fetch(app, url, size, catalog) else null
            main.post {
                if (cover != null) {
                    memory.put(key(url, size), cover)
                    any = true
                }
                if (--left == 0) done(any)
            }
        }
    }

    private fun fetch(context: Context, url: String, size: CoverSize, catalog: Catalog): Bitmap? = try {
        val folder = File(context.cacheDir, "web-covers").apply { mkdirs() }
        val file = File(folder, md5(url))
        if (!file.exists()) {
            Net.get(context, url, catalog).use { response ->
                Net.check(response, catalog)
                val source = response.body()!!.source()
                if (source.request(MAX_BYTES)) throw Problem("cover too large")
                // Written beside it first, so a broken connection leaves no half picture.
                val part = File(folder, "${md5(url)}.${Thread.currentThread().id}")
                part.writeBytes(source.readByteArray())
                part.renameTo(file)
            }
            folder.listFiles()?.takeIf { it.size > MAX_FILES }?.sortedBy { it.lastModified() }?.take(50)?.forEach { it.delete() }
        }
        Pictures.decode(size.width, size.height) { file.inputStream() }
            ?.let { Covers.outline(Pictures.dither(Pictures.fit(it, size.width, size.height))) }
    } catch (t: Throwable) {
        // Throwable on purpose: a damaged or huge picture must not stop the rest.
        Log.w("WebCovers", "no cover: $t")
        null
    }

    private fun key(url: String, size: CoverSize) = "$url|${size.width}x${size.height}"
}
