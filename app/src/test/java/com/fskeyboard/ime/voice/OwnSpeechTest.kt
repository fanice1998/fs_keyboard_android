package com.fskeyboard.ime.voice

import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The two threads of [OwnSpeech], with a microphone and a model that are made up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OwnSpeechTest {
    /** Plays [pieces], one number each: how likely a voice is in it. Then it waits until it is closed. */
    private class Tape(private val pieces: List<Int>, private val opens: Boolean = true) : Microphone {
        var closed = CountDownLatch(1)
        private var at = 0

        override fun open() = opens

        override fun read(sound: ShortArray): Int {
            if (at == pieces.size) {
                Thread.sleep(5)
                return 0
            }
            sound[0] = pieces[at++].toShort()
            return sound.size
        }

        override fun close() = closed.countDown()
    }

    /** Hears one more character with each piece that has a voice in it. */
    private class Counting(private val breaks: Boolean = false) : Ear {
        val closed = CountDownLatch(1)
        private var heard = 0

        override fun hear(sound: ShortArray, size: Int): Int {
            if (breaks) return -1
            if (sound[0] > 50) heard++
            return sound[0].toInt()
        }

        override fun text() = "聽".repeat(heard)

        override fun finish() = true

        override fun close() = closed.countDown()
    }

    private val told = LinkedBlockingQueue<String>()
    private val listener = object : Speech.Listener {
        override fun onReady() = told.put("ready")
        override fun onPartial(text: String) = Unit
        override fun onEnd() = told.put("end")
        override fun onResults(text: String) = told.put("results $text")
        override fun onError(code: Int) = told.put("error $code")
    }

    private fun next(): String? = told.poll(5, TimeUnit.SECONDS)

    private fun speech(tape: Tape, ear: Ear?): OwnSpeech = OwnSpeech({ ear }, { tape }, { it() })

    private fun OwnSpeech.start() = assertTrue(start("zh-TW", VoicePlan.OWN, listener))

    @Test
    fun whoStopsSpeakingIsSentWithoutAPress() {
        val tape = Tape(List(5) { 90 } + List(30) { 0 })
        val ear = Counting()
        speech(tape, ear).start()
        assertEquals("ready", next())
        assertEquals("end", next())
        assertEquals("results 聽聽聽聽聽", next())
        assertTrue(tape.closed.await(5, TimeUnit.SECONDS))
        assertTrue(ear.closed.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun doneSendsAllThatWasSaidAlsoWhatTheModelHadNoTimeForYet() {
        val tape = Tape(List(8) { 90 })
        val loading = CountDownLatch(1)
        val ear = Counting()
        val speech = OwnSpeech({ loading.await(); ear }, { tape }, { it() })
        speech.start()
        assertEquals("ready", next())
        Thread.sleep(200)
        speech.stop()
        assertTrue(tape.closed.await(5, TimeUnit.SECONDS))
        loading.countDown()
        assertEquals("results " + "聽".repeat(8), next())
    }

    @Test
    fun nobodySpokeIsSaid() {
        speech(Tape(List(80) { 0 }), Counting()).start()
        assertEquals("ready", next())
        assertEquals("error ${VoiceCode.SPEECH_TIMEOUT}", next())
        assertNull(told.poll(300, TimeUnit.MILLISECONDS))
    }

    @Test
    fun cancelledTellsNothingAndLetsGoOfEverything() {
        val tape = Tape(List(5) { 90 } + List(30) { 0 })
        val ear = Counting()
        val waiting = CountDownLatch(1)
        val speech = OwnSpeech({ waiting.await(); ear }, { tape }, { it() })
        speech.start()
        assertEquals("ready", next())
        speech.cancel()
        waiting.countDown()
        assertTrue(tape.closed.await(5, TimeUnit.SECONDS))
        assertTrue(ear.closed.await(5, TimeUnit.SECONDS))
        assertNull(told.poll(300, TimeUnit.MILLISECONDS))
    }

    @Test
    fun aMicrophoneThatDoesNotOpenIsOneErrorOnly() {
        speech(Tape(emptyList(), opens = false), Counting()).start()
        assertEquals("error ${VoiceCode.AUDIO}", next())
        assertNull(told.poll(300, TimeUnit.MILLISECONDS))
    }

    @Test
    fun aModelThatDoesNotOpenOrBreaksIsAnErrorAndClosesTheMicrophone() {
        for (ear in listOf(null, Counting(breaks = true))) {
            val tape = Tape(List(5) { 90 })
            speech(tape, ear).start()
            // The two threads may come in either order.
            assertTrue("error ${VoiceCode.MODEL}" in listOf(next(), if (told.isEmpty()) told.poll(200, TimeUnit.MILLISECONDS) else next()))
            assertTrue(tape.closed.await(5, TimeUnit.SECONDS))
            told.clear()
        }
    }
}
