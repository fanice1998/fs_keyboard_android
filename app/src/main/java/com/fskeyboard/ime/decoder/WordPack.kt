package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.decoder.PackLayout.Section
import java.nio.ByteBuffer

/** An opened word pack: the tables the decoder looks things up in. [pack] may be a mapped file. */
internal class WordPack(pack: ByteBuffer) {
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
    val pairs = PairTable(sections.getValue(Section.PAIRS))
}
