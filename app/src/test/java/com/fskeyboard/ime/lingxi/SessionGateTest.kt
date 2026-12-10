package com.fskeyboard.ime.lingxi

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionGateTest {
    @Test
    fun closeWhileAScoreIsInsideWaitsUntilThatScoreLeaves() {
        val gate = SessionGate()
        assertTrue(gate.enter())
        assertFalse(gate.close())
        assertFalse(gate.enter())
        assertTrue(gate.exit())
        assertFalse(gate.close())
    }

    @Test
    fun closeWithNobodyInsideReleasesImmediatelyAndOnlyOnce() {
        val gate = SessionGate()
        assertTrue(gate.close())
        assertFalse(gate.close())
        assertFalse(gate.enter())
    }
}
