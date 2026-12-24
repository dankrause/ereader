package dev.personal.nooklauncher.settings

import android.content.Context
import android.content.pm.PackageManager
import dev.personal.nooklauncher.device.LockScreen
import dev.personal.nooklauncher.device.Stock
import dev.personal.nooklauncher.system.Root

/**
 * Switches between the stock status bar and ours (the "bar" app in /system/priv-app). Android allows only one. Ours
 * leaves the place alone while the stock service is enabled, so that setting alone decides, from the next start.
 */
object StockBar {
    private const val OURS = "dev.personal.nookbar"

    fun canReplace(context: Context) = try {
        context.packageManager.getApplicationInfo(OURS, PackageManager.GET_DISABLED_COMPONENTS)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    fun isReplaced(context: Context) = Stock.statusBarDisabled(context)

    /**
     * Chooses the bar and restarts the device. Needs root; call off the main thread. Returns only if it failed.
     *
     * Swapping without a restart means stopping com.nook.partner, which also runs the keyboard. That made it crash
     * over and over, so don't.
     */
    fun replace(context: Context, ours: Boolean): Boolean {
        // The stock bar only moves on to the next lock screen picture when it uses its own.
        if (!ours) LockScreen.showStock(context)
        Root.run("pm ${if (ours) "disable" else "enable"} ${Stock.STATUS_BAR.flattenToShortString()} && sync && reboot", 25000)
        // Still here, so our bar stays, and with it our own pictures.
        if (!ours) LockScreen.next(context)
        return false
    }
}
