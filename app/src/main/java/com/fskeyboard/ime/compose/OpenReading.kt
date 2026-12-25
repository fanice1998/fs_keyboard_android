package com.fskeyboard.ime.compose

import com.fskeyboard.ime.candidate.BopomofoChain
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.NearbyKey
import com.fskeyboard.ime.keyboard.ZhuyinCorrector
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.selection.KeyReadings

/**
 * The bopomofo still open, in two forms. [text] is exactly what was typed and is what the user sees.
 * [readings] is what words are looked up under: a syllable that does not exist is read with a
 * neighbouring key there. So a repair changes the candidates and never the typed bopomofo.
 *
 * A repaired syllable may stand for two typed ones, so [size] and every span count [readings].
 *
 * Syllables from a glide are shown as they were first guessed. [glide] still has what else the finger can
 * have meant, until the user edits those syllables.
 */
internal class OpenReading(
    /** Null reads the keys as they are. */
    private val corrector: ZhuyinCorrector? = null,
    private val correctionEnabled: () -> Boolean = { true },
) {
    private val chain = BopomofoChain()
    private val glides = GlidedParts()
    private var closed = false

    /** [readings] and [glide], until the next edit. */
    private var read: Read? = null

    private class Read(val syllables: List<SyllableReading>, val glide: KeyReadings?)

    val isEmpty: Boolean get() = chain.isEmpty

    val size: Int get() = readings().size

    val text: String get() = chain.text

    /** [readings] as one string, tone marks included. */
    val lookedUp: String get() = readings().joinToString("") { it.marked }

    /** Some syllables come from a glide and were not edited since. */
    val hasGlide: Boolean get() = !glides.isEmpty

    fun readings(): List<SyllableReading> = reading().syllables

    /** What the glides in [readings] can stand for. Null when there are none. */
    fun glide(): KeyReadings? = reading().glide

    /** The syllables as typed. */
    fun typed(): List<SyllableReading> = chain.readings()

    /** The last syllable while it has no tone yet; empty when there is none to extend. */
    fun openBody(): String =
        if (endsInGlide()) "" else readings().lastOrNull()?.takeIf { it.tone == ZhuyinTone.NONE }?.body.orEmpty()

    /** A glide ended where the finger lifted, so after one only a tone goes to the last syllable. */
    fun append(glyph: Char, nearby: List<NearbyKey>): Boolean {
        val apart = endsInGlide()
        return edit { chain.append(glyph, nearby, apart) }
    }

    fun markLevel() {
        edit { chain.markLevel() }
    }

    /** Takes back the last key, also when its syllable was repaired. A glide has no last key, so its last syllable goes. */
    fun backspace() {
        val keys = if (endsInGlide() && !chain.lastToneChosen()) chain.openBody().length else 1
        edit { repeat(keys) { chain.backspace() } }
    }

    fun clear() = edit { chain.clear() }

    fun insertFront(earlier: List<SyllableReading>) = edit { chain.insertFront(earlier) }

    fun replace(syllables: List<SyllableReading>) = edit {
        chain.clear()
        chain.insertFront(syllables)
    }

    /** Puts a glide in front of the typed syllable [at]. [ways] has the ends of [syllables]. */
    fun insertGlide(at: Int, syllables: List<SyllableReading>, ways: KeyReadings) {
        val typed = chain.readings()
        replace(typed.take(at) + syllables + typed.drop(at))
        glides.add(at, ways)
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

    private fun endsInGlide(): Boolean = glides.covers(chain.size - 1)

    private fun reading(): Read = read ?: read(chain.readings()).also { read = it }

    /** Only typed syllables are repaired, each run of them by itself. */
    private fun read(typed: List<SyllableReading>): Read {
        if (glides.isEmpty) return Read(repaired(typed, last = true), null)
        val syllables = ArrayList<SyllableReading>()
        val ways = GlideJoin()
        var at = 0
        for (part in glides.parts) {
            repaired(typed.subList(at, part.at), last = false).let {
                syllables += it
                ways.typed(it.size)
            }
            val glided = typed.subList(part.at, part.until)
            syllables += glided
            ways.glided(glided, part.ways)
            at = part.until
        }
        repaired(typed.subList(at, typed.size), last = true).let {
            syllables += it
            ways.typed(it.size)
        }
        return Read(syllables, ways.joined())
    }

    private fun repaired(typed: List<SyllableReading>, last: Boolean): List<SyllableReading> {
        if (corrector == null || typed.isEmpty() || !correctionEnabled()) return typed
        return corrector.correct(typed, closeLast = closed || !last) ?: typed
    }

    private inline fun <T> edit(change: () -> T): T {
        closed = false
        read = null
        val before = if (glides.isEmpty) emptyList() else chain.readings()
        return change().also { if (!glides.isEmpty) glides.edited(before, chain.readings()) }
    }
}
