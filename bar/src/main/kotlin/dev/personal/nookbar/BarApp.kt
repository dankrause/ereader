package dev.personal.nookbar

import android.app.Application
import android.content.Intent

class BarApp : Application() {
    override fun onCreate() {
        super.onCreate()
        startService(Intent(this, BarService::class.java))
    }
}
