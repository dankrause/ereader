package dev.personal.nooklauncher.books

import android.content.Context
import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

fun progressText(book: Book) = when {
    book.finished -> "Finished"
    book.percent != null && book.opened > 0 -> "${book.percent}%"
    book.page > 0 -> "p. ${book.page}"
    else -> ""
}

/** "Today", "Dec 22" or "Dec 2024". */
fun dayText(ms: Long): String {
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = ms }
    val sameYear = now[Calendar.YEAR] == then[Calendar.YEAR]
    if (sameYear && now[Calendar.DAY_OF_YEAR] == then[Calendar.DAY_OF_YEAR]) return "Today"
    return SimpleDateFormat(if (sameYear) "MMM d" else "MMM yyyy", Locale.US).format(then.time)
}

/** "today, 2:55 PM", or the day alone for an earlier one. */
fun momentText(context: Context, ms: Long) = dayText(ms).let { if (it == "Today") "today, " + DateFormat.getTimeFormat(context).format(Date(ms)) else it }

/** "Page 8 of 131 (6%) · last opened today", "Last opened Dec 22" and so on. */
fun readingLine(book: Book) = when {
    book.opened == 0L -> "Not opened yet"
    book.pages > 0 -> "Page ${book.page} of ${book.pages} (${book.percent}%) · l${lastOpened(book).drop(1)}"
    else -> lastOpened(book)
}

private fun lastOpened(book: Book) = "Last opened " + dayText(book.opened).replace("Today", "today")

/** "English" for "en" or "en-US", and nothing for "und", which books use for an unknown language. */
fun languageName(code: String): String {
    val short = code.substringBefore('-').substringBefore('_')
    if (short.equals("und", ignoreCase = true)) return ""
    if (short.length !in 2..3) return code
    return Locale(short).getDisplayLanguage(Locale.US)
}
