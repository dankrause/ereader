package dev.personal.nooklauncher.system

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class HttpTest {
    private val broken = CountDownLatch(1)
    private val server = HttpServer(18080..18099) { r ->
        when (r.path) {
            "/echo" -> r.body.readBytes().let { Reply.bytes(200, "x/y", it, mapOf("X-Name" to r.query["name"].orEmpty())) }
            "/chunks" -> Reply(200, "x/y", -1) { out -> repeat(100) { out.write(ByteArray(1000) { 7 }) } }
            "/refuse" -> throw BadRequest(507, "Full")
            "/take" -> try {
                r.body.readBytes()
                Reply.bytes(200, "x/y", ByteArray(0))
            } catch (e: IOException) {
                broken.countDown()
                throw e
            }
            else -> Reply.bytes(200, "text/plain", "${r.method} ${r.path} ${r.cookie("nook")}".toByteArray())
        }
    }

    @After
    fun close() = server.close()

    private fun open(path: String) = URL("http://127.0.0.1:${server.port}$path").openConnection() as HttpURLConnection

    /** What comes back for bytes sent as they are, until the server closes. */
    private fun raw(text: String) = Socket("127.0.0.1", server.port).use {
        it.soTimeout = 9000
        it.getOutputStream().write(text.toByteArray())
        it.getInputStream().readBytes().toString(Charsets.UTF_8)
    }

    @Test
    fun namesAndCookies() {
        val c = open("/a%20b+c%C3%A9")
        c.setRequestProperty("Cookie", "other=1; nook=abc")
        assertEquals("GET /a b+cé abc", c.inputStream.readBytes().toString(Charsets.UTF_8))
    }

    @Test
    fun largeBody() {
        val sent = ByteArray(3_000_000) { (it * 31).toByte() }
        val c = open("/echo?name=A+%26+B%2B.epub")
        c.doOutput = true
        c.setFixedLengthStreamingMode(sent.size)
        c.outputStream.use { it.write(sent) }
        assertArrayEquals(sent, c.inputStream.readBytes())
        assertEquals("A & B+.epub", c.getHeaderField("X-Name"))
    }

    @Test
    fun chunks() = assertEquals(100_000, open("/chunks").inputStream.readBytes().count { it == 7.toByte() })

    /** The answer arrives although the server didn't want the rest. */
    @Test
    fun refusedUpload() {
        val answer = raw("POST /refuse HTTP/1.1\r\nContent-Length: 500000\r\n\r\n" + "x".repeat(500_000))
        assertTrue(answer, answer.startsWith("HTTP/1.1 507 ") && answer.endsWith("{\"error\":\"Full\"}"))
    }

    @Test
    fun brokenUploadIsNotTakenForAWholeOne() {
        Socket("127.0.0.1", server.port).use { it.getOutputStream().write("POST /take HTTP/1.1\r\nContent-Length: 100\r\n\r\nhalf".toByteArray()) }
        assertTrue(broken.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun severalOnOneConnection() {
        val answer = raw("GET /1 HTTP/1.1\r\n\r\nHEAD /2 HTTP/1.1\r\n\r\nGET /3 HTTP/1.1\r\nConnection: close\r\n\r\n")
        assertEquals(3, Regex("HTTP/1.1 200").findAll(answer).count())
        assertTrue(answer, "GET /1 null" in answer && "HEAD /2" !in answer && answer.endsWith("GET /3 null"))
    }

    @Test
    fun nonsense() {
        assertTrue(raw("hello\r\n\r\n").startsWith("HTTP/1.1 400"))
        assertTrue(raw("GET /%zz HTTP/1.1\r\nConnection: close\r\n\r\n").startsWith("HTTP/1.1 400"))
        assertTrue(raw("POST /echo HTTP/1.1\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n").startsWith("HTTP/1.1 411"))
    }

    @Test
    fun closeCutsConnections() {
        Socket("127.0.0.1", server.port).use {
            it.soTimeout = 3000
            Thread.sleep(100)
            server.close()
            assertEquals(-1, it.getInputStream().read())
        }
    }
}
