package dev.personal.nooklauncher.books

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import android.util.LruCache
import dev.personal.nooklauncher.device.Pictures
import dev.personal.nooklauncher.device.cutToLines
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.ZipFile

/** A cover wanted on screen: it is scaled to fit the box, in pixels. */
data class CoverSize(val width: Int, val height: Int)

/** Pictures ready to draw, up to a number of bytes. */
class BitmapCache(bytes: Int) : LruCache<String, Bitmap>(bytes) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

/**
 * Covers in the panel's 16 greys. A half-size copy of each cover is kept on disk, because decoding the originals takes
 * too long for a page turn; the sizes on screen are made from that and kept in memory. Books without a cover get a
 * plain one with their title.
 */
object Covers {
    private const val TAG = "Covers"
    private const val COPY_WIDTH = 416
    private const val COPY_HEIGHT = 596

    private val memory = BitmapCache(10_000_000)
    private val main = Handler(Looper.getMainLooper())
    private val loader = Executors.newSingleThreadExecutor { Thread(it, "covers") }
    private val copier = Executors.newSingleThreadExecutor { Thread(it, "cover copies").apply { priority = Thread.MIN_PRIORITY } }

    /** Loads covers in the background, then calls [done] on the main thread; at once when there is nothing to load. */
    fun prepare(context: Context, wanted: List<Pair<Book, CoverSize>>, done: () -> Unit) {
        val missing = wanted.filter { (book, size) -> memory[key(book, size)] == null }
        if (missing.isEmpty()) {
            done()
            return
        }
        val app = context.applicationContext
        loader.execute {
            for ((book, size) in missing) get(app, book, size)
            main.post(done)
        }
    }

    /** From memory after [prepare]; otherwise this loads it here and now. */
    fun get(context: Context, book: Book, size: CoverSize): Bitmap {
        val key = key(book, size)
        memory[key]?.let { return it }
        val copy = copy(context, book)
        val cover = if (copy != null) outline(Pictures.dither(Pictures.fit(copy, size.width, size.height)))
        else plain(book, size.width, size.height)
        memory.put(key, cover)
        return cover
    }

    /** Makes the copies on disk ahead of time and removes those of books that are gone. Takes a while, in the background. */
    fun prepareAll(context: Context, books: List<Book>) = copier.execute {
        val start = System.currentTimeMillis()
        val names = HashSet<String>()
        for (book in books) {
            names.add(name(book))
            if (!File(folder(context), name(book)).exists()) copy(context, book)
        }
        synchronized(this) { folder(context).listFiles()?.filter { it.name !in names }?.forEach { it.delete() } }
        Log.i(TAG, "copies for ${books.size} books, ${System.currentTimeMillis() - start} ms")
    }

    /** The whole cover at the size of the screen, for the lock screen. */
    fun fullScreen(context: Context, book: Book): Bitmap {
        val cover = original(book, Pictures.SCREEN_WIDTH, Pictures.SCREEN_HEIGHT)
            ?: return plain(book, Pictures.SCREEN_WIDTH, Pictures.SCREEN_HEIGHT)
        return Pictures.screen(cover, fill = false)
    }

    /** The copy on disk, in color, made first if need be; null when the book has no cover. Not on the main thread. */
    fun file(context: Context, book: Book): File? {
        if (book.cover == null) return null
        val file = File(folder(context), name(book))
        // Without waiting for others when it is there: the web page asks for many at once.
        if (!file.exists()) copy(context, book)
        return file.takeIf { it.length() > 0 }
    }

    /** The file has a new name, so its copy gets one too. */
    @Synchronized
    fun moved(context: Context, old: Book, new: Book) {
        File(folder(context), name(old)).renameTo(File(folder(context), name(new)))
    }

    private fun key(book: Book, size: CoverSize) = "${name(book)}|${size.width}x${size.height}"

    private fun name(book: Book) = "%08x-%x-%x".format(book.path.hashCode(), book.size, book.added)

    private fun folder(context: Context) = File(context.cacheDir, "covers").apply { mkdirs() }

    /**
     * An empty file means the book has no usable cover, so it isn't tried again every time. One at a time, because the
     * pages and [prepareAll] may want the same one.
     */
    @Synchronized
    private fun copy(context: Context, book: Book): Bitmap? {
        val file = File(folder(context), name(book))
        if (file.exists()) {
            if (file.length() == 0L) return null
            // A damaged copy is made again.
            BitmapFactory.decodeFile(file.path)?.let { return it }
        }
        val cover = original(book, COPY_WIDTH, COPY_HEIGHT)?.let { Pictures.fit(it, COPY_WIDTH, COPY_HEIGHT) }
        if (cover != null) Pictures.save(cover, file, Bitmap.CompressFormat.JPEG) else if (File(book.path).exists()) file.createNewFile()
        return cover
    }

    private fun original(book: Book, width: Int, height: Int): Bitmap? {
        if (book.cover == null) return null
        return try {
            val zip = ZipFile(book.path)
            try {
                val entry = zip.getEntry(book.cover) ?: return null
                Pictures.decode(width, height) { zip.getInputStream(entry) }
            } finally {
                zip.close()
            }
        } catch (t: Throwable) {
            // Throwable on purpose: a damaged or huge picture must not stop the rest.
            Log.w(TAG, "no cover for ${book.title}", t)
            null
        }
    }

    fun outline(cover: Bitmap): Bitmap {
        val paint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        Canvas(cover).drawRect(1f, 1f, cover.width - 1f, cover.height - 1f, paint)
        return cover
    }

    /** Title at the top and author at the bottom, in the usual shape of a book. */
    private fun plain(book: Book, maxWidth: Int, maxHeight: Int) = plain(book.title, book.authors, maxWidth, maxHeight)

    fun plain(bookTitle: String, bookAuthors: String, maxWidth: Int, maxHeight: Int): Bitmap {
        val w = minOf(maxWidth, maxHeight * 2 / 3)
        val h = minOf(maxHeight, w * 3 / 2)
        val cover = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(cover)
        canvas.drawColor(Color.WHITE)
        val margin = w / 12
        fun text(value: String, part: Float, bold: Boolean, lines: Int): StaticLayout {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = w * part
                typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
            }
            val room = w - 2 * margin
            return StaticLayout(cutToLines(value, paint, room, lines), paint, room, Layout.Alignment.ALIGN_CENTER, 1f, 0f, false)
        }
        val title = text(bookTitle, 0.105f, true, 6)
        val author = text(bookAuthors, 0.085f, false, 2)
        canvas.save()
        canvas.translate(margin.toFloat(), margin.toFloat())
        title.draw(canvas)
        canvas.restore()
        canvas.translate(margin.toFloat(), (h - margin - author.height).toFloat())
        author.draw(canvas)
        canvas.setBitmap(null)
        return outline(cover)
    }
}
