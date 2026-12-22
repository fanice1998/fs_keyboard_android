package com.fskeyboard.ime.handwriting

import android.view.MotionEvent
import com.fskeyboard.ime.ink.InkPoint
import com.fskeyboard.ime.ink.InkStroke
import com.fskeyboard.ime.pen.PenAction
import com.fskeyboard.ime.pen.PenEvent
import com.fskeyboard.ime.pen.PenSources

/** Collects [PenEvent]s into strokes. Hover is ignored; a cancel drops the stroke being drawn. */
internal class StrokeCollector {
    private val done = ArrayList<InkStroke>()
    private var current: ArrayList<InkPoint>? = null

    val strokes: List<InkStroke> get() = done.toList()
    val isEmpty: Boolean get() = done.isEmpty() && current == null
    val isDrawing: Boolean get() = current != null

    /** The points of the stroke being drawn (live view, not a copy; read on the main thread only). */
    val currentPoints: List<InkPoint> get() = current ?: emptyList()

    /** Changes whenever the finished strokes change (a stroke ends, is removed or cleared). */
    var doneRevision = 0
        private set

    fun accept(event: PenEvent) {
        if (event.isHover) return
        val point = InkPoint(event.x, event.y, event.timeMillis)
        when (event.action) {
            PenAction.DOWN -> current = arrayListOf(point)
            PenAction.MOVE -> (current ?: arrayListOf<InkPoint>().also { current = it }).add(point)
            PenAction.UP -> {
                val points = current ?: arrayListOf()
                points.add(point)
                done.add(InkStroke(points))
                doneRevision++
                current = null
            }
            PenAction.CANCEL -> current = null
            else -> Unit
        }
    }

    /** Drops the first [count] finished strokes (the ones already recognized); later ones stay. */
    fun removeFirst(count: Int) {
        repeat(minOf(count, done.size)) { done.removeAt(0) }
        doneRevision++
    }

    fun clear() {
        done.clear()
        doneRevision++
        current = null
    }
}

/**
 * Turns the [MotionEvent]s the system sends during stylus handwriting into [PenEvent]s and strokes.
 * The same event can arrive both from the ink window's view and from the service callback, so a
 * repeat of the last (time, action) pair is dropped.
 */
internal class SystemHandwritingSource(private val sources: PenSources = PenSources()) {
    val collector = StrokeCollector()
    private var lastTime = -1L
    private var lastAction = -1

    /** Returns true when the event was a pen or finger event we took. */
    fun onMotionEvent(event: MotionEvent): Boolean {
        if (event.eventTime == lastTime && event.actionMasked == lastAction) return true
        val events = sources.normalize(event)
        if (events.isEmpty()) return false
        lastTime = event.eventTime
        lastAction = event.actionMasked
        events.forEach(collector::accept)
        return true
    }

    fun reset() {
        collector.clear()
        lastTime = -1L
        lastAction = -1
    }
}
