package com.fskeyboard.ime.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsBackTest {
    private class FakeSystem : SettingsBackGate.System {
        val calls = ArrayList<String>()
        var callback: (() -> Unit)? = null

        override fun register(callback: () -> Unit) {
            calls += "register"
            this.callback = callback
        }

        override fun unregister() {
            calls += "unregister"
            callback = null
        }
    }

    @Test
    fun everyPageLeadsToTheMenuOneLevelAtATime() {
        assertNull(SettingsPage.ROOT.parent)
        assertEquals(SettingsPage.PEN, SettingsPage.GESTURES.parent)
        assertEquals(SettingsPage.QUICK, SettingsPage.DIRECTIONS.parent)
        assertEquals(SettingsPage.RECORDS, SettingsPage.PRIVACY.parent)
        assertEquals(SettingsPage.ABOUT, SettingsPage.LICENCES.parent)
        assertEquals(SettingsPage.LICENCES, SettingsPage.LICENCE_TEXT.parent)
        for (page in SettingsPage.values()) {
            var at: SettingsPage = page
            var steps = 0
            while (true) {
                at = at.parent ?: break
                steps++
                assertTrue("$page never reaches the menu", steps <= SettingsPage.values().size)
            }
            assertEquals(SettingsPage.ROOT, at)
            assertEquals(
                when (page) {
                    SettingsPage.ROOT -> 0
                    SettingsPage.GESTURES, SettingsPage.DIRECTIONS, SettingsPage.PRIVACY, SettingsPage.LICENCES, SettingsPage.SHOP,
                    SettingsPage.TRADES,
                    -> 2
                    SettingsPage.LICENCE_TEXT, SettingsPage.SHOP_ITEM, SettingsPage.SHOP_MINE,
                    SettingsPage.TRADE, SettingsPage.TRADE_SOURCES, SettingsPage.OWN_WORDS, SettingsPage.TRY_TRADES,
                    -> 3
                    else -> 1
                },
                steps,
            )
        }
    }

    @Test
    fun theSystemIsAskedOnlyWhileThereIsAPageToGoBackTo() {
        val system = FakeSystem()
        var backs = 0
        val gate = SettingsBackGate(system) { backs++ }
        gate.update(false)
        assertEquals(emptyList<String>(), system.calls)
        gate.update(true)
        gate.update(true)
        assertTrue(gate.armed)
        assertEquals(listOf("register"), system.calls)
        system.callback!!.invoke()
        assertEquals(1, backs)
        gate.update(false)
        assertFalse(gate.armed)
        assertEquals(listOf("register", "unregister"), system.calls)
    }
}
