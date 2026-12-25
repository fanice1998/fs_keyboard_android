package com.fskeyboard.ime.feixue

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.selection.DecodeQuery
import com.fskeyboard.ime.selection.Decoded
import com.fskeyboard.ime.selection.Decoder
import com.fskeyboard.ime.selection.GlideWords

/**
 * One decoder for the whole process. Android ends the keyboard's service whenever the user switches to
 * another keyboard, and opening the tables and models again each time would keep them waiting.
 *
 * Everything here is for the main thread. [open] starts a decoder that gets ready later, and calls what it
 * is given when it is.
 */
internal class SharedDecoder(private val open: (onReady: () -> Unit) -> Decoder) {
    private var decoder: Decoder? = null
    private val users = ArrayList<User>()

    /** The decoder for one service. Its [Decoder.close] leaves the shared one open for the next service. */
    fun attach(onReady: () -> Unit): Decoder {
        val user = User(onReady)
        users += user
        load()
        return user
    }

    /** Opens the decoder unless it is there or on its way. After [release] the next show of the keyboard calls it. */
    fun load() {
        if (decoder != null) return
        var opened: Decoder? = null
        opened = open {
            // A release may have come in between.
            if (decoder === opened) users.toList().forEach { it.onReady() }
        }
        decoder = opened
    }

    /** Gives the memory back. Until the next [load] nobody gets any words. */
    fun release() {
        decoder?.close()
        decoder = null
    }

    private inner class User(val onReady: () -> Unit) : Decoder {
        private val shared: Decoder? get() = decoder?.takeIf { this in users }

        override val ready: Boolean get() = shared?.ready == true

        override fun decode(query: DecodeQuery, better: (Decoded) -> Unit): Decoded =
            shared?.decode(query, better) ?: Decoded(emptyList())

        override fun words(reading: List<SyllableReading>, context: String): List<String> =
            shared?.words(reading, context).orEmpty()

        override fun nextGlyphs(reading: List<SyllableReading>, context: String): Map<Char, Float>? =
            shared?.nextGlyphs(reading, context)

        override fun readingsOf(word: String): List<String> = shared?.readingsOf(word).orEmpty()

        override fun isSyllable(syllable: SyllableReading): Boolean = shared?.isSyllable(syllable) == true

        override fun glideWords(): GlideWords? = shared?.glideWords()

        override fun nextWords(context: String, tables: List<String>, answer: (List<String>) -> Unit) {
            shared?.nextWords(context, tables, answer)
        }

        override fun cancel() {
            shared?.cancel()
        }

        override fun close() {
            cancel()
            users -= this
        }
    }
}
