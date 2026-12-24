package dev.personal.nooklauncher.settings

import android.content.Context
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.provider.Settings
import dev.personal.nooklauncher.system.Root
import dev.personal.nooklauncher.system.online
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/** Sets the device clock. Android only lets system apps do that, so it goes through su. Call off the main thread. */
object Clock {
    private const val SERVER = "pool.ntp.org"
    private const val NTP_TO_UNIX_SECONDS = 2_208_988_800L

    fun isAutomatic(context: Context) = Settings.Global.getInt(context.contentResolver, Settings.Global.AUTO_TIME, 0) == 1

    /** Android's own daily network time update. */
    fun setAutomatic(on: Boolean): Boolean = Root.worked(Root.run("settings put global auto_time ${if (on) 1 else 0}"))

    fun set(ms: Long): Boolean {
        val stamp = SimpleDateFormat("yyyyMMdd.HHmmss", Locale.US).format(Date(ms))
        // The full path: busybox also has a "date", with a different format.
        return Root.worked(Root.run("/system/bin/date -s $stamp"))
    }

    /** Asks a time server and sets the clock. Returns a line to show. */
    fun sync(context: Context): String {
        if (!connect(context)) return "Wi-Fi is not connected"
        val offset = try {
            ntpOffset()
        } catch (e: Exception) {
            return "No answer from the time server"
        }
        // Setting takes whole seconds, so round instead of cutting off.
        if (!set(System.currentTimeMillis() + offset + 500)) return "Could not set the clock"
        return "Synced, was off by ${"%.1f".format(Locale.US, abs(offset) / 1000.0)} s"
    }

    /** The device drops Wi-Fi when idle, so ask for it back and wait a little. */
    @Suppress("DEPRECATION")
    private fun connect(context: Context): Boolean {
        if (online(context)) return true
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        if (!wifi.isWifiEnabled) return false
        wifi.reconnect()
        repeat(30) {
            Thread.sleep(500)
            if (online(context)) return true
        }
        return false
    }

    /** How far the device clock is behind the server, in ms. */
    private fun ntpOffset(): Long = DatagramSocket().use { socket ->
        socket.soTimeout = 5000
        val data = ByteArray(48)
        data[0] = 0x1B // version 3, client
        val sentAt = System.currentTimeMillis()
        val ticks = SystemClock.elapsedRealtime()
        socket.send(DatagramPacket(data, data.size, InetAddress.getByName(SERVER), 123))
        socket.receive(DatagramPacket(data, data.size))
        val roundTrip = SystemClock.elapsedRealtime() - ticks
        val received = timestamp(data, 32)
        val transmitted = timestamp(data, 40)
        check(data[1].toInt() != 0 && transmitted > 0) { "server has no time" }
        ((received - sentAt) + (transmitted - (sentAt + roundTrip))) / 2
    }

    private fun timestamp(data: ByteArray, at: Int): Long {
        fun word(from: Int) = (0 until 4).fold(0L) { sum, i -> (sum shl 8) or (data[from + i].toLong() and 0xFF) }
        return (word(at) - NTP_TO_UNIX_SECONDS) * 1000 + ((word(at + 4) * 1000) shr 32)
    }
}

/** One or two cities for every offset in common use, west to east. */
object Zones {
    private val LIST = listOf(
        "Pacific/Honolulu", "America/Anchorage", "America/Los_Angeles", "America/Phoenix", "America/Denver",
        "America/Chicago", "America/Mexico_City", "America/New_York", "America/Bogota", "America/Halifax",
        "America/St_Johns", "America/Sao_Paulo", "America/Argentina/Buenos_Aires", "Atlantic/Azores", "Europe/London",
        "Africa/Lagos", "Europe/Paris", "Europe/Berlin", "Europe/Athens", "Africa/Cairo", "Africa/Johannesburg",
        "Europe/Istanbul", "Europe/Moscow", "Asia/Tehran", "Asia/Dubai", "Asia/Kabul", "Asia/Karachi", "Asia/Kolkata",
        "Asia/Kathmandu", "Asia/Dhaka", "Asia/Yangon", "Asia/Bangkok", "Asia/Shanghai", "Asia/Singapore",
        "Australia/Perth", "Asia/Tokyo", "Asia/Seoul", "Australia/Adelaide", "Australia/Sydney", "Pacific/Noumea",
        "Pacific/Auckland"
    )

    /** The current zone is always in the list, even when it isn't one of the cities above. */
    fun all(): List<String> {
        val known = TimeZone.getAvailableIDs().toSet()
        val current = TimeZone.getDefault().id
        return (LIST.filter { it in known } + current).distinct().sortedBy { TimeZone.getTimeZone(it).rawOffset }
    }

    fun city(id: String) = id.substringAfterLast('/').replace('_', ' ')

    /** Such as "UTC−5" or "UTC+5:30", with daylight saving time if it applies today. */
    fun offset(id: String): String {
        val minutes = TimeZone.getTimeZone(id).getOffset(System.currentTimeMillis()) / 60_000
        if (minutes == 0) return "UTC"
        val rest = abs(minutes) % 60
        return "UTC" + (if (minutes < 0) "−" else "+") + abs(minutes) / 60 + if (rest == 0) "" else ":%02d".format(rest)
    }
}
