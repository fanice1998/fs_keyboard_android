package com.fskeyboard.ime.glide

import com.fskeyboard.ime.keyboard.ZhuyinLayout
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The zhuyin keys as they lie in portrait: rows shifted by a third of a key, and keys a bit higher than wide. */
internal val ZHUYIN_KEYS: Map<Char, Spot> = ZhuyinLayout.rows.flatMapIndexed { row, line ->
    line.mapIndexed { column, key -> key.label[0] to Spot(column + listOf(0f, 1f / 3, 2f / 3, 0f)[row] + 0.5f, (row + 0.5f) * 1.12f) }
}.toMap()

internal val ENGLISH_KEYS: Map<Char, Spot> = listOf("qwertyuiop" to 0f, "asdfghjkl" to 0.5f, "zxcvbnm" to 1.4f).flatMapIndexed { row, (letters, shift) ->
    letters.mapIndexed { column, letter -> letter to Spot(column + shift + 0.5f, (row + 1.5f) * 1.02f) }
}.toMap()

/**
 * A finger that glides over keys. [miss] is how far (in keys) it typically passes beside one, [bow] how much a line
 * between two keys bends, and it cuts corners the way a finger does. With 0 and 0 it only cuts corners.
 */
internal class GlideFinger(private val keys: Map<Char, Spot>, private val miss: Float = 0f, private val bow: Float = 0f, seed: Long = 7) {
    private val random = Random(seed)

    /** The way over [parts], one stretch behind the other, with a rest between them. */
    fun over(vararg parts: String): GlidePath = through(parts.map { part -> part.map(keys::getValue) })

    fun through(parts: List<List<Spot>>): GlidePath {
        val via = parts.flatten().mapIndexed { at, key ->
            val off = if (at == 0) miss * 0.8f else miss
            Spot(key.x + random.nextGaussian().toFloat() * off, key.y + random.nextGaussian().toFloat() * off)
        }
        val rests = parts.dropLast(1).runningFold(-1) { last, part -> last + part.size }.drop(1).toSet()
        val fine = ArrayList<Spot>()
        val reached = IntArray(via.size)
        fine += via[0]
        for (at in 1 until via.size) {
            val a = via[at - 1]
            val b = via[at]
            val long = max(1e-4f, hypot(b.x - a.x, b.y - a.y))
            val side = random.nextGaussian().toFloat() * bow
            val steps = max(1, (long / POINT).roundToInt())
            for (step in 1..steps) {
                val part = step.toFloat() / steps
                val off = side * sin(PI * part).toFloat()
                fine += Spot(a.x + (b.x - a.x) * part - (b.y - a.y) * off, a.y + (b.y - a.y) * part + (b.x - a.x) * off)
            }
            reached[at] = fine.lastIndex
        }
        val stops = rests.map { reached[it] }
        return GlidePath.of(fine.indices.map { rounded(fine, it, stops) }, stops.toIntArray())
    }

    /** The mean of the points around one, but never across a rest. */
    private fun rounded(points: List<Spot>, at: Int, stops: List<Int>): Spot {
        val first = stops.filter { it <= at }.maxOrNull() ?: 0
        val last = stops.filter { it >= at }.minOrNull() ?: points.lastIndex
        val reach = min(WIDEST, min(at - first, last - at))
        var x = 0f
        var y = 0f
        var sum = 0f
        for (on in -reach..reach) {
            val weight = exp(-(on * POINT) * (on * POINT) / (2 * CUT * CUT))
            x += points[at + on].x * weight
            y += points[at + on].y * weight
            sum += weight
        }
        return Spot(x / sum, y / sum)
    }

    private companion object {
        const val POINT = 0.1f
        const val CUT = 0.3f
        const val WIDEST = 7
    }
}
