package com.fskeyboard.ime.decoder

import java.util.concurrent.CompletableFuture
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Runs a [SentenceModel] on a thread of its own and answers on the editor's.
 *
 * All methods are for the editor's thread. Only the last [score] counts: the next one, or [cancel],
 * makes the model stop, and the answer of an older one never arrives. The model is opened, warmed up
 * and closed by its own thread as well, so never closed in the middle of a run.
 */
internal class ModelRunner(
    open: () -> SentenceModel,
    /** Runs a job later on the editor's thread. */
    private val post: (Runnable) -> Unit,
    /** The model did not open. From the model's thread. */
    onFailure: (Throwable) -> Unit = {},
) {
    private val thread = ScheduledThreadPoolExecutor(1) { job ->
        Thread(job, "fs-sentence-model").apply { isDaemon = true }
    }
    private var current: Run? = null

    /** Null while it is not open yet, and for good when it could not be opened. */
    @Volatile
    private var model: SentenceModel? = null

    init {
        thread.execute {
            try {
                model = warmedUp(open())
            } catch (error: Throwable) {
                // No such file, not enough memory: the word tables do without it.
                onFailure(error)
            }
        }
    }

    /** The first run of a network takes many times longer than the others. */
    private fun warmedUp(model: SentenceModel): SentenceModel = try {
        model.score(RerankInput.WARM_UP)
        model
    } catch (error: Throwable) {
        model.close()
        throw error
    }

    private class Run {
        val scores = CompletableFuture<FloatArray?>()

        @Volatile
        var stale = false
    }

    /**
     * The scores for [input] when they are there by [deadlineNs] on [System.nanoTime], which is never
     * for [Long.MAX_VALUE]. Otherwise null, and [later] gets them unless something newer was asked.
     * The model starts after [delayMs]. With a delay, or while the model is still opening, this does not
     * wait for a deadline that is sure to pass. A model that fails answers nothing.
     */
    fun score(input: RerankInput, deadlineNs: Long, delayMs: Long = 0, later: (FloatArray) -> Unit): FloatArray? {
        cancel()
        val run = Run()
        try {
            thread.schedule({ work(run, input) }, delayMs, TimeUnit.MILLISECONDS)
        } catch (_: RejectedExecutionException) {
            return null
        }
        current = run
        if (deadlineNs == Long.MAX_VALUE || delayMs == 0L && model != null) {
            try {
                return if (deadlineNs == Long.MAX_VALUE) {
                    run.scores.get()
                } else {
                    run.scores.get(maxOf(0, deadlineNs - System.nanoTime()), TimeUnit.NANOSECONDS)
                }
            } catch (_: TimeoutException) {
                // It goes on, and comes back below.
            }
        }
        run.scores.thenAccept { scores ->
            if (scores != null) post(Runnable { if (current === run) later(scores) })
        }
        return null
    }

    /** Nobody waits for the last answer any more. */
    fun cancel() {
        val run = current ?: return
        current = null
        run.stale = true
        if (!run.scores.isDone) model?.interrupt()
    }

    fun close() {
        cancel()
        try {
            thread.execute { model?.close() }
        } catch (_: RejectedExecutionException) {
            // Closed before.
        }
        thread.shutdown()
    }

    private fun work(run: Run, input: RerankInput) {
        val scores = try {
            if (run.stale) null else model?.score(input)
        } catch (_: Throwable) {
            // Stopped, broken or out of memory: the order of the word tables stays.
            null
        }
        run.scores.complete(scores)
    }
}
