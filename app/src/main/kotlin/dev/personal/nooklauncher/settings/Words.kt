package dev.personal.nooklauncher.settings

import dev.personal.nooklauncher.books.Filter
import dev.personal.nooklauncher.books.Sort
import kotlin.math.abs

/** What the settings say about themselves in a few words. No Android here. */
object Words {
    /** Milliseconds until the screen turns off, and page changes between two full flashes; 0 is never. */
    val TIMEOUTS = listOf(15_000, 30_000, 60_000, 120_000, 300_000, 600_000, 1_800_000)
    val FLASHES = listOf(0, 1, 2, 3, 6, 10, 15, 20, 25, 30, 40, 50)

    /** The value a step away from [now], which may be one that isn't on the list. */
    fun step(all: List<Int>, now: Int, direction: Int): Int {
        val nearest = all.indices.minByOrNull { abs(all[it] - now) } ?: return now
        return all[(nearest + direction).coerceIn(0, all.size - 1)]
    }

    fun timeout(ms: Int) = if (ms < 60_000) "${ms / 1000} s" else "${ms / 60_000} min"

    fun flash(pages: Int) = if (pages == 0) "Never" else count(pages, "page")

    fun count(n: Int, one: String) = if (n == 1) "1 $one" else "$n ${one}s"

    fun screen(light: String, ms: Int) = "Light ${light.lowercase()}, off after ${timeout(ms)}"

    fun wifi(isOn: Boolean, isConnected: Boolean, web: Boolean) =
        (if (!isOn) "Turned off" else if (isConnected) "Connected" else "Not connected yet") + ". Web access is " + if (web) "on" else "off"

    /** What to look for when Wi-Fi is turned on. */
    fun wifiStart(updates: Boolean, club: Boolean, follows: Boolean) =
        listOfNotNull("updates".takeIf { updates }, "Book club".takeIf { club }, "followed lists".takeIf { follows })
            .joinToString(", ").replaceFirstChar { it.uppercase() }.ifEmpty { "Looks for nothing" }

    fun reading(font: String, size: Int, lines: Int) = "$font $size, ${listOf("close", "normal", "wide").getOrElse(lines) { "normal" }} lines"

    fun library(filter: Filter, sort: Sort) = "Opens on ${filter.label}, by ${if (sort == Sort.RECENT) "last read" else sort.label.lowercase()}"

    fun catalogs(count: Int, followed: Int) = count(count, "catalog") + if (followed == 0) "" else ", follows " + count(followed, "list")

    fun wikipedia(kept: Int) = "Keeps " + if (kept == 0) "only what you saved" else "the last $kept"

    fun feeds(count: Int, whenToLook: Int) =
        if (count == 0) "No feeds yet" else count(count, "feed") + ", " + listOf("looks when you open it", "looks on every page").getOrElse(whenToLook) { "only when you ask" }
}
