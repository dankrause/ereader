package dev.personal.nooklauncher.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import dev.personal.nooklauncher.ui.BLACK

/** Draws what [Qr.encode] made. */
@SuppressLint("ViewConstructor")
class QrView(context: Context, private val code: Array<BooleanArray>) : View(context) {
    private val paint = Paint().apply { color = BLACK }

    override fun onDraw(canvas: Canvas) {
        // Whole pixels, so the edges stay sharp. The page is white, which gives the rest of the edge it needs.
        val unit = minOf(width, height) / (code.size + 2)
        for ((y, row) in code.withIndex()) for ((x, on) in row.withIndex()) {
            if (on) canvas.drawRect((x + 1f) * unit, (y + 1f) * unit, (x + 2f) * unit, (y + 2f) * unit, paint)
        }
    }
}
