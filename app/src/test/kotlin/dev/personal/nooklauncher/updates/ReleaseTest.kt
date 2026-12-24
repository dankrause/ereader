package dev.personal.nooklauncher.updates

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseTest {
    private val sum = "0123456789abcdef".repeat(4)

    private fun json(launcher: Int = 60, bar: Int = 8, file: String = "NookLauncher.apk", sha256: String = sum) = """{
        "launcher": {"code": $launcher, "name": "1.2", "file": "$file", "size": 11000000, "sha256": "$sha256"},
        "bar": {"code": $bar, "name": "0.8", "file": "NookBar.apk", "size": 44874, "sha256": "$sum"},
        "news": "Two things.\n"
    }"""

    @Test fun readsARelease() {
        val release = Release.parse(json())
        assertEquals(Build(60, "1.2", "NookLauncher.apk", 11_000_000, sum), release.launcher)
        assertEquals("0.8", release.bar?.name)
        assertEquals("Two things.", release.news)
    }

    @Test fun offersOnlyWhatIsNewer() {
        val release = Release.parse(json())
        assertNull(release.newer(60, 8))
        assertNull(release.newer(61, 9))
        assertNull("no status bar app here", release.newer(60, null))
        assertNotNull(release.newer(59, null))
        assertNull(release.newer(59, 8)!!.bar)
        val onlyBar = release.newer(60, 7)!!
        assertEquals(8, onlyBar.bar!!.code)
        assertNull(onlyBar.launcher)
    }

    @Test(expected = JSONException::class) fun refusesAPath() { Release.parse(json(file = "../x.apk")) }

    @Test(expected = JSONException::class) fun refusesAnotherAddress() { Release.parse(json(file = "a.apk?b/c.apk")) }

    @Test(expected = JSONException::class) fun refusesABadChecksum() { Release.parse(json(sha256 = "12")) }
}
