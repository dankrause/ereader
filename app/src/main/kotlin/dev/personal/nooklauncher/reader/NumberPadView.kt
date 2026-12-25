package dev.personal.nooklauncher.reader

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.dp
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.outline
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.weight

/** The keys to type a page number: like those of a phone, in one border. */
@SuppressLint("ViewConstructor")
class NumberPad(context: Context, onDigit: (Int) -> Unit, onDelete: () -> Unit, onGo: () -> Unit) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        background = context.outline()
        val inset = context.dp(2f)
        setPadding(inset, inset, inset, inset)
        fun line(vararg keys: View) {
            val row = context.row()
            for (key in keys) row.addView(key, weight(1f, MATCH))
            addView(row, LayoutParams(MATCH, 0, 1f))
        }
        fun digit(value: Int) = word("$value", Type.LARGE) { onDigit(value) }
        for (first in listOf(1, 4, 7)) line(digit(first), digit(first + 1), digit(first + 2))
        val delete = DeleteKey(context).apply {
            contentDescription = "Delete"
            setOnClickListener { onDelete() }
        }
        line(delete, digit(0), word("Go", Type.MEDIUM, onGo))
    }

    private fun word(text: String, size: Float, onTap: () -> Unit) = context.label(text, size, bold = true).apply {
        gravity = Gravity.CENTER
        setOnClickListener { onTap() }
    }

    companion object {
        const val WIDTH = 246f
        const val HEIGHT = 190f
    }
}

/** An arrow to the left with an x in it, as on a keyboard. */
private class DeleteKey(context: Context) : View(context) {
    private val u = context.dp(1f).toFloat()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.9f * u
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path().apply {
        moveTo(-6 * u, -9.5f * u); lineTo(14 * u, -9.5f * u); lineTo(14 * u, 9.5f * u); lineTo(-6 * u, 9.5f * u); lineTo(-14 * u, 0f); close()
        moveTo(0f, -4 * u); lineTo(8 * u, 4 * u)
        moveTo(8 * u, -4 * u); lineTo(0f, 4 * u)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.translate(width / 2f, height / 2f)
        canvas.drawPath(path, paint)
    }
}
