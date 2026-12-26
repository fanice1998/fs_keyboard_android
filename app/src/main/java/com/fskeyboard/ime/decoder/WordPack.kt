package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.decoder.PackLayout.Section
import java.nio.ByteBuffer

/**
 * An opened word pack: the tables the decoder looks things up in. [pack] may be a mapped file. [added] are words
 * on top of it, see [AddedWords].
 */
internal class WordPack(pack: ByteBuffer, added: List<AddedWord> = emptyList()) {
    private val sections = PackLayout.open(pack)

    val syllables = SyllableIndex(Charsets.UTF_8.decode(sections.getValue(Section.SYLLABLES)).split('\n'))

    val words = WordTable(
        offsets = sections.getValue(Section.WORD_OFFSETS),
        records = sections.getValue(Section.WORD_RECORDS),
        chances = sections.getValue(Section.WORD_CHANCES),
        byText = sections.getValue(Section.WORDS_BY_TEXT),
    )

    val readings = ReadingTrie(
        nodeSyllables = sections.getValue(Section.NODE_SYLLABLES),
        ranges = sections.getValue(Section.NODE_RANGES),
        entries = sections.getValue(Section.ENTRIES),
        syllables = syllables,
    )

    /** For the thread that decodes. */
    val pairs = PairTable(sections.getValue(Section.PAIRS), words.size)

    init {
        if (added.isNotEmpty()) {
            val more = AddedWords(added, syllables, words, readings)
            words.added = more
            readings.add(more, words.size)
        }
    }
}
