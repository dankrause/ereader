package dev.personal.nooklauncher.device

/** What the quick settings show about web access. [hasCode]: there is a QR code to scan, which takes a Wi-Fi connection. */
class WebState(val on: Boolean, val words: String, val hasCode: Boolean)

/** Web access as the quick settings see it. It runs in the launcher, and the status bar app is another process. */
interface WebControl {
    /** Tells [show] on the main thread how it is, now and after each change. Null ends that. */
    fun follow(show: ((WebState) -> Unit)?)

    fun switch(on: Boolean)
}
