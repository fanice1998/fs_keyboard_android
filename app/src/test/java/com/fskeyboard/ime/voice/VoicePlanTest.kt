package com.fskeyboard.ime.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoicePlanTest {
    private val speech = "com.google.android.tts/x.SpeechService"
    private val google = "com.google.android.googlequicksearchbox/x.GoogleService"
    private val other = "com.samsung.android.bixby.agent/x.Bixby"

    @Test
    fun theDefaultGoesFirstAndGoogleFollowsOnline() {
        assertEquals(
            listOf(VoicePlan(null, true), VoicePlan(null, false), VoicePlan(speech, false), VoicePlan(google, false)),
            VoicePlan.all(listOf(other, google, speech), other),
        )
    }

    @Test
    fun theDefaultServiceIsNotListedTwice() {
        assertEquals(
            listOf(VoicePlan(null, true), VoicePlan(null, false), VoicePlan(google, false)),
            VoicePlan.all(listOf(google, speech), speech),
        )
        assertEquals(2, VoicePlan.all(emptyList(), null).size)
    }

    @Test
    fun aPlanSurvivesStorage() {
        for (plan in VoicePlan.all(listOf(google, speech), null)) assertEquals(plan, VoicePlan.decode(plan.encode()))
        for (raw in listOf(null, "", "x|y", "offline")) assertNull(VoicePlan.decode(raw))
    }

    private fun reason(vararg codes: Int) = VoiceFailure(codes.map { VoicePlan(null, false) to it }).reason

    @Test
    fun theReasonFollowsTheCodes() {
        assertEquals(VoiceReason.NETWORK, reason(13, 2))
        assertEquals(VoiceReason.PERMISSION, reason(13, 9))
        assertEquals(VoiceReason.AUDIO, reason(3, 3))
        assertEquals(VoiceReason.BUSY, reason(13, 8, 8))
        assertEquals(VoiceReason.SERVER, reason(11, -1))
        assertEquals(VoiceReason.LANGUAGE, reason(13, 12, 0))
        // One way failed for another reason, so the language is not the whole story.
        assertEquals(VoiceReason.OTHER, reason(13, 5))
        assertEquals(VoiceReason.OTHER, reason())
    }

    @Test
    fun theSmallPrintNamesEveryTry() {
        val failure = VoiceFailure(
            listOf(VoicePlan(null, true) to 13, VoicePlan(null, false) to 8, VoicePlan(google, false) to 5),
        )
        assertEquals("代碼：離線 13、連線 8、Google 5", failure.detail())
    }
}
