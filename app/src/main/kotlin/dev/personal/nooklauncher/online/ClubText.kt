package dev.personal.nooklauncher.online

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** What the pages of the clubs say about proposals, dates and goals. No Android here. */

private const val DAY = 86_400_000L

private fun daysFrom(now: Long, to: Long): Int {
    fun day(ms: Long) = Calendar.getInstance().run {
        timeInMillis = ms
        // Noon, so that a change of the clocks doesn't matter.
        set(get(Calendar.YEAR), get(Calendar.MONTH), get(Calendar.DAY_OF_MONTH), 12, 0, 0)
        timeInMillis
    }
    return Math.round((day(to) - day(now)).toDouble() / DAY).toInt()
}

/** "today", "tomorrow", "Friday", or "January 15" when that is a week away or more. */
fun dayName(ms: Long, now: Long): String = when (daysFrom(now, ms)) {
    0 -> "today"
    1 -> "tomorrow"
    in 2..6 -> SimpleDateFormat("EEEE", Locale.US).format(Date(ms))
    else -> SimpleDateFormat("MMMM d", Locale.US).format(Date(ms))
}

/** For something that happened: "today", "yesterday", "on Sunday", "on March 3" or "in March 2025". */
fun pastDay(ms: Long, now: Long): String = when (-daysFrom(now, ms)) {
    0 -> "today"
    1 -> "yesterday"
    in 2..6 -> "on " + SimpleDateFormat("EEEE", Locale.US).format(Date(ms))
    in 7..300 -> "on " + SimpleDateFormat("MMMM d", Locale.US).format(Date(ms))
    else -> "in " + SimpleDateFormat("MMMM yyyy", Locale.US).format(Date(ms))
}

/** Until when a Nook has to connect. */
fun deadline(until: Long, now: Long, what: String) = if (until <= now) "The time is up. Connect to see the result." else "Connect by ${dayName(until, now)} $what"

private fun goalFormat() = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getDefault() }

fun goalDay(date: String): Long = try {
    goalFormat().parse(date)?.time ?: 0
} catch (e: java.text.ParseException) {
    0
}

/** The day some days after another one. */
fun goalDate(days: Int, from: Long): String = goalFormat().format(Calendar.getInstance().apply {
    timeInMillis = from
    add(Calendar.DAY_OF_MONTH, days)
}.time)

fun longDay(date: String): String = SimpleDateFormat("EEEE, MMMM d", Locale.US).format(Date(goalDay(date)))

private fun chapters(count: Int) = if (count == 1) "1 chapter" else "$count chapters"

fun goalText(goal: Goal?) = when {
    goal == null -> "No reading target"
    goal.weekly > 0 -> "${chapters(goal.weekly)} a week"
    else -> "Finish by " + SimpleDateFormat("MMMM d", Locale.US).format(Date(goalDay(goal.date)))
}

/** What the goal asks of you from here. Empty when there is nothing to say. */
fun paceText(goal: Goal?, page: Int, pages: Int, now: Long): String {
    if (goal == null || goal.weekly > 0 || pages <= 0) return ""
    val left = pages - page
    if (left <= 0) return "You are there."
    val days = daysFrom(now, goalDay(goal.date)) + 1
    if (days <= 0) return if (left == 1) "The day has passed. You have 1 page to go." else "The day has passed. You have $left pages to go."
    val each = (left + days - 1) / days
    return if (each == 1) "About 1 page a day from here." else "About $each pages a day from here."
}

/** What a proposal would do, as a title. [name] turns a person into a name. */
fun changeText(kind: String, goal: Goal?, to: Boolean, who: String, book: String, name: (String) -> String): String = when (kind) {
    "next" -> "The next book"
    "finish" -> "Finish “$book”"
    "target" -> if (goal == null) "No reading target" else if (goal.weekly > 0) "Read ${chapters(goal.weekly)} a week" else goalText(goal)
    "votes" -> if (to) "Make votes secret" else "Make votes public"
    "comments" -> if (to) "Turn comments on" else "Turn comments off"
    "curator" -> "Make ${name(who).you()} curator"
    "ban" -> "Ban ${name(who).you()}"
    "unban" -> "Lift the ban on ${name(who).you()}"
    "round" -> "Become a Round Table club"
    "left" -> "${name(who)} left, so everybody decides now"
    "absent" -> "${name(who)} was away for 90 days, so everybody decides now"
    else -> "Something this launcher is too old for"
}

/** "you" within a sentence. */
fun String.you() = if (this == "You") "you" else this

/** How it ended. */
fun outcomeText(d: Decision): String {
    val count = if (d.voted == 0) "nobody voted" else "${d.yes} for, ${d.no} against"
    return when {
        d.kind == "left" || d.kind == "absent" -> "A Round Table club since then"
        d.isAdvice && d.followed -> "Done"
        d.isAdvice && d.isOpen -> "Advisory · " + if (d.kind == "next") "${d.voted} of ${d.of} voted" else count
        d.why == "withdrawn" -> "Taken back"
        d.why == "declined" -> "Declined"
        d.why == "unanswered" -> "Not answered in time"
        d.why == "gone" -> "Fell away"
        d.why == "followed" -> "Offered by the curator"
        d.isAdvice -> "Put aside"
        d.kind == "next" -> if (d.winner.isEmpty()) "No book won" else "“${d.books.firstOrNull { it.id == d.winner }?.title}” won"
        d.why == "few" -> "Too few votes: ${d.voted} of ${d.of}"
        d.passed -> "Passed, $count"
        else -> "Didn’t pass, $count"
    }
}

/** The digits of an ISBN, if that is what an EPUB is known by. */
fun isbnOf(key: String): String {
    val digits = key.substringAfterLast(':').replace("-", "").replace(" ", "")
    return if (Regex("(97[89])?\\d{9}[\\dXx]").matches(digits)) digits.uppercase(Locale.US) else ""
}
