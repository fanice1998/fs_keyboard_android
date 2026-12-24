package com.fskeyboard.ime.compose

/** How long after the last delete the full selection (with neighbour-key readings) is redone. */
internal const val DELETE_SETTLE_MS = 250L

/**
 * One delayed job on the main thread. [arm] replaces any earlier one; [cancel] drops it.
 * [postDelayed] and [removeCallbacks] are a Handler's in production; tests keep the Runnable and run it.
 */
internal class DeleteSettle(
    private val postDelayed: (Runnable, Long) -> Unit,
    private val removeCallbacks: (Runnable) -> Unit,
    private val delayMs: Long = DELETE_SETTLE_MS,
) {
    private var armed: Runnable? = null

    fun arm(job: () -> Unit) {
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
