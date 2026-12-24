package dev.personal.nooklauncher.club

import org.json.JSONException
import org.json.JSONObject

/**
 * The short message with which a Nook says that it is there. [id] is a random number it once chose. [port] is 0 unless
 * others can reach it at the moment, and it only says its [name] while its Book club is open. [asks] wants to know who else is there.
 * No Android here.
 */
data class Notice(val id: String, val asks: Boolean, val port: Int, val name: String) {
    fun encode(): ByteArray =
        JSONObject().put("nook", VERSION).put("id", id).put("asks", asks).put("port", port).put("name", if (port > 0) name else "").toString().toByteArray()

    companion object {
        const val VERSION = 1
        const val MOST = 1000

        /** Null for anything else that comes in: everyone on the network can send here. */
        fun decode(bytes: ByteArray, length: Int): Notice? = try {
            val text = JSONObject(String(bytes, 0, length, Charsets.UTF_8))
            val id = text.getString("id")
            val port = text.optInt("port")
            if (text.optInt("nook") != VERSION || !isId(id) || port !in 0..65535) null
            else Notice(id, text.optBoolean("asks"), port, if (port > 0) cleanName(text.optString("name")) else "")
        } catch (e: JSONException) {
            null
        }

        fun isId(text: String) = Regex("[0-9a-f]{16}").matches(text)

        /** A name to show, whatever somebody sent. */
        fun cleanName(name: String) = name.replace(Regex("[\\p{Cntrl}\\p{Cf}\\s]+"), " ").trim().take(40).trim()
    }
}
