package dev.personal.nooklauncher.updates

import org.json.JSONException
import org.json.JSONObject

/** An APK of a release. [code] is what Android compares, [name] is for people. */
data class Build(val code: Int, val name: String, val file: String, val size: Long, val sha256: String)

/** What `update.json` of a release says; written by `tools/release.sh`. */
class Release(val launcher: Build?, val bar: Build?, val news: String) {
    /** Only what this Nook doesn't have yet, or null. [barCode] is null without our status bar app. */
    fun newer(launcherCode: Int, barCode: Int?): Release? {
        val newLauncher = launcher?.takeIf { it.code > launcherCode }
        val newBar = bar?.takeIf { barCode != null && it.code > barCode }
        return if (newLauncher != null || newBar != null) Release(newLauncher, newBar, news) else null
    }

    companion object {
        /** Throws a [JSONException] when it isn't one. */
        fun parse(json: String): Release {
            val all = JSONObject(json)
            return Release(build(all.getJSONObject("launcher")), all.optJSONObject("bar")?.let { build(it) }, all.optString("news").trim())
        }

        private fun build(from: JSONObject): Build {
            val file = from.getString("file")
            val sha256 = from.getString("sha256").lowercase()
            // It becomes a part of an address and of a path.
            if (!Regex("[A-Za-z0-9][A-Za-z0-9.-]*\\.apk").matches(file)) throw JSONException("not a file name: $file")
            if (!Regex("[0-9a-f]{64}").matches(sha256)) throw JSONException("not a checksum")
            return Build(from.getInt("code"), from.getString("name"), file, from.getLong("size"), sha256)
        }
    }
}
