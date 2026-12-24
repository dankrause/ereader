package dev.personal.nooklauncher.device

/** Web access as the quick settings see it. It runs in the launcher, and the status bar app is another process. */
interface WebControl {
    /** Tells [show] on the main thread whether it is on and what to say about it, now and after each change. Null ends that. */
    fun follow(show: ((Boolean, String) -> Unit)?)

    fun switch(on: Boolean)
}
