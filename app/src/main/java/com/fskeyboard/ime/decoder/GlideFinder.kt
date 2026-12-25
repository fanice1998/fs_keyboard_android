package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.selection.GlideSentence
import com.fskeyboard.ime.selection.GlideWords
import com.fskeyboard.ime.selection.KeyReadings
import com.fskeyboard.ime.selection.KeySpan

/** Reads glides with an engine of its own. [open] is called on the thread that asks first. */
internal class GlideFinder(open: () -> SentenceEngine) : GlideWords {
    private val engine by lazy(LazyThreadSafetyMode.NONE, open)

    override fun read(front: List<SyllableReading>, glide: KeyReadings, context: String): List<GlideSentence> {
        // One place for each syllable in front.
        val ends = IntArray(front.size) { it + 1 }
        val spans = glide.spans.map { KeySpan(it.from + front.size, it.until + front.size, it.syllables) }
        return engine.glided(engine.reading(front, glide = KeyReadings(ends, spans)), context)
            .map { GlideSentence(it.text, it.syllables.drop(front.size)) }
    }
}
