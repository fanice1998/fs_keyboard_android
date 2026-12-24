package com.fskeyboard.ime.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceResumeTest {
    private val field = VoiceField("com.app", 7, 1)

    @Test
    fun grantedInTheSameFieldOpensOnce() {
        val r = VoiceResume()
        r.ask(field, 0)
        r.grant()
        assertTrue(r.take(field, 1000, password = false))
        assertFalse(r.take(field, 1001, password = false))
    }

    @Test
    fun deniedNeverOpens() {
        val r = VoiceResume()
        r.ask(field, 0)
        assertFalse(r.take(field, 1000, password = false))
    }

    @Test
    fun otherFieldPasswordOrOldRequestDrops() {
        val r = VoiceResume()
        r.ask(field, 0)
        r.grant()
        assertFalse(r.take(VoiceField("com.app", 8, 1), 1000, password = false))
        r.ask(field, 0)
        r.grant()
        assertFalse(r.take(field, 1000, password = true))
        r.ask(field, 0)
        r.grant()
        assertFalse(r.take(field, VoiceResume.WINDOW_MS + 1, password = false))
        assertFalse(r.take(field, 1000, password = false))
    }
}
