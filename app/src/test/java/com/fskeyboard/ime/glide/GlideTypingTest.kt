package com.fskeyboard.ime.glide

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ShiftMode
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.selection.GlideSentence
import com.fskeyboard.ime.selection.GlideWords
import com.fskeyboard.ime.selection.KeyReadings
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a glide is worked on, and that keys and glides stay in order. */
class GlideTypingTest {
    private val log = ArrayList<String>()
    private var zhuyin = true
    private var fail = false
    private val worker = Executors.newSingleThreadExecutor()

    /** Jobs for the background and for the editor's thread, run when the test says so. */
    private val background = ArrayDeque<Runnable>()
    private val editor = ArrayDeque<Runnable>()

    private val host = object : GlideHost {
        override fun isZhuyin() = zhuyin
        override fun open() = listOf(SyllableReading("ㄨㄛ", ZhuyinTone.NONE))
        override fun context() = "嗨"
        override fun glideWords() = object : GlideWords {
            override fun read(front: List<SyllableReading>, glide: KeyReadings, context: String): List<GlideSentence> {
                check(!fail)
                check(front.single().body == "ㄨㄛ" && context == "嗨")
                return listOf(GlideSentence("我要你", listOf(SyllableReading("ㄋㄧ", ZhuyinTone.NONE))))
            }
        }
        override fun syllables() = listOf("ㄋㄧ")
        override fun englishWords() = listOf("you" to 5, "yiu" to 4)
        override fun ownWords() = emptyList<String>()
        override fun showGuesses(texts: List<String>) { log += "guess ${texts.first()}" }
        override fun typeZhuyin(syllables: List<SyllableReading>, ways: KeyReadings) { log += "type ${syllables.single().body} ${ways.ends.size}" }
        override fun typeEnglish(words: List<String>) { log += "type $words" }
        override fun typedNothing() { log += "nothing" }
    }
    private val typing = GlideTyping(host, { background += it }, { editor += it })
    private val ni = GlideStroke(GlideFinger(ZHUYIN_KEYS).over("ㄋㄧ"), ZHUYIN_KEYS)

    private fun work() {
        while (background.isNotEmpty()) worker.submit(background.removeFirst()).get(10, TimeUnit.SECONDS)
    }

    private fun idle() {
        while (editor.isNotEmpty()) editor.removeFirst().run()
    }

    @After
    fun stop() {
        worker.shutdownNow()
    }

    @Test
    fun aMovingFingerOnlyGuessesAndTypesWhenItLifts() {
        typing.moving(ni)
        typing.moving(ni)
        assertEquals("one at a time", 1, background.size)
        work()
        idle()
        assertEquals(listOf("guess 我要你"), log)
        typing.moving(ni)
        typing.ended(ni)
        work()
        idle()
        assertEquals("the late guess does not show over the result", listOf("guess 我要你", "type ㄋㄧ 1"), log)
    }

    @Test
    fun aKeyWaitsForTheGlideBeforeIt() {
        typing.ended(ni)
        // The result is on its way, and the key comes before it arrives.
        val job = background.removeFirst()
        worker.submit(job)
        typing.settle()
        log += "key"
        idle()
        assertEquals(listOf("type ㄋㄧ 1", "key"), log)
    }

    @Test
    fun whatCannotBeReadTypesNothing() {
        fail = true
        typing.ended(ni)
        work()
        idle()
        fail = false
        // Back on the key it came from.
        val back = GlidePath.of(listOf(Spot(1f, 1f), Spot(1.6f, 1f), Spot(2f, 1f), Spot(1f, 1f)))
        typing.ended(GlideStroke(back, ZHUYIN_KEYS))
        work()
        idle()
        typing.moving(ni)
        typing.dropped()
        work()
        idle()
        assertEquals(listOf("nothing", "nothing", "nothing"), log)
        typing.dropped()
        assertEquals("nothing was under way", 3, log.size)
    }

    @Test
    fun anotherFieldGetsNothingFromAnOldGlide() {
        typing.ended(ni)
        typing.forget()
        work()
        idle()
        typing.settle()
        assertTrue(log.isEmpty())
    }

    @Test
    fun shiftMakesCapitals() {
        zhuyin = false
        val you = GlideFinger(ENGLISH_KEYS).over("you")
        for (shift in ShiftMode.entries) {
            typing.ended(GlideStroke(you, ENGLISH_KEYS, shift = shift))
            work()
            idle()
        }
        assertEquals(listOf("type [you, yiu]", "type [You, Yiu]", "type [YOU, YIU]"), log)
    }
}
