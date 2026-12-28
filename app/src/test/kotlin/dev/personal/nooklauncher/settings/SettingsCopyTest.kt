package dev.personal.nooklauncher.settings

import dev.personal.nooklauncher.books.Backup
import dev.personal.nooklauncher.books.Copy
import dev.personal.nooklauncher.catalogs.Catalog
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SettingsCopyTest {
    private val home = Catalog("Home", "http://kim:secret@10.0.0.2:8080/opds", "kim", "secret")

    /** The file lies open on the storage. */
    @Test fun noLoginGetsOut() {
        val text = SettingsCopy.encode(listOf(home)).toString()
        assertTrue(text, "secret" !in text && "kim" !in text)
        assertEquals(listOf(Catalog("Home", "http://10.0.0.2:8080/opds")), SettingsCopy.decode(SettingsCopy.encode(listOf(home))))
        assertEquals("https://a.org/x@y?z=@", SettingsCopy.plain("https://a.org/x@y?z=@"))
        assertEquals("a.org", SettingsCopy.plain("me:p@ss@a.org"))
        assertEquals("https://a.org?q=b@c", SettingsCopy.plain("https://a.org?q=b@c"))
        assertEquals("", SettingsCopy.plain(""))
    }

    /** Each name must be a setting, and none of those with keys, names, accounts or addresses of people. */
    @Test fun onlyPlainSettings() {
        val source = File("src/main/kotlin/dev/personal/nooklauncher/Prefs.kt").readText()
        for (key in SettingsCopy.KEYS) assertTrue(key, Regex("get(Int|Boolean)\\(\"$key\"").containsMatchIn(source) || key == "textFont")
    }

    @Test fun aCatalogYouHaveStaysAsItIs() {
        val other = Catalog("Other", "https://b.org/opds")
        assertEquals(listOf(other), SettingsCopy.missing(listOf(home), listOf(Catalog("Old name", "http://10.0.0.2:8080/opds"), other)))
    }

    @Test fun theBackupKeepsThem() {
        val settings = JSONObject().put("choices", JSONObject().put("textSize", 20).put("grid", false))
        val back = Backup.decode(Backup.encode(Copy(emptyList(), emptyList(), settings = settings))).settings!!
        assertEquals(20, back.getJSONObject("choices").get("textSize"))
        assertEquals(false, back.getJSONObject("choices").get("grid"))
        assertNull("from before", Backup.decode("{\"version\": 5, \"books\": []}").settings)
    }
}
