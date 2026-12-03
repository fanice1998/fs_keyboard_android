package com.fskeyboard.ime.lexicon

import com.fskeyboard.ime.candidate.BopomofoOrder
import com.fskeyboard.ime.candidate.CandidatePreference
import com.fskeyboard.ime.candidate.CandidateSource
import com.fskeyboard.ime.candidate.PartialLexicon
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.candidate.UnigramRow
import com.fskeyboard.ime.engine.ChiaKeyFrame
import com.fskeyboard.ime.engine.ChiaKeyUnigramScan
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.selection.ChiaKeySelectionEngine
import com.fskeyboard.ime.selection.SelectionContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ln

/**
 * Multi-source merge, and the default single source of weight 1.
 * Fixtures are a handful of rows. Nothing here opens ChiaKey or ONNX.
 */
class LexiconMergeTest {
    @Test
    fun defaultSingleSourceKeepsPhase1CandidatesAndEngineIndexes() {
        val worse = UnigramRow.of("注", listOf("ㄓㄨˋ"), -2.0)
        val raw = listOf(
            UnigramRow.of("注", listOf("ㄓㄨˋ"), -1.2),
            UnigramRow.of("主", listOf("ㄓㄨˇ"), -1.0),
            UnigramRow.of("中", listOf("ㄓㄨㄥ"), -0.4),
            worse,
            UnigramRow.of("注", listOf("ㄓㄨˋ"), -0.2),
        )
        var started = false
        val source = LexiconSource {
            sequence {
                started = true
                yieldAll(raw)
            }
        }
        val specs = listOf(LexiconSourceSpec(source, weight = 1.0))
        val merged = LexiconMerge.rows(specs)
        assertFalse(started)
        assertEquals(raw, merged.toList())
        assertTrue(started)

        val reading = listOf(SyllableReading("ㄓ", ZhuyinTone.NONE))
        val phase1 = PartialLexicon.index(raw)
        val phase2 = PartialLexicon.index(merged.toList())
        assertEquals(phase1.wordCount, phase2.wordCount)
        assertEquals(phase1.candidates(reading), phase2.candidates(reading))
        val words = phase2.candidates(reading)
        assertEquals(listOf("注", "主", "中"), words.map { it.text })
        assertTrue(words.all { it.engineIndex == -1 && it.source == CandidateSource.SYNTHETIC })

        val frame = ChiaKeyFrame(
            reading = "",
            composing = "",
            committed = "",
            candidatesVisible = true,
            candidates = listOf("乙", "甲", "你"),
        )
        val engine = ChiaKeySelectionEngine(partial = { phase2 })
        val framed = engine.propose(frame, context(emptyList()))
        assertEquals(listOf("乙", "甲", "你"), framed.candidates.map { it.text })
        assertEquals(listOf(0, 1, 2), framed.candidates.map { it.engineIndex })
        assertTrue(framed.candidates.all { it.source == CandidateSource.RIME })

        val proposed = engine.propose(frame, context(reading))
        assertEquals(words, proposed.candidates.filter { !it.literal })
        assertEquals(listOf(-1, -1, -1, -2), proposed.candidates.map { it.engineIndex })
        assertTrue(proposed.candidates.all { it.source == CandidateSource.SYNTHETIC })
    }

    @Test
    fun bundledConfigurationIsOneSourceOfWeightOne() {
        val specs = LexiconSources.bundled(File("chiakey"), 1..4)
        assertEquals(1, specs.size)
        assertEquals(1.0, specs[0].weight, 0.0)
        assertTrue(specs[0].source is ChiaKeyScanSource)
    }

    @Test
    fun twoWeightOneSourcesMatchBuilderDedupAndKeepFirstSeenOrder() {
        val zhu = UnigramRow.of("注", listOf("ㄓㄨˋ"), -1.2)
        val zhuBetter = zhu.copy(probability = -0.5)
        val zhuWorse = zhu.copy(probability = -3.0)
        val zhong = UnigramRow.of("中", listOf("ㄓㄨㄥ"), -0.4)
        val otherZhong = UnigramRow.of("中", listOf("ㄓㄨㄥˋ"), -0.8)
        val asset = listOf(zhu, UnigramRow.of("主", listOf("ㄓㄨˇ"), -1.0))
        val user = listOf(zhuBetter, zhong, zhuWorse, otherZhong)
        val merged = LexiconMerge.rows(
            listOf(
                LexiconSourceSpec(LexiconSource { asset.asSequence() }, 1.0),
                LexiconSourceSpec(LexiconSource { user.asSequence() }, 1.0),
            ),
        ).toList()
        assertEquals(listOf("注", "主", "中", "中"), merged.map { it.text })
        assertEquals(-0.5, merged[0].probability, 0.0)
        assertEquals(-1.0, merged[1].probability, 0.0)
        assertEquals(zhong.qstring, merged[2].qstring)
        assertEquals(otherZhong.qstring, merged[3].qstring)

        val reading = listOf(SyllableReading("ㄓ", ZhuyinTone.NONE))
        val phase1 = PartialLexicon.index(asset + user)
        val phase2 = PartialLexicon.index(merged)
        assertEquals(phase1.candidates(reading), phase2.candidates(reading))
        assertTrue(phase2.candidates(reading).all { it.engineIndex < 0 })
    }

    @Test
    fun aHeavierSourceRaisesTheScoreWithoutMovingTheRow() {
        val zhu = UnigramRow.of("注", listOf("ㄓㄨˋ"), -1.2)
        val zhu3 = UnigramRow.of("主", listOf("ㄓㄨˇ"), -1.0)
        val zhong = UnigramRow.of("中", listOf("ㄓㄨㄥ"), -0.4)
        val merged = LexiconMerge.rows(
            listOf(
                LexiconSourceSpec(LexiconSource { sequenceOf(zhu3, zhu) }, 1.0),
                LexiconSourceSpec(LexiconSource { sequenceOf(zhu, zhong) }, 4.0),
            ),
        ).toList()
        assertEquals(listOf("主", "注", "中"), merged.map { it.text })
        assertEquals(-1.0, merged[0].probability, 0.0)
        assertEquals(-1.2 + ln(4.0), merged[1].probability, 1e-9)
        assertEquals(-0.4 + ln(4.0), merged[2].probability, 1e-9)

        val reading = listOf(SyllableReading("ㄓ", ZhuyinTone.NONE))
        val words = PartialLexicon.index(merged).candidates(reading)
        // 注 is ahead because its weighted score is higher. 中 stays ahead of 主:
        // 中 is the only tone of ㄓㄨㄥ, so its tone prior is zero, while 主 shares
        // ㄓㄨ with the heavier 注 and keeps a lower prior.
        assertEquals(listOf("注", "中", "主"), words.map { it.text })
        assertEquals(listOf(-1, -1, -1), words.map { it.engineIndex })
        assertTrue(words.all { it.source == CandidateSource.SYNTHETIC })
    }

    @Test
    fun anEqualWeightedScoreKeepsTheEarlierRow() {
        val first = UnigramRow.of("主", listOf("ㄓㄨˇ"), -1.0)
        val second = first.copy(probability = -1.0 - ln(4.0))
        val merged = LexiconMerge.rows(
            listOf(
                LexiconSourceSpec(LexiconSource { sequenceOf(first) }, 1.0),
                LexiconSourceSpec(LexiconSource { sequenceOf(second) }, 4.0),
            ),
        ).toList()
        assertEquals(1, merged.size)
        assertEquals(first.probability, merged[0].probability, 1e-9)
    }

    @Test
    fun aLaterSourceIsAppliedBeforeTheFirstMergedRowIsRead() {
        val row = UnigramRow.of("主", listOf("ㄓㄨˇ"), -1.0)
        val merged = LexiconMerge.rows(
            listOf(
                LexiconSourceSpec(LexiconSource { sequenceOf(row) }, 1.0),
                LexiconSourceSpec(LexiconSource { sequenceOf(row.copy(probability = -0.25)) }, 1.0),
            ),
        )
        assertEquals(-0.25, merged.first().probability, 0.0)
    }

    @Test
    fun multiSourceDropsEmptyTextAndNonFiniteScores() {
        val kept = UnigramRow.of("主", listOf("ㄓㄨˇ"), -1.0)
        val rows = LexiconMerge.rows(
            listOf(
                LexiconSourceSpec(
                    LexiconSource {
                        sequenceOf(kept.copy(text = ""), kept.copy(probability = Double.NaN))
                    },
                    1.0,
                ),
                LexiconSourceSpec(LexiconSource { sequenceOf(kept) }, 1.0),
            ),
        ).toList()
        assertEquals(listOf(kept), rows)
    }

    @Test
    fun emptySourcesYieldNothing() {
        assertTrue(LexiconMerge.rows(emptyList()).toList().isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun aNonPositiveWeightIsRejected() {
        LexiconMerge.rows(listOf(LexiconSourceSpec(LexiconSource { emptySequence() }, 0.0)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun aNaNWeightIsRejected() {
        LexiconMerge.rows(listOf(LexiconSourceSpec(LexiconSource { emptySequence() }, Double.NaN)))
    }

    @Test
    fun externalTsvStreamsFsLexiconRowsAndSkipsBadLines() {
        val file = tempFile("words.tsv")
        file.writeText(
            """
            fslexicon 1
            ㄓㄨˋ	注	-1.2	builtin
            broken
            ㄓㄨˇ	主	not-a-number	user
            ㄓㄨˋ ㄧㄣ	注音	-0.2	user
            ㄓㄨˋㄧㄣ	注音	-0.4	builtin

            """.trimIndent() + "\n",
            Charsets.UTF_8,
        )
        val rows = TsvLexiconSource(file).load().toList()
        val joined = UnigramRow.of("注音", listOf("ㄓㄨˋ", "ㄧㄣ"), -0.4)
        assertEquals(
            listOf(
                UnigramRow.of("注", listOf("ㄓㄨˋ"), -1.2),
                UnigramRow.of("注音", listOf("ㄓㄨˋ", "ㄧㄣ"), -0.2),
                joined,
            ),
            rows,
        )
        assertEquals(rows[1].qstring, rows[2].qstring)

        val wrong = tempFile("wrong.tsv")
        wrong.writeText("fslexicon 2\nㄓㄨˋ\t注\t-1.2\tbuiltin\n", Charsets.UTF_8)
        assertTrue(TsvLexiconSource(wrong).load().toList().isEmpty())
        assertTrue(TsvLexiconSource(File(file.parentFile, "missing.tsv")).load().toList().isEmpty())
    }

    @Test
    fun joinedBopomofoRoundTripsThroughTheQstring() {
        val readings = listOf(
            listOf("ㄓㄨˋ"),
            listOf("ㄓㄨˇ"),
            listOf("ㄓㄨㄥ"),
            listOf("ㄋㄧˇ", "ㄏㄠˇ"),
            listOf("ㄓㄨㄥ", "ㄍㄨㄛ"),
            listOf("ㄇㄚ˙"),
        )
        for (syllables in readings) {
            val qstring = BopomofoOrder.qstring(syllables)
            val reading = ChiaKeyLexiconConverter.readingOf(checkNotNull(qstring))
            assertEquals(syllables, BopomofoOrder.syllables(checkNotNull(reading)))
            assertEquals(syllables, BopomofoOrder.syllables(syllables.joinToString(" ")))
        }
        assertEquals(null, BopomofoOrder.syllables(""))
        assertEquals(null, BopomofoOrder.syllables("ˋㄓ"))
        assertEquals(null, BopomofoOrder.syllables("abc"))
    }

    @Test
    fun assetBinIsMappedAndShardedBySyllableCount() {
        val zhu = binEntry("注", "ㄓㄨ", tone = 4, score = -1.25f)
        val hello = binEntry("你好", "ㄋㄧ ㄏㄠ", tone = 3 or (3 shl 3), score = -0.5f)
        val wildcard = binEntry("注", "ㄓㄨ", tone = 0, score = -0.1f)
        val file = tempFile("lexicon.bin")
        file.writeBytes(fslx(zhu, hello, wildcard))
        val expectedZhu = UnigramRow.of("注", listOf("ㄓㄨˋ"), zhu.score.toDouble())
        val expectedHello = UnigramRow.of("你好", listOf("ㄋㄧˇ", "ㄏㄠˇ"), hello.score.toDouble())

        assertEquals(listOf(expectedZhu, expectedHello), LexiconBinSource(file, 1..4).load().toList())
        assertEquals(listOf(expectedZhu), LexiconBinSource(file, 1..1).load().toList())
        assertEquals(listOf(expectedHello), LexiconBinSource(file, 2..2).load().toList())
        assertTrue(LexiconBinSource(file, 3..4).load().toList().isEmpty())

        val truncated = tempFile("truncated.bin")
        truncated.writeBytes(byteArrayOf('F'.code.toByte(), 'S'.code.toByte()))
        assertTrue(LexiconBinSource(truncated, 1..4).load().toList().isEmpty())
        val other = fslx(zhu)
        other[4] = 1
        val wrongVersion = tempFile("version.bin")
        wrongVersion.writeBytes(other)
        assertTrue(LexiconBinSource(wrongVersion, 1..4).load().toList().isEmpty())
        assertTrue(LexiconBinSource(File(file.parentFile, "absent.bin"), 1..4).load().toList().isEmpty())
    }

    @Test
    fun aMissingDatabaseStreamsNothingAndAnUnknownTableIsRejected() {
        val root = File(tempFile("root-marker").parentFile, "chiakey-missing")
        assertTrue(ChiaKeyUnigramScan.rows(root, 1..4).toList().isEmpty())
        assertTrue(
            ChiaKeyUnigramScan.tableRows(File(root, "no.db"), "unigrams", 1..1).toList().isEmpty(),
        )
        var rejected = false
        try {
            ChiaKeyUnigramScan.tableRows(File(root, "no.db"), "words", 1..4)
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    private fun context(reading: List<SyllableReading>): SelectionContext {
        return SelectionContext(
            reading = reading,
            recentText = "",
            userPreference = CandidatePreference(),
            continuations = null,
            rankLocked = false,
        )
    }

    private fun tempFile(name: String): File {
        val dir = File.createTempFile("lexicon-merge", "").apply {
            delete()
            check(mkdir())
        }
        dir.deleteOnExit()
        return File(dir, name)
    }
}

private class BinEntry(val text: String, val key: String, val tones: Int, val score: Float)

private fun binEntry(text: String, key: String, tone: Int, score: Float): BinEntry {
    return BinEntry(text, key, tone, score)
}

/** A tiny FSLX version-2 file with unigram entries and no bigrams. */
private fun fslx(vararg entries: BinEntry): ByteArray {
    val words = entries.map { it.text }.distinct()
    val readings = entries.map { it.key }.distinct()
    val strings = ByteArrayOutputStream()
    fun intern(text: String): Pair<Int, Int> {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val offset = strings.size()
        strings.write(bytes)
        return offset to bytes.size
    }
    val wordSpans = words.map { intern(it) }
    val readingSpans = readings.map { intern(it) }
    val stringBytes = strings.toByteArray()
    val counts = intArrayOf(entries.size, readings.size, 0, 0, words.size, 0, 0, stringBytes.size)
    val sizes = intArrayOf(20, 16, 16, 8, 16, 8, 4)
    var tableBytes = 0
    for (index in 0 until 7) tableBytes += counts[index] * sizes[index]
    val total = 48 + tableBytes + stringBytes.size
    val buffer = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
    buffer.put("FSLX".toByteArray(Charsets.US_ASCII))
    buffer.putInt(2)
    for (count in counts) buffer.putInt(count)
    buffer.putInt(0)
    buffer.putInt(0)
    val wordIndex = words.withIndex().associate { it.value to it.index }
    val readingIndex = readings.withIndex().associate { it.value to it.index }
    for (entry in entries) {
        buffer.putInt(wordIndex.getValue(entry.text))
        buffer.putInt(readingIndex.getValue(entry.key))
        buffer.putInt(entry.tones)
        buffer.putFloat(entry.score)
        buffer.putInt(0)
    }
    for ((offset, length) in readingSpans) {
        buffer.putInt(offset)
        buffer.putInt(length)
        buffer.putInt(0)
        buffer.putInt(0)
    }
    for ((offset, length) in wordSpans) {
        buffer.putInt(offset)
        buffer.putInt(length)
        buffer.putInt(0)
        buffer.putInt(0)
    }
    buffer.put(stringBytes)
    check(buffer.position() == total)
    return buffer.array()
}
