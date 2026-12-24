package com.fskeyboard.ime.selection

import kotlin.math.pow

/**
 * What the user picked, and after which text.
 *
 * The rules follow BopoMola v1.0.0 `docs/spec/learning.md` (Apache-2.0); only the rules are
 * used, no code. A key is the reading plus the last one or two Han characters before the
 * caret, or a sentence-start marker when no Han character precedes it. Every pick adds 1 to
 * the picked word (after decaying it by age) and halves the other words under that key.
 * Weights halve every [HALF_LIFE_MS] (14 days).
 *
 * Everything is a hash lookup in memory. Saving is the caller's job: [serialize] gives the
 * lines, [load] merges lines back in and skips any it cannot read. All methods are
 * synchronized, so a worker thread may load while the keyboard thread picks.
 */
internal class PickMemory(
    private val maxKeys: Int = MAX_KEYS,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Entry(var weight: Double, var at: Long)

    // key = reading, '\t', context. Context is "" (reading only), START, or 1-2 Han chars.
    private val table = HashMap<String, HashMap<String, Entry>>()

    /** Bumped on every change, so a caller can tell whether a save is due. */
    @get:Synchronized
    var revision = 0L
        private set

    @Synchronized
    fun size(): Int = table.size

    /** The word to prefer for [reading] after [before], or null when nothing is strong enough. */
    @Synchronized
    fun recall(reading: String, before: String): String? {
        if (reading.isEmpty()) return null
        val time = now()
        for (context in contexts(before)) {
            val words = table[key(reading, context)] ?: continue
            var best: String? = null
            var bestWeight = MIN_WEIGHT
            for ((word, entry) in words) {
                val weight = decayed(entry, time)
                if (weight > bestWeight) {
                    best = word
                    bestWeight = weight
                }
            }
            if (best != null) return best
        }
        return null
    }

    /** Records that [word] was picked for [reading] after [before]. */
    @Synchronized
    fun pick(reading: String, word: String, before: String) {
        if (reading.isEmpty() || word.isEmpty()) return
        val time = now()
        for (context in contexts(before)) {
            val words = table.getOrPut(key(reading, context)) { HashMap() }
            for ((other, entry) in words) {
                entry.weight = decayed(entry, time)
                entry.at = time
                if (other != word) entry.weight /= 2.0
            }
            val picked = words.getOrPut(word) { Entry(0.0, time) }
            picked.weight += 1.0
            picked.at = time
        }
        revision++
        trim(time)
    }

    /** Whether any key under [reading] still holds [word]. */
    @Synchronized
    fun knows(reading: String, word: String): Boolean {
        val prefix = reading + SEP
        for ((key, words) in table) {
            if (key.startsWith(prefix) && words.containsKey(word)) return true
        }
        return false
    }

    /** Drops [word] from every context under [reading]. True when something was removed. */
    @Synchronized
    fun forget(reading: String, word: String): Boolean {
        val prefix = reading + SEP
        var removed = false
        val iterator = table.entries.iterator()
        while (iterator.hasNext()) {
            val (key, words) = iterator.next()
            if (!key.startsWith(prefix)) continue
            if (words.remove(word) != null) {
                removed = true
                if (words.isEmpty()) iterator.remove()
            }
        }
        if (removed) revision++
        return removed
    }

    /** Drops everything. */
    @Synchronized
    fun clear() {
        table.clear()
        revision++
    }

    /** One line per word: reading, context, word, weight, time. */
    @Synchronized
    fun serialize(): List<String> {
        val out = ArrayList<String>()
        for ((key, words) in table) {
            for ((word, entry) in words) {
                out += "$key\t$word\t${entry.weight}\t${entry.at}"
            }
        }
        return out
    }

    /** Merges saved lines. A bad line is skipped. Entries already in memory that are newer win. */
    @Synchronized
    fun load(lines: List<String>) {
        for (line in lines) {
            val parts = line.split('\t')
            if (parts.size != 5) continue
            val (reading, context, word) = parts
            val weight = parts[3].toDoubleOrNull() ?: continue
            val at = parts[4].toLongOrNull() ?: continue
            if (reading.isEmpty() || word.isEmpty()) continue
            if (context.codePointCount(0, context.length) > 2) continue
            if (!weight.isFinite() || weight <= 0.0) continue
            val words = table.getOrPut(key(reading, context)) { HashMap() }
            val known = words[word]
            if (known == null) words[word] = Entry(weight, at)
            else if (at > known.at) {
                known.weight = weight
                known.at = at
            }
        }
        trim(now())
    }

    private fun trim(time: Long) {
        while (table.size > maxKeys) {
            var worstKey: String? = null
            var worst = Double.MAX_VALUE
            for ((key, words) in table) {
                var total = 0.0
                for (entry in words.values) total += decayed(entry, time)
                if (total < worst) {
                    worst = total
                    worstKey = key
                }
            }
            table.remove(worstKey ?: return)
        }
    }

    private fun decayed(entry: Entry, time: Long): Double {
        val age = (time - entry.at).coerceAtLeast(0L)
        return entry.weight * 0.5.pow(age.toDouble() / HALF_LIFE_MS)
    }

    private fun key(reading: String, context: String) = reading + SEP + context

    companion object {
        /** BopoMola learning.md: weights halve every 14 days. */
        const val HALF_LIFE_MS = 14L * 24 * 60 * 60 * 1000
        const val MAX_KEYS = 5000

        /** A word at or below this weight is not offered any more. */
        const val MIN_WEIGHT = 0.4
        const val START = "^"
        private const val SEP = '\t'

        /** Contexts to try, most specific first. The last one is always reading only. */
        fun contexts(before: String): List<String> {
            val han = trailingHan(before)
            if (han.isEmpty()) return listOf(START, "")
            if (han.codePointCount(0, han.length) == 1) return listOf(han, "")
            return listOf(han, han.substring(han.offsetByCodePoints(0, 1)), "")
        }

        /** Up to two Han characters at the very end of [text]. */
        private fun trailingHan(text: String): String {
            var end = text.length
            var count = 0
            while (end > 0 && count < 2) {
                val point = text.codePointBefore(end)
                if (Character.UnicodeScript.of(point) != Character.UnicodeScript.HAN) break
                end -= Character.charCount(point)
                count++
            }
            return text.substring(end)
        }
    }
}
