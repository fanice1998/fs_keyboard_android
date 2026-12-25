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
internal class ModelRunner<Input>(
    /** Names the thread. */
    name: String,
    open: () -> SentenceModel<Input>,
    /** An ordinary input. The first run of a network takes many times longer than the others. */
    private val warmUp: Input,
    /** Runs a job later on the editor's thread. */
    private val post: (Runnable) -> Unit,
    /** Java priority of the thread. Below normal for a model that no key waits for. */
    priority: Int = Thread.NORM_PRIORITY,
    guard: OpeningGuard = OpeningGuard(null),
    /** The model did not open. From the model's thread. */
    onFailure: (Throwable) -> Unit = {},
    /** How long a finished run took, in nanoseconds. From the model's thread. */
    private val onRun: (Long) -> Unit = {},
) {
    private val thread = ScheduledThreadPoolExecutor(1) { job ->
        Thread(job, name).apply {
            isDaemon = true
            this.priority = priority
        }
    }
    private var current: Run? = null

    /** Null while it is not open yet, and for good when it could not be opened. */
    @Volatile
    private var model: SentenceModel<Input>? = null

    init {
        thread.execute {
            try {
                model = guard.watch { warmedUp(open()) }
            } catch (error: Throwable) {
                // No such file, not enough memory, or the guard is against it: the decoder does without it.
                onFailure(error)
            }
        }
    }

    /** [scores] is null when the model failed, is not there, or did not open. */
    class Answer(val scores: FloatArray?)

    private class Run {
        val answer = CompletableFuture<Answer>()

        @Volatile
        var stale = false
    }

    /** Whether the model is open and warm. */
    val isOpen: Boolean get() = model != null

    /**
     * The answer to [input] when it is there by [deadlineNs] on [System.nanoTime], which is never
     * for [Long.MAX_VALUE]. Otherwise null, and [later] gets it unless something newer was asked.
     * The model starts after [delayMs]. With a delay, or while the model is still opening, this does not
     * wait for a deadline that is sure to pass. A null deadline does not wait at all.
     */
    fun score(input: Input, deadlineNs: Long?, delayMs: Long = 0, later: (Answer) -> Unit): Answer? {
        cancel()
        val run = Run()
        try {
            thread.schedule({ run.answer.complete(work(run, input)) }, delayMs, TimeUnit.MILLISECONDS)
        } catch (_: RejectedExecutionException) {
            return Answer(null)
        }
        current = run
        if (deadlineNs == Long.MAX_VALUE) return run.answer.get()
        if (deadlineNs != null && delayMs == 0L && model != null) {
            try {
                return run.answer.get(maxOf(0, deadlineNs - System.nanoTime()), TimeUnit.NANOSECONDS)
            } catch (_: TimeoutException) {
                // It goes on, and comes back below.
            }
        }
        run.answer.thenAccept { answer ->
            if (!run.stale) post(Runnable { if (current === run) later(answer) })
        }
        return null
    }

    /** Nobody waits for the last answer any more. */
    fun cancel() {
        val run = current ?: return
        current = null
        run.stale = true
        if (!run.answer.isDone) model?.interrupt()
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

    private fun work(run: Run, input: Input): Answer {
        val model = model
        if (run.stale || model == null) return Answer(null)
        return try {
            val start = System.nanoTime()
            Answer(model.score(input)).also { onRun(System.nanoTime() - start) }
        } catch (_: Throwable) {
            // Stopped, broken or out of memory: the order there is stays.
            Answer(null)
        }
    }

    private fun warmedUp(model: SentenceModel<Input>): SentenceModel<Input> = try {
        model.score(warmUp)
        model
    } catch (error: Throwable) {
        model.close()
        throw error
    }
}
