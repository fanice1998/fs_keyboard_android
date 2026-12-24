package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.keyboard.isLoneInitial
import com.fskeyboard.ime.selection.SyllableAlt

/** A typed reading the way the lattice needs it: per syllable, what it and its neighbours stand for. */
internal class TypedReading(val syllables: List<SyllableReading>, neighbours: List<List<SyllableAlt>>?, index: SyllableIndex) {
    private val loneInitials = syllables.count { isLoneInitial(it.body) }

    /** Some words were typed by their 聲母 only. */
    val abbreviated: Boolean = loneInitials > 0

    val slots: List<SyllableSlot> = syllables.mapIndexed { at, syllable ->
        val swaps = if (loneInitials > 1) emptyList() else neighbours?.getOrNull(at).orEmpty()
        SyllableSlot(
            typed = index.pattern(syllable, initialOnly = abbreviated && standsForMore(syllable)),
            swaps = swaps.map { swap ->
                val body = SyllableIndex.bodyOf(swap.syllable)
                val meant = SyllableReading(body, syllable.tone)
                KeySwap(swap.syllable, index.pattern(meant, initialOnly = false), (SWAP_WEIGHT * swap.log).toFloat())
            },
        )
    }

    val hasSwaps: Boolean = slots.any { it.swaps.isNotEmpty() }

    /** As typed: glyphs and tone marks. */
    val marked: String = syllables.joinToString("") { it.marked }

    /** The swaps [sentence] needs, by syllable. */
    fun swapsIn(sentence: Sentence): Map<Int, KeySwap> = sentence.words.filter { it.swap != Frontier.NO_SWAP }.associate {
        val syllable = Frontier.swapSyllable(it.swap)
        syllable to slots[syllable].swaps[Frontier.swapChoice(it.swap)]
    }

    /** What was typed, with the swaps of [sentence] put in. */
    fun markedFor(sentence: Sentence): String {
        val swaps = swapsIn(sentence)
        return if (swaps.isEmpty()) marked else syllables.indices.joinToString("") { swaps[it]?.marked ?: syllables[it].marked }
    }

    private fun standsForMore(syllable: SyllableReading): Boolean =
        isLoneInitial(syllable.body) ||
            syllable.tone == ZhuyinTone.NONE && syllable.body.length == 1 && syllable.body[0] in WHOLE_BY_ITSELF

    companion object {
        /** One glyph that is a syllable, but between lone 聲母 is more likely the start of one. */
        private const val WHOLE_BY_ITSELF = "ㄓㄔㄕㄖㄗㄘㄙㄧㄨㄩ"

        /** How much the confusion score of a neighbouring key counts against the language model. */
        const val SWAP_WEIGHT = 1.5
    }
}

/** One typed syllable. Equal slots match the same words, so what was built from them can be used again. */
internal data class SyllableSlot(val typed: SyllablePattern, val swaps: List<KeySwap>)

/** What a neighbouring key would have given, and its ln cost. */
internal data class KeySwap(val marked: String, val pattern: SyllablePattern, val cost: Float)
