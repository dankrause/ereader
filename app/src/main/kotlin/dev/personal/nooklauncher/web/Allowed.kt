package dev.personal.nooklauncher.web

/** What a browser may do while it may only add books. Whatever isn't named here is a change, also what comes later. */
object Allowed {
    private val always = setOf("zip", "off")

    fun change(what: String, addsOnly: Boolean) = !addsOnly || what in always
}
