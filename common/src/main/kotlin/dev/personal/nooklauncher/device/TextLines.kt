package dev.personal.nooklauncher.device

import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils

/**
 * The part of a text that fits in so many lines, ending in "…" when that isn't all of it. By hand, because Android 4.4
 * sometimes draws a bit of the text after its own "…".
 */
fun cutToLines(value: String, paint: TextPaint, width: Int, lines: Int): String {
    val full = StaticLayout(value, paint, width, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false)
    if (full.lineCount <= lines) return value
    val start = full.getLineStart(lines - 1)
    // More than one line's worth, so that it always ends in "…".
    val rest = value.substring(start, minOf(value.length, maxOf(full.getLineEnd(lines - 1) + 1, start + 300))).replace('\n', ' ')
    return value.substring(0, start) + TextUtils.ellipsize(rest, paint, width.toFloat(), TextUtils.TruncateAt.END)
}
