package com.fskeyboard.ime.glide

import kotlin.math.hypot

/**
 * Follows one finger that went down on a letter key. Once it has clearly left that key it is [gliding], and
 * every point counts. It works in pixels and hands out paths in key widths; [unit] is one of those.
 *
 * A glide ends when the finger lifts. While it goes on, a rest says that a syllable is over ([pauseMs], zhuyin),
 * or the space bar that a word is ([onSpaceBar], English).
 */
internal class GlideTracker(
    private val unit: Float,
    startX: Float,
    startY: Float,
    startTime: Long,
    private val pauseMs: Long? = null,
    private val onSpaceBar: (x: Float, y: Float) -> Boolean = { _, _ -> false },
) {
    private val xs = Floats().apply { add(startX) }
    private val ys = Floats().apply { add(startY) }
    private val pauses = ArrayList<Int>()

    /** Where the finger may be resting: the point, and since when. */
    private var restAt = 0
    private var restSince = startTime

    /** The first point of the word being drawn. */
    private var wordStart = 0
    private var overSpace = false

    var gliding = false
        private set

    val count: Int get() = xs.size

    fun x(at: Int): Float = xs[at]
    fun y(at: Int): Float = ys[at]

    /** The points where the glide was told apart: rests, and the way over the space bar. */
    val marks: List<Int> get() = pauses + spaces
    private val spaces = ArrayList<Int>()

    /** The word that ended on the space bar with the last [move]. */
    var finishedWord: Word? = null
        private set

    /** A word of an English glide, and whether the space bar was in front of it and behind it. */
    class Word(val path: GlidePath, val fromSpace: Boolean, val toSpace: Boolean)

    /** The finger is at [x], [y]. [leftKey] says that this is off the key it went down on. */
    fun move(x: Float, y: Float, time: Long, leftKey: Boolean = true) {
        finishedWord = null
        if (!gliding && leftKey && far(x, y, 0) >= START) gliding = true
        if (far(x, y, count - 1) >= STEP) {
            xs.add(x)
            ys.add(y)
        }
        if (!gliding) return
        if (far(x, y, restAt) > REST) {
            // The clock of the events decides. The one that called [rest] runs on while events wait.
            val rested = pauseMs != null && time - restSince >= pauseMs
            if (rested) pause(restAt) else pauses.remove(restAt)
            restAt = count - 1
            restSince = time
        }
        val space = onSpaceBar(x, y)
        if (space && !overSpace) {
            finishedWord = word(toSpace = true)
            if (finishedWord != null) spaces += count - 1
        }
        if (space) wordStart = count - 1
        overSpace = space
    }

    /** The finger did not move until [time]. True when that has just become a pause. */
    fun rest(time: Long): Boolean {
        if (!gliding || pauseMs == null || time - restSince < pauseMs || restAt in pauses) return false
        return pause(restAt)
    }

    /** When [rest] is worth a call, or null. */
    fun restDue(): Long? = if (gliding && pauseMs != null && restAt !in pauses) restSince + pauseMs else null

    /** One right behind another, or before the finger got anywhere, says nothing. */
    private fun pause(at: Int): Boolean {
        if (at in pauses) return false
        if (way(pauses.lastOrNull() ?: 0, at) < APART) return false
        pauses += at
        return true
    }

    /** The whole way, for a keyboard where one glide is one piece. */
    fun path(): GlidePath = path(0, pauses.toIntArray())

    /** The word drawn since the last space bar. Null when the finger went nowhere. */
    fun word(toSpace: Boolean = false): Word? =
        path(wordStart, IntArray(0)).takeIf { it.length >= EnglishGlide.SHORTEST }?.let { Word(it, wordStart > 0, toSpace) }

    private fun path(from: Int, pauses: IntArray): GlidePath =
        GlidePath(FloatArray(count - from) { xs[from + it] / unit }, FloatArray(count - from) { ys[from + it] / unit }, pauses)

    private fun way(from: Int, to: Int): Float {
        var sum = 0f
        for (at in from + 1..to) sum += hypot(xs[at] - xs[at - 1], ys[at] - ys[at - 1])
        return sum / unit
    }

    private fun far(x: Float, y: Float, at: Int): Float = hypot(x - xs[at], y - ys[at]) / unit

    private class Floats {
        private var all = FloatArray(128)
        var size = 0
            private set

        operator fun get(at: Int): Float = all[at]

        fun add(value: Float) {
            if (size == all.size) all = all.copyOf(size * 2)
            all[size++] = value
        }
    }

    /** In key widths. */
    private companion object {
        /** A finger this far from where it went down draws. Closer, it is a tap that slipped. */
        const val START = 0.7f

        /** Points closer together than this only tremble. */
        const val STEP = 0.05f

        /** A finger within this distance rests. */
        const val REST = 0.15f

        /** The shortest way between two pauses. */
        const val APART = 0.55f
    }
}
