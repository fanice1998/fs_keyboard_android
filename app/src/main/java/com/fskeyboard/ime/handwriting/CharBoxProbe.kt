package com.fskeyboard.ime.handwriting

/** The input connection calls [ComposingProbe] needs. */
internal interface ComposingOps {
    fun setComposingRegion(start: Int, end: Int)

    /** Asks for one cursor anchor info now, with character bounds. */
    fun requestCursorUpdate()
    fun finishComposingText()
}

/**
 * Gets the real character boxes of a text range by making it composing text for a moment: the
 * next cursor anchor info lists the composing characters' boxes. Whatever happens (boxes arrive,
 * time runs out), [ComposingOps.finishComposingText] is called before the result is given.
 */
internal class ComposingProbe(
    private val ops: ComposingOps,
    private val scheduler: InkScheduler,
    private val waitMillis: Long = WAIT_MILLIS,
) {
    private var start = 0
    private var end = 0
    private var pending: ((Map<Int, Box>) -> Unit)? = null
    private var timeout: Runnable? = null

    /** Calls [result] once with the boxes by text offset (empty when none came). */
    fun probe(start: Int, end: Int, result: (Map<Int, Box>) -> Unit) {
        if (pending != null) {
            // One probe at a time: give the old one its (empty) answer first.
            complete(emptyMap())
        }
        this.start = start
        this.end = end
        pending = result
        val task = Runnable { complete(emptyMap()) }
        timeout = task
        scheduler.postDelayed(task, waitMillis)
        ops.setComposingRegion(start, end)
        ops.requestCursorUpdate()
    }

    /**
     * Feeds a cursor anchor info's composing text: where it starts and the boxes of its characters
     * by text offset. Infos that do not describe the probed range are ignored.
     */
    fun onComposing(composingStart: Int, length: Int, boxes: Map<Int, Box>) {
        if (pending == null || composingStart != start || composingStart + length != end) return
        if (boxes.isEmpty()) return
        complete(boxes)
    }

    private fun complete(boxes: Map<Int, Box>) {
        val callback = pending ?: return
        pending = null
        timeout?.let { scheduler.cancel(it) }
        timeout = null
        ops.finishComposingText()
        callback(boxes)
    }

    companion object {
        const val WAIT_MILLIS = 150L
    }
}

/** What [CharBoxProbe.resolve] found: where the boxes came from and the characters. */
internal class ProbeOutcome(val source: String, val chars: List<EstimatedChar>)

/** Decides where the characters near the cursor are when the editor and cursor info gave no boxes. */
internal object CharBoxProbe {
    const val SOURCE_PROBE = "試探"
    const val SOURCE_ESTIMATE = "推估"
    const val MAX_SIDE = 32

    /** The text range [start, end) on the cursor's line, at most [MAX_SIDE] characters each side. */
    fun range(before: String, after: String, cursor: Int): Pair<Int, Int>? {
        if (cursor < 0) return null
        val b = before.takeLast(MAX_SIDE).substringAfterLast('\n')
        val a = after.take(MAX_SIDE).substringBefore('\n')
        if (b.isEmpty() && a.isEmpty()) return null
        return (cursor - b.length) to (cursor + a.length)
    }

    /**
     * Probes the real boxes first; only when none come back is [estimate] used. [done] is not
     * called when [isCurrent] is false by the time the probe answers (the probe itself has
     * already finished its composing text by then).
     */
    fun resolve(
        host: SystemHandwritingHost,
        cursor: Int,
        isCurrent: () -> Boolean,
        estimate: () -> List<EstimatedChar>,
        done: (ProbeOutcome) -> Unit,
    ) {
        val (before, after) = host.textAround(MAX_SIDE)
        val range = range(before, after, cursor)
        if (range == null) {
            done(ProbeOutcome(SOURCE_ESTIMATE, estimate()))
            return
        }
        host.probeCharBoxes(range.first, range.second) { boxes ->
            if (!isCurrent()) return@probeCharBoxes
            if (boxes.isNotEmpty()) {
                val chars = boxes.entries.sortedBy { it.key }.map { EstimatedChar(it.key, it.key + 1, it.value) }
                done(ProbeOutcome(SOURCE_PROBE, chars))
            } else {
                done(ProbeOutcome(SOURCE_ESTIMATE, estimate()))
            }
        }
    }
}
