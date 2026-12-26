package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.decoder.PackLayout.Section
import java.nio.ByteBuffer

/**
 * An opened word pack: the tables the decoder looks things up in. The file may be a mapped one. The added words are
 * on top of it, and [trades] says which of its own count for more. Both can serve several packs of the same file.
 */
internal class WordPack private constructor(pack: ByteBuffer, val trades: TradeWords, private val added: AddedWords?) {
    /** With the words that the [trades] add and the [new] ones. */
    constructor(pack: ByteBuffer, new: List<AddedWord> = emptyList(), trades: TradeWords = TradeWords.NONE) :
        this(pack, trades, AddedWords.of(trades.added + new) { WordPack(pack, TradeWords.NONE, null) })

    private val sections = PackLayout.open(pack)

    val syllables = SyllableIndex(Charsets.UTF_8.decode(sections.getValue(Section.SYLLABLES)).split('\n'))

    val words = WordTable(
        offsets = sections.getValue(Section.WORD_OFFSETS),
        records = sections.getValue(Section.WORD_RECORDS),
        chances = sections.getValue(Section.WORD_CHANCES),
        byText = sections.getValue(Section.WORDS_BY_TEXT),
        added = added,
    )

    val readings = ReadingTrie(
        nodeSyllables = sections.getValue(Section.NODE_SYLLABLES),
        ranges = sections.getValue(Section.NODE_RANGES),
        entries = sections.getValue(Section.ENTRIES),
        syllables = syllables,
        added = added,
        addedWords = words.size,
    )

    /** For the thread that decodes. */
    val pairs = PairTable(sections.getValue(Section.PAIRS), words.size)

    /** The same words on [pack], another opening of the same file, for another thread. */
    fun again(pack: ByteBuffer) = WordPack(pack, trades, added)
}
