package dev.personal.nookbar

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * The firmware opens an activity for ASSIST when the Nook button is held. The stock one only passes that on as a
 * broadcast, to whichever status bar is there, and so does this. But the stock one belongs to the stock reader's task,
 * so Android brings the stock home page to the front with it. This one has a task of its own and draws nothing.
 */
class LightActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sendBroadcast(Intent(Intent.ACTION_ASSIST))
        finish()
    }
}
