package dev.personal.nooklauncher.device

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** Barnes & Noble's app that holds the stock status bar, the keyboard, the Wi-Fi page and the lock screen pictures. */
object Stock {
    const val PARTNER = "com.nook.partner"
    val STATUS_BAR = ComponentName(PARTNER, "$PARTNER.statusbar.StatusBarService")

    /** Then the place at the top of the screen is free for our own bar. */
    fun statusBarDisabled(context: Context) = try {
        context.packageManager.getComponentEnabledSetting(STATUS_BAR) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    } catch (e: IllegalArgumentException) {
        true // no such component
    }
}

/** How the status bar app opens the launcher's pages, and reaches its web access. */
object LauncherPages {
    const val PACKAGE = "dev.personal.nooklauncher"
    const val ACTIVITY = "$PACKAGE.MainActivity"
    const val LIBRARY = "$PACKAGE.LIBRARY"
    const val SETTINGS = "$PACKAGE.SETTINGS"
    /** The page with the QR code. */
    const val WEB_PAGE = "$PACKAGE.WEB"

    /** Answers the calls below with a bundle of [WEB_IS_ON], [WEB_WORDS] and [WEB_HAS_CODE], and reports changes under this name. */
    const val WEB = "$PACKAGE.web"
    const val WEB_ASK = "ask"
    const val WEB_ON = "on"
    const val WEB_OFF = "off"
    const val WEB_IS_ON = "on"
    const val WEB_WORDS = "words"
    const val WEB_HAS_CODE = "code"
}
