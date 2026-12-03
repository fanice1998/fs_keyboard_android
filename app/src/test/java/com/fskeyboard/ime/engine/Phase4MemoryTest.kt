package com.fskeyboard.ime.engine

import android.database.sqlite.SQLiteDatabase
import com.fskeyboard.ime.candidate.PartialLexicon
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.candidate.UnigramRow
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.lexicon.ChiaKeyScanSource
import com.fskeyboard.ime.lexicon.LexiconMerge
import com.fskeyboard.ime.lexicon.LexiconSource
import com.fskeyboard.ime.lexicon.LexiconSourceSpec
import com.fskeyboard.ime.lexicon.LexiconSources
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Phase 4 locks the unigram scan and the 3–4 syllable prefix guard.
 * It does not change either one.
 */
class Phase4MemoryTest {
    @Before
    fun clearProcessState() {
        ChiaKeyRuntime.resetForTest()
    }

    @After
    fun dropProcessState() {
        ChiaKeyRuntime.resetForTest()
    }

    @Test
    fun unigramOpenIsImmutableAndReadOnly() {
        val file = File("/data/chiakey/ChiaKeySource.db")
        val spec = ChiaKeyUnigramScan.unigramOpen(file)
        assertEquals("mode=ro&immutable=1", spec.uri.substringAfter('?'))
        assertEquals("file:${file.absolutePath}?mode=ro&immutable=1", spec.uri)
        assertEquals(file.absolutePath, spec.fallbackPath)
        assertEquals(SQLiteDatabase.OPEN_READONLY, spec.flags)
        assertEquals(0, spec.flags and SQLiteDatabase.CREATE_IF_NECESSARY)
        assertEquals(listOf(1..4), ChiaKeyIndexPlan.ranges())
    }

    @Test
    fun oneProcessSessionIsSharedAndOneScanWins() {
        val root = tempRoot()
        val sessions = Collections.synchronizedList(mutableListOf<ChiaKeySession>())
        val start = CountDownLatch(1)
        val done = CountDownLatch(8)
        val wins = AtomicInteger()
        repeat(8) {
            Thread {
                start.await()
                sessions += ChiaKeyRuntime.session(File(root, "copy-$it"))
                if (ChiaKeyRuntime.claimScan()) wins.incrementAndGet()
                done.countDown()
            }.start()
        }
        start.countDown()
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(8, sessions.size)
        assertTrue(sessions.all { it === sessions[0] })
        assertEquals(1, wins.get())
        assertFalse(ChiaKeyRuntime.claimScan())
    }

    @Test
    fun offerPublishesTheSameLexiconInstance() {
        val lexicon = PartialLexicon.index(listOf(UnigramRow.of("不", listOf("ㄅㄨˋ"), -1.0)))
        var seen: PartialLexicon? = null
        ChiaKeyRuntime.attach { seen = it }
        ChiaKeyRuntime.offer(lexicon, done = true)
        assertSame(lexicon, seen)
        assertTrue(ChiaKeyRuntime.indexDone())
        assertEquals(1, seen?.wordCount)
    }

    @Test
    fun defaultScanMergeDoesNotCopyTheRowSequence() {
        val specs = LexiconSources.bundled(File("chiakey"), 1..4)
        assertEquals(1, specs.size)
        assertEquals(1.0, specs[0].weight, 0.0)
        assertTrue(specs[0].source is ChiaKeyScanSource)

        val row = UnigramRow.of("不", listOf("ㄅㄨˋ"), -1.0)
        val seq = sequenceOf(row)
        val passthrough = LexiconMerge.rows(listOf(LexiconSourceSpec(LexiconSource { seq }, weight = 1.0)))
        assertSame(seq, passthrough)
        assertEquals(listOf(row), passthrough.toList())

        val other = UnigramRow.of("是", listOf("ㄕˋ"), -2.0)
        val copied = LexiconMerge.rows(
            listOf(
                LexiconSourceSpec(LexiconSource { sequenceOf(row) }, 1.0),
                LexiconSourceSpec(LexiconSource { sequenceOf(other) }, 1.0),
            ),
        )
        assertTrue(copied !== seq)
        assertEquals(listOf(row, other), copied.toList())
    }

    @Test
    fun threeAndFourSyllableWordsDoNotExpandPrefixes() {
        val two = UnigramRow.of("你好", listOf("ㄋㄧˇ", "ㄏㄠˇ"), -1.0)
        val three = UnigramRow.of("好開心", listOf("ㄏㄠˇ", "ㄎㄞ", "ㄒㄧㄣ"), -1.0)
        val four = UnigramRow.of("今天好開", listOf("ㄐㄧㄣ", "ㄊㄧㄢ", "ㄏㄠˇ", "ㄎㄞ"), -1.0)

        val twoKeys = bucketKeys(PartialLexicon.index(listOf(two)))
        assertEquals(setOf("ㄋ\u0001ㄏ", "ㄋ\u0001ㄏㄠ", "ㄋㄧ\u0001ㄏ", "ㄋㄧ\u0001ㄏㄠ"), twoKeys)

        // ㄏㄠ×ㄎㄞ×ㄒㄧㄣ would be 2×2×3 prefix keys. Only the full reading is stored.
        val threeKeys = bucketKeys(PartialLexicon.index(listOf(three)))
        assertEquals(setOf("ㄏㄠ\u0001ㄎㄞ\u0001ㄒㄧㄣ"), threeKeys)
        assertFalse(threeKeys.contains("ㄏ\u0001ㄎ\u0001ㄒ"))

        // ㄐㄧㄣ×ㄊㄧㄢ×ㄏㄠ×ㄎㄞ would be 3×2×2×2 prefix keys.
        val fourKeys = bucketKeys(PartialLexicon.index(listOf(four)))
        assertEquals(setOf("ㄐㄧㄣ\u0001ㄊㄧㄢ\u0001ㄏㄠ\u0001ㄎㄞ"), fourKeys)
        assertFalse(fourKeys.contains("ㄐ\u0001ㄊ\u0001ㄏ\u0001ㄎ"))

        val together = bucketKeys(PartialLexicon.index(listOf(two, three, four)))
        assertEquals(6, together.size)

        val short = PartialLexicon.index(listOf(two))
        val shortHit = short.candidates(
            listOf(SyllableReading("ㄋ", ZhuyinTone.NONE), SyllableReading("ㄏ", ZhuyinTone.NONE)),
        )
        assertTrue(shortHit.any { it.text == "你好" && it.engineIndex == -1 })

        val long = PartialLexicon.index(listOf(three, four))
        val prefix = long.candidates(
            listOf(
                SyllableReading("ㄏ", ZhuyinTone.NONE),
                SyllableReading("ㄎ", ZhuyinTone.NONE),
                SyllableReading("ㄒ", ZhuyinTone.NONE),
            ),
        )
        assertTrue(prefix.none { it.text == "好開心" })
        val full = long.candidates(
            listOf(
                SyllableReading("ㄏㄠ", ZhuyinTone.NONE),
                SyllableReading("ㄎㄞ", ZhuyinTone.NONE),
                SyllableReading("ㄒㄧㄣ", ZhuyinTone.NONE),
            ),
        )
        val phrase = full.first { it.text == "好開心" }
        assertEquals(-1, phrase.engineIndex)
        val fourPrefix = long.candidates(
            listOf(
                SyllableReading("ㄐ", ZhuyinTone.NONE),
                SyllableReading("ㄊ", ZhuyinTone.NONE),
                SyllableReading("ㄏ", ZhuyinTone.NONE),
                SyllableReading("ㄎ", ZhuyinTone.NONE),
            ),
        )
        assertTrue(fourPrefix.none { it.text == "今天好開" })
    }

    private fun bucketKeys(lexicon: PartialLexicon): Set<String> {
        val field = PartialLexicon::class.java.getDeclaredField("buckets")
        field.isAccessible = true
        val map = field.get(lexicon) as Map<*, *>
        return map.keys.map { it as String }.toSet()
    }

    private fun tempRoot() = File.createTempFile("chiakey-runtime", "").apply {
        delete()
        mkdirs()
    }
}
