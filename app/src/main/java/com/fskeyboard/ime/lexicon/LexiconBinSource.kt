package com.fskeyboard.ime.lexicon

import com.fskeyboard.ime.candidate.BopomofoOrder
import com.fskeyboard.ime.candidate.UnigramRow
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.StandardOpenOption

/**
 * Unigram entries of an FSLX version-2 lexicon (`assets/lexicon/lexicon.bin`).
 * The file is mapped read-only and walked one entry at a time. It is not
 * copied into a byte array. [syllables] drops other lengths while scanning,
 * so a caller can shard a large bin by syllable count.
 *
 * The entry score is the unigram log score, unchanged. A tone of 0 is a
 * wildcard and is skipped. A bad header yields nothing.
 */
internal class LexiconBinSource(
    private val file: File,
    private val syllables: IntRange,
) : LexiconSource {
    override fun load(): Sequence<UnigramRow> = sequence {
        val opened = openBin() ?: return@sequence
        try {
            val rows = opened.entries(syllables)
            while (rows.hasNext()) {
                yield(rows.next())
            }
        } finally {
            opened.close()
        }
    }

    private fun openBin(): Opened? {
        if (!file.isFile) return null
        var channel: FileChannel? = null
        return try {
            channel = FileChannel.open(file.toPath(), StandardOpenOption.READ)
            val size = channel.size()
            if (size < HEADER || size > Int.MAX_VALUE.toLong()) {
                channel.close()
                null
            } else {
                val mapped = channel.map(FileChannel.MapMode.READ_ONLY, 0, size)
                val opened = Opened(channel, mapped)
                channel = null
                opened
            }
        } catch (_: Exception) {
            try {
                channel?.close()
            } catch (_: Exception) {
            }
            null
        }
    }

    private class Opened(
        private val channel: FileChannel,
        private val mapped: java.nio.MappedByteBuffer,
    ) : AutoCloseable {
        fun entries(syllables: IntRange): Iterator<UnigramRow> = EntryCursor(mapped, syllables)

        override fun close() {
            unmap(mapped)
            try {
                channel.close()
            } catch (_: Exception) {
            }
        }
    }
}

private const val HEADER = 48

private class EntryCursor(
    private val mapped: ByteBuffer,
    private val syllables: IntRange,
) : Iterator<UnigramRow> {
    private val entries: Int
    private val readingCount: Int
    private val wordCount: Int
    private val entriesAt: Int
    private val readingsAt: Int
    private val wordsAt: Int
    private val stringsAt: Int
    private val strings: Int
    private val view = mapped.duplicate()
    private var id = 0
    private var pending: UnigramRow? = null
    private var done = false

    init {
        val layout = layoutOf(mapped)
        if (layout == null) {
            entries = 0
            readingCount = 0
            wordCount = 0
            entriesAt = 0
            readingsAt = 0
            wordsAt = 0
            stringsAt = 0
            strings = 0
            done = true
        } else {
            entries = layout.entries
            readingCount = layout.readingCount
            wordCount = layout.wordCount
            entriesAt = layout.entriesAt
            readingsAt = layout.readingsAt
            wordsAt = layout.wordsAt
            stringsAt = layout.stringsAt
            strings = layout.strings
        }
    }

    override fun hasNext(): Boolean {
        if (pending != null) return true
        if (done) return false
        pending = advance()
        if (pending == null) done = true
        return pending != null
    }

    override fun next(): UnigramRow {
        if (!hasNext()) throw NoSuchElementException()
        val row = pending ?: throw NoSuchElementException()
        pending = null
        return row
    }

    private fun advance(): UnigramRow? {
        while (id < entries) {
            val entryAt = entriesAt + id * 20
            id += 1
            if (entryAt < 0 || entryAt + 20 > stringsAt) return null
            val row = rowAt(entryAt) ?: continue
            return row
        }
        return null
    }

    private fun rowAt(entryAt: Int): UnigramRow? {
        val word = u32(mapped, entryAt)
        val reading = u32(mapped, entryAt + 4)
        val tones = u32(mapped, entryAt + 8)
        val score = Float.fromBits(u32(mapped, entryAt + 12))
        if (word < 0 || reading < 0 || word >= wordCount || reading >= readingCount) return null
        if (!score.isFinite()) return null
        val key = recordText(view, stringsAt, strings, readingsAt + reading * 16, stringsAt) ?: return null
        val text = recordText(view, stringsAt, strings, wordsAt + word * 16, stringsAt) ?: return null
        if (text.isEmpty() || text == "<s>") return null
        val bodies = key.split(' ')
        if (bodies.size !in syllables || bodies.any { it.isEmpty() }) return null
        val forms = ArrayList<String>(bodies.size)
        for (index in bodies.indices) {
            val tone = (tones ushr (3 * index)) and 7
            val mark = when (tone) {
                1 -> ""
                2 -> "ˊ"
                3 -> "ˇ"
                4 -> "ˋ"
                5 -> "˙"
                else -> return null
            }
            forms += bodies[index] + mark
        }
        val qstring = BopomofoOrder.qstring(forms) ?: return null
        return UnigramRow(qstring, text, score.toDouble())
    }
}

private class BinLayout(
    val entries: Int,
    val readingCount: Int,
    val wordCount: Int,
    val entriesAt: Int,
    val readingsAt: Int,
    val wordsAt: Int,
    val stringsAt: Int,
    val strings: Int,
)

private fun layoutOf(mapped: ByteBuffer): BinLayout? {
    if (mapped.capacity() < HEADER) return null
    if (mapped.get(0) != 'F'.code.toByte() || mapped.get(1) != 'S'.code.toByte() ||
        mapped.get(2) != 'L'.code.toByte() || mapped.get(3) != 'X'.code.toByte()
    ) {
        return null
    }
    if (u32(mapped, 4) != 2) return null
    val counts = IntArray(8)
    for (index in 0 until 8) {
        val count = u32(mapped, 8 + 4 * index)
        if (count < 0) return null
        counts[index] = count
    }
    val sizes = intArrayOf(20, 16, 16, 8, 16, 8, 4)
    val start = LongArray(8)
    var at = HEADER.toLong()
    for (index in 0 until 7) {
        start[index] = at
        val bytes = counts[index].toLong() * sizes[index]
        if (bytes < 0) return null
        at += bytes
        if (at > mapped.capacity()) return null
    }
    start[7] = at
    val strings = counts[7]
    if (at + strings != mapped.capacity().toLong()) return null
    return BinLayout(
        entries = counts[0],
        readingCount = counts[1],
        wordCount = counts[4],
        entriesAt = start[0].toInt(),
        readingsAt = start[1].toInt(),
        wordsAt = start[4].toInt(),
        stringsAt = start[7].toInt(),
        strings = strings,
    )
}

private fun recordText(
    view: ByteBuffer,
    stringsAt: Int,
    strings: Int,
    recordAt: Int,
    stringsStart: Int,
): String? {
    if (recordAt < 0 || recordAt + 8 > stringsStart) return null
    val offset = u32(view, recordAt)
    val length = u32(view, recordAt + 4)
    if (offset < 0 || length < 0 || offset.toLong() + length > strings) return null
    if (length == 0) return ""
    val bytes = ByteArray(length)
    view.clear()
    view.position(stringsAt + offset)
    view.get(bytes)
    return decodeUtf8(bytes)
}

private fun u32(buffer: ByteBuffer, at: Int): Int {
    return (buffer.get(at).toInt() and 0xff) or
        ((buffer.get(at + 1).toInt() and 0xff) shl 8) or
        ((buffer.get(at + 2).toInt() and 0xff) shl 16) or
        ((buffer.get(at + 3).toInt() and 0xff) shl 24)
}

private fun decodeUtf8(bytes: ByteArray): String? {
    return try {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        decoder.decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }
}

/** Drops the map when the runtime allows it. A failure leaves it to the collector. */
private fun unmap(buffer: java.nio.MappedByteBuffer) {
    try {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val field = unsafeClass.getDeclaredField("theUnsafe")
        field.isAccessible = true
        val unsafe = field.get(null)
        val method = unsafeClass.getMethod("invokeCleaner", ByteBuffer::class.java)
        method.invoke(unsafe, buffer)
    } catch (_: Throwable) {
    }
}
