package dev.personal.nooklauncher.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstConnectionTest {
    private val kept = ArrayList<Boolean>()

    private fun start(wasOff: Boolean) = FirstConnection(wasOff) { kept.add(it) }

    @Test fun countsOnceAfterWifiWasOff() {
        val first = start(false)
        first.turnedOff()
        assertTrue(first.connected())
        // Dropped and back again, as often as it likes: Wi-Fi was never off.
        assertFalse(first.connected())
        assertFalse(first.connected())
        first.turnedOff()
        assertTrue(first.connected())
    }

    @Test fun wifiThatWasOnAllAlongDoesNotCount() = assertFalse(start(false).connected())

    @Test fun remembersThatItWasOffWhenItStartsAgain() = assertTrue(start(true).connected())

    @Test fun writesOnlyChanges() {
        val first = start(false)
        first.connected()
        first.turnedOff()
        first.turnedOff()
        first.connected()
        first.connected()
        assertEquals(listOf(true, false), kept)
    }
}
