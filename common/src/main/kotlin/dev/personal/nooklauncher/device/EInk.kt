package dev.personal.nooklauncher.device

import android.view.View
import java.lang.reflect.Method

/**
 * Requests a specific e-ink update through the hidden View.invalidate(int) that B&N added to the framework.
 * On any other device, or if the call fails, it falls back to a normal invalidate.
 */
object EInk {
    // Waveforms (low bits)
    const val DU = 1
    const val GC16 = 2
    const val AUTO = 5

    // Flags
    const val FULL = 32
    const val WAIT = 64

    /** Whole-panel flash. The panel ignores the view's bounds for this one. */
    const val FULL_FLASH = FULL or WAIT or GC16

    private val invalidateMode: Method? = try {
        View::class.java.getMethod("invalidate", Int::class.javaPrimitiveType)
    } catch (e: Exception) {
        null
    }

    fun invalidate(view: View, mode: Int) {
        try {
            if (invalidateMode != null) {
                invalidateMode.invoke(view, mode)
                return
            }
        } catch (e: Exception) {
            // fall through to a normal update
        }
        view.invalidate()
    }
}
