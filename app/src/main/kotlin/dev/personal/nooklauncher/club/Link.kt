package dev.personal.nooklauncher.club

import dev.personal.nooklauncher.catalogs.Problem
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

/** Asks another Nook. Everything here waits for the network, so not on the main thread. */
object Link {
    private const val CONNECT_MS = 6_000
    /** A slow Nook may have to put together its whole library first. */
    private const val READ_MS = 40_000

    /** In the open, for two that have no key yet. */
    fun plain(address: String, port: Int, path: String, text: JSONObject): JSONObject = try {
        JSONObject(post(address, port, path, text.toString().toByteArray()).use { it.readBytes() }.toString(Charsets.UTF_8))
    } catch (e: JSONException) {
        throw IOException("not an answer", e)
    }

    /** Close the file of the answer when done. */
    fun ask(address: String, port: Int, path: String, key: ByteArray, from: String, to: String, text: JSONObject): Talk.Answer {
        val (question, nonce) = Talk.ask(key, from, to, text)
        val stream = post(address, port, path, question)
        try {
            val answer = Talk.understand(stream, key, from, nonce)
            if (answer.text.has("error")) throw Problem(answer.text.getString("error"))
            return answer
        } catch (e: IOException) {
            stream.close()
            throw e
        }
    }

    private fun post(address: String, port: Int, path: String, body: ByteArray): InputStream {
        val connection = URL("http", address, port, path).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        connection.connectTimeout = CONNECT_MS
        connection.readTimeout = READ_MS
        connection.doOutput = true
        connection.setFixedLengthStreamingMode(body.size)
        connection.setRequestProperty("Connection", "close")
        connection.outputStream.use { it.write(body) }
        val status = connection.responseCode
        if (status == 200) return connection.inputStream
        // Words for the screen, written by the other launcher.
        val said = connection.errorStream?.use { it.readBytes() }?.toString(Charsets.UTF_8).orEmpty()
        throw Refused(status, try { JSONObject(said).getString("error") } catch (e: JSONException) { "The other Nook answered with error $status." })
    }
}

/** The other Nook answered, but said no. */
class Refused(val status: Int, message: String) : Problem(message)
