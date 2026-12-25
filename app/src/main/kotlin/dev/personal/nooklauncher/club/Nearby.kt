package dev.personal.nooklauncher.club

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import dev.personal.nooklauncher.system.Ears
import dev.personal.nooklauncher.system.online
import dev.personal.nooklauncher.system.ownPlace
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors

/** Another Nook that was heard on this network. [port] is 0 while it can't be reached. */
class Nook(val id: String, val name: String, val address: String, val port: Int, val heard: Long) {
    /** Its Book club is open. Otherwise it only exchanges what belongs to a book you read together. */
    val isOpen get() = port > 0 && name.isNotEmpty()
}

/**
 * Finds other Nooks by short messages to everyone on the network. It has no timer: the clock of the status bar calls
 * [look] once a minute while the launcher is on screen, in a book the turning of pages does, and every fifth time one message goes out. In between, a thread
 * waits for messages of others, which takes no work until one arrives. Belongs to the main thread.
 */
class Nearby(
    private val context: Context, private val self: () -> Notice, private val members: () -> List<Member>, private val changed: () -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "nearby").apply { priority = Thread.MIN_PRIORITY } }
    private val ears = Ears(context, "nearby")
    /** The worker's. */
    private var socket: DatagramSocket? = null
    private var known: Map<String, Nook> = emptyMap()
    private var listening = false
    private var lastRound = 0L

    fun all(): List<Nook> = known.values.filter { SystemClock.elapsedRealtime() - it.heard < GONE_MS }.sortedBy { it.id }

    fun find(id: String) = all().firstOrNull { it.id == id }

    /** Nothing is sent or heard while this is off. */
    fun listen(on: Boolean) {
        if (on == listening) return
        listening = on
        if (on) look() else {
            ears.release()
            worker.execute { close() }
        }
    }

    /** Sends a message when the last one is old enough, or [now]. [closely]: somebody is waiting for the result. */
    fun look(now: Boolean = false, closely: Boolean = false) {
        if (!listening) return
        forget()
        if (!online(context)) {
            ears.release()
            worker.execute { close() }
            return
        }
        if (closely) ears.hold(CLOSELY_MS) else ears.release()
        val time = SystemClock.elapsedRealtime()
        val due = now || lastRound == 0L || time - lastRound >= ROUND_MS
        if (due) lastRound = time
        val notice = self().copy(asks = true)
        val friends = members().map { it.address }.filter { it.isNotEmpty() }.distinct()
        worker.execute {
            open()
            if (due && !everyone(notice, friends)) main.post { lastRound = 0 }
        }
    }

    /** Tells the others that something about this Nook has changed. */
    fun tell() {
        if (!listening || !online(context)) return
        val notice = self()
        worker.execute {
            open()
            everyone(notice, emptyList())
        }
    }

    /** Asks one address, for networks that don't pass on messages to everyone. [failed] is told on the main thread. */
    fun ask(address: String, failed: () -> Unit) {
        val notice = self().copy(asks = true)
        worker.execute {
            open()
            val sent = try {
                send(notice, InetSocketAddress(InetAddress.getByName(address), PORT))
            } catch (e: IOException) {
                false
            }
            if (!sent) main.post(failed)
        }
    }

    /** Somebody talked to this Nook in another way. */
    fun met(nook: Nook) {
        known = known + (nook.id to nook)
        changed()
    }

    /** It didn't answer, so it isn't reachable until it says so again. */
    fun lost(id: String) {
        val nook = known[id]?.takeIf { it.port != 0 } ?: return
        known = known + (id to Nook(id, "", nook.address, 0, nook.heard))
        changed()
    }

    private fun forget() {
        val still = all()
        if (still.size == known.size) return
        known = still.associateBy { it.id }
        changed()
    }

    private fun hear(notice: Notice, address: String) {
        if (!listening) return
        val before = find(notice.id)
        if (before == null && known.size >= MOST) return
        known = known + (notice.id to Nook(notice.id, notice.name, address, notice.port, SystemClock.elapsedRealtime()))
        if (before == null || before.name != notice.name || before.address != address || before.port != notice.port) changed()
    }

    // ---------- on the worker ----------

    private fun open() {
        if (socket != null) return
        try {
            val new = DatagramSocket(null)
            new.reuseAddress = true
            new.broadcast = true
            new.bind(InetSocketAddress(PORT))
            socket = new
            Thread({ receive(new) }, "nearby ears").apply { priority = Thread.MIN_PRIORITY }.start()
        } catch (e: IOException) {
            Log.w(TAG, "can't listen", e)
        }
    }

    private fun close() {
        socket?.close()
        socket = null
    }

    private fun everyone(notice: Notice, friends: List<String>): Boolean {
        val place = ownPlace() ?: return false
        val sent = send(notice, InetSocketAddress(place.broadcast ?: InetAddress.getByName("255.255.255.255"), PORT))
        // In case the network doesn't pass on messages to everyone. These are addresses, so nothing is looked up.
        for (address in friends) if (address != place.address.hostAddress) send(notice, InetSocketAddress(InetAddress.getByName(address), PORT))
        return sent
    }

    private fun send(notice: Notice, to: InetSocketAddress): Boolean = try {
        val bytes = notice.encode()
        socket?.send(DatagramPacket(bytes, bytes.size, to))
        socket != null
    } catch (e: IOException) {
        Log.i(TAG, "not sent: $e")
        false
    }

    /** On a thread of its own, until the socket is closed. */
    private fun receive(from: DatagramSocket) {
        val packet = DatagramPacket(ByteArray(Notice.MOST), Notice.MOST)
        val answered = HashMap<String, Long>()
        while (true) {
            packet.length = Notice.MOST
            try {
                from.receive(packet)
            } catch (e: IOException) {
                if (from.isClosed) return
                // Such as an earlier message that couldn't be delivered.
                SystemClock.sleep(1000)
                continue
            }
            val notice = Notice.decode(packet.data, packet.length) ?: continue
            val sender = packet.address.takeIf { it.isSiteLocalAddress || it.isLinkLocalAddress }?.hostAddress ?: continue
            if (notice.id == self().id) continue
            if (notice.asks) {
                val time = SystemClock.elapsedRealtime()
                if (time - (answered[sender] ?: -PAUSE_MS) >= PAUSE_MS) {
                    if (answered.size > MOST) answered.clear()
                    answered[sender] = time
                    val back = InetSocketAddress(packet.address, packet.port)
                    worker.execute { send(self(), back) }
                }
            }
            main.post { hear(notice, sender) }
        }
    }

    private companion object {
        const val TAG = "Nearby"
        const val PORT = 48620
        /** A little less than five minutes: the clock that calls [look] isn't exact. */
        const val ROUND_MS = 5 * 60_000L - 10_000L
        /** Two rounds missed. */
        const val GONE_MS = 11 * 60_000L
        const val CLOSELY_MS = 90_000L
        /** At most one answer to the same sender in this time. */
        const val PAUSE_MS = 1000L
        const val MOST = 50
    }
}
