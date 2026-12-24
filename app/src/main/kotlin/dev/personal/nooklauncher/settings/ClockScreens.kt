package dev.personal.nooklauncher.settings

import android.app.AlarmManager
import android.content.Context
import android.text.format.DateFormat
import android.view.View
import android.widget.FrameLayout
import dev.personal.nooklauncher.MainActivity
import dev.personal.nooklauncher.pages.Tool
import dev.personal.nooklauncher.pages.addPages
import dev.personal.nooklauncher.pages.header
import dev.personal.nooklauncher.pages.mainButton
import dev.personal.nooklauncher.pages.page
import dev.personal.nooklauncher.pages.text
import dev.personal.nooklauncher.ui.GREY
import dev.personal.nooklauncher.ui.PagerBar
import dev.personal.nooklauncher.ui.Stepper
import dev.personal.nooklauncher.ui.Type
import dev.personal.nooklauncher.ui.column
import dev.personal.nooklauncher.ui.label
import dev.personal.nooklauncher.ui.nextUpdate
import dev.personal.nooklauncher.ui.pageCount
import dev.personal.nooklauncher.ui.row
import dev.personal.nooklauncher.ui.rule
import dev.personal.nooklauncher.ui.size
import dev.personal.nooklauncher.ui.update
import dev.personal.nooklauncher.ui.weight
import java.util.Calendar
import java.util.TimeZone

/** Sets date and time by hand. */
class ClockScreen(host: MainActivity) : SettingsPage(host) {
    private val time = Calendar.getInstance()

    override val tool = Tool.SETTINGS

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Set date and time", { host.back() }))
        val steppers = LinkedHashMap<Stepper, () -> String>()
        fun field(name: String, unit: Int, text: () -> String) {
            lateinit var stepper: Stepper
            stepper = Stepper(host, text()) { step ->
                time.add(unit, step)
                // Going past midnight or a month's end changes the other fields too.
                steppers.forEach { (other, value) -> if (other !== stepper) other.show(value()) }
                text()
            }
            steppers[stepper] = text
            screen.item(setting(name, stepper, 180f), top = 10f)
        }
        field("Year", Calendar.YEAR) { "${time[Calendar.YEAR]}" }
        field("Month", Calendar.MONTH) { DateFormat.format("MMMM", time).toString() }
        field("Day", Calendar.DAY_OF_MONTH) { "${time[Calendar.DAY_OF_MONTH]}" }
        field("Hour", Calendar.HOUR_OF_DAY) { "%02d".format(time[Calendar.HOUR_OF_DAY]) }
        field("Minute", Calendar.MINUTE) { "%02d".format(time[Calendar.MINUTE]) }
        val result = screen.note("This turns off setting the time from the network.")
        screen.item(host.mainButton("Set") {
            val ms = time.apply { set(Calendar.SECOND, 0) }.timeInMillis
            background({ Clock.setAutomatic(false) && Clock.set(ms) }) { ok ->
                if (ok) host.back() else result.update("Could not set the clock")
            }
        })
        return screen
    }
}

/** Picks the time zone from the cities below. */
class ZoneScreen(host: MainActivity) : SettingsPage(host) {
    private val zones = Zones.all()
    private var page = zones.indexOf(TimeZone.getDefault().id).coerceAtLeast(0) / ROWS
    private lateinit var list: FrameLayout
    private lateinit var pager: PagerBar

    override val tool = Tool.SETTINGS

    override fun build(): View {
        val screen = host.page()
        screen.addView(host.header("Time zone", { host.back() }))
        list = FrameLayout(host)
        pager = PagerBar(host) { turn(it) }
        screen.addPages(list, pager, top = 8f)
        fill()
        return screen
    }

    private fun fill() {
        val column = host.column()
        val current = TimeZone.getDefault().id
        for (id in zones.drop(page * ROWS).take(ROWS)) {
            if (column.childCount > 0) column.addView(host.rule())
            val line = host.row()
            line.addView(host.label(Zones.city(id) + if (id == current) "  ✓" else "", Type.MEDIUM, bold = id == current), weight())
            line.addView(host.label(Zones.offset(id), Type.LABEL, color = GREY))
            line.setOnClickListener {
                (host.getSystemService(Context.ALARM_SERVICE) as AlarmManager).setTimeZone(id)
                TimeZone.setDefault(TimeZone.getTimeZone(id))
                host.refreshStatus()
                host.back()
            }
            column.addView(line, host.size(-1f, 42f))
        }
        list.removeAllViews()
        list.addView(column)
        pager.nextUpdate { pager.show(page, pages()) }
    }

    private fun pages() = pageCount(zones.size, ROWS)

    override fun turn(direction: Int) {
        if (page + direction !in 0 until pages()) return
        page += direction
        host.change(list) { fill() }
    }

    private companion object {
        const val ROWS = 11
    }
}

