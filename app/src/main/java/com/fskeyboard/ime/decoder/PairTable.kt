package com.fskeyboard.ime.decoder

import java.nio.ByteBuffer
import kotlin.math.pow

/**
 * P(word | word before it) for the pairs that were seen.
 *
 * The section starts with an int per word (and one more): where its row begins. A row holds the words
 * seen after that word, by rising id, in blocks of [BLOCK] pairs. A pair is the distance to the id before
 * it (7 bits per byte, low bits first) and one byte of [chance]. Ids follow frequency, so most distances
 * are one byte. A row starts with its number of pairs (int) and, per block, the first id and
 * where the block begins, counted from the row (two ints). So a lookup skips to its block.
 *
 * A word from [rows] on is not in the pack and has no row.
 *
 * It keeps a buffer for the block it reads, so one instance belongs to one thread.
 */
internal class PairTable(section: ByteBuffer, private val rows: Int) {
    private val data = section.duplicate().order(section.order())
    private val block = ByteArray(BLOCK * MAX_PAIR_BYTES)

    /**
     * Looks up [wanted] (rising ids, [count] of them, repeats allowed) in the row of [left]. For the
     * ones it has, the index in [wanted] goes to [hits] and the chance code to [codes]. Returns how many.
     */
    fun find(left: Int, wanted: IntArray, count: Int, hits: IntArray, codes: ByteArray): Int {
        if (left < 0 || left >= rows || count == 0) return 0
        val row = data.getInt(left * 4)
        val rowEnd = data.getInt(left * 4 + 4)
        if (row == rowEnd) return 0
        val pairs = data.getInt(row)
        val blocks = (pairs + BLOCK - 1) / BLOCK
        var found = 0
        var at = 0
        var index = blockOf(row, 0, blocks, wanted[0])
        if (index < 0) {
            // Ids before the first pair.
            index = 0
            while (at < count && wanted[at] < firstId(row, 0)) at++
        }
        while (at < count) {
            val next = if (index + 1 < blocks) firstId(row, index + 1) else Int.MAX_VALUE
            if (wanted[at] >= next) {
                index = blockOf(row, index + 1, blocks, wanted[at])
                continue
            }
            // At least one wanted id falls into this block.
            val start = row + blockStart(row, index)
            val end = if (index + 1 < blocks) row + blockStart(row, index + 1) else rowEnd
            data.position(start)
            data.get(block, 0, end - start)
            var id = firstId(row, index)
            var byte = 0
            val bytes = end - start
            while (true) {
                val code = block[byte++]
                while (at < count && wanted[at] < id) at++
                while (at < count && wanted[at] == id) {
                    hits[found] = at++
                    codes[found++] = code
                }
                if (byte == bytes || at == count) break
                var shift = 0
                var part: Int
                do {
                    part = block[byte++].toInt()
                    id += (part and 0x7F) shl shift
                    shift += 7
                } while (part < 0)
            }
            while (at < count && wanted[at] < next) at++
            index++
            if (index == blocks) break
        }
        return found
    }

    /** Calls [seen] with the words seen after [left] and their chance codes, by rising id: the [most] common words of the lexicon among them. */
    fun forCommonAfter(left: Int, most: Int, seen: (word: Int, code: Byte) -> Unit) {
        if (left < 0 || left >= rows) return
        val row = data.getInt(left * 4)
        val rowEnd = data.getInt(left * 4 + 4)
        if (row == rowEnd) return
        val blocks = (data.getInt(row) + BLOCK - 1) / BLOCK
        var room = most
        for (index in 0 until blocks) {
            val end = if (index + 1 < blocks) row + blockStart(row, index + 1) else rowEnd
            var at = row + blockStart(row, index)
            var id = firstId(row, index)
            while (true) {
                if (room-- == 0) return
                seen(id, data.get(at++))
                if (at >= end) break
                var shift = 0
                var part: Int
                do {
                    part = data.get(at++).toInt()
                    id += (part and 0x7F) shl shift
                    shift += 7
                } while (part < 0)
            }
        }
    }

    /** The last block from [low] on that starts at or before [id]; [low] - 1 when there is none. */
    private fun blockOf(row: Int, low: Int, blocks: Int, id: Int): Int {
        var from = low
        var until = blocks
        while (from < until) {
            val middle = (from + until) ushr 1
            if (firstId(row, middle) <= id) from = middle + 1 else until = middle
        }
        return from - 1
    }

    private fun firstId(row: Int, block: Int): Int = data.getInt(row + 4 + 8 * block)

    private fun blockStart(row: Int, block: Int): Int = data.getInt(row + 8 + 8 * block)

    companion object {
        const val BLOCK = 64

        /** Four bytes of distance and the chance. */
        const val MAX_PAIR_BYTES = 5

        private val chances = FloatArray(256) { 10.0.pow(-8.0 * it / 255).toFloat() }

        /** P(right | left) of a stored code. */
        fun chance(code: Byte): Float = chances[code.toInt() and 0xFF]
    }
}
