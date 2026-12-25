package com.fskeyboard.ime.glide

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.selection.KeyReadings
import com.fskeyboard.ime.selection.KeySpan
import com.fskeyboard.ime.selection.SyllableAlt
import java.util.TreeMap
import kotlin.math.roundToInt

/**
 * Reads a glide over the zhuyin keys as syllables, any number of them.
 *
 * The path is cut into even places. A glyph can be meant where the path comes near its key, and between
 * two glyphs that follow each other the path is about straight. So a syllable is a way through a few places,
 * and what it costs is how far it stays from its keys and from straight lines. All syllables that are cheap
 * enough between two places are kept: which of them make a sentence is for the words to say.
 *
 * It has no state besides the keys, so any thread may ask.
 */
internal class ZhuyinGlide(bodies: Collection<String>, private val keys: Map<Char, Spot>) {
    /** Syllables without their tone. A glide has none; the user marks it afterwards. */
    private val bodies: List<String> = bodies.filter { body -> body.isNotEmpty() && body.all { it in keys } }.distinct()
    private val readings = this.bodies.map { SyllableReading(it, ZhuyinTone.NONE) }
    private val glyphs: CharArray = this.bodies.flatMap { it.toList() }.distinct().toCharArray()
    private val root = Node().also { top ->
        this.bodies.forEachIndexed { index, body ->
            var node = top
            for (glyph in body) node = node.next.getOrPut(glyphs.indexOf(glyph)) { Node() }
            node.body = index
        }
    }

    /** A start of syllables. [body] is the syllable that is whole here, or -1. */
    private class Node(var body: Int = -1) {
        val next = TreeMap<Int, Node>()
    }

    /** The syllable [body] from the place [from] until [until]. */
    private class Arc(val from: Int, val until: Int, val body: Int, val cost: Float) {
        /** The cost of the best way through the whole glide that has this syllable in it. */
        var whole = 0f
    }

    /** What [path] can stand for. Null when nothing fits. The syllables of [KeyReadings.ends] are the ones that fit best. */
    fun read(path: GlidePath): KeyReadings? {
        val count = maxOf(2, (path.length / PLACE).roundToInt() + 1)
        val arcs = Search(path.even(count), path.pauseNodes(count)).arcs()
        val kept = keepLikely(arcs, count)
        if (kept.isEmpty()) return null
        val places = kept.mapTo(sortedSetOf()) { it.until }.toList()
        val numbers = HashMap<Int, Int>().apply {
            put(0, 0)
            places.forEachIndexed { index, place -> put(place, index + 1) }
        }
        val spans = kept.filter { it.from in numbers }.groupBy { it.from to it.until }.map { (ends, some) ->
            KeySpan(
                numbers.getValue(ends.first),
                numbers.getValue(ends.second),
                some.map { SyllableAlt(readings[it.body], it.cost.toDouble()) },
            )
        }
        return KeyReadings(intArrayOf(places.size), spans)
    }

    /** Leaves the syllables that are on a way through the whole glide not much worse than the best. */
    private fun keepLikely(arcs: List<Arc>, count: Int): List<Arc> {
        val before = FloatArray(count + 1) { FAR }
        val behind = FloatArray(count + 1) { FAR }
        before[0] = 0f
        behind[count] = 0f
        for (arc in arcs) before[arc.until] = maxOf(before[arc.until], before[arc.from] + arc.cost - PER_SYLLABLE)
        for (arc in arcs.asReversed()) behind[arc.from] = maxOf(behind[arc.from], behind[arc.until] + arc.cost - PER_SYLLABLE)
        if (before[count] <= FAR / 2) return emptyList()
        for (arc in arcs) arc.whole = before[arc.from] + arc.cost - PER_SYLLABLE + behind[arc.until]
        return arcs.filter { it.whole > before[count] - LIKELY }
            .groupBy { it.from }.values
            .flatMap { some -> if (some.size <= MOST_FROM_A_PLACE) some else some.sortedByDescending { it.whole }.take(MOST_FROM_A_PLACE) }
    }

    /** One path cut into places. */
    private inner class Search(private val path: GlidePath, private val walls: IntArray) {
        private val count = path.size

        /** By place and glyph: what it costs that the glyph was meant there. */
        private val near = Array(count) { place ->
            FloatArray(glyphs.size) { glyph ->
                val key = keys.getValue(glyphs[glyph])
                val away = GlidePath.distance(Spot(path.x[place], path.y[place]), key)
                if (away > REACH) FAR else -away * away / (2 * KEY_SPREAD * KEY_SPREAD)
            }
        }

        /** By place and how many places on: what it costs that nothing was meant in between. */
        private val straight = Array(count) { from ->
            FloatArray(minOf(MOST_PLACES, count - 1 - from) + 1) { on -> if (on == 0) 0f else bend(from, from + on) }
        }

        /** By place and first glyph: the syllables that start there, as far as somebody asked. */
        private val starting = Array(count) { arrayOfNulls<Found>(glyphs.size) }

        /** How far the path between two places is from a straight line. Long lines are drawn less exactly. */
        private fun bend(from: Int, to: Int): Float {
            val x = path.x[from]
            val y = path.y[from]
            val dx = path.x[to] - x
            val dy = path.y[to] - y
            val chord = maxOf(1e-9f, dx * dx + dy * dy)
            var off = 0f
            for (at in from + 1 until to) {
                val ex = path.x[at] - x
                val ey = path.y[at] - y
                val along = ((ex * dx + ey * dy) / chord).coerceIn(0f, 1f)
                val ax = ex - along * dx
                val ay = ey - along * dy
                off += ax * ax + ay * ay
            }
            val on = to - from
            val mean = off / maxOf(1, on - 1)
            return -mean * minOf(3f, 1 + on * PLACE / 3) / (2 * (LINE_SPREAD * LINE_SPREAD + LINE_BEND * LINE_BEND * chord))
        }

        /** Syllables whose first glyph is at one place: where they end, which they are and their cost. */
        private inner class Found(place: Int, glyph: Int) {
            private val best = HashMap<Int, Float>()

            init {
                walk(root.next.getValue(glyph), place, near[place][glyph])
            }

            private fun walk(node: Node, at: Int, cost: Float) {
                if (node.body >= 0) best.merge(at * bodies.size + node.body, cost, ::maxOf)
                if (node.next.isEmpty()) return
                val lines = straight[at]
                for (on in 1 until lines.size) {
                    if (lines[on] < WORST_LINE) continue
                    val here = near[at + on]
                    for ((glyph, next) in node.next) {
                        val total = cost + lines[on] + here[glyph]
                        if (total > WORST_SYLLABLE) walk(next, at + on, total)
                    }
                }
            }

            val where = IntArray(best.size)
            val costs = FloatArray(best.size)

            init {
                var index = 0
                for ((key, cost) in best) {
                    where[index] = key
                    costs[index++] = cost
                }
            }
        }

        /** Sorted by where they start. The place 0 is in front of the first glyph, [count] behind the last. */
        fun arcs(): List<Arc> {
            val arcs = ArrayList<Arc>()
            val row = FloatArray(count * bodies.size)
            for (last in -1 until count - 1) {
                row.fill(FAR)
                var furthest = -1
                fun start(place: Int, line: Float) {
                    for (glyph in root.next.keys) {
                        if (near[place][glyph] <= FAR) continue
                        val found = starting[place][glyph] ?: Found(place, glyph).also { starting[place][glyph] = it }
                        for (index in found.where.indices) {
                            val cost = found.costs[index] + line
                            val key = found.where[index]
                            if (cost > row[key]) {
                                row[key] = cost
                                furthest = maxOf(furthest, key / bodies.size)
                            }
                        }
                    }
                }
                if (last < 0) {
                    start(0, 0f)
                } else {
                    val lines = straight[last]
                    for (on in 1 until lines.size) if (lines[on] > WORST_LINE) start(last + on, lines[on])
                }
                for (end in maxOf(0, last)..furthest) {
                    val over = -PER_PAUSE * walls.count { it > last + 1 && it < end - 1 }
                    val base = end * bodies.size
                    val some = ArrayList<Arc>()
                    for (body in bodies.indices) {
                        val cost = row[base + body] + over
                        if (cost > WORST_SYLLABLE) some += Arc(last + 1, end + 1, body, cost)
                    }
                    arcs += if (some.size <= MOST_PER_SPAN) some else some.sortedByDescending { it.cost }.take(MOST_PER_SPAN)
                }
            }
            return arcs
        }
    }

    /**
     * The numbers were swept on public sentences with a finger that misses keys and draws bent lines,
     * see docs/perf/glide-typing.md. Costs are ln, below 0.
     */
    companion object {
        /** How far apart the places are, in keys. */
        private const val PLACE = 0.3f

        /** No line between two glyphs is longer than this many places. */
        private const val MOST_PLACES = 36

        /** How far a finger misses a key, and beyond which distance a key was not meant. */
        private const val KEY_SPREAD = 0.36f
        private const val REACH = 1.15f

        /** How far a line is from straight: at any length, and for each key of its length. */
        private const val LINE_SPREAD = 0.12f
        private const val LINE_BEND = 0.05f

        private const val WORST_LINE = -7f
        private const val WORST_SYLLABLE = -11f

        /** Only to compare ways: more syllables always fit a path better. The words judge that for real. */
        const val PER_SYLLABLE = 5f

        /** A syllable that goes on over a pause. */
        private const val PER_PAUSE = 5f

        private const val LIKELY = 7f
        private const val MOST_PER_SPAN = 10
        private const val MOST_FROM_A_PLACE = 36
        private const val FAR = -1e6f
    }
}
