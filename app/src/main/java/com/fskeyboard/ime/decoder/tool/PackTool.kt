package com.fskeyboard.ime.decoder.tool

import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Compiles a folder of text tables into a word pack: `PackToolKt <folder> <pack>`.
 *
 * UTF-8, gzip, tabs between columns:
 * - `words.tsv.gz`: word, reading (a space between syllables), P(reading | word), flags (`r` rare, `s` supplement)
 * - `unigrams.tsv.gz`: word, P(word). The row number, from 0, names the word in the next file.
 * - `bigrams.tsv.gz`: left word, right word, code. P(right | left) = 10^(−8 code / 255).
 */
fun main(args: Array<String>) {
    require(args.size == 2) { "usage: PackToolKt <folder with the tables> <pack to write>" }
    val folder = File(args[0])
    val rows = tableRows(folder.resolve("words.tsv.gz")) { it.map(::readingRow).toList() }
    val words = ArrayList<String>()
    val chances = ArrayList<Double>()
    tableRows(folder.resolve("unigrams.tsv.gz")) { lines ->
        for (line in lines) {
            val (word, chance) = line.split('\t')
            words += word
            chances += chance.toDouble()
        }
    }
    val pairs = unzipped(folder.resolve("bigrams.tsv.gz")).use(::readPairs)
    val pack = PackWriter(rows, WordCounts(words, chances.toDoubleArray(), pairs)).write()
    File(args[1]).writeBytes(pack)
    println("${rows.size} readings, ${words.size} words, ${pairs.size} pairs -> ${pack.size} bytes")
}

internal fun readingRow(line: String): ReadingRow {
    val (word, reading, chance, flags) = line.split('\t')
    return ReadingRow(word, reading, chance.toDouble(), rare = 'r' in flags, supplement = 's' in flags)
}

/** Millions of rows, so the numbers are read without making strings. */
internal fun readPairs(input: InputStream): LongArray {
    var pairs = LongArray(1 shl 20)
    var count = 0
    val columns = IntArray(3)
    var column = 0
    val buffer = ByteArray(1 shl 16)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        for (index in 0 until read) {
            when (val byte = buffer[index].toInt().toChar()) {
                '\t' -> require(++column < 3) { "row ${count + 1} has too many columns" }
                '\n' -> {
                    require(column == 2) { "row ${count + 1} has ${column + 1} columns" }
                    if (count == pairs.size) pairs = pairs.copyOf(count * 2)
                    pairs[count++] = WordCounts.pair(columns[0], columns[1], columns[2])
                    columns.fill(0)
                    column = 0
                }
                else -> {
                    require(byte in '0'..'9') { "row ${count + 1} has '$byte'" }
                    columns[column] = columns[column] * 10 + (byte - '0')
                }
            }
        }
    }
    require(column == 0) { "the last row is cut off" }
    return pairs.copyOf(count)
}

private fun unzipped(file: File): InputStream = GZIPInputStream(file.inputStream().buffered(1 shl 16), 1 shl 16)

private fun <T> tableRows(file: File, block: (Sequence<String>) -> T): T =
    unzipped(file).bufferedReader().useLines { lines -> block(lines.filter { it.isNotEmpty() }) }
