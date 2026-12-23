package com.fskeyboard.ime.lingxi

import java.util.Arrays
import kotlin.math.ln

/** 聲母 that are not a syllable by themselves. Typed alone they stand for any syllable that starts with them. */
private const val LONE_INITIALS = "ㄅㄆㄇㄈㄉㄊㄋㄌㄍㄎㄏㄐㄑㄒ"

/**
 * Glyphs that are a whole syllable (ㄕ 是, ㄧ 一) and also start longer ones (ㄕ 上, ㄧ 有, ㄨ 我).
 * They stand for those only in a reading that has a lone initial.
 */
private const val SYLLABIC_HEADS = "ㄓㄔㄕㄖㄗㄘㄙㄧㄨㄩ"

/** Every glyph a syllable can start with. The index plus one is the 6-bit code in [LingxiAbbreviation]. */
private const val HEADS = LONE_INITIALS + SYLLABIC_HEADS + "ㄚㄛㄜㄝㄞㄟㄠㄡㄢㄣㄤㄥㄦ"

private fun bodyOf(syllable: String): String = syllable.trimEnd('ˊ', 'ˇ', 'ˋ', '˙')

/** True for ㄅ, ㄋ, ㄏ … typed with nothing after it. ㄓ ㄔ ㄕ ㄖ ㄗ ㄘ ㄙ are whole syllables and are not. */
internal fun isLoneInitial(syllable: String): Boolean {
    val body = bodyOf(syllable)
    return body.length == 1 && body[0] in LONE_INITIALS
}

/**
 * True when [syllable] is one glyph standing for any syllable that starts with it. ㄕ, ㄧ and the other
 * [SYLLABIC_HEADS] do so only while their tone is open; 平聲 marked with the space key means 詩 and 一 themselves.
 */
internal fun standsForSyllable(syllable: String, openTone: Boolean): Boolean =
    isLoneInitial(syllable) || (openTone && syllable.length == 1 && syllable[0] in SYLLABIC_HEADS)

/** A reading with at least one [isLoneInitial] syllable: some words were typed by their 聲母 only. */
internal fun isAbbreviated(syllables: List<String>): Boolean = syllables.any { isLoneInitial(it) }

/**
 * Lexicon words by the first glyph of each syllable, for readings where a word is typed by its 聲母 only.
 *
 * The lexicon's own prior is P(reading | word), about 1 for nearly every word, so it cannot say which of the
 * hundreds of words on ㄋㄏ is common. Here the language model's unigram does.
 */
internal class LingxiAbbreviation(private val lexicon: LingxiLexicon, private val lm: LingxiLm) {
    /** Six 6-bit head codes, zero past the last syllable, then the entry index in the low 28 bits. Sorted. */
    private val keys: LongArray

    /** Rows already ranked, so a new key only looks up the spans that end at it. */
    private val cache = object : LinkedHashMap<String, List<LexHit>>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<LexHit>>?): Boolean = size > CACHE_SPANS
    }

    init {
        val found = LongArray(lexicon.entryCount)
        var count = 0
        lexicon.forEachHeads { entry, heads ->
            if (heads.length in 1..MAX_SYLLABLES) {
                val key = packed(heads)
                if (key >= 0) found[count++] = (key shl ENTRY_BITS) or entry.toLong()
            }
        }
        keys = found.copyOf(count)
        keys.sort()
    }

    /** At most [limit] words for [syllables], most common first. */
    fun hits(syllables: List<String>, openTone: BooleanArray, limit: Int): List<LexHit> {
        if (syllables.isEmpty() || syllables.size > MAX_SYLLABLES) return emptyList()
        val name = buildString {
            append(limit)
            for (index in syllables.indices) {
                append(if (index < openTone.size && !openTone[index]) '!' else ' ')
                append(syllables[index])
            }
        }
        cache[name]?.let { return it }
        val rows = lookup(syllables, openTone, limit)
        cache[name] = rows
        return rows
    }

    private fun lookup(syllables: List<String>, openTone: BooleanArray, limit: Int): List<LexHit> {
        val heads = StringBuilder(syllables.size)
        for (syllable in syllables) heads.append(syllable.firstOrNull() ?: return emptyList())
        val key = packed(heads)
        if (key < 0) return emptyList()
        var at = Arrays.binarySearch(keys, key shl ENTRY_BITS).let { if (it < 0) -it - 1 else it }
        val best = HashMap<String, Scored>()
        while (at < keys.size && (keys[at] ushr ENTRY_BITS) == key) {
            val hit = lexicon.abbreviationHit((keys[at] and ENTRY_MASK).toInt(), syllables, openTone)
            at++
            if (hit == null || hit.prw <= 0f) continue
            val score = ln(lm.uni(hit.surface)) + ln(hit.prw.toDouble()) - hit.extra * LINGXI_EXTRA_PENALTY
            val old = best[hit.surface]
            if (old == null || score > old.score) best[hit.surface] = Scored(hit, score)
        }
        return best.values
            .sortedWith(compareByDescending<Scored> { it.score }.thenBy { it.hit.surface })
            .take(limit)
            .map { it.hit }
    }

    private fun packed(heads: CharSequence): Long {
        var key = 0L
        for (index in 0 until MAX_SYLLABLES) {
            val code = if (index < heads.length) HEADS.indexOf(heads[index]) + 1 else 0
            if (index < heads.length && code == 0) return -1L
            key = (key shl 6) or code.toLong()
        }
        return key
    }

    private class Scored(val hit: LexHit, val score: Double)

    private companion object {
        /** A longer word is found by its parts. */
        const val MAX_SYLLABLES = 6
        const val ENTRY_BITS = 28
        const val ENTRY_MASK = (1L shl ENTRY_BITS) - 1
        const val CACHE_SPANS = 256
    }
}
