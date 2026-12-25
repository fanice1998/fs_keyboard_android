package com.fskeyboard.ime.candidate

import com.fskeyboard.ime.keyboard.NearbyKey
import com.fskeyboard.ime.keyboard.ZhuyinClass
import com.fskeyboard.ime.keyboard.ZhuyinPhonology
import com.fskeyboard.ime.keyboard.ZhuyinTone

/** One key press: its glyph or tone mark, [LEVEL_KEY] for 平聲, and the keys the finger may have meant. */
internal data class PressedKey(val glyph: Char, val nearby: List<NearbyKey> = emptyList()) {
    companion object {
        /** The space bar, which has no mark. */
        const val LEVEL_KEY = ' '
    }
}

/**
 * One typed syllable. [tone] stays [ZhuyinTone.NONE] until the user marks it.
 * [nearby] holds, per glyph of [body], the keys the finger may have meant. Empty when
 * there is no touch information, which counts as only the key that was typed.
 * [keys] are the presses behind it in order. They still say what was pressed when [body] was repaired.
 * [nearby] and [keys] are not part of the primary constructor, so equality and hashing look only at
 * [body] and [tone]: the same reading touched differently is still the same reading.
 */
internal data class SyllableReading(
    val body: String,
    val tone: ZhuyinTone,
) {
    var nearby: List<List<NearbyKey>> = emptyList()
        private set

    private var pressed: List<PressedKey>? = null

    val keys: List<PressedKey> get() = pressed ?: spelled().also { pressed = it }

    constructor(body: String, tone: ZhuyinTone, nearby: List<List<NearbyKey>>, keys: List<PressedKey>? = null) : this(body, tone) {
        this.nearby = nearby
        this.pressed = keys
    }

    /** As typed: the glyphs, then the tone mark. */
    val marked: String get() = body + tone.mark

    /** What the user typed for it and sees: the pressed glyphs, also when [body] was repaired, then the tone mark. */
    val shown: String
        get() = buildString {
            for (key in keys) if (ZhuyinPhonology.classify(key.glyph).let { it != null && it != ZhuyinClass.TONE }) append(key.glyph)
            append(tone.mark)
        }

    /** Like [copy], but [nearby] and [keys] are kept. */
    fun withBody(body: String): SyllableReading = SyllableReading(body, tone, nearby, keys)

    /** This and the [next] syllable as one, with the tone of the later. */
    fun joined(next: SyllableReading): SyllableReading =
        SyllableReading(body + next.body, next.tone, padded() + next.padded(), keys + next.keys)

    /** [nearby] with an entry for each glyph. */
    fun padded(): List<List<NearbyKey>> = List(body.length) { nearby.getOrNull(it) ?: emptyList() }

    /** The keys that would give this reading. */
    private fun spelled(): List<PressedKey> {
        val glyphs = body.mapIndexed { at, glyph -> PressedKey(glyph, nearby.getOrNull(at).orEmpty()) }
        return if (tone.chosen) glyphs + PressedKey(tone.mark.firstOrNull() ?: PressedKey.LEVEL_KEY) else glyphs
    }
}

/**
 * The bopomofo typed and not converted yet.
 * A key that cannot extend the open syllable starts the next one, so ㄋㄧㄏㄠ
 * stays two syllables instead of the second initial replacing the first.
 */
internal class BopomofoChain {
    private val syllables = ArrayList<StringBuilder>()
    private val tones = ArrayList<ZhuyinTone>()
    private val touches = ArrayList<ArrayList<List<NearbyKey>>>()

    /** Every press behind a syllable, tone keys included. */
    private val presses = ArrayList<ArrayList<PressedKey>>()

    val isEmpty: Boolean
        get() = syllables.isEmpty()

    val size: Int
        get() = syllables.size

    val text: String
        get() = buildString {
            for (index in syllables.indices) {
                append(syllables[index])
                append(tones[index].mark)
            }
        }

    fun lastToneChosen(): Boolean = tones.lastOrNull()?.chosen == true

    /** The last syllable while it has no tone yet; empty when there is none to extend. */
    fun openBody(): String {
        if (syllables.isEmpty() || tones.last() != ZhuyinTone.NONE) return ""
        return syllables.last().toString()
    }

    fun readings(): List<SyllableReading> {
        return syllables.indices.map { SyllableReading(syllables[it].toString(), tones[it], touches[it].toList(), presses[it].toList()) }
    }

    fun clear() {
        syllables.clear()
        tones.clear()
        touches.clear()
        presses.clear()
    }

    /** Puts [earlier] ahead of the syllables already typed. */
    fun insertFront(earlier: List<SyllableReading>) {
        if (earlier.isEmpty()) return
        syllables.addAll(0, earlier.map { StringBuilder(it.body) })
        tones.addAll(0, earlier.map { it.tone })
        touches.addAll(0, earlier.map { ArrayList(it.padded()) })
        presses.addAll(0, earlier.map { ArrayList(it.keys) })
    }

    /** Drops the first [count] syllables after the user accepts a candidate that covers them. */
    fun dropFront(count: Int) {
        repeat(count.coerceAtMost(syllables.size)) {
            syllables.removeAt(0)
            tones.removeAt(0)
            touches.removeAt(0)
            presses.removeAt(0)
        }
    }

    /**
     * [nearby] is the touch model for this key; empty when the key did not come from a touch.
     * [apart] says that the last syllable is finished without a tone, so only a tone still goes to it.
     */
    fun append(ch: Char, nearby: List<NearbyKey> = emptyList(), apart: Boolean = false): Boolean {
        val kind = ZhuyinPhonology.classify(ch) ?: return false
        if (kind == ZhuyinClass.TONE) {
            if (syllables.isEmpty() || syllables.last().isEmpty()) return false
            tones[tones.lastIndex] = toneOf(ch)
            presses.last() += PressedKey(ch, nearby)
            return true
        }
        if (!apart && syllables.isNotEmpty() && tones.last() == ZhuyinTone.NONE && canExtend(syllables.last(), ch)) {
            syllables.last().append(ch)
            touches.last().add(nearby)
            presses.last() += PressedKey(ch, nearby)
            return true
        }
        syllables += StringBuilder().append(ch)
        tones += ZhuyinTone.NONE
        touches += arrayListOf(nearby)
        presses += arrayListOf(PressedKey(ch, nearby))
        return true
    }

    /**
     * Marks the open syllable as 平聲. A leading space, with nothing typed, does nothing.
     * A tone already on that syllable stays, so space does not strip it.
     */
    fun markLevel(): Boolean {
        if (syllables.isEmpty() || syllables.last().isEmpty()) return false
        if (tones.last() != ZhuyinTone.NONE) return false
        tones[tones.lastIndex] = ZhuyinTone.LEVEL
        presses.last() += PressedKey(PressedKey.LEVEL_KEY)
        return true
    }

    /**
     * Marks the open syllable as 輕聲 (˙). Space no longer calls this — it marks LEVEL
     * instead; the keyboard's own ˙ key still goes through [append].
     * A tone already on that syllable stays, so space does not strip it.
     */
    fun markNeutral(): Boolean {
        if (syllables.isEmpty() || syllables.last().isEmpty()) return false
        if (tones.last() != ZhuyinTone.NONE) return false
        tones[tones.lastIndex] = ZhuyinTone.NEUTRAL
        presses.last() += PressedKey(ZhuyinTone.NEUTRAL.mark[0])
        return true
    }

    /** Clears a chosen tone before it deletes a symbol. */
    fun backspace() {
        if (syllables.isEmpty()) return
        if (tones.last() != ZhuyinTone.NONE) {
            tones[tones.lastIndex] = ZhuyinTone.NONE
            // A second tone key replaced the first, so all of them go.
            presses.last().removeAll { ZhuyinPhonology.classify(it.glyph).let { kind -> kind == null || kind == ZhuyinClass.TONE } }
            return
        }
        val body = syllables.last()
        if (body.isNotEmpty()) {
            body.deleteCharAt(body.lastIndex)
            val keys = touches.last()
            if (keys.isNotEmpty()) keys.removeAt(keys.lastIndex)
            presses.last().removeLastOrNull()
        }
        if (body.isEmpty()) {
            syllables.removeAt(syllables.lastIndex)
            tones.removeAt(tones.lastIndex)
            touches.removeAt(touches.lastIndex)
            presses.removeAt(presses.lastIndex)
        }
    }

    private fun toneOf(ch: Char): ZhuyinTone = when (ch) {
        'ˊ' -> ZhuyinTone.SECOND
        'ˇ' -> ZhuyinTone.THIRD
        'ˋ' -> ZhuyinTone.FOURTH
        '˙' -> ZhuyinTone.NEUTRAL
        else -> ZhuyinTone.NONE
    }

    private fun canExtend(body: StringBuilder, ch: Char): Boolean {
        val kind = ZhuyinPhonology.classify(ch) ?: return false
        if (kind == ZhuyinClass.TONE || body.isEmpty()) return body.isEmpty() && kind != ZhuyinClass.TONE
        var seenInitial = false
        var seenMedial = false
        var seenFinal = false
        var initial: Char? = null
        var last = ZhuyinClass.INITIAL
        for (glyph in body) {
            val classified = ZhuyinPhonology.classify(glyph) ?: return false
            last = classified
            when (classified) {
                ZhuyinClass.INITIAL -> {
                    seenInitial = true
                    initial = glyph
                }
                ZhuyinClass.MEDIAL -> seenMedial = true
                ZhuyinClass.FINAL -> seenFinal = true
                ZhuyinClass.TONE -> return false
            }
        }
        if (kind == ZhuyinClass.MEDIAL && !ZhuyinPhonology.medialFits(initial, ch)) return false
        val already = when (kind) {
            ZhuyinClass.INITIAL -> seenInitial
            ZhuyinClass.MEDIAL -> seenMedial
            ZhuyinClass.FINAL -> seenFinal
            ZhuyinClass.TONE -> true
        }
        if (already) return false
        return kind.ordinal > last.ordinal
    }
}

/**
 * One composition string: chosen Hanzi, then the bopomofo still being typed.
 * The editor underlines it, and the bubble on the candidate bar shows the same text.
 */
internal fun compositionText(composing: String, reading: String): String = composing + reading
