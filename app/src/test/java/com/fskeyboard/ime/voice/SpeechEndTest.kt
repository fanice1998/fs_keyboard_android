package com.fskeyboard.ime.voice

import com.fskeyboard.ime.voice.SpeechEnd.Says
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechEndTest {
    private val end = SpeechEnd()

    /** The last answer after [ms] of sound in pieces of 100 ms. Every one before it has to be "go on". */
    private fun hear(chance: Int, ms: Int): Says {
        var says = Says.GO_ON
        repeat(ms / 100) {
            assertEquals(Says.GO_ON, says)
            says = end.hear(chance, 100)
        }
        return says
    }

    @Test
    fun aPauseInTheSentenceIsNotTheEnd() {
        assertEquals(Says.GO_ON, hear(90, 1_000))
        assertEquals(Says.GO_ON, hear(5, 1_400))
        assertEquals(Says.GO_ON, hear(90, 500))
        assertEquals(Says.GO_ON, hear(5, 1_400))
        assertEquals(Says.STOPPED, hear(5, 100))
    }

    @Test
    fun aClickIsNotSpeech() {
        assertEquals(Says.GO_ON, hear(90, 100))
        assertEquals(Says.NOBODY, hear(5, 6_900))
    }

    @Test
    fun aVoiceThatGetsQuieterIsStillThere() {
        hear(90, 300)
        assertEquals(Says.GO_ON, hear(40, 3_000))
        // But what was quiet from the start is no voice.
        assertEquals(Says.NOBODY, SpeechEnd().let { other -> (1..70).map { other.hear(40, 100) }.last() })
    }

    @Test
    fun aTelevisionDoesNotKeepTheMicrophoneOpen() {
        assertEquals(Says.STOPPED, hear(90, SpeechEnd.LONGEST_MS))
    }
}
