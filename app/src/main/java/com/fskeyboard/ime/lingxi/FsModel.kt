package com.fskeyboard.ime.lingxi

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * 飛雪（fs_model）：我們自己的選字模型，個人版組包用。
 * 由靈犀包加上 BopoMola v1.0.0 的通語二元模型（bigram.sjlm）和補詞合成。
 * BopoMola 的資料是 CC BY-SA 4.0，只在個人組包時從 BopoMola 原處下載後在建置輸出合成，
 * 不進 git、不上傳 release（tools/fetch-bopomola.sh，docs/fs-model.md）。
 * 標籤「萌典補詞」的列是 CC BY-ND 3.0 TW，不能改作，一律排除。
 */

/** Default share of BopoMola in the mixed language model. Measured on data/eval/bopomola. */
internal const val BOPOMOLA_LM_WEIGHT = 0.5

/** Source tags that never enter the lexicon. 萌典補詞 is CC BY-ND; colloq rows are picked from the same dictionary. */
internal val BOPOMOLA_EXCLUDED_TAGS = setOf("萌典補詞", "colloq")

/** The supplement files read from BopoMola's data/lexicon, in this order. */
internal val BOPOMOLA_LEXICON_FILES = listOf("overlay-add.tsv", "sandhi-add.tsv", "names-add.tsv")

/** BopoMola `SJLM0001`: absolute-discounting bigram counts (BopoMola docs/spec/models.md §3.1). */
internal class SjlmModel(
    /** Id 0 is `<s>`, 1 is `</s>`, the rest sorted by UTF-8 bytes. */
    val vocab: List<String>,
    val unigram: LongArray,
    val total: Long,
    val discount: Double,
    val ctxId: IntArray,
    val ctxTotal: LongArray,
    val ctxOff: IntArray,
    val nextId: IntArray,
    val count: IntArray,
)

internal fun readSjlm(bytes: ByteArray): SjlmModel {
    val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val magic = ByteArray(8)
    buffer.get(magic)
    require(String(magic, Charsets.ISO_8859_1) == "SJLM0001") { "sjlm magic" }
    val v = buffer.int
    require(v >= 2) { "sjlm vocabulary" }
    val total = buffer.long
    buffer.long // eos_total: </s> is not used here.
    val discount = buffer.double
    require(total > 0 && discount.isFinite() && discount >= 0.0) { "sjlm header" }
    val vocab = ArrayList<String>(v)
    repeat(v) {
        val length = buffer.short.toInt() and 0xFFFF
        val word = ByteArray(length)
        buffer.get(word)
        vocab += String(word, Charsets.UTF_8)
    }
    require(vocab[0] == "<s>" && vocab[1] == "</s>") { "sjlm sentence marks" }
    val unigram = LongArray(v) { buffer.long }
    val c = buffer.int
    require(c >= 0) { "sjlm contexts" }
    val ctxId = IntArray(c) { buffer.int }
    val ctxTotal = LongArray(c) { buffer.long }
    val ctxOff = IntArray(c + 1) { buffer.int }
    val e = buffer.int
    require(e >= 0 && ctxOff[c] == e) { "sjlm entries" }
    val nextId = IntArray(e) { buffer.int }
    val count = IntArray(e) { buffer.int }
    require(!buffer.hasRemaining()) { "sjlm trailing bytes" }
    for (index in 0 until c) {
        require(ctxId[index] in 0 until v && ctxTotal[index] > 0) { "sjlm context row" }
        require(index == 0 || ctxId[index - 1] < ctxId[index]) { "sjlm context order" }
        require(ctxOff[index] <= ctxOff[index + 1]) { "sjlm context offsets" }
        for (slot in ctxOff[index] until ctxOff[index + 1]) {
            require(nextId[slot] in 0 until v) { "sjlm next id" }
            require(slot == ctxOff[index] || nextId[slot - 1] < nextId[slot]) { "sjlm next order" }
        }
    }
    return SjlmModel(vocab, unigram, total, discount, ctxId, ctxTotal, ctxOff, nextId, count)
}

private val Q_DECODE = DoubleArray(256) { 10.0.pow(-it / 255.0 * 8.0) }

private fun quantize(probability: Double): Byte {
    if (!(probability > 0.0)) return 255.toByte()
    val level = (-log10(probability) * 255.0 / 8.0).roundToInt().coerceIn(0, 255)
    return level.toByte()
}

private fun compareUtf8(left: ByteArray, right: ByteArray): Int {
    val shared = minOf(left.size, right.size)
    for (index in 0 until shared) {
        val diff = (left[index].toInt() and 0xFF) - (right[index].toInt() and 0xFF)
        if (diff != 0) return diff
    }
    return left.size - right.size
}

/**
 * Mixes the 靈犀 language model with BopoMola's: the vocabularies are joined, and every
 * probability is `weight * BopoMola + (1 - weight) * 靈犀`. BopoMola's bigram is the
 * discounted `(count - D) / total` of each kept pair; `</s>` is dropped. A pair only one
 * side has keeps that side's share, and the scorer's unigram term covers the rest.
 */
internal fun mixLanguageModels(ours: LmColumns, bopo: SjlmModel, weight: Double = BOPOMOLA_LM_WEIGHT): LmColumns {
    require(weight in 0.0..1.0) { "weight" }
    // Join the two vocabularies in UTF-8 byte order. `</s>` (id 1) is left out.
    val oursBytes = ours.words.map { it.toByteArray(Charsets.UTF_8) }
    val bopoAll = Array(bopo.vocab.size) { bopo.vocab[it].toByteArray(Charsets.UTF_8) }
    val bopoIds = (0 until bopo.vocab.size).filter { it != 1 }.sortedWith { a, b -> compareUtf8(bopoAll[a], bopoAll[b]) }
    for (index in 1 until bopoIds.size) {
        require(compareUtf8(bopoAll[bopoIds[index - 1]], bopoAll[bopoIds[index]]) < 0) { "sjlm duplicate word" }
    }
    val bopoBytes = bopoIds.map { bopoAll[it] }
    val words = ArrayList<String>(ours.words.size + bopoIds.size)
    val oursMap = IntArray(ours.words.size)
    val bopoMap = IntArray(bopo.vocab.size) { -1 }
    var i = 0
    var j = 0
    while (i < oursBytes.size || j < bopoBytes.size) {
        val cmp = when {
            i >= oursBytes.size -> 1
            j >= bopoBytes.size -> -1
            else -> compareUtf8(oursBytes[i], bopoBytes[j])
        }
        val id = words.size
        if (cmp <= 0) {
            words += ours.words[i]
            oursMap[i++] = id
        }
        if (cmp >= 0) {
            if (cmp > 0) words += bopo.vocab[bopoIds[j]]
            bopoMap[bopoIds[j++]] = id
        }
    }
    val n = words.size
    val uni = DoubleArray(n)
    for (index in ours.uni.indices) uni[oursMap[index]] += (1.0 - weight) * ours.uni[index]
    for (id in bopo.vocab.indices) {
        val at = bopoMap[id]
        if (at >= 0) uni[at] += weight * bopo.unigram[id].toDouble() / bopo.total.toDouble()
    }
    var sum = 0.0
    for (index in 0 until n) {
        if (uni[index] < 1e-12) uni[index] = 1e-12
        sum += uni[index]
    }
    val uniOut = FloatArray(n) { (uni[it] / sum).toFloat() }

    // BopoMola's ids from 2 on are in UTF-8 order, so both id maps keep each row's right
    // words ascending and one linear merge per left word joins them.
    val bopoLeft = IntArray(n) { -1 }
    for (index in bopo.ctxId.indices) {
        val at = bopoMap[bopo.ctxId[index]]
        if (at >= 0) bopoLeft[at] = index
    }
    val oursLeft = IntArray(n) { -1 }
    for (index in ours.words.indices) oursLeft[oursMap[index]] = index
    val leftStart = IntArray(n + 1)
    var capacity = ours.q.size + bopo.nextId.size
    var right = IntArray(capacity)
    var q = ByteArray(capacity)
    var size = 0
    fun push(id: Int, probability: Double) {
        if (size == capacity) {
            capacity *= 2
            right = right.copyOf(capacity)
            q = q.copyOf(capacity)
        }
        right[size] = id
        q[size] = quantize(probability)
        size++
    }
    for (left in 0 until n) {
        leftStart[left] = size
        val o = oursLeft[left]
        val b = bopoLeft[left]
        var oSlot = if (o >= 0) ours.leftStart[o] else 0
        val oEnd = if (o >= 0) ours.leftStart[o + 1] else 0
        var bSlot = if (b >= 0) bopo.ctxOff[b] else 0
        val bEnd = if (b >= 0) bopo.ctxOff[b + 1] else 0
        val total = if (b >= 0) bopo.ctxTotal[b].toDouble() else 1.0
        var last = -1
        while (oSlot < oEnd || bSlot < bEnd) {
            // Skip </s> and pairs the discount emptied.
            if (bSlot < bEnd && (bopo.nextId[bSlot] <= 1 || bopo.count[bSlot] - bopo.discount <= 0.0)) {
                bSlot++
                continue
            }
            val oRight = if (oSlot < oEnd) oursMap[ours.right[oSlot]] else Int.MAX_VALUE
            val bRight = if (bSlot < bEnd) bopoMap[bopo.nextId[bSlot]] else Int.MAX_VALUE
            var probability = 0.0
            val id = minOf(oRight, bRight)
            require(id > last) { "lingxi mixed bigram order" }
            last = id
            if (oRight == id) {
                probability += (1.0 - weight) * Q_DECODE[ours.q[oSlot].toInt() and 0xFF]
                oSlot++
            }
            if (bRight == id) {
                probability += weight * (bopo.count[bSlot] - bopo.discount) / total
                bSlot++
            }
            push(id, probability)
        }
    }
    leftStart[n] = size
    return LmColumns(words, uniOut, leftStart, right.copyOf(size), q.copyOf(size))
}

internal class BopomolaMerge(
    val bytes: ByteArray,
    /** Flag bit of the added supplement rows. A later ChiaKey merge must reuse it. */
    val supplementMask: Int,
    val added: Int,
    val primary: Int,
    val excluded: Int,
)

/**
 * Adds BopoMola's supplement rows to the 靈犀 lexicon. A row whose surface the mixed
 * language model counts enters the beam like any lexicon word (prior 1, or 0.2 when the
 * surface already has another reading). Any other row is a rare supplement with BopoMola's
 * own score as its prior. Rows already in the lexicon and excluded tags are skipped.
 */
internal fun mergeBopomolaRows(
    lexiconBytes: ByteArray,
    lmWords: Set<String>,
    tsvLines: Sequence<String>,
): BopomolaMerge {
    val copied = decodeLexicon(lexiconBytes).copyRows()
    val syllables = copied.syllables
    val rows = copied.rows
    val mask = chooseSupplementMask(rows)
    val syllableIndex = HashMap<String, Int>(syllables.size * 2)
    syllables.forEachIndexed { index, syllable -> syllableIndex[syllable] = index }
    val keys = HashSet<String>(rows.size * 2)
    val surfaces = HashSet<String>(rows.size * 2)
    for (row in rows) {
        keys += rowKey(row.surface, row.reading)
        surfaces += row.surface
    }
    var added = 0
    var primary = 0
    var excluded = 0
    for (line in tsvLines) {
        if (line.isEmpty() || line.startsWith("#")) continue
        val fields = line.split('\t')
        if (fields.size < 4) continue
        if (fields[3] in BOPOMOLA_EXCLUDED_TAGS) {
            excluded++
            continue
        }
        val surface = fields[1]
        val score = fields[2].toDoubleOrNull() ?: continue
        if (surface.isEmpty() || !score.isFinite()) continue
        // BopoMola writes the neutral tone first (˙ㄗ); 靈犀 writes it last (ㄗ˙).
        val forms = fields[0].split('-').map { if (it.startsWith("˙")) it.substring(1) + "˙" else it }
        if (forms.size !in 1..8 || forms.any { it.isEmpty() }) continue
        if (forms.size != surface.codePointCount(0, surface.length)) continue
        val reading = IntArray(forms.size) { index ->
            syllableIndex[forms[index]] ?: run {
                val id = syllables.size
                require(id <= 0xFFFF) { "lingxi syllable id overflow" }
                syllables += forms[index]
                syllableIndex[forms[index]] = id
                id
            }
        }
        if (!keys.add(rowKey(surface, reading))) continue
        if (surface in lmWords) {
            rows += LexiconRow(reading, surface, if (surface in surfaces) 0.2f else 1f, 0)
            primary++
        } else {
            val prior = 10.0.pow(score).toFloat().coerceIn(1e-6f, 1f)
            rows += LexiconRow(reading, surface, prior, mask or 2)
        }
        surfaces += surface
        added++
    }
    return BopomolaMerge(encodeLexicon(syllables, rows), mask, added, primary, excluded)
}

private fun rowKey(surface: String, reading: IntArray): String {
    val out = StringBuilder(surface.length + reading.size + 1)
    out.append(surface).append('\u0000')
    for (id in reading) out.append((id and 0xFFFF).toChar())
    return out.toString()
}

/**
 * Build step for 飛雪: `lexicon.bin lm.bin bigram.sjlm bopomolaLexiconDir lexiconOut lmOut markerOut`.
 * markerOut gets the supplement flag bit, as `lexicon.merged` does for the ChiaKey merge.
 * Writes every output through a partial file, so a failed run leaves no half file.
 */
fun main(args: Array<String>) = buildFsModel(args.toList())

internal fun buildFsModel(args: List<String>) {
    require(args.size == 7) {
        "usage: FsModel lexicon.bin lm.bin bigram.sjlm lexiconDir lexiconOut lmOut markerOut"
    }
    val mixed = mixLanguageModels(
        decodeLmColumns(File(args[1]).readBytes()),
        readSjlm(File(args[2]).readBytes()),
    )
    val lmBytes = encodeLm(mixed)
    val dir = File(args[3])
    val lines = BOPOMOLA_LEXICON_FILES.asSequence().flatMap { name ->
        val file = File(dir, name)
        require(file.isFile) { "missing $file" }
        file.readLines(Charsets.UTF_8).asSequence()
    }
    val merged = mergeBopomolaRows(File(args[0]).readBytes(), mixed.words.toHashSet(), lines)
    writeAtomically(File(args[4]), merged.bytes)
    writeAtomically(File(args[5]), lmBytes)
    writeAtomically(File(args[6]), "${merged.supplementMask}\n".toByteArray(Charsets.UTF_8))
    println(
        "fs_model words=${mixed.words.size} bigrams=${mixed.q.size} lm=${lmBytes.size} " +
            "added=${merged.added} primary=${merged.primary} excluded=${merged.excluded} " +
            "mask=${merged.supplementMask} lexicon=${merged.bytes.size}",
    )
}

private fun writeAtomically(dest: File, bytes: ByteArray) {
    dest.parentFile?.mkdirs()
    val partial = File(dest.parentFile, "${dest.name}.partial")
    partial.writeBytes(bytes)
    if (!partial.renameTo(dest)) {
        partial.copyTo(dest, overwrite = true)
        partial.delete()
    }
}
