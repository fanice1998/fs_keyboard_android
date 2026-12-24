package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.selection.DecodeQuery
import com.fskeyboard.ime.selection.Decoded
import com.fskeyboard.ime.selection.DecoderContract.Word
import com.fskeyboard.ime.selection.DecoderContract.Words
import com.fskeyboard.ime.selection.SyllableAlt
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ZhuyinTone
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The decoder with a model that simply likes one character. */
class RerankingDecoderTest {
    private val words = Words(
        listOf(
            Word("權限", "ㄑㄩㄢˊ ㄒㄧㄢˋ"), Word("全線", "ㄑㄩㄢˊ ㄒㄧㄢˋ"), Word("泉線", "ㄑㄩㄢˊ ㄒㄧㄢˋ"),
            Word("會", "ㄏㄨㄟˋ"), Word("惠", "ㄏㄨㄟˋ"), Word("貴", "ㄍㄨㄟˋ"),
            Word("擬", "ㄏㄨㄟˋ", rare = true),
        ),
        mapOf("權限" to 0.01, "全線" to 0.005, "泉線" to 0.001, "會" to 0.01, "惠" to 0.001, "貴" to 0.01, "擬" to 0.1),
    )
    private val characters = "權限全線泉會惠貴擬好".map { it.toString() }
    private val editor = LinkedBlockingQueue<Runnable>()
    private val go = LinkedBlockingQueue<Boolean>()
    private var decoder: FeixueDecoder? = null

    @Volatile
    private var asked = 0

    private inner class Likes(character: Char, private val much: Float, private val waits: Boolean) : SentenceModel {
        private val number = characters.indexOf(character.toString()) + 8 - RerankVocabulary.FIRST_TARGET
        private var warm = false

        override fun score(input: RerankInput): FloatArray {
            if (warm) asked++ else return FloatArray(1).also { warm = true }
            if (waits) go.take()
            return input.perQuestion(FloatArray(input.answers.size) { row -> if (number in input.answers[row].toList()) much else 0f })
        }

        override fun interrupt() = Unit
        override fun close() = Unit
    }

    private fun decoder(likes: Char, much: Float = 100f, waits: Boolean = false, protect: List<WordRule> = emptyList()): FeixueDecoder {
        val pack = WordPack(packOf(words))
        val reranker = Reranker(RerankVocabulary(characters, listOf("ㄑㄩㄢ", "ㄒㄧㄢ", "ㄏㄨㄟ", "ㄍㄨㄟ")), WordProtection(pack, protect))
        return FeixueDecoder().apply {
            open(SentenceEngine(pack))
            rerankWith(reranker, ModelRunner({ Likes(likes, much, waits) }, { editor += it }))
            decoder = this
        }
    }

    @After
    fun close() {
        go += true
        decoder?.close()
    }

    private fun Decoded.texts() = sentences.map { it.text }

    private fun nextJob() = requireNotNull(editor.poll(5, TimeUnit.SECONDS)) { "nothing was posted" }

    @Test
    fun withoutADeadlineTheModelHasItsSay() {
        val found = decoder('泉').decode(DecodeQuery(typed("ㄑㄩㄢˊ ㄒㄧㄢˋ"), "")) { error("not twice") }
        assertEquals(listOf("泉線", "權限", "全線"), found.texts())
    }

    @Test
    fun aLateModelGivesABetterRowOnce() {
        val decoder = decoder('全', waits = true)
        val better = ArrayList<Decoded>()
        val first = decoder.decode(DecodeQuery(typed("ㄑㄩㄢˊ ㄒㄧㄢˋ"), "", deadlineNs = System.nanoTime())) { better += it }
        assertEquals(listOf("權限", "全線", "泉線"), first.texts())
        go += true
        nextJob().run()
        assertEquals(listOf("全線", "權限", "泉線"), better.single().texts())
    }

    @Test
    fun aLateModelThatAgreesSaysNothing() {
        val decoder = decoder('權', waits = true)
        decoder.decode(DecodeQuery(typed("ㄑㄩㄢˊ ㄒㄧㄢˋ"), "", deadlineNs = System.nanoTime())) { error("the same row") }
        go += true
        nextJob().run()
    }

    @Test
    fun nothingComesAfterCancelOrClose() {
        val decoder = decoder('全', waits = true)
        fun ask() = decoder.decode(DecodeQuery(typed("ㄑㄩㄢˊ ㄒㄧㄢˋ"), "", deadlineNs = System.nanoTime())) { error("too late") }
        ask()
        go += true
        val job = nextJob()
        decoder.cancel()
        job.run()
        ask()
        go += true
        val last = nextJob()
        decoder.close()
        last.run()
        assertFalse(decoder.ready)
    }

    @Test
    fun aProtectedWordKeepsItsPlace() {
        val rule = WordRule("權限", listOf("ㄑㄩㄢˊ", "ㄒㄧㄢˋ"))
        val found = decoder('全', protect = listOf(rule)).decode(DecodeQuery(typed("ㄑㄩㄢˊ ㄒㄧㄢˋ"), "")) {}
        assertEquals("權限", found.texts().first())
    }

    @Test
    fun aRareWordStaysBehindWhateverTheModelSays() {
        val found = decoder('擬').decode(DecodeQuery(typed("ㄏㄨㄟˋ"), "好")) {}
        assertEquals(listOf("會", "惠", "擬"), found.texts())
    }

    @Test
    fun theModelIsNotAskedAboutAPickOrOneSyllableWithNothingInFront() {
        val decoder = decoder('惠')
        assertEquals(listOf("會", "惠", "擬"), decoder.decode(DecodeQuery(typed("ㄏㄨㄟˋ"), "")) {}.texts())
        assertEquals(listOf("會", "惠", "擬"), decoder.decode(DecodeQuery(typed("ㄏㄨㄟˋ"), "好", learned = "會")) {}.texts())
        assertEquals(0, asked)
        assertEquals("惠", decoder.decode(DecodeQuery(typed("ㄏㄨㄟˋ"), "好")) {}.texts().first())
    }

    @Test
    fun aNeighbouringKeyLeadsWhenTablesAndModelTogetherAreSure() {
        val swap = listOf(listOf(SyllableAlt("ㄍㄨㄟˋ", -1.0)))
        fun first(much: Float) = decoder('貴', much).decode(DecodeQuery(typed("ㄏㄨㄟˋ"), "好", neighbours = swap)) {}.texts().first()
        assertEquals("會", first(4f))
        assertEquals("貴", first(6f))
    }

    @Test
    fun loneInitialsDoNotWaitForTheModel() {
        val decoder = decoder('全')
        val initials = listOf("ㄑ", "ㄒ").map { SyllableReading(it, ZhuyinTone.NONE) }
        val better = ArrayList<Decoded>()
        val first = decoder.decode(DecodeQuery(initials, "", deadlineNs = System.nanoTime() + 10_000_000_000)) { better += it }
        assertEquals("權限", first.texts().first())
        nextJob().run()
        assertEquals("全線", better.single().texts().first())
    }

    @Test
    fun whatIsHandedOverAfterCloseIsNotKept() {
        val late = FeixueDecoder()
        late.close()
        late.open(SentenceEngine(WordPack(packOf(words))))
        assertFalse(late.ready)
        assertNull(late.decode(DecodeQuery(typed("ㄏㄨㄟˋ"), "")) {}.completion)
        assertTrue(late.words(typed("ㄏㄨㄟˋ"), "").isEmpty())
    }
}
