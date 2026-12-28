package dev.personal.nooklauncher.web

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import dev.personal.nooklauncher.device.LauncherPages

/** Lets the status bar app see and switch web access while another app is in front. There is no data behind it. */
class WebProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val app = context ?: return null
        // The answer has the code in it. Only our own two apps are signed with this key.
        if (app.packageManager.checkSignatures(Binder.getCallingUid(), Process.myUid()) != PackageManager.SIGNATURE_MATCH) return null
        when (method) {
            LauncherPages.WEB_ON -> WebAccess.start(app)
            LauncherPages.WEB_OFF -> WebAccess.stop()
        }
        return Bundle().apply {
            val state = WebAccess.state()
            putBoolean(LauncherPages.WEB_IS_ON, state.on)
            putString(LauncherPages.WEB_WORDS, state.words)
            putBoolean(LauncherPages.WEB_HAS_CODE, state.hasCode)
        }
    }

    override fun query(uri: Uri, columns: Array<String>?, where: String?, values: Array<String>?, order: String?) = null
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, where: String?, values: Array<String>?) = 0
    override fun update(uri: Uri, new: ContentValues?, where: String?, values: Array<String>?) = 0
}
