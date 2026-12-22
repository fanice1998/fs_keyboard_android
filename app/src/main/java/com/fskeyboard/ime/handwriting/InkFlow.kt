package com.fskeyboard.ime.handwriting

import com.fskeyboard.ime.ink.InkStroke

/** Timer that can be replaced in tests. */
internal interface InkScheduler {
    fun postDelayed(task: Runnable, delayMillis: Long)
    fun cancel(task: Runnable)
}

/**
 * The timing of system handwriting, free of Android views so it can be unit tested.
 *
 * - The commit timer starts when a stroke ends (pen up) and is cancelled when the pen goes down
 *   again. Hover events never touch it, so the pen can stay near the screen.
 * - A preview recognition runs [PREVIEW_MILLIS] after each stroke ends.
 * - After a commit, only the strokes that were sent are removed; strokes written meanwhile stay.
 */
internal class InkFlow(
    private val scheduler: InkScheduler,
    private val collector: StrokeCollector,
    /** Recognizes [strokes]; calls back once with the first candidate (null when none). */
    private val recognize: (strokes: List<InkStroke>, done: (String?) -> Unit) -> Unit,
    private val listener: Listener,
    /**
     * Tells whether these strokes are a pen gesture instead of writing; asked when the commit timer
     * fires. It may answer later (it can have to ask the editor for text boxes) but must answer once.
     */
    private val judge: (strokes: List<InkStroke>, done: (InkGesture?) -> Unit) -> Unit = { _, done -> done(null) },
    /** A quick shape-only guess used to hide the preview of strokes that probably are a gesture. */
    private val looksLikeGesture: (strokes: List<InkStroke>) -> Boolean = { false },
) {
    interface Listener {
        /** The strokes were a gesture, not writing; they are already removed and were not recognized. */
        fun onGesture(gesture: InkGesture, sent: List<InkStroke>) = Unit
        /** The ink changed and should be redrawn. */
        fun onInkChanged()
        /** [text] was recognized; [sent] are the strokes it replaces (already removed). */
        fun onCommit(text: String?, sent: List<InkStroke>)
        /** The preview text, or null to hide it. */
        fun onPreview(text: String?)
    }

    private var wasDrawing = false
    private var commitTicket = 0
    private var previewTicket = 0
    private var stopped = false

    private val commitTask = Runnable { commitNow() }
    private val previewTask = Runnable { previewNow() }

    /** Call after every pen event has been given to the collector. */
    fun onPenEvent() {
        if (stopped) return
        val drawing = collector.isDrawing
        if (drawing && !wasDrawing) {
            scheduler.cancel(commitTask)
            scheduler.cancel(previewTask)
        } else if (!drawing && wasDrawing) {
            armTimers()
        }
        val touched = drawing || wasDrawing
        wasDrawing = drawing
        if (touched) listener.onInkChanged()
    }

    private fun armTimers() {
        scheduler.cancel(commitTask)
        scheduler.cancel(previewTask)
        scheduler.postDelayed(commitTask, IDLE_MILLIS)
        scheduler.postDelayed(previewTask, PREVIEW_MILLIS)
    }

    private fun previewNow() {
        val strokes = collector.strokes
        if (strokes.isEmpty()) {
            listener.onPreview(null)
            return
        }
        if (looksLikeGesture(strokes)) { // a gesture has no text to preview
            listener.onPreview(null)
            return
        }
        val mine = ++previewTicket
        recognize(strokes) { text ->
            if (mine == previewTicket && !stopped) listener.onPreview(text?.takeIf { it.isNotEmpty() })
        }
    }

    private fun commitNow() {
        val strokes = collector.strokes
        if (strokes.isEmpty()) return
        val mine = ++commitTicket
        previewTicket++ // hold the preview while this is decided
        judge(strokes) { gesture ->
            if (mine != commitTicket || stopped) return@judge
            // The pen came down again while the editor was asked: it is all writing.
            val stillTheSame = !collector.isDrawing && collector.strokes.size == strokes.size
            if (gesture != null && stillTheSame) {
                collector.removeFirst(strokes.size)
                listener.onGesture(gesture, strokes)
                listener.onPreview(null)
                listener.onInkChanged()
                if (!collector.isEmpty && !collector.isDrawing) armTimers()
                runAfterCommit()
                return@judge
            }
            recognize(strokes) { text ->
                if (mine != commitTicket || stopped) return@recognize
                previewTicket++ // a preview still in flight is for the old strokes
                collector.removeFirst(strokes.size)
                listener.onCommit(text?.takeIf { it.isNotEmpty() }, strokes)
                listener.onPreview(null)
                listener.onInkChanged()
                if (!collector.isEmpty && !collector.isDrawing) armTimers()
                runAfterCommit()
            }
        }
    }

    private var afterCommit: (() -> Unit)? = null
    private val afterCommitTask = Runnable { runAfterCommit() }

    private fun runAfterCommit() {
        val action = afterCommit ?: return
        afterCommit = null
        scheduler.cancel(afterCommitTask)
        action()
    }

    /**
     * Runs [action] once the ink that is pending or being recognized has been sent (after
     * [Listener.onCommit]); right away when there is none. Gives up waiting after [timeoutMillis]
     * and runs it anyway. [stop] drops it.
     */
    fun whenSettled(timeoutMillis: Long, action: () -> Unit) {
        if (stopped || collector.isEmpty) {
            action()
            return
        }
        afterCommit = action
        scheduler.cancel(afterCommitTask)
        scheduler.postDelayed(afterCommitTask, timeoutMillis)
    }

    /** Sends the pending strokes now instead of waiting for the idle time. */
    fun flush() {
        if (stopped || collector.isDrawing) return
        scheduler.cancel(commitTask)
        scheduler.cancel(previewTask)
        commitNow()
    }

    /** Drops pending timers and in-flight recognitions. */
    fun stop() {
        stopped = true
        commitTicket++
        previewTicket++
        scheduler.cancel(commitTask)
        scheduler.cancel(previewTask)
        afterCommit = null
        scheduler.cancel(afterCommitTask)
    }

    fun start() {
        afterCommit = null
        stopped = false
        wasDrawing = false
        commitTicket++
        previewTicket++
    }

    companion object {
        const val IDLE_MILLIS = 800L
        const val PREVIEW_MILLIS = 120L
    }
}
