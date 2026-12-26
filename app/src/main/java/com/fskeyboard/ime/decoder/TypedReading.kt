package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.keyboard.isLoneInitial
import com.fskeyboard.ime.selection.KeyReadings
import com.fskeyboard.ime.selection.KeySwap

/** A typed reading the way the lattices need it: what its syllables stand for, and its keys when some were slips. */
internal class TypedReading(
    val syllables: List<SyllableReading>,
    slips: KeyReadings?,
    index: SyllableIndex,
    glide: KeyReadings? = null,
) {
    /** Some words were typed by their 聲母 only. */
    val abbreviated: Boolean = syllables.any { isLoneInitial(it.body) }

    /** Some keys have no place in the reading, so there was a slip for sure: a repaired syllable, a second tone key. */
    val doubtful: Boolean = syllables.any { syllable -> String(CharArray(syllable.keys.size) { syllable.keys[it].glyph }).trimEnd() != syllable.marked }

    /** Slips this user makes often, see [HabitSlip]. */
    val habits: Set<KeySwap> = slips?.habits.orEmpty()

    private val choices = syllables.map { syllable ->
        Choice(syllable, index.pattern(syllable, initialOnly = abbreviated && standsForMore(syllable)))
    }

    /** What each syllable stands for. */
    val patterns: List<SyllablePattern> = choices.map { it.pattern }

    /** The syllables as they were typed, one place each. */
    val typed = Steps(choices.mapIndexed { at, choice -> listOf(Step(at, listOf(choice))) }, abbreviated)

    /** The keys, one place each: the typed syllables and what else the keys may stand for. Null without slips. */
    val slipped: Steps? = slips?.takeIf { syllables.count { isLoneInitial(it.body) } <= MOST_LONE_INITIALS }?.let { keys ->
        // A 聲母 at the end mostly waits for the rest of its syllable, and what is in front of it is read as before.
        val abbreviated = syllables.dropLast(1).any { isLoneInitial(it.body) }
        val choices = if (abbreviated == this.abbreviated) choices else syllables.map { syllable ->
            Choice(syllable, index.pattern(syllable, initialOnly = isLoneInitial(syllable.body)))
        }
        val into = Array(keys.ends.last()) { HashMap<Int, List<Choice>>() }
        for (span in keys.spans) {
            into[span.until - 1][span.from] = span.syllables.map { slip ->
                Choice(slip.syllable, index.pattern(slip.syllable, initialOnly = false), slip.log.toFloat(), slip = true)
            }
        }
        choices.forEachIndexed { at, choice ->
            val from = if (at == 0) 0 else keys.ends[at - 1]
            into[keys.ends[at] - 1].merge(from, listOf(choice)) { others, typed -> typed + others.filter { it.syllable != choice.syllable } }
        }
        Steps(into.map { steps -> steps.map { Step(it.key, it.value) }.sortedBy { it.from } }, abbreviated)
    }

    /**
     * The places of the glides, one place for each typed syllable in between. Null without a glide. Then slips are
     * not looked for: a glide leaves enough open. Every syllable of a glide counts as a slip, also the one shown.
     */
    val glided: Steps? = glide?.let { ways ->
        val into = Array(maxOf(ways.ends.lastOrNull() ?: 0, ways.spans.maxOfOrNull { it.until } ?: 0)) { ArrayList<Step>() }
        for (span in ways.spans) {
            into[span.until - 1] += Step(span.from, span.syllables.map { way ->
                Choice(way.syllable, index.pattern(way.syllable, initialOnly = false), way.log.toFloat(), slip = true)
            })
        }
        choices.forEachIndexed { at, choice ->
            val from = if (at == 0) 0 else ways.ends[at - 1]
            if (ways.spans.none { it.from == from && it.until == ways.ends[at] }) into[ways.ends[at] - 1] += Step(from, listOf(choice))
        }
        Steps(into.toList(), abbreviated)
    }

    /** As typed: glyphs and tone marks. */
    val marked: String = syllables.joinToString("") { it.marked }

    private fun standsForMore(syllable: SyllableReading): Boolean =
        isLoneInitial(syllable.body) ||
            syllable.tone == ZhuyinTone.NONE && syllable.body.length == 1 && syllable.body[0] in WHOLE_BY_ITSELF

    companion object {
        /** One glyph that is a syllable, but between lone 聲母 is more likely the start of one. */
        private const val WHOLE_BY_ITSELF = "ㄓㄔㄕㄖㄗㄘㄙㄧㄨㄩ"

        /** With more of them the 聲母 were meant, and nearly any word would fit with a slip. */
        private const val MOST_LONE_INITIALS = 1
    }
}

/** One syllable to go on with. A [slip] is not what was typed, and costs [cost] (ln). */
internal data class Choice(val syllable: SyllableReading, val pattern: SyllablePattern, val cost: Float = 0f, val slip: Boolean = false)

/** The syllables that lead from the place [from] to the one this belongs to. */
internal data class Step(val from: Int, val choices: List<Choice>)

/** All ways through a reading, place by place. [into] has the steps that end at place 1, 2, … */
internal class Steps(val into: List<List<Step>>, val abbreviated: Boolean)
