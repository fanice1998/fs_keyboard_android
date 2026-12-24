package com.fskeyboard.ime.decoder

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/**
 * The file the decoder reads: a header, then one block of bytes per [Section], all little endian.
 *
 * ```
 * magic | version | CRC-32 of everything after the header | sections | (offset, length) per section
 * ```
 *
 * It is meant to be mapped, not read into memory, so every section can be used where it lies.
 * [PackWriter] makes it from the text tables. Any change to a section's bytes needs a new [VERSION].
 */
internal object PackLayout {
    const val MAGIC = 0x4B505346 // "FSPK"
    const val VERSION = 1
    const val HEADER_BYTES = 16 + 8 * 9

    /** Sections start on this boundary, so ints and floats are aligned. */
    const val ALIGNMENT = 8

    enum class Section {
        /** The distinct marked syllables, in [SyllableIndex] order, one per line. */
        SYLLABLES,

        /** Per word id, where its record starts in [WORD_RECORDS]. Int, one more than there are words. */
        WORD_OFFSETS,

        /** Flags, text length, UTF-16 text, then the readings as syllable ids. See [WordTable]. */
        WORD_RECORDS,

        /** P(word) per word id, float. Ids are given by falling P(word). */
        WORD_CHANCES,

        /** Word ids in the order of their text, int. */
        WORDS_BY_TEXT,

        /** Syllable id per trie node, unsigned short. Nodes are numbered level by level. */
        NODE_SYLLABLES,

        /** First child and first entry per trie node, two ints, one pair more than there are nodes. */
        NODE_RANGES,

        /** Word id with its flags, and ln P(reading | word) as a float. See [ReadingTrie]. */
        ENTRIES,

        /** The word pairs. See [PairTable]. */
        PAIRS,
    }

    init {
        check(HEADER_BYTES == 16 + 8 * Section.entries.size)
    }

    /** The sections of [pack]. Throws [IOException] when it is not a whole pack of this version. */
    fun open(pack: ByteBuffer): Map<Section, ByteBuffer> {
        val file = pack.slice().order(ByteOrder.LITTLE_ENDIAN)
        if (file.capacity() < HEADER_BYTES || file.getInt(0) != MAGIC) throw IOException("not a word pack")
        if (file.getInt(4) != VERSION) throw IOException("word pack version ${file.getInt(4)}, expected $VERSION")
        if (file.getInt(12) != Section.entries.size) throw IOException("word pack has ${file.getInt(12)} sections")
        if (checksum(file) != file.getInt(8)) throw IOException("word pack is damaged")
        return Section.entries.associateWith { section ->
            val at = 16 + 8 * section.ordinal
            val offset = file.getInt(at)
            val length = file.getInt(at + 4)
            if (offset < HEADER_BYTES || length < 0 || offset.toLong() + length > file.capacity()) {
                throw IOException("word pack section $section is outside the file")
            }
            val view = file.duplicate()
            view.position(offset)
            view.limit(offset + length)
            view.slice().order(ByteOrder.LITTLE_ENDIAN)
        }
    }

    fun checksum(file: ByteBuffer): Int {
        val body = file.duplicate()
        body.position(HEADER_BYTES)
        return CRC32().apply { update(body) }.value.toInt()
    }
}
