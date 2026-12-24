package com.fskeyboard.ime.lingxi

import com.fskeyboard.ime.keyboard.isAbbreviated
import java.util.concurrent.Future
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * How long a reading that ends in, or holds, a lone 聲母 waits before the model runs. The next key usually
 * comes sooner and cancels it, so the model does not take CPU from that key.
 */
private const val ABBREVIATION_IDLE_MS = 150L

/**
 * Runs a model reorder that missed the key budget on one background thread, then publishes it
 * on the thread [post] names (the main thread in production) when the user has not moved on.
 *
 * Lifecycle of one job:
 * 1. The key path got `miss` with a [LingxiDeferred] and calls [submit]. That replaces any job
 *    still queued; a job already running is not interrupted but its result is stale.
 * 2. The worker calls [LingxiEngine.rerankDeferred], which only touches the scorer.
 * 3. Back on [post], the result is published only if [generation] still equals the number the
 *    job was submitted under and [close] has not run. Every key, select and clear calls [bump].
 *
 * Races with close: [bump] and [close] run on the same thread that publishes, so the check and
 * the publish cannot interleave. [close] also cancels the queued job, and the engine's own gate
 * keeps the scorer from being entered, or released under a running score, after the engine closes.
 * The worker never touches a View, the editor, or the lexicon tables.
 */
internal class LingxiDeferredRerank(
    private val post: (Runnable) -> Unit,
) {
    private val lock = Any()
    private var generation = 0L
    private var closed = false
    private var pending: Future<*>? = null
    private val worker: ScheduledThreadPoolExecutor = ScheduledThreadPoolExecutor(1) { runnable ->
        Thread(runnable, "fskeyboard-lingxi-rerank").apply { isDaemon = true }
    }.apply { removeOnCancelPolicy = true }

    /** A key, a pick or a clear. Makes every earlier job stale and drops one still queued. */
    fun bump() {
        synchronized(lock) {
            generation += 1
            pending?.cancel(false)
            pending = null
        }
    }

    /** The generation a job submitted now would carry. Tests read it. */
    fun generation(): Long = synchronized(lock) { generation }

    /**
     * Queues [job] in place of any earlier one. [publish] runs on [post]'s thread with the reordered
     * result, only if nothing called [bump] or [close] since this call and [engine] is still open.
     */
    fun submit(engine: LingxiEngine, job: LingxiDeferred, publish: (LingxiResult) -> Unit) {
        val stamp: Long
        synchronized(lock) {
            if (closed) return
            stamp = generation
            pending?.cancel(false)
            pending = try {
                worker.schedule(
                    { run(engine, job, stamp, publish) },
                    if (isAbbreviated(job.syllables)) ABBREVIATION_IDLE_MS else 0L,
                    TimeUnit.MILLISECONDS,
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun run(engine: LingxiEngine, job: LingxiDeferred, stamp: Long, publish: (LingxiResult) -> Unit) {
        if (!current(stamp) || engine.isClosed) return
        val reordered = try {
            engine.rerankDeferred(job)
        } catch (_: Throwable) {
            null
        } ?: return
        try {
            post(Runnable {
                // Same thread as bump and close, so the answer stays true through the publish.
                if (!current(stamp) || engine.isClosed) return@Runnable
                val result = try {
                    engine.finishDeferred(job, reordered)
                } catch (_: Throwable) {
                    return@Runnable
                }
                publish(result)
            })
        } catch (_: Throwable) {
        }
    }

    private fun current(stamp: Long): Boolean = synchronized(lock) { !closed && generation == stamp }

    /** Cancels the queued job and stops the worker. A running score finishes but its result is dropped. */
    fun close() {
        synchronized(lock) {
            closed = true
            generation += 1
            pending?.cancel(false)
            pending = null
        }
        worker.shutdownNow()
    }
}
