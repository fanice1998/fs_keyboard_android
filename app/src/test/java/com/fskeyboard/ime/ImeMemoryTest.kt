package com.fskeyboard.ime

import android.content.ComponentCallbacks2
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImeMemoryTest {
    @Test
    fun memoryIsSampledOnTheFirstShowAndThenAtTheInterval() {
        assertTrue(memoryLogDue(Long.MIN_VALUE, 0L))
        assertFalse(memoryLogDue(1_000L, 1_000L + MEMORY_LOG_INTERVAL_MS - 1))
        assertTrue(memoryLogDue(1_000L, 1_000L + MEMORY_LOG_INTERVAL_MS))
        assertTrue(memoryLogDue(5_000L, 4_000L))
    }

    @Suppress("DEPRECATION")
    @Test
    fun theEngineIsReleasedOnlyWhenHiddenAndUnderHighPressure() {
        assertFalse(shouldReleaseEngine(ComponentCallbacks2.TRIM_MEMORY_COMPLETE, keyboardVisible = true))
        assertFalse(shouldReleaseEngine(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, keyboardVisible = true))
        assertFalse(shouldReleaseEngine(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, keyboardVisible = false))
        assertFalse(shouldReleaseEngine(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, keyboardVisible = false))
        assertFalse(shouldReleaseEngine(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, keyboardVisible = false))
        assertTrue(shouldReleaseEngine(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, keyboardVisible = false))
        assertTrue(shouldReleaseEngine(ComponentCallbacks2.TRIM_MEMORY_MODERATE, keyboardVisible = false))
        assertTrue(shouldReleaseEngine(ComponentCallbacks2.TRIM_MEMORY_COMPLETE, keyboardVisible = false))
    }
}
