package dev.personal.nookbar

import android.annotation.SuppressLint
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.personal.nooklauncher.device.Frontlight
import dev.personal.nooklauncher.device.LauncherPages
import dev.personal.nooklauncher.device.LockScreen
import dev.personal.nooklauncher.device.Stock
import dev.personal.nooklauncher.ui.MATCH
import dev.personal.nooklauncher.ui.QuickSettings
import dev.personal.nooklauncher.ui.StatusBar
import dev.personal.nooklauncher.ui.WRAP
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.rule
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * The device's real status bar, in place of the one from com.nook.partner.
 *
 * Android allows one status bar window, and shows and hides it with the fullscreen flags of the app in front, so
 * there is nothing to detect here. The stock service must be disabled first: whichever of the two comes second
 * can't add its window, and the stock app would crash over it. So this does nothing while the stock one is enabled.
 *
 * It also takes over what else the stock service did that this device needs: the next lock screen picture after each wake,
 * the light when the Nook button is held (the ASSIST broadcast, see [LightActivity]), and ending the boot animation.
 */
class BarService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var bar: View? = null
    private lateinit var status: StatusBar
    private var quick: View? = null
    private var tries = 0
    private val preparing = AtomicBoolean()

    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (bar == null) return
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    removeQuick()
                    status.listen(false)
                }
                Intent.ACTION_SCREEN_ON -> {
                    status.listen(true)
                    status.refresh()
                    nextLockScreen()
                }
                Intent.ACTION_ASSIST -> if (screenOn()) Frontlight.switch(context, !Frontlight.isOn(context))
            }
        }
    }

    /** The Nook button leads elsewhere, and the bar goes away with it. Holding it doesn't. */
    private val leaving = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getStringExtra("reason") != "assist") removeQuick()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.removeCallbacksAndMessages(null)
        tries = 0
        if (bar == null) add()
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        LockScreen.forgetShown(this)
        val filter = IntentFilter()
        listOf(Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, Intent.ACTION_ASSIST).forEach { filter.addAction(it) }
        registerReceiver(events, filter)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        unregisterReceiver(events)
        removeQuick()
        bar?.let { windows().removeView(it) }
        super.onDestroy()
    }

    private fun add() {
        if (!Stock.statusBarDisabled(this)) {
            Log.i(TAG, "stock status bar is enabled, leaving it alone")
            return
        }
        status = StatusBar(this, { open(LauncherPages.LIBRARY) }, { openQuick() })
        val view = column()
        view.addView(status, LinearLayout.LayoutParams(MATCH, 0, 1f))
        view.addView(rule())
        val params = WindowManager.LayoutParams(
            MATCH, height(), TYPE_STATUS_BAR,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SPLIT_TOUCH,
            PixelFormat.OPAQUE
        )
        params.gravity = Gravity.TOP
        params.title = "NookBar"
        try {
            windows().addView(view, params)
            bar = view
            status.listen(screenOn())
            endBootAnimation()
        } catch (e: RuntimeException) {
            // The old bar's window may still be closing. A persistent app must not crash in a loop, so give up later.
            Log.w(TAG, "could not add the status bar", e)
            if (++tries < MAX_TRIES) handler.postDelayed({ add() }, 3000)
        }
    }

    /**
     * The quick settings, in a window of just their size, so that only that part of the screen is drawn. Because it can
     * have the focus, Android gives it every touch, also those beside it, and those close it.
     */
    @SuppressLint("UnspecifiedRegisterReceiverFlag") // Android 4.4 has no such flag
    private fun openQuick() {
        if (quick != null) return
        val leave = { page: String ->
            removeQuick()
            open(page)
        }
        val settings = QuickSettings(this, WebLink(this), { leave(LauncherPages.WEB_PAGE) }, { leave(LauncherPages.SETTINGS) })
        val window = object : FrameLayout(this) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_DOWN && (event.y < 0 || event.y >= height)) {
                    settings.close { removeQuick(this) }
                    return true
                }
                return super.dispatchTouchEvent(event)
            }
        }
        window.addView(settings, FrameLayout.LayoutParams(MATCH, WRAP))
        val params = WindowManager.LayoutParams(
            MATCH, WRAP, TYPE_STATUS_BAR_PANEL,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM,
            PixelFormat.OPAQUE
        )
        params.gravity = Gravity.TOP
        params.y = height()
        params.title = "NookBar quick settings"
        try {
            windows().addView(window, params)
        } catch (e: RuntimeException) {
            Log.w(TAG, "could not show the quick settings", e)
            return
        }
        quick = window
        registerReceiver(leaving, IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
    }

    /** At once. [only] for one that has been closing and may be gone already. */
    private fun removeQuick(only: View? = quick) {
        val window = quick ?: return
        if (window !== only) return
        quick = null
        unregisterReceiver(leaving)
        windows().removeView(window)
    }

    /** The boot logo stays on screen until the status bar sets this property. */
    @SuppressLint("PrivateApi")
    private fun endBootAnimation() {
        try {
            Class.forName("android.os.SystemProperties").getMethod("set", String::class.java, String::class.java)
                .invoke(null, "bn.bootanim.exit", "1")
        } catch (e: Exception) {
            Log.w(TAG, "could not end the boot animation", e)
        }
    }

    private fun height(): Int = resources.getDimensionPixelSize(
        resources.getIdentifier("status_bar_height", "dimen", "android")
    )

    private fun open(action: String) {
        try {
            startActivity(
                Intent(action).setClassName(LauncherPages.PACKAGE, LauncherPages.ACTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "launcher not available", e)
        }
    }

    /** Reading and scaling a picture can take a second or two, so it gets its own thread. */
    private fun nextLockScreen() {
        // Woken again while one is still being prepared: that one is still to be shown, and both would write one file.
        if (!preparing.compareAndSet(false, true)) return
        thread(name = "bar", priority = Thread.MIN_PRIORITY) {
            try {
                LockScreen.next(this)
            } catch (e: Exception) {
                Log.w(TAG, "could not set the lock screen", e)
            } finally {
                preparing.set(false)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun screenOn() = (getSystemService(Context.POWER_SERVICE) as PowerManager).isScreenOn

    private fun windows() = getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private companion object {
        const val TAG = "NookBar"
        const val MAX_TRIES = 20
        // Of WindowManager.LayoutParams, not public in API 19.
        const val TYPE_STATUS_BAR = 2000
        const val TYPE_STATUS_BAR_PANEL = 2014
    }
}
