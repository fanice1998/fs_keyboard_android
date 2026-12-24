package com.fskeyboard.ime.selection

/**
 * One delayed job on the editor's thread. [arm] replaces any earlier one; [cancel] drops it.
 * [postDelayed] and [removeCallbacks] are a Handler's in production; tests keep the Runnable and run it.
 */
internal class DelayedJob(
    private val postDelayed: (Runnable, Long) -> Unit,
    private val removeCallbacks: (Runnable) -> Unit,
) {
    private var armed: Runnable? = null

    fun arm(delayMs: Long, job: () -> Unit) {
        cancel()
        val runnable = Runnable {
            armed = null
            job()
        }
        armed = runnable
        postDelayed(runnable, delayMs)
    }

    fun cancel() {
        val runnable = armed ?: return
        armed = null
        removeCallbacks(runnable)
    }
}
