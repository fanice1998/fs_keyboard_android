package com.fskeyboard.ime.compose

import com.fskeyboard.ime.candidate.BopomofoChain
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.NearbyKey
import com.fskeyboard.ime.keyboard.ZhuyinCorrector
import com.fskeyboard.ime.keyboard.ZhuyinTone

/**
 * The bopomofo still open, in two forms. [text] is exactly what was typed and is what the user sees.
 * [readings] is what words are looked up under: a syllable that does not exist is read with a
 * neighbouring key there. So a repair changes the candidates and never the typed bopomofo.
 *
 * A repaired syllable may stand for two typed ones, so [size] and every span count [readings].
 */
internal class OpenReading(
    /** Null reads the keys as they are. */
    private val corrector: ZhuyinCorrector? = null,
    private val correctionEnabled: () -> Boolean = { true },
) {
    private val chain = BopomofoChain()
    private var closed = false

    /** [readings], until the next edit. */
    private var read: List<SyllableReading>? = null

    val isEmpty: Boolean get() = chain.isEmpty

    val size: Int get() = readings().size

    val text: String get() = chain.text

    /** [readings] as one string, tone marks included. */
    val lookedUp: String get() = readings().joinToString("") { it.marked }

    fun readings(): List<SyllableReading> = read ?: repaired().also { read = it }

    /** The syllables as typed. */
    fun typed(): List<SyllableReading> = chain.readings()

    /** The last syllable while it has no tone yet; empty when there is none to extend. */
    fun openBody(): String = readings().lastOrNull()?.takeIf { it.tone == ZhuyinTone.NONE }?.body.orEmpty()

    fun append(glyph: Char, nearby: List<NearbyKey>): Boolean = edit { chain.append(glyph, nearby) }

    fun markLevel() {
        edit { chain.markLevel() }
    }

    /** Takes back the last key, also when its syllable was repaired. */
    fun backspace() = edit { chain.backspace() }

    fun clear() = edit { chain.clear() }

    fun insertFront(earlier: List<SyllableReading>) = edit { chain.insertFront(earlier) }

    fun replace(syllables: List<SyllableReading>) = edit {
        chain.clear()
        chain.insertFront(syllables)
    }

    /** Drops the first [count] of [readings] and returns the typed syllables they stood for. */
    fun dropFront(count: Int): List<SyllableReading> {
        val keys = readings().take(count).sumOf { it.keys.size }
        val typed = chain.readings()
        var covered = 0
        var seen = 0
        while (covered < typed.size && seen < keys) seen += typed[covered++].keys.size
        edit { chain.dropFront(covered) }
        return typed.take(covered)
    }

    /** Nothing more comes, so the last syllable may be repaired too. True when that changed [readings]. */
    fun close(): Boolean {
        val before = readings()
        closed = true
        read = null
        return readings() != before
    }

    private fun repaired(): List<SyllableReading> {
        val typed = chain.readings()
        if (corrector == null || typed.isEmpty() || !correctionEnabled()) return typed
        return corrector.correct(typed, closeLast = closed) ?: typed
    }

    private inline fun <T> edit(change: () -> T): T {
        closed = false
        read = null
        return change()
    }
}
