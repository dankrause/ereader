package dev.personal.nooklauncher.ui

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.provider.Settings
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import dev.personal.nooklauncher.common.R
import dev.personal.nooklauncher.device.EInk
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Our own bar: time, Wi-Fi strength and battery. Each part updates on its own. A tap anywhere is for the [QuickSettings]. */
@SuppressLint("ViewConstructor")
class StatusBar(context: Context, onLibrary: (() -> Unit)?, onTap: () -> Unit) : LinearLayout(context) {
    private val time = Reading()
    private val battery = BatteryBlocks(context)
    private val charging = ImageView(context).apply {
        setImageResource(R.drawable.ic_charging)
        scaleType = ImageView.ScaleType.CENTER
        visibility = View.INVISIBLE
    }
    private val wifi = WifiBars(context)
    /** Called each time the clock moves on, which is only heard while the bar is on screen. */
    var onMinute: (() -> Unit)? = null

    /** A short pure-black text that repaints fast and only when it changes. */
    private inner class Reading : View(context) {
        private var value = ""
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BLACK
            textSize = context.dp(Type.LABEL).toFloat()
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        fun set(text: String) {
            if (text == value) return
            value = text
            EInk.invalidate(this, EInk.DU)
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(WHITE)
            canvas.drawText(value, 0f, height / 2 - (paint.ascent() + paint.descent()) / 2, paint)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BATTERY_CHANGED) showBattery(intent) else refresh()
            if (intent.action == Intent.ACTION_TIME_TICK) onMinute?.invoke()
        }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(WHITE)
        setPadding(context.dp(PAGE), 0, context.dp(PAGE), 0)
        addView(time, context.size(if (showsDay(context)) WITH_DAY else TIME, -1f))
        if (onLibrary != null) addView(context.button("Library", onLibrary), context.size(-2f, 28f).margins(context, 8f))
        addView(View(context), weight())
        addView(wifi, context.size(18.5f, -1f))
        addView(charging, context.size(10f, -1f).margins(context, left = 3f))
        addView(battery, context.size(32.5f, -1f).margins(context, left = 3f))
        setOnClickListener { onTap() }
    }

    private var listening = false

    /** Only while somebody can see the bar: every change it hears about wakes this process. Catches up when switched on. */
    fun listen(on: Boolean) {
        if (on == listening) return
        listening = on
        if (!on) {
            context.unregisterReceiver(receiver)
            return
        }
        val filter = IntentFilter()
        listOf(
            Intent.ACTION_TIME_TICK, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_BATTERY_CHANGED, WifiManager.RSSI_CHANGED_ACTION, WifiManager.WIFI_STATE_CHANGED_ACTION,
            WifiManager.NETWORK_STATE_CHANGED_ACTION
        ).forEach { filter.addAction(it) }
        // Battery state is sticky, so the receiver gets the current value straight away.
        context.registerReceiver(receiver, filter)
        refresh()
    }

    override fun onDetachedFromWindow() {
        listen(false)
        super.onDetachedFromWindow()
    }

    fun refresh() {
        val withDay = showsDay(context)
        val width = context.dp(if (withDay) WITH_DAY else TIME)
        if (time.layoutParams.width != width) time.layoutParams = time.layoutParams.apply { this.width = width }
        val now = Date()
        val day = if (withDay) SimpleDateFormat("EEE, MMM d, ", Locale.US).format(now) else ""
        time.set(day + DateFormat.getTimeFormat(context).format(now))
        wifi.refresh()
    }

    private fun showBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        battery.set((level + 19) / 20)
        val plugged = if (intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0) View.VISIBLE else View.INVISIBLE
        if (charging.visibility != plugged) charging.visibility = plugged
    }

    companion object {
        private const val TIME = 76f
        private const val WITH_DAY = 160f
        /** A system setting, because both apps draw this bar. */
        private const val KEY_DAY = "nooklauncher_bar_day"

        fun showsDay(context: Context) = Settings.System.getInt(context.contentResolver, KEY_DAY, 0) == 1

        fun setShowsDay(context: Context, on: Boolean) {
            Settings.System.putInt(context.contentResolver, KEY_DAY, if (on) 1 else 0)
        }
    }
}

/** The height of both icons, which are built from the same blocks. */
private const val ICON = 14f
private const val BLOCK = 3.5f
private const val STEP = 5f

/** An outlined battery with five blocks, black up to the level and grey above it. */
@SuppressLint("ViewConstructor")
private class BatteryBlocks(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var blocks = -1

    fun set(count: Int) {
        if (count == blocks) return
        blocks = count
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        fun d(v: Float) = context.dp(1f) * v
        val top = height / 2 - d(ICON / 2)
        canvas.drawColor(WHITE)
        paint.color = BLACK
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d(1.5f)
        canvas.drawRoundRect(RectF(d(0.75f), top + d(0.75f), d(28.75f), top + d(ICON - 0.75f)), d(2f), d(2f), paint)
        paint.style = Paint.Style.FILL
        canvas.drawRect(d(30.5f), top + d(4.5f), d(32.5f), top + d(9.5f), paint)
        for (i in 0 until 5) {
            paint.color = if (i < blocks) BLACK else DIM
            canvas.drawRect(d(3f + STEP * i), top + d(3f), d(3f + BLOCK + STEP * i), top + d(ICON - 3f), paint)
        }
    }
}

/** Four bars, black up to the signal strength and grey above it. Without a connection all are grey, with a small x in the free corner. */
@SuppressLint("ViewConstructor")
private class WifiBars(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var level = 0

    @Suppress("DEPRECATION")
    fun refresh() {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val info = if (wm.isWifiEnabled) wm.connectionInfo else null
        val now = if (info == null || info.networkId == -1) 0 else 1 + WifiManager.calculateSignalLevel(info.rssi, BARS.size)
        if (now == level) return
        level = now
        // Not in the fast mode, which has no grey.
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        fun d(v: Float) = context.dp(1f) * v
        val top = height / 2 - d(ICON / 2)
        canvas.drawColor(WHITE)
        BARS.forEachIndexed { i, tall ->
            paint.color = if (i < level) BLACK else DIM
            canvas.drawRect(d(STEP * i), top + d(ICON - tall), d(STEP * i + BLOCK), top + d(ICON), paint)
        }
        if (level > 0) return
        paint.color = BLACK
        paint.strokeWidth = d(1.9f)
        canvas.drawLine(d(1f), top + d(1f), d(5f), top + d(5f), paint)
        canvas.drawLine(d(5f), top + d(1f), d(1f), top + d(5f), paint)
    }

    private companion object {
        val BARS = listOf(4f, 7f, 10.5f, ICON)
    }
}
