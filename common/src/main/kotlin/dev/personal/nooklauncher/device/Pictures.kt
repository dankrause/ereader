package dev.personal.nooklauncher.device

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Decodes pictures at the size they are shown, in the 16 greys of the panel. */
object Pictures {
    const val SCREEN_WIDTH = 1072
    const val SCREEN_HEIGHT = 1448

    /** Decodes with at least [width] x [height] pixels if the source has them. [open] is called twice. */
    fun decode(width: Int, height: Int, open: () -> InputStream): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options()
        options.inSampleSize = 1
        while (bounds.outWidth / (options.inSampleSize * 2) >= width && bounds.outHeight / (options.inSampleSize * 2) >= height ||
            bounds.outWidth.toLong() * bounds.outHeight / (options.inSampleSize * options.inSampleSize) > MAX_PIXELS
        ) options.inSampleSize *= 2
        return open().use { BitmapFactory.decodeStream(it, null, options) }
    }

    /** The largest size with the picture's shape that fits the box. */
    fun fit(picture: Bitmap, width: Int, height: Int): Bitmap {
        val scale = min(width / picture.width.toFloat(), height / picture.height.toFloat())
        val w = max(1, (picture.width * scale).roundToInt())
        val h = max(1, (picture.height * scale).roundToInt())
        return Bitmap.createScaledBitmap(picture, w, h, true)
    }

    /** A full-screen picture: [fill] cuts off what doesn't fit, otherwise all of it shows, with white at the sides. */
    fun screen(picture: Bitmap, fill: Boolean): Bitmap {
        val out = Bitmap.createBitmap(SCREEN_WIDTH, SCREEN_HEIGHT, Bitmap.Config.ARGB_8888)
        val sx = SCREEN_WIDTH / picture.width.toFloat()
        val sy = SCREEN_HEIGHT / picture.height.toFloat()
        val scale = if (fill) max(sx, sy) else min(sx, sy)
        val w = picture.width * scale
        val h = picture.height * scale
        val left = (SCREEN_WIDTH - w) / 2
        val top = (SCREEN_HEIGHT - h) / 2
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(picture, null, RectF(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
        return dither(out)
    }

    /** Floyd-Steinberg to 16 greys. Without it the panel shows bands where a picture has soft shades. */
    fun dither(picture: Bitmap): Bitmap {
        val w = picture.width
        val h = picture.height
        val row = IntArray(w)
        var error = IntArray(w + 2)
        var below = IntArray(w + 2)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) {
            picture.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val c = row[x]
                val a = c ushr 24
                // Transparent parts are drawn on white.
                val grey = ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 151 + (c and 255) * 28 shr 8) * a / 255 + 255 - a
                val wanted = (grey + error[x + 1] / 16).coerceIn(0, 255)
                val shown = (wanted * 15 + 127) / 255 * 17
                val e = wanted - shown
                error[x + 2] += e * 7
                below[x] += e * 3
                below[x + 1] += e * 5
                below[x + 2] += e
                row[x] = Color.rgb(shown, shown, shown)
            }
            out.setPixels(row, 0, w, 0, y, w, 1)
            val t = error
            error = below
            below = t
            below.fill(0)
        }
        return out
    }

    /** Written beside the target and then moved, so nobody reads half a file. Readable by the stock app. */
    fun save(picture: Bitmap, target: File, format: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG) {
        val temp = File(target.path + ".new")
        // False when the storage is full; what was written until then is no use.
        val whole = FileOutputStream(temp).use { picture.compress(format, 92, it) }
        temp.setReadable(true, false)
        if (!whole || !temp.renameTo(target)) temp.delete()
    }

    private const val MAX_PIXELS = 8_000_000L
}
