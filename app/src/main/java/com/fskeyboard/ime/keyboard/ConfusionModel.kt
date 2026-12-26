package com.fskeyboard.ime.keyboard

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.selection.KeyReadings
import com.fskeyboard.ime.selection.KeySwap
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln

/**
 * Which key was meant when another was pressed, layer 3.
 *
 * [logScore] goes by the distance of the keys alone: a neighbour's weight falls with the distance between key
 * centres (in key widths and heights) like a Gaussian of spread [SIGMA]; the intended key itself weighs 1. The record
 * has no say in it. Counting the touches that were right would make every slip look rarer with each of them, until
 * nothing is corrected any more, although the finger still slips as often.
 *
 * What the record adds are the [habits]: slips this user made [HABIT_TIMES] times or more within the record. How
 * much less has to speak for one is up to the word engine, which knows whether it makes a word.
 */
internal class ConfusionModel(areas: List<KeyArea>, samples: List<TouchSample> = emptyList()) {
    private val geometric = HashMap<String, Map<String, Double>>()

    val habits: Set<KeySwap>

    init {
        for (key in areas) {
            if (key.label.isEmpty() || key.width <= 0f || key.height <= 0f) continue
            val weights = LinkedHashMap<String, Double>()
            weights[key.label] = 1.0
            for (other in areas) {
                if (other.label.isEmpty() || other.label == key.label) continue
                val dx = Math.abs(other.centerX - key.centerX) / key.width
                val dy = Math.abs(other.centerY - key.centerY) / key.height
                if (dx > TouchModel.NEIGHBOR_PITCH_X || dy > TouchModel.NEIGHBOR_PITCH_Y) continue
                val d = hypot(dx.toDouble(), dy.toDouble())
                weights[other.label] = exp(-d * d / (2 * SIGMA * SIGMA))
            }
            val sum = weights.values.sum()
            geometric[key.label] = weights.mapValues { it.value / sum }
        }
        habits = swaps(samples).groupingBy { it }.eachCount()
            .filter { (swap, times) -> times >= HABIT_TIMES && probability(swap.meant.toString(), swap.typed.toString()) > 0.0 }.keys
    }

    /** P(the finger lands on [actual] | it meant [intended]). 0 when they are not neighbours. */
    fun probability(intended: String, actual: String): Double = geometric[intended]?.get(actual) ?: 0.0

    /**
     * How much less likely it is that the finger meant [intended] when it was judged [typed],
     * than that it meant [typed]: ln P(typed | intended) − ln P(typed | typed). 0 for the same key.
     * Negative infinity when the keys are not neighbours.
     */
    fun logScore(intended: String, typed: String): Double {
        if (intended == typed) return 0.0
        val toward = probability(intended, typed)
        val own = probability(typed, typed)
        if (toward <= 0.0 || own <= 0.0) return Double.NEGATIVE_INFINITY
        return ln(toward) - ln(own)
    }

    companion object {
        /** Gaussian spread, in key widths: a key one step away scores about −1.5. */
        const val SIGMA = 0.577

        /** Once or twice may be chance. */
        const val HABIT_TIMES = 3

        /** With more keys deleted at once it was mostly another thought, not a slip. */
        private const val LONGEST_RETYPED = 12

        /** Every slip the record shows, in keys that were kept and in keys that were deleted. */
        private fun swaps(samples: List<TouchSample>): List<KeySwap> {
            val found = ArrayList<KeySwap>()
            for (sample in samples) if (!sample.deleted) swap(sample.intended, sample.key)?.let { found += it }
            var at = 0
            while (at < samples.size) {
                val from = at
                while (at < samples.size && samples[at].deleted) at++
                if (at == from) at++ else retyped(samples, from, at)?.let { found += it }
            }
            return found
        }

        /**
         * The slip that the keys deleted from [from] until [until] were deleted for: the same number of keys came right
         * after them, and all but one are the same.
         */
        private fun retyped(samples: List<TouchSample>, from: Int, until: Int): KeySwap? {
            val count = until - from
            if (count > LONGEST_RETYPED || until + count > samples.size) return null
            var slip: KeySwap? = null
            for (index in 0 until count) {
                val now = samples[until + index]
                if (now.deleted || now.intended.isEmpty()) return null
                val before = samples[from + index].key
                if (now.intended == before) continue
                if (slip != null) return null
                slip = swap(now.intended, before) ?: return null
            }
            return slip
        }

        private fun swap(meant: String, typed: String): KeySwap? =
            if (meant.length == 1 && typed.length == 1 && meant != typed) KeySwap(meant[0], typed[0]) else null
    }
}

/** Builds and caches the [ConfusionModel], and hands out what the pressed keys may have meant. */
internal class TouchLearning(
    val log: TouchLog,
    table: SyllableTable?,
    private val areas: () -> List<KeyArea>,
    private val enabled: () -> Boolean = { true },
) {
    private var cached: ConfusionModel? = null
    private var cachedVersion = 0
    private var cachedEpoch = -1
    private var cachedAreas: List<KeyArea>? = null
    private val slips = table?.let { KeySlips(it) }

    /** What the keys behind [readings] stand for when some were slips. Null when the switch is off or nothing is known. */
    fun slips(readings: List<SyllableReading>): KeyReadings? {
        if (!enabled()) return null
        return slips?.read(readings, currentModel() ?: return null)
    }

    @Synchronized
    private fun currentModel(): ConfusionModel? {
        val now = areas()
        if (now.isEmpty()) return null
        val old = cached
        // A new touch alone does not rebuild: the table only moves every [REBUILD_EVERY] touches.
        if (old != null && cachedEpoch == log.epoch && cachedAreas === now &&
            log.version - cachedVersion < REBUILD_EVERY
        ) {
            return old
        }
        val model = ConfusionModel(now, log.snapshot())
        cached = model
        cachedVersion = log.version
        cachedEpoch = log.epoch
        cachedAreas = now
        return model
    }

    private companion object {
        const val REBUILD_EVERY = 200
    }
}
