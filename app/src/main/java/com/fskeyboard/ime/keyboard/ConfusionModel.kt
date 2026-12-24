package com.fskeyboard.ime.keyboard

import com.fskeyboard.ime.selection.SyllableAlt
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

/**
 * A replacement whose log confusion score is at or below this is not tried.
 *
 * Measured Dec 16 2026 (full lexicon + model, JVM; 225 typo sentences with tone):
 * 3 per syllable / -2.0 rescued 83 (111 ms avg, 266 p95); 6 / -2.0 rescued 94;
 * 6 / -4.0 rescued 120 (141 ms avg, 328 p95); all 12 neighbours / -9.0 rescued 124
 * (210 ms avg, 517 p95). The 804 correct sentences are unchanged (672 / 570).
 */
internal const val ALT_MIN_LOG = -4.0

/**
 * Readings a neighbouring key would make: per syllable, up to [SyllableAlt] [MAX_PER_SYLLABLE]
 * with one glyph swapped for a key the touch may have meant, kept only when the result is a
 * legal syllable and its confusion score is above [ALT_MIN_LOG].
 */
internal class ReadingAlternatives(
    private val table: SyllableTable,
    private val model: () -> ConfusionModel?,
) {
    fun build(readings: List<com.fskeyboard.ime.candidate.SyllableReading>): List<List<SyllableAlt>>? {
        val confusion = model() ?: return null
        var any = false
        val out = readings.map { reading ->
            val found = alternativesFor(reading, confusion)
            if (found.isNotEmpty()) any = true
            found
        }
        return if (any) out else null
    }

    private fun alternativesFor(
        reading: com.fskeyboard.ime.candidate.SyllableReading,
        confusion: ConfusionModel,
    ): List<SyllableAlt> {
        val body = reading.body
        val found = LinkedHashMap<String, Double>()
        for (index in body.indices) {
            val typed = body[index]
            for (near in reading.nearby.getOrNull(index).orEmpty()) {
                val label = near.label
                if (label.length != 1 || label[0] == typed) continue
                if (ZhuyinPhonology.classify(label[0]) == null || ZhuyinPhonology.classify(label[0]) == ZhuyinClass.TONE) continue
                val swapped = body.substring(0, index) + label + body.substring(index + 1)
                if (!table.isLegal(swapped, reading.tone)) continue
                val score = confusion.logScore(label, typed.toString())
                if (score <= ALT_MIN_LOG) continue
                val syllable = swapped + reading.tone.mark
                val old = found[syllable]
                if (old == null || score > old) found[syllable] = score
            }
        }
        return found.entries.sortedByDescending { it.value }
            .take(MAX_PER_SYLLABLE)
            .map { SyllableAlt(it.key, it.value) }
    }

    companion object {
        /** Most replacements kept per syllable. */
        const val MAX_PER_SYLLABLE = 6
    }
}

/** Builds and caches the [ConfusionModel], and hands out [ReadingAlternatives] for the selection engine. */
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
    private val alternatives = table?.let { ReadingAlternatives(it) { currentModel() } }

    fun alternatives(readings: List<com.fskeyboard.ime.candidate.SyllableReading>): List<List<SyllableAlt>>? {
        if (!enabled()) return null
        return alternatives?.build(readings)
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
