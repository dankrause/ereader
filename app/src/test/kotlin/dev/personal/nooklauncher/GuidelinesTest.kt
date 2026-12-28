package dev.personal.nooklauncher

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Checks the rules of DESIGN.md and CONTRIBUTING.md that can be read off the sources.
 * When one is in the way for a good reason, change the guideline first, then this.
 */
class GuidelinesTest {
    private class Source(val path: String, text: String) {
        /** Without comments, but with the same line numbers. */
        val code = text.replace(Regex("(?s)/\\*\\*?\\s.*?\\*/")) { "\n".repeat(it.value.count { c -> c == '\n' }) }
            .lines().map { if (it.trimStart().startsWith("//")) "" else it.replace(Regex("\\s//\\s.*"), "") }
        val name = path.substringAfterLast('/')
        val folder = path.substringBeforeLast('/').substringAfterLast('/')

        /** Whether it draws on the screen. */
        val isUi = folder in listOf("pages", "ui") || name.endsWith("Screen.kt") || name.endsWith("Screens.kt") || name.endsWith("View.kt") || name in listOf("MainActivity.kt", "BarService.kt")
    }

    private val sources = listOf("app", "bar", "common").flatMap { module ->
        val root = File("../$module/src/main/kotlin")
        root.walk().filter { it.extension == "kt" }.map { Source("$module/" + it.relativeTo(root).path, it.readText()) }.toList()
    }

    private val css = File("src/main/assets/web/app.css").readLines()

    private fun forbid(why: String, pattern: String, where: (Source) -> Boolean = { true }) {
        val regex = Regex(pattern)
        val found = sources.filter(where).flatMap { source ->
            source.code.mapIndexedNotNull { i, line -> if (regex.containsMatchIn(line)) "${source.path}:${i + 1}: ${line.trim()}" else null }
        }
        assertTrue("$why\n" + found.joinToString("\n"), found.isEmpty())
    }

    @Test fun findsTheSources() = assertTrue("${sources.size} files", sources.size > 40 && css.size > 100)

    // ---------- design ----------

    @Test fun nothingPopsUpScrollsOrMoves() = forbid(
        "E-ink: pages and controls in place, no popups, scrolling or animation.",
        "\\b(Toast|AlertDialog|Dialog|PopupWindow|PopupMenu|Spinner|ScrollView|HorizontalScrollView|ListView|GridView|ProgressBar|ValueAnimator|ObjectAnimator|ViewPropertyAnimator|AnimationUtils)\\b|\\.animate\\(|startAnimation"
    )

    @Test fun textSizesComeFromTheScale() {
        forbid("Use a size of ui/Type.", "setTextSize\\((?!TypedValue\\.COMPLEX_UNIT_DIP, (size\\)|Type\\.|if \\(.*\\) Type\\.\\w+ else Type\\.))")
        // A number in the place of the size: the first one, unless a layout or a list of weights began before it.
        forbid("Use a size of ui/Type.", "\\b(label|text|addText|Script|Blurb|textPainter)\\((?:(?!Type\\.|size\\(|margins\\(|listOf\\(\\d).)*, \\d+(\\.\\d+)?f\\b") { it.isUi && it.name != "Views.kt" }
    }

    @Test fun coloursComeFromTheToolkit() = forbid(
        "Use BLACK, WHITE, GREY or DIM of ui/Views.kt.", "\\bColor\\.|0x[Ff]{2}[0-9A-Fa-f]{6}\\b"
    ) { it.isUi && it.name != "Views.kt" }

    @Test fun textOnScreenHasRealApostrophes() = forbid("Write ’ in text people read.", "\"[^\"]*[a-z]'(s|t|re|ll|ve|d|m)\\b[^\"]*\"") { it.isUi }

    @Test fun nobodyHasToKnowWhatALauncherIs() = forbid(
        "Say “this version”, “the Nook” or what it does. Only its name, Nook Launcher, may stay.",
        "^(?!.*\\bLog\\.).*\"([^\"]* )?(?<!Nook )([Ll]aunchers? [^\"]*|(?<= )[Ll]aunchers?\\b[^\"]*)\""
    )

    @Test fun webPageUsesItsTokens() {
        val loose = css.mapIndexedNotNull { i, line ->
            val rest = line.replace(Regex("--[\\w-]+:[^;}]*"), "")
            if (Regex("#[0-9A-Fa-f]{3,8}\\b(?![^{]*\\{)|rgba?\\(").containsMatchIn(rest)) "app.css:${i + 1}: $line" else null
        }
        assertTrue("Use a token of :root.\n" + loose.joinToString("\n"), loose.isEmpty())
        val sizes = css.flatMap { Regex("font-size:([\\d.]+)px").findAll(it).map { m -> m.groupValues[1] } }.toSet() - setOf("12.5", "13.5", "15", "16", "20", "24", "28", "34", "44")
        assertTrue("Not on the page's scale: $sizes", sizes.isEmpty())
        val moving = css.filter { Regex("transition|animation|@keyframes").containsMatchIn(it) }
        assertTrue("The page has no animation.\n" + moving.joinToString("\n"), moving.isEmpty())
    }

    @Test fun webPageBarsStayAtTheBottom() {
        val sliding = css.filter { Regex("env\\(").containsMatchIn(it.replace(Regex("/\\*.*?\\*/"), "")) }
        assertTrue("Phones change env(safe-area-inset-bottom) while you scroll, so what uses it moves.\n" + sliding.joinToString("\n"), sliding.isEmpty())
    }

    // ---------- power ----------

    @Test fun onlyAwakeHoldsLocks() = forbid("Use system/Awake.kt.", "newWakeLock|createWifiLock|createMulticastLock|FLAG_KEEP_SCREEN_ON") { it.name != "Awake.kt" }

    @Test fun nothingWakesTheNook() = forbid(
        "No alarms and no repeating timers.", "setRepeating|setInexactRepeating|setExact|RTC_WAKEUP|scheduleAtFixedRate|scheduleWithFixedDelay|java\\.util\\.Timer\\b"
    )

    // ---------- code ----------

    @Test fun dataDoesNotKnowThePages() = forbid(
        "Only pages, ui, *Screen(s).kt, *View.kt and MainActivity may use views.",
        "^import (android\\.(view|widget)\\.|dev\\.personal\\.nooklauncher\\.(pages|ui)\\.|dev\\.personal\\.nooklauncher\\.MainActivity|dev\\.personal\\.nooklauncher\\.(?!device\\.)\\w+\\.\\w+Screens?$)"
        // The e-ink call is a method of View.
    ) { !it.isUi && it.name != "EInk.kt" }

    @Test fun commonDoesNotKnowTheApps() {
        forbid("common/ is below both apps.", "^import dev\\.personal\\.(nookbar|nooklauncher\\.(books|reader|catalogs|web|club|settings|system|updates|pages))\\b") { it.path.startsWith("common/") }
        forbid("The status bar shares only common/.", "^import dev\\.personal\\.nooklauncher\\.(books|reader|catalogs|web|club|settings|system|updates|pages)\\b") { it.path.startsWith("bar/") }
    }

    @Test fun nothingKitKatLacks() = forbid("Compiled against a recent SDK, these bind to methods Android 4.4 doesn't have.", "\\.(removeFirst|removeLast)\\(\\)")

    @Test fun threadsHaveNames() = forbid("Name the thread, so that a log or a trace says whose it is.", "\\bthread( \\{|\\((?!.*name = ))|\\bThread \\{")
}
