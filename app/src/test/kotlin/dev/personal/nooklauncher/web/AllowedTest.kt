package dev.personal.nooklauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AllowedTest {
    @Test fun onlyAddingMeansNoChanges() {
        // Whatever the web page can ask for, so that a new one is thought about here.
        val source = File("src/main/kotlin/dev/personal/nooklauncher/web/WebApi.kt").readText()
        val change = source.substringAfter("private fun change(").substringBefore("return json(library())")
        val all = Regex("^ {12}\"(\\w+)\" ->", RegexOption.MULTILINE).findAll(change).map { it.groupValues[1] }.toSet()
        assertTrue(all.toString(), all.containsAll(listOf("delete", "rename", "note")))
        assertEquals(setOf("zip", "off"), all.filter { Allowed.change(it, true) }.toSet())
        assertTrue(all.all { Allowed.change(it, false) })
    }
}
