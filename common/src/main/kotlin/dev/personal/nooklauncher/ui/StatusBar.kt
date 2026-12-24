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
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import dev.personal.nooklauncher.common.R
import dev.personal.nooklauncher.device.EInk
import java.util.Date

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
        addView(time, context.size(76f, -1f))
        if (onLibrary != null) addView(context.button("Library", onLibrary), context.size(-2f, 28f).margins(context, 8f))
        addView(View(context), weight())
        addView(wifi, context.size(36f, -1f))
        addView(charging, context.size(14f, -1f).margins(context, left = 5f))
        addView(battery, context.size(33f, -1f).margins(context, left = 3f))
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
        time.set(DateFormat.getTimeFormat(context).format(Date()))
        wifi.refresh()
    }

    private fun showBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        battery.set((level + 19) / 20)
        val plugged = if (intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0) View.VISIBLE else View.INVISIBLE
        if (charging.visibility != plugged) charging.visibility = plugged
    }
}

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
        val top = height / 2 - d(7.5f)
        canvas.drawColor(WHITE)
        paint.color = BLACK
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d(1.5f)
        canvas.drawRoundRect(RectF(d(0.75f), top + d(0.75f), d(28.75f), top + d(14.25f)), d(2.5f), d(2.5f), paint)
        paint.style = Paint.Style.FILL
        canvas.drawRect(d(30f), top + d(4.5f), d(32.5f), top + d(10.5f), paint)
        for (i in 0 until 5) {
            paint.color = if (i < blocks) BLACK else DIM
            canvas.drawRect(d(3f + 5 * i), top + d(3f), d(6.5f + 5 * i), top + d(12f), paint)
        }
    }
}

/** Four bars, filled up to the signal strength; a slash when Wi-Fi is off. Always the same outlines. */
@SuppressLint("ViewConstructor")
private class WifiBars(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var level = OFF

    @Suppress("DEPRECATION")
    fun refresh() {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val info = if (wm.isWifiEnabled) wm.connectionInfo else null
        val now = when {
            info == null -> OFF
            info.networkId == -1 -> 0
            else -> 1 + WifiManager.calculateSignalLevel(info.rssi, 4)
        }
        if (now == level) return
        level = now
        EInk.invalidate(this, EInk.DU)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(WHITE)
        paint.color = BLACK
        paint.strokeWidth = context.dp(1f).toFloat()
        val bar = context.dp(4f).toFloat()
        val gap = context.dp(2f).toFloat()
        val left = (width - 4 * bar - 3 * gap) / 2
        val bottom = height / 2f + context.dp(8f)
        for (i in 0 until 4) {
            val x = left + i * (bar + gap)
            paint.style = if (i < level) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
            canvas.drawRect(x, bottom - context.dp(4f + 4 * i), x + bar, bottom, paint)
        }
        if (level == OFF) canvas.drawLine(left, bottom - context.dp(16f), left + 4 * bar + 3 * gap, bottom, paint)
    }

    private companion object {
        const val OFF = -1
    }
}
