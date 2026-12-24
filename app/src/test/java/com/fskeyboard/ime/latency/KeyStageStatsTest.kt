package com.fskeyboard.ime.latency

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyStageStatsTest {
    @Test
    fun theStageLineIsCountsAndMillisecondsOnly() {
        val stats = KeyStageStats()
        repeat(50) { stats.add(ms(2), ms(2), ms(2), ms(2), ms(2), ms(2), ms(2), ms(2)) }
        val summary = stats.summary()!!
        assertEquals(
            "key stages n=50 touch p95=2.0ms compose p95=2.0ms " +
                "lookup p95=2.0ms rank p95=2.0ms render p95=2.0ms composing p95=2.0ms " +
                "gap p95=2.0ms draw p95=2.0ms",
            summary.describe(),
        )
    }

    @Test
    fun p95UsesNearestRank() {
        val stats = KeyStageStats()
        for (value in 1L..100L) {
            stats.add(ms(value), ms(1), ms(1), ms(1), ms(1), ms(1), ms(1), ms(1))
        }
        val summary = stats.summary()!!
        assertEquals(100, summary.count)
        assertEquals(95.0, summary.touchP95, 0.0)
    }

    @Test
    fun oldKeysDropOutWhenFull() {
        val stats = KeyStageStats(capacity = 2)
        for (value in listOf(9L, 1L, 1L)) {
            stats.add(ms(value), ms(1), ms(1), ms(1), ms(1), ms(1), ms(1), ms(1))
        }
        val summary = stats.summary()!!
        assertEquals(2, summary.count)
        assertEquals(1.0, summary.touchP95, 0.0)
    }

    @Test
    fun aNegativeDrawIsIgnored() {
        val stats = KeyStageStats()
        stats.add(ms(1), ms(1), ms(1), ms(1), ms(1), ms(1), ms(1), -1L)
        assertNull(stats.summary())
    }

    private fun ms(value: Long): Long = value * 1_000_000L
}
