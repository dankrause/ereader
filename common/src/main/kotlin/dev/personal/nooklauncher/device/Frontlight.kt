package dev.personal.nooklauncher.device

import android.content.Context
import android.provider.Settings
import kotlin.math.abs
import kotlin.math.roundToInt

/** The frontlight is Android's screen brightness; 0 turns it off. */
object Frontlight {
    private const val MAX = 255
    private const val DEFAULT = 87
    private const val STEP = 5
    private const val KEY_LAST = "nooklauncher_last_light"

    fun get(context: Context) =
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, DEFAULT)

    fun isOn(context: Context) = get(context) > 0

    fun set(context: Context, value: Int) {
        val v = value.coerceIn(0, MAX)
        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, v)
        if (v > 0) remember(context, v)
    }

    fun switch(context: Context, on: Boolean) {
        // The level may have been set by the stock settings, so remember it when switching off.
        if (!on && isOn(context)) remember(context, get(context))
        set(context, if (on) last(context) else 0)
    }

    /** Kept in the system settings, so the launcher and the status bar share it. */
    private fun last(context: Context) = Settings.System.getInt(context.contentResolver, KEY_LAST, DEFAULT)

    private fun remember(context: Context, value: Int) {
        Settings.System.putInt(context.contentResolver, KEY_LAST, value)
    }

    /** To the next multiple of 5 percent. The percentage is what counts, and the device gets the value nearest to it. */
    fun step(context: Context, steps: Int) = set(context, valueOf(after(percent(context), steps)))

    fun percent(context: Context) = percentOf(get(context))

    fun next(percent: Int, direction: Int) =
        (if (direction > 0) percent / STEP * STEP + STEP else (percent - 1).floorDiv(STEP) * STEP).coerceIn(0, 100)

    /** Several steps up, or down when it is negative. */
    fun after(percent: Int, steps: Int) = (1..abs(steps)).fold(percent) { now, _ -> next(now, steps) }

    fun valueOf(percent: Int) = (percent * MAX / 100f).roundToInt()

    /** Never 0 while there is light. */
    fun percentOf(value: Int) = if (value <= 0) 0 else maxOf(1, (value * 100f / MAX).roundToInt())
}
