package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.selection.DecodeQuery
import com.fskeyboard.ime.selection.Decoded
import com.fskeyboard.ime.selection.DecoderContract.Word
import com.fskeyboard.ime.selection.DecoderContract.Words
import com.fskeyboard.ime.selection.slip
import com.fskeyboard.ime.selection.slipsPerSyllable
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ZhuyinTone
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The decoder with a model that simply likes one character. */
class RerankingDecoderTest {
    private val words = Words(
        listOf(
            Word("權限", "ㄑㄩㄢˊ ㄒㄧㄢˋ"), Word("全線", "ㄑㄩㄢˊ ㄒㄧㄢˋ"), Word("泉線", "ㄑㄩㄢˊ ㄒㄧㄢˋ"),
            Word("會", "ㄏㄨㄟˋ"), Word("限", "ㄒㄧㄢˋ"), Word("惠", "ㄏㄨㄟˋ"), Word("貴", "ㄍㄨㄟˋ"),
            Word("擬", "ㄏㄨㄟˋ", rare = true),
        ),
        mapOf("權限" to 0.01, "全線" to 0.005, "泉線" to 0.001, "會" to 0.01, "限" to 0.01, "惠" to 0.001, "貴" to 0.01, "擬" to 0.1),
    )
    private val characters = "權限全線泉會惠貴擬好".map { it.toString() }
    private val editor = LinkedBlockingQueue<Runnable>()
    private var decoder: FeixueDecoder? = null

    /** Gives a sentence [much] when [likes] finds the liked character in it. Counts its runs, and waits for [go] in each. */
    private class Fan<Input>(
        private val much: Float,
        private val likes: (Input) -> FloatArray,
        private val go: LinkedBlockingQueue<Boolean>?,
    ) : SentenceModel<Input> {
        private var warm = false

        @Volatile
        var asked = 0

        @Volatile
        var stopped = 0

        override fun score(input: Input): FloatArray {
            if (!warm) return FloatArray(1).also { warm = true }
            asked++
            if (go?.take() == false) {
                stopped++
                error("stopped")
            }
            return likes(input).map { it * much }.toFloatArray()
        }

        override fun interrupt() {
            go?.offer(false)
        }

        override fun close() = Unit
    }

    /** Let one run of the reranker or of the text model go on. */
    private val goReading = LinkedBlockingQueue<Boolean>()
    private val goText = LinkedBlockingQueue<Boolean>()

    private fun reader(likes: Char, much: Float, waits: Boolean): Fan<List<RerankInput>> {
        val number = characters.indexOf(likes.toString()) + 8
        return Fan(much, { inputs ->
            inputs.map { input -> input.perQuestion(FloatArray(input.answers.size) { if (number in input.answers[it]) 1f else 0f }) }
                .reduce(FloatArray::plus)
        }, goReading.takeIf { waits })
    }

    private fun textFan(likes: Char, much: Float, waits: Boolean): Fan<List<TextInput>> {
        val number = characters.indexOf(likes.toString()) + 3
        return Fan(much, { inputs -> inputs.flatMap { it.sentences }.map { if (number in it) 1f else 0f }.toFloatArray() }, goText.takeIf { waits })
    }

    private lateinit var reading: Fan<List<RerankInput>>
    private lateinit var text: Fan<List<TextInput>>

    private fun decoder(
        likes: Char,
        much: Float = 100f,
        waits: Boolean = false,
        protect: List<WordRule> = emptyList(),
        textLikes: Char? = null,
        textMuch: Float = 100f,
        textWaits: Boolean = false,
    ): FeixueDecoder {
        val pack = WordPack(packOf(words))
        val reranker = Reranker(RerankVocabulary(characters, listOf("ㄑㄩㄢ", "ㄒㄧㄢ", "ㄏㄨㄟ", "ㄍㄨㄟ")), WordProtection(pack, protect))
        reading = reader(likes, much, waits)
        val opened = FeixueDecoder()
        opened.open(SentenceEngine(pack))
        opened.rankWith(SentenceRanking(reranker, ModelRunner("test-rerank", { reading }, listOf(RerankInput.WARM_UP), { editor += it })))
        if (textLikes != null) {
            text = textFan(textLikes, textMuch, textWaits)
            val vocabulary = TextVocabulary(characters.joinToString(""), beginning = 2, unknown = 1, gap = 99, longest = 64, before = 62, fewCharacters = 4)
            val runner = ModelRunner("test-text", { text }, listOf(vocabulary.input("", listOf("權限"))), { editor += it })
            opened.rankAlsoWith(TextJudge(vocabulary, runner))
            while (!runner.isOpen) Thread.sleep(1)
        }
        decoder = opened
        return opened
    }

    @After
    fun close() {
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
        goReading += true
        nextJob().run()
        assertEquals(listOf("全線", "權限", "泉線"), better.single().texts())
    }

    @Test
    fun aLateModelThatAgreesBringsItsScores() {
        val decoder = decoder('權', waits = true)
        val better = ArrayList<Decoded>()
        val first = decoder.decode(DecodeQuery(typed("ㄑㄩㄢˊ ㄒㄧㄢˋ"), "", deadlineNs = System.nanoTime())) { better += it }
        goReading += true
        nextJob().run()
        assertEquals(first.texts(), better.single().texts())
        assertNotEquals(first.sentences[0].score, better.single().sentences[0].score)
    }

    @Test
    fun aPickOfTheUsersOwnComesWithoutScores() {
        val found = decoder('權').decode(DecodeQuery(typed("ㄑㄩㄢˊ ㄒㄧㄢˋ"), "", learned = "泉線")) {}
        assertEquals("泉線", found.texts().first())
        assertTrue(found.sentences.all { it.score == null })
    }

    @Test
    fun nothingComesAfterCancelOrClose() {
        val decoder = decoder('全', waits = true)
        fun ask() = decoder.decode(DecodeQuery(typed("ㄑㄩㄢˊ ㄒㄧㄢˋ"), "", deadlineNs = System.nanoTime())) { error("too late") }
        ask()
        goReading += true
        val job = nextJob()
        decoder.cancel()
        job.run()
        ask()
        goReading += true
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
        assertEquals(0, reading.asked)
        assertEquals("惠", decoder.decode(DecodeQuery(typed("ㄏㄨㄟˋ"), "好")) {}.texts().first())
    }

    @Test
    fun aSlipLeadsWhenTablesAndModelTogetherAreSure() {
        val slips = slipsPerSyllable(listOf(listOf(slip("ㄍㄨㄟˋ", -1.0))))
        fun first(much: Float) = decoder('貴', much).decode(DecodeQuery(typed("ㄏㄨㄟˋ"), "好", slips = slips)) {}.texts().first()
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

    private val now get() = System.nanoTime()

    /** Long enough for a model that does not wait, on any machine. */
    private val soon get() = now + TimeUnit.SECONDS.toNanos(60)
    private val full = typed("ㄑㄩㄢˊ ㄒㄧㄢˋ")

    private fun open(decoder: FeixueDecoder) = decoder.also { it.decode(DecodeQuery(full, "")) {} }

    @Test
    fun withoutADeadlineTheTextModelHasTheLastWord() {
        val found = decoder('泉', textLikes = '全').decode(DecodeQuery(full, "")) { error("not twice") }
        assertEquals("both like their own, and the text counts more", listOf("全線", "泉線", "權限"), found.texts())
    }

    @Test
    fun theKeyGetsTheRerankersOrderAndTheTextModelComesLater() {
        val decoder = decoder('泉', textLikes = '全', textWaits = true)
        goText += true
        open(decoder)
        val better = ArrayList<Decoded>()
        val first = decoder.decode(DecodeQuery(full, "", deadlineNs = soon)) { better += it }
        assertEquals("泉線", first.texts().first())
        assertTrue(editor.isEmpty())
        goText += true
        nextJob().run()
        assertEquals("全線", better.single().texts().first())
        assertEquals("the reranker is not asked again", 2, reading.asked)
    }

    @Test
    fun aLateRerankerWaitsForTheTextModelSoTheRowChangesOnce() {
        val decoder = decoder('泉', waits = true, textLikes = '全', textWaits = true)
        val better = ArrayList<Decoded>()
        val first = decoder.decode(DecodeQuery(full, "", deadlineNs = now)) { better += it }
        assertEquals("權限", first.texts().first())
        goReading += true
        nextJob().run()
        assertEquals("not yet", emptyList<Decoded>(), better)
        goText += true
        nextJob().run()
        assertEquals("全線", better.single().texts().first())
    }

    @Test
    fun aTextModelThatFailsLeavesTheRerankersOrder() {
        val decoder = decoder('泉', waits = true, textLikes = '全', textWaits = true)
        val better = ArrayList<Decoded>()
        decoder.decode(DecodeQuery(full, "", deadlineNs = now)) { better += it }
        goReading += true
        nextJob().run()
        goText += false
        nextJob().run()
        assertEquals("泉線", better.single().texts().first())
    }

    @Test
    fun theNextKeyStopsTheTextModel() {
        val decoder = decoder('泉', textLikes = '全', textWaits = true)
        goText += true
        open(decoder)
        decoder.decode(DecodeQuery(full, "", deadlineNs = soon)) { error("too late") }
        while (text.asked < 2) Thread.sleep(1)
        decoder.cancel()
        while (text.stopped == 0) Thread.sleep(1)
        assertTrue("nothing to deliver", editor.all { it.run(); true })
    }

    @Test
    fun aSlipNeedsMuchMoreWithTheTextModel() {
        val slips = slipsPerSyllable(listOf(listOf(slip("ㄍㄨㄟˋ", -1.0)), emptyList()))
        fun first(much: Float) = decoder('泉', textLikes = '貴', textMuch = much)
            .decode(DecodeQuery(typed("ㄏㄨㄟˋ ㄒㄧㄢˋ"), "", slips = slips)) {}.sentences.first()
        assertEquals("ㄏㄨㄟˋㄒㄧㄢˋ", first(5f).reading)
        assertEquals("ㄍㄨㄟˋㄒㄧㄢˋ", first(8f).reading)
    }

    @Test
    fun oneSyllableIsNotAQuestionForTheTextModel() {
        val decoder = decoder('會', textLikes = '惠')
        assertEquals("會", decoder.decode(DecodeQuery(typed("ㄏㄨㄟˋ"), "好")) {}.texts().first())
        assertEquals(0, text.asked)
    }

    @Test
    fun aProtectedWordIsSafeFromTheTextModelToo() {
        val rule = WordRule("權限", listOf("ㄑㄩㄢˊ", "ㄒㄧㄢˋ"))
        val found = decoder('泉', protect = listOf(rule), textLikes = '全').decode(DecodeQuery(full, "")) {}
        assertEquals("權限", found.texts().first())
    }

    @Test
    fun whatIsHandedOverAfterCloseIsNotKept() {
        val late = FeixueDecoder()
        late.close()
        late.open(SentenceEngine(WordPack(packOf(words))))
        assertFalse(late.ready)
        assertTrue(late.decode(DecodeQuery(typed("ㄏㄨㄟˋ"), "")) {}.sentences.isEmpty())
        assertTrue(late.words(typed("ㄏㄨㄟˋ"), "").isEmpty())
    }
}
