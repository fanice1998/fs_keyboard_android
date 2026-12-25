package com.fskeyboard.ime.glide

import kotlin.math.hypot
import kotlin.math.roundToInt

/** A place on the keyboard. One key is one wide, so nothing here knows about pixels. */
internal data class Spot(val x: Float, val y: Float)

/**
 * The way one finger took without lifting, in key widths. [pauses] are the points it rested at, by their
 * index and in order: there the user says that a word or a syllable is over.
 */
internal class GlidePath(val x: FloatArray, val y: FloatArray, val pauses: IntArray = IntArray(0)) {
    init {
        require(x.isNotEmpty() && x.size == y.size)
    }

    val size: Int get() = x.size

    /** How far the finger went up to each point. */
    private val gone = FloatArray(size).also { for (at in 1 until size) it[at] = it[at - 1] + step(at) }

    val length: Float get() = gone.last()

    val first: Spot get() = Spot(x[0], y[0])
    val last: Spot get() = Spot(x[size - 1], y[size - 1])

    /** [count] points at even distances. The pauses are dropped; [pauseNodes] has them. */
    fun even(count: Int): GlidePath {
        val ex = FloatArray(count)
        val ey = FloatArray(count)
        var at = 1
        for (index in 0 until count) {
            val wanted = if (count == 1) 0f else length * index / (count - 1)
            while (at < size - 1 && gone[at] < wanted) at++
            if (size == 1) {
                ex[index] = x[0]
                ey[index] = y[0]
                continue
            }
            val long = gone[at] - gone[at - 1]
            val part = if (long <= 0f) 1f else ((wanted - gone[at - 1]) / long).coerceIn(0f, 1f)
            ex[index] = x[at - 1] + (x[at] - x[at - 1]) * part
            ey[index] = y[at - 1] + (y[at] - y[at - 1]) * part
        }
        return GlidePath(ex, ey)
    }

    /** Which of [count] even points is nearest to each pause. One right at an end says nothing. */
    fun pauseNodes(count: Int): IntArray {
        if (length <= 0f) return IntArray(0)
        return pauses.map { (gone[it] / length * (count - 1)).roundToInt() }.filter { it in 1 until count - 1 }.distinct().toIntArray()
    }

    /** The finger ended where it started and was never further away than [reach]. */
    fun comesBack(reach: Float): Boolean {
        if (distance(first, last) > BACK) return false
        return (0 until size).all { hypot(x[it] - x[0], y[it] - y[0]) < reach }
    }

    private fun step(at: Int): Float = hypot(x[at] - x[at - 1], y[at] - y[at - 1])

    companion object {
        private const val BACK = 0.5f

        fun distance(a: Spot, b: Spot): Float = hypot(a.x - b.x, a.y - b.y)

        fun of(spots: List<Spot>, pauses: IntArray = IntArray(0)) =
            GlidePath(FloatArray(spots.size) { spots[it].x }, FloatArray(spots.size) { spots[it].y }, pauses)
    }
}
