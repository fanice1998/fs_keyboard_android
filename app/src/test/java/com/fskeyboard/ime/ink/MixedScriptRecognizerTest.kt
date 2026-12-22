package com.fskeyboard.ime.ink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MixedScriptRecognizerTest {

    private class Fake(
        override val language: InkLanguage,
        private val answer: Result<List<String>>,
    ) : InkRecognizer {
        var closed = false
        override fun recognize(request: InkRequest, callback: (Result<List<String>>) -> Unit) = callback(answer)
        override fun close() {
            closed = true
        }
    }

    private val request = InkRequest(emptyList(), "", 100f, 100f)

    @Test
    fun mergeOrderIsChineseFirstEnglishFirstThenTheRest() {
        assertEquals(
            listOf("你", "ni", "妳", "尼", "Ni"),
            mergeCandidates(listOf("你", "妳", "尼"), listOf("ni", "Ni")),
        )
    }

    @Test
    fun mergeDropsRepeats() {
        assertEquals(listOf("1", "一", "l"), mergeCandidates(listOf("1", "一"), listOf("1", "l")))
    }

    @Test
    fun plainEnglishMovesUpWhenChineseFirstIsOneRareCharacter() {
        val merged = mergeCandidates(listOf("㐀", "大"), listOf("hello", "Hello"))
        assertEquals(listOf("hello", "㐀", "大", "Hello"), merged)
    }

    @Test
    fun commonChineseFirstStaysFirstEvenWithAsciiEnglish() {
        assertEquals(listOf("大", "hello"), mergeCandidates(listOf("大"), listOf("hello")))
    }

    @Test
    fun englishStaysSecondWhenItHasNonAscii() {
        val merged = mergeCandidates(listOf("㐀"), listOf("é"))
        assertEquals(listOf("㐀", "é"), merged)
    }

    @Test
    fun emptyListsMergeToNothing() {
        assertTrue(mergeCandidates(emptyList(), emptyList()).isEmpty())
        assertEquals(listOf("a"), mergeCandidates(emptyList(), listOf("a")))
    }

    @Test
    fun bothModelsAreMerged() {
        val mixed = MixedScriptRecognizer(
            Fake(InkLanguage.CHINESE, Result.success(listOf("你"))),
            Fake(InkLanguage.ENGLISH, Result.success(listOf("ni"))),
        )
        var got: MixedResult? = null
        mixed.recognize(request) { got = it.getOrThrow() }
        assertEquals(listOf("你", "ni"), got?.merged)
        assertEquals(listOf("你"), got?.chinese)
        assertEquals(listOf("ni"), got?.english)
    }

    @Test
    fun chineseOnlyStillWorks() {
        val mixed = MixedScriptRecognizer(Fake(InkLanguage.CHINESE, Result.success(listOf("你"))), null)
        var got: MixedResult? = null
        mixed.recognize(request) { got = it.getOrThrow() }
        assertEquals(listOf("你"), got?.merged)
    }

    @Test
    fun oneFailureKeepsTheOtherAnswer() {
        val mixed = MixedScriptRecognizer(
            Fake(InkLanguage.CHINESE, Result.failure(IllegalStateException("x"))),
            Fake(InkLanguage.ENGLISH, Result.success(listOf("ok"))),
        )
        var got: MixedResult? = null
        mixed.recognize(request) { got = it.getOrThrow() }
        assertEquals(listOf("ok"), got?.merged)
    }

    @Test
    fun bothFailingIsAFailure() {
        val boom = Result.failure<List<String>>(IllegalStateException("x"))
        val mixed = MixedScriptRecognizer(Fake(InkLanguage.CHINESE, boom), Fake(InkLanguage.ENGLISH, boom))
        var failed = false
        mixed.recognize(request) { failed = it.isFailure }
        assertTrue(failed)
    }

    @Test
    fun noModelIsAFailureAndCloseReachesBoth() {
        var failed = false
        MixedScriptRecognizer(null, null).recognize(request) { failed = it.isFailure }
        assertTrue(failed)
        val zh = Fake(InkLanguage.CHINESE, Result.success(emptyList()))
        val en = Fake(InkLanguage.ENGLISH, Result.success(emptyList()))
        MixedScriptRecognizer(zh, en).close()
        assertTrue(zh.closed && en.closed)
    }

    @Test
    fun preContextKeepsTheLast20Characters() {
        assertEquals("", InkRequest.trimContext(null))
        assertEquals("abc", InkRequest.trimContext("abc"))
        val long = "0123456789012345678901234"
        assertEquals("56789012345678901234", InkRequest.trimContext(long))
    }
}
