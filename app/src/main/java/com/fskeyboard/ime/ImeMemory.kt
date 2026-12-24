package com.fskeyboard.ime

import android.content.ComponentCallbacks2

/** How often [android.os.Debug.getPss] is sampled while the keyboard is shown. */
internal const val MEMORY_LOG_INTERVAL_MS = 60_000L

/**
 * True when [nowElapsedMs] is far enough past [lastElapsedMs] to sample again.
 * The first call ([lastElapsedMs] of [Long.MIN_VALUE]) is always due.
 */
internal fun memoryLogDue(lastElapsedMs: Long, nowElapsedMs: Long, intervalMs: Long = MEMORY_LOG_INTERVAL_MS): Boolean {
    if (lastElapsedMs == Long.MIN_VALUE || nowElapsedMs < lastElapsedMs) return true
    return nowElapsedMs - lastElapsedMs >= intervalMs
}

/**
 * The word engine is safe to drop only when the keyboard is not on screen and the
 * process is under real pressure. A hidden keyboard, or a moderate running
 * trim, keeps the engine so the next key does not wait on a reload.
 * [ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL] is below the background
 * levels, so it is named on its own.
 */
@Suppress("DEPRECATION")
internal fun shouldReleaseEngine(level: Int, keyboardVisible: Boolean): Boolean {
    if (keyboardVisible) return false
    return level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
        level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
}
