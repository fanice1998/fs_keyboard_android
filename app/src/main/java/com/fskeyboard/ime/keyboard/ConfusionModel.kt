package com.fskeyboard.ime.keyboard

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.selection.KeyReadings
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln

/**
 * P(actual key b | intended key a), layer 3.
 * The prior is geometric: a neighbour's weight falls with the distance between key centres
 * (in key widths and heights) like a Gaussian of spread [SIGMA]; the intended key itself weighs 1.
 * The record adds observations on top: `(PSEUDO * prior + count) / (PSEUDO + total)`, so a key
 * with no record, or too few touches, is the geometric value.
 */
internal class ConfusionModel(areas: List<KeyArea>, samples: Collection<TouchSample> = emptyList()) {
    private val geometric = HashMap<String, Map<String, Double>>()
    private val counts = HashMap<String, HashMap<String, Int>>()
    private val totals = HashMap<String, Int>()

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
        for (sample in samples) {
            if (sample.intended.isEmpty() || sample.deleted) continue
            counts.getOrPut(sample.intended) { HashMap() }.merge(sample.key, 1, Int::plus)
            totals.merge(sample.intended, 1, Int::plus)
        }
    }

    /** The geometric value alone. */
    fun geometric(intended: String, actual: String): Double = geometric[intended]?.get(actual) ?: 0.0

    fun probability(intended: String, actual: String): Double {
        val prior = geometric(intended, actual)
        val seen = counts[intended]?.get(actual) ?: 0
        val total = totals[intended] ?: 0
        if (prior <= 0.0 && seen == 0) return 0.0
        return (PSEUDO * prior + seen) / (PSEUDO + total)
    }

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
        /** Gaussian spread of the geometric prior, in key widths: a key one step away scores about −1.5. */
        const val SIGMA = 0.577

        /** Weight of the geometric prior against the record, in touches. */
        const val PSEUDO = 20.0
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
