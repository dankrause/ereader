package dev.personal.nooklauncher.online

import android.os.SystemClock
import dev.personal.nooklauncher.Prefs
import org.json.JSONObject

/**
 * You at the online service. The password is only passed on while you sign in; what stays on this Nook is a token that
 * brings a new pass every hour. Not for the main thread, except for what it knows.
 */
class Account(private val prefs: Prefs, private val service: Service) {
    /** The pass for the service, and until when it is good. Only in memory. */
    private var pass = ""
    private var goodUntil = 0L

    private val kept get() = prefs.account?.let { JSONObject(it) }
    val email get() = kept?.text("email").orEmpty()
    val name get() = kept?.text("name").orEmpty()
    val uid get() = kept?.text("uid").orEmpty()
    val isConfirmed get() = kept?.optBoolean("confirmed") == true
    val exists get() = prefs.account != null

    private fun keep(change: JSONObject.() -> Unit) {
        prefs.account = (kept ?: JSONObject()).apply(change).toString()
    }

    /** The code a new account was made with. It is good again if the account is discarded. */
    val code get() = kept?.text("code").orEmpty()

    /** A new account, for which a member gave you a code. A mail with a link follows. */
    fun create(name: String, email: String, password: String, code: String) {
        val said = service.account("create", JSONObject().put("name", name.trim()).put("email", email.trim()).put("password", password).put("code", code.trim()))
        take(said)
        keep { put("name", name.trim()).put("code", code.trim()) }
    }

    fun signIn(email: String, password: String) {
        take(service.account("enter", JSONObject().put("email", email.trim()).put("password", password)))
        if (!isConfirmed) sendMail()
    }

    private fun take(said: JSONObject) {
        renewed(said)
        keep { put("uid", said.getString("uid")).put("email", said.getString("email")).put("confirmed", said.getBoolean("confirmed")) }
        prefs.accountIds = prefs.accountIds + uid
    }

    @Synchronized
    private fun renewed(said: JSONObject) {
        pass = said.getString("pass")
        goodUntil = now() + said.getLong("seconds") * 1000 - MARGIN_MS
        keep { put("token", said.getString("token")) }
    }

    fun sendMail() {
        service.account("mail", JSONObject(), token())
    }

    /** By mail too, so that nobody has to type a new password on the Nook. */
    fun resetPassword(email: String) {
        service.account("reset", JSONObject().put("email", email.trim()))
    }

    /** Whether the link in the mail has been opened. */
    fun check(): Boolean {
        if (!service.account("check", JSONObject(), token()).getBoolean("confirmed")) return false
        // The pass itself has to say so, and only a new one does.
        goodUntil = 0
        token()
        keep { put("confirmed", true) }
        return true
    }

    /** For a wrong address: an account nobody confirmed is of no use. */
    fun discard() {
        if (!isConfirmed) service.account("delete", JSONObject(), token())
        signOut()
    }

    @Synchronized
    fun signOut() {
        prefs.account = null
        pass = ""
        goodUntil = 0
    }

    /** The name the service has. */
    fun learnName(name: String) {
        if (exists && name != this.name) keep { put("name", name) }
    }

    /** The next question gets a new pass. */
    @Synchronized
    fun refuse() {
        goodUntil = 0
    }

    /** A pass that is good for now. */
    @Synchronized
    fun token(): String {
        if (pass.isNotEmpty() && now() < goodUntil) return pass
        val refresh = kept?.text("token").orEmpty().ifEmpty { throw SignedOut() }
        // Refused after a new password, or when the account is gone.
        renewed(service.account("renew", JSONObject().put("token", refresh)))
        return pass
    }

    /** The clock of the wall jumps when the Nook hears the right time. */
    private fun now() = SystemClock.elapsedRealtime()

    private companion object {
        const val MARGIN_MS = 5 * 60_000L
    }
}
