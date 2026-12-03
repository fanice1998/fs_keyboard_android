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
        if (!file.isFile) return@sequence
        try {
            FileChannel.open(file.toPath(), StandardOpenOption.READ).use { channel ->
                val size = channel.size()
                if (size < HEADER || size > Int.MAX_VALUE.toLong()) return@use
                val mapped = channel.map(FileChannel.MapMode.READ_ONLY, 0, size)
                try {
                    yieldEntries(mapped, syllables)
                } finally {
                    unmap(mapped)
                }
            }
        } catch (_: Exception) {
            // A broken file contributes no rows. The other sources still merge.
        }
    }
}

private const val HEADER = 48

private inline fun SequenceScope<UnigramRow>.yieldEntries(mapped: ByteBuffer, syllables: IntRange) {
    if (mapped.capacity() < HEADER) return
    if (mapped.get(0) != 'F'.code.toByte() || mapped.get(1) != 'S'.code.toByte() ||
        mapped.get(2) != 'L'.code.toByte() || mapped.get(3) != 'X'.code.toByte()
    ) {
        return
    }
    if (u32(mapped, 4) != 2) return
    val counts = IntArray(8)
    for (index in 0 until 8) {
        val count = u32(mapped, 8 + 4 * index)
        if (count < 0) return
        counts[index] = count
    }
    val sizes = intArrayOf(20, 16, 16, 8, 16, 8, 4)
    val start = LongArray(8)
    var at = HEADER.toLong()
    for (index in 0 until 7) {
        start[index] = at
        val bytes = counts[index].toLong() * sizes[index]
        if (bytes < 0) return
        at += bytes
        if (at > mapped.capacity()) return
    }
    start[7] = at
    val strings = counts[7]
    if (at + strings != mapped.capacity().toLong()) return
    val entries = counts[0]
    val readingCount = counts[1]
    val wordCount = counts[4]
    val entriesAt = start[0].toInt()
    val readingsAt = start[1].toInt()
    val wordsAt = start[4].toInt()
    val stringsAt = start[7].toInt()
    val view = mapped.duplicate()
    for (id in 0 until entries) {
        val entryAt = entriesAt + id * 20
        if (entryAt < 0 || entryAt + 20 > stringsAt) return
        val word = u32(mapped, entryAt)
        val reading = u32(mapped, entryAt + 4)
        val tones = u32(mapped, entryAt + 8)
        val score = Float.fromBits(u32(mapped, entryAt + 12))
        if (word < 0 || reading < 0 || word >= wordCount || reading >= readingCount) continue
        if (!score.isFinite()) continue
        val key = recordText(view, stringsAt, strings, readingsAt + reading * 16, stringsAt) ?: continue
        val text = recordText(view, stringsAt, strings, wordsAt + word * 16, stringsAt) ?: continue
        if (text.isEmpty() || text == "<s>") continue
        val bodies = key.split(' ')
        if (bodies.size !in syllables || bodies.any { it.isEmpty() }) continue
        val forms = ArrayList<String>(bodies.size)
        var tonesOk = true
        for (index in bodies.indices) {
            val tone = (tones ushr (3 * index)) and 7
            val mark = when (tone) {
                1 -> ""
                2 -> "ˊ"
                3 -> "ˇ"
                4 -> "ˋ"
                5 -> "˙"
                else -> {
                    tonesOk = false
                    break
                }
            }
            forms += bodies[index] + mark
        }
        if (!tonesOk) continue
        val qstring = BopomofoOrder.qstring(forms) ?: continue
        yield(UnigramRow(qstring, text, score.toDouble()))
    }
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
