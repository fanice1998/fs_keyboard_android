package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ZhuyinTone

/**
 * The syllables of the lexicon, numbered so that the tones of one body are neighbours, and so are all
 * bodies that start with the same glyphs. What a typed syllable can stand for is therefore one range
 * of ids, whether its tone is open, it is half typed, or only its 聲母 was typed.
 */
internal class SyllableIndex(marked: List<String>) {
    private val bodies = Array(marked.size) { bodyOf(marked[it]) }
    private val tones = Array(marked.size) { toneOf(marked[it]) }

    private val size: Int get() = bodies.size

    fun marked(id: Int): String = bodies[id] + tones[id].mark

    fun body(id: Int): String = bodies[id]

    fun tone(id: Int): ZhuyinTone = tones[id]

    /** The id of exactly this marked syllable, or -1. */
    fun find(marked: String): Int = exact(bodyOf(marked), toneOf(marked))

    /** Whether some word is read with [syllable]. An open tone accepts every tone. */
    fun has(syllable: SyllableReading): Boolean = when (syllable.tone) {
        ZhuyinTone.NONE -> isWhole(syllable.body)
        else -> exact(syllable.body, syllable.tone) >= 0
    }

    /** What [syllable] stands for. [initialOnly] says that one glyph was typed for the whole syllable. */
    fun pattern(syllable: SyllableReading, initialOnly: Boolean): SyllablePattern {
        val body = syllable.body
        if (!initialOnly && isWhole(body)) {
            if (syllable.tone == ZhuyinTone.NONE) return SyllablePattern(lowerBound(body), afterTonesOf(body))
            val id = exact(body, syllable.tone)
            return if (id < 0) SyllablePattern.NOTHING else SyllablePattern(id, id + 1)
        }
        if (body.isEmpty()) return SyllablePattern.NOTHING
        return SyllablePattern(
            from = lowerBound(body),
            until = lowerBound(body + AFTER_ANY_GLYPH),
            tone = syllable.tone,
            typedGlyphs = if (initialOnly) SyllablePattern.FREE else body.length,
        )
    }

    /** What it costs that [pattern] stands for the syllable [id]: its untyped glyphs. Null when it does not. */
    fun cost(id: Int, pattern: SyllablePattern): Float? {
        if (id < pattern.from || id >= pattern.until) return null
        if (pattern.tone != ZhuyinTone.NONE && tones[id] != pattern.tone) return null
        if (pattern.typedGlyphs == SyllablePattern.FREE) return 0f
        return -SyllablePattern.MISSING_GLYPH * (bodies[id].length - pattern.typedGlyphs)
    }

    private fun isWhole(body: String): Boolean {
        val at = lowerBound(body)
        return at < size && bodies[at] == body
    }

    private fun exact(body: String, tone: ZhuyinTone): Int {
        var id = lowerBound(body)
        while (id < size && bodies[id] == body) {
            if (tones[id] == tone) return id
            id++
        }
        return -1
    }

    private fun afterTonesOf(body: String): Int {
        var id = lowerBound(body)
        while (id < size && bodies[id] == body) id++
        return id
    }

    /** The first id whose body is not before [body]. */
    private fun lowerBound(body: String): Int {
        var low = 0
        var high = size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (bodies[middle] < body) low = middle + 1 else high = middle
        }
        return low
    }

    companion object {
        private const val AFTER_ANY_GLYPH = '\uFFFF'
        private val marks = ZhuyinTone.entries.filter { it.mark.isNotEmpty() }.associateBy { it.mark[0] }

        /** The order the ids are given in. */
        val ORDER: Comparator<String> = compareBy({ bodyOf(it) }, { toneOf(it) })

        fun bodyOf(marked: String): String = if (marked.lastOrNull() in marks) marked.dropLast(1) else marked

        /** A lexicon syllable without a mark is 平聲, so this is never [ZhuyinTone.NONE]. */
        fun toneOf(marked: String): ZhuyinTone = marks[marked.lastOrNull()] ?: ZhuyinTone.LEVEL
    }
}

/**
 * The syllable ids one typed syllable can stand for: [from] until [until], only those of [tone] unless
 * that is [ZhuyinTone.NONE]. A syllable longer than [typedGlyphs] costs [MISSING_GLYPH] per glyph.
 */
internal data class SyllablePattern(
    val from: Int,
    val until: Int,
    val tone: ZhuyinTone = ZhuyinTone.NONE,
    val typedGlyphs: Int = FREE,
) {
    companion object {
        /** Length does not matter. */
        const val FREE = Int.MAX_VALUE

        /** ln cost of a glyph that was not typed yet. */
        const val MISSING_GLYPH = 2f

        val NOTHING = SyllablePattern(0, 0)
    }
}
