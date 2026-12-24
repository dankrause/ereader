package dev.personal.nooklauncher.system

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Collections
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/** A small HTTP/1.1 server, only as much as the web page and the book club need. No Android here. */

/** Names of [headers] are in small letters. [body] ends where the request does. [from] is the address of the sender. */
class Request(
    val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>,
    val length: Long, val body: InputStream, val from: String
) {
    fun cookie(name: String) = headers["cookie"]?.split(';')?.map { it.trim() }?.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')

    fun text(): String {
        if (length > MAX_TEXT) throw BadRequest(413, "That’s too much at once.")
        return body.readBytes().toString(Charsets.UTF_8)
    }

    private companion object {
        const val MAX_TEXT = 1_000_000L
    }
}

/** [length] is -1 when it isn't known before [write] is done. */
class Reply(val status: Int, val type: String, val length: Long, val headers: Map<String, String> = emptyMap(), val write: (OutputStream) -> Unit) {
    companion object {
        fun bytes(status: Int, type: String, content: ByteArray, headers: Map<String, String> = emptyMap()) =
            Reply(status, type, content.size.toLong(), headers) { it.write(content) }
    }
}

/** Ends a request with a message for the person at the browser. */
class BadRequest(val status: Int, message: String) : IOException(message)

class HttpServer(ports: IntRange, private val handle: (Request) -> Reply) : Closeable {
    private val socket = bind(ports)
    val port get() = socket.localPort
    @Volatile private var closed = false
    private val open: MutableSet<Socket> = Collections.synchronizedSet(HashSet())
    // A browser opens six connections at most. When all threads are taken, a new connection is closed; browsers try again.
    private val pool = ThreadPoolExecutor(0, MOST, 5, TimeUnit.SECONDS, SynchronousQueue()) { Thread(it, "web").apply { priority = Thread.MIN_PRIORITY + 1 } }

    init {
        Thread({ accept() }, "web door").start()
    }

    private fun bind(ports: IntRange): ServerSocket {
        for (port in ports) {
            val socket = ServerSocket()
            try {
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(port), 16)
                return socket
            } catch (e: IOException) {
                socket.close()
                if (port == ports.last) throw e
            }
        }
        throw IOException("no port")
    }

    private fun accept() {
        while (!closed) {
            val client = try {
                socket.accept()
            } catch (e: IOException) {
                if (closed) return
                Thread.sleep(200)
                continue
            }
            open.add(client)
            // Closed while this one came in.
            if (closed) return drop(client)
            try {
                pool.execute { serve(client) }
            } catch (e: RejectedExecutionException) {
                drop(client)
            }
        }
    }

    private fun drop(client: Socket) {
        open.remove(client)
        try {
            client.close()
        } catch (e: IOException) {
            // gone already
        }
    }

    /** Also cuts off what is still being sent. */
    override fun close() {
        closed = true
        socket.close()
        synchronized(open) { open.toList() }.forEach { drop(it) }
        pool.shutdown()
    }

    private fun serve(client: Socket) {
        try {
            client.tcpNoDelay = true
            val input = BufferedInputStream(client.getInputStream(), 65_536)
            val output = BufferedOutputStream(client.getOutputStream(), 32_768)
            do client.soTimeout = IDLE_MS while (one(client, input, output))
        } catch (e: IOException) {
            // The browser went away, or sent nothing for a while.
        } finally {
            drop(client)
        }
    }

    /** One request and its answer. False when the connection has to end. */
    private fun one(client: Socket, input: InputStream, output: OutputStream): Boolean {
        val first = line(input) ?: return false
        client.soTimeout = BUSY_MS
        val parts = first.split(' ')
        if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) {
            send(output, error(400, "Bad request"), "GET", false)
            return false
        }
        val headers = HashMap<String, String>()
        while (true) {
            val line = line(input) ?: return false
            if (line.isEmpty()) break
            if (headers.size > 60) throw IOException("too many headers")
            headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':', "").trim()
        }
        val length = headers["content-length"]?.toLongOrNull() ?: 0
        val body = Part(input, maxOf(0, length))
        val reply = if (length < 0 || "transfer-encoding" in headers) error(411, "Length required") else try {
            if (headers["expect"].equals("100-continue", true)) {
                output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray())
                output.flush()
            }
            handle(Request(parts[0], decode(parts[1].substringBefore('?'), false), query(parts[1].substringAfter('?', "")), headers, length, body, client.inetAddress.hostAddress.orEmpty()))
        } catch (e: BadRequest) {
            error(e.status, e.message.orEmpty())
        } catch (e: IllegalArgumentException) {
            error(400, "Bad request")
        }
        val stay = parts[2] == "HTTP/1.1" && !headers["connection"].equals("close", true) && body.left == 0L && !closed
        send(output, reply, parts[0], stay)
        if (!stay && body.left > 0) {
            // Closing with unread data would throw away the answer before the browser has read it.
            client.shutdownOutput()
            client.soTimeout = 1000
            val end = System.nanoTime() + 3_000_000_000
            val waste = ByteArray(65_536)
            while (System.nanoTime() < end && body.read(waste) >= 0) Unit
        }
        return stay
    }

    private fun send(output: OutputStream, reply: Reply, method: String, stay: Boolean) {
        val chunked = reply.length < 0
        val head = StringBuilder("HTTP/1.1 ${reply.status} ${REASONS[reply.status] ?: "Status"}\r\nContent-Type: ${reply.type}\r\n")
        head.append(if (chunked) "Transfer-Encoding: chunked\r\n" else "Content-Length: ${reply.length}\r\n")
        head.append(if (stay) "Keep-Alive: timeout=${IDLE_MS / 1000}\r\n" else "Connection: close\r\n")
        for ((name, value) in reply.headers) head.append("$name: ${value.replace(BREAKS, " ")}\r\n")
        output.write(head.append("\r\n").toString().toByteArray())
        if (method != "HEAD") {
            if (chunked) {
                val chunks = Chunks(output)
                val buffered = BufferedOutputStream(chunks, 32_768)
                reply.write(buffered)
                buffered.flush()
                output.write("0\r\n\r\n".toByteArray())
            } else reply.write(output)
        }
        output.flush()
    }

    private class Chunks(private val out: OutputStream) : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len == 0) return
            out.write("${Integer.toHexString(len)}\r\n".toByteArray())
            out.write(b, off, len)
            out.write("\r\n".toByteArray())
        }
    }

    /** The next [left] bytes. Ending before that is an error, so half a book is never taken for a whole one. */
    private class Part(private val input: InputStream, var left: Long) : InputStream() {
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left == 0L) return -1
            if (len == 0) return 0
            val n = input.read(b, off, minOf(len.toLong(), left).toInt())
            if (n < 0) throw IOException("broke off, $left bytes missing")
            left -= n
            return n
        }
    }

    companion object {
        private const val MOST = 24
        private const val IDLE_MS = 5_000
        private const val BUSY_MS = 30_000
        private const val MAX_LINE = 16_384
        private val BREAKS = Regex("[\\r\\n]+")
        private val REASONS = mapOf(
            200 to "OK", 204 to "No Content", 304 to "Not Modified", 400 to "Bad Request", 401 to "Unauthorized", 403 to "Forbidden",
            404 to "Not Found", 405 to "Method Not Allowed", 409 to "Conflict", 411 to "Length Required", 413 to "Payload Too Large",
            500 to "Internal Server Error", 503 to "Service Unavailable", 507 to "Insufficient Storage"
        )

        fun error(status: Int, message: String) =
            Reply.bytes(status, "application/json; charset=utf-8", JSONObject().put("error", message).toString().toByteArray())

        /** Null at the end of the connection. */
        private fun line(input: InputStream): String? {
            val line = ByteArrayOutputStream(128)
            while (true) {
                val c = input.read()
                if (c < 0) return null
                if (c == '\n'.code) return line.toString("UTF-8").trimEnd('\r')
                if (line.size() >= MAX_LINE) throw IOException("line too long")
                line.write(c)
            }
        }

        /** A plus sign is a space in a query only. */
        private fun decode(text: String, query: Boolean): String = URLDecoder.decode(if (query) text else text.replace("+", "%2B"), "UTF-8")

        private fun query(text: String) = text.split('&').filter { it.isNotEmpty() }
            .associate { decode(it.substringBefore('='), true) to decode(it.substringAfter('=', ""), true) }
    }
}
