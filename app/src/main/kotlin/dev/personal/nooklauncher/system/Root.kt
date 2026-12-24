package dev.personal.nooklauncher.system

import kotlin.concurrent.thread

/** Commands that need root, through SuperSU. */
object Root {
    private const val MAX_LINES = 12
    private const val SHORT_MS = 8000

    /** Runs a command through su (may show a permission prompt). Blocks, so call it off the main thread. */
    fun run(cmd: String, timeoutMs: Int = SHORT_MS): String = try {
        val path = "export PATH=\$PATH:/system/xbin:/system/bin:/sbin; "
        val process = Runtime.getRuntime().exec(arrayOf("su", "-c", path + cmd))
        val watchdog = thread(name = "root watchdog") {
            try {
                Thread.sleep(timeoutMs.toLong())
                process.destroy()
            } catch (e: InterruptedException) {
                // finished in time
            }
        }
        val lines = process.inputStream.bufferedReader().readLines() +
            process.errorStream.bufferedReader().readLines().map { "err: $it" }
        val code = process.waitFor()
        watchdog.interrupt()
        buildString {
            lines.take(MAX_LINES).forEach { line(it) }
            if (lines.size > MAX_LINES) line("… ${lines.size - MAX_LINES} more lines")
            line("exit $code")
        }
    } catch (e: Exception) {
        "su failed: ${e.javaClass.simpleName}: ${e.message}\n"
    }

    /** Whether the output of [run] is that of a command that worked. */
    fun worked(output: String) = output.trim().endsWith("exit 0") && "err:" !in output

    private fun StringBuilder.line(text: String) {
        append(text).append('\n')
    }
}
