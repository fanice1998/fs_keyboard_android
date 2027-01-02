package com.fskeyboard.ime.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSessionTest {
    private val offline = VoicePlan(null, offline = true)
    private val online = VoicePlan(null, offline = false)
    private val google = VoicePlan("com.google.android.googlequicksearchbox/x", offline = false)
    private val ways = listOf(offline, online, google)

    private fun started(): Pair<VoiceSession, Int> {
        val session = VoiceSession()
        val step = session.begin(ways)
        assertEquals(VoiceShow.PREPARING, step.show)
        assertEquals(offline, step.start)
        assertEquals(0L, step.startDelayMs)
        return session to session.round
    }

    @Test
    fun speakingThenResultSendsWithoutAnotherPress() {
        val (s, r) = started()
        assertEquals(VoiceShow.SPEAK, s.ready(r).show)
        s.partial(r, "你")
        s.endOfSpeech(r)
        val step = s.results(r, "你好")
        assertEquals("你好", step.commit)
        assertTrue(step.close)
    }

    @Test
    fun doneButtonStopsThenSendsTheFinalResult() {
        val (s, r) = started()
        s.ready(r)
        s.partial(r, "你")
        val stop = s.finish()
        assertTrue(stop.stopRecognizer)
        assertEquals(VoiceSession.DONE_WAIT_MS, stop.timeoutMs)
        assertNull(stop.commit)
        assertEquals("你好", s.results(r, "你好").commit)
    }

    @Test
    fun doneWhilePreparingDoesNotHang() {
        val (s, r) = started()
        val step = s.finish()
        assertEquals(VoiceShow.NO_SPEECH, step.show)
        assertTrue(step.cancelRecognizer)
        assertNull(step.commit)
        // The recognizer waking up later is stale.
        assertEquals(VoiceStep.NONE, s.ready(r))
    }

    @Test
    fun missingFinalResultFallsBackToPartialAfterTimeout() {
        val (s, r) = started()
        s.ready(r)
        s.partial(r, "你好嗎")
        s.finish()
        val step = s.timeout(r)
        assertEquals("你好嗎", step.commit)
        assertTrue(step.close)
    }

    @Test
    fun timeoutWithNothingHeardShowsNoSpeech() {
        val (s, r) = started()
        s.ready(r)
        s.finish()
        assertEquals(VoiceShow.NO_SPEECH, s.timeout(r).show)
    }

    @Test
    fun resultAfterCancelIsNotSent() {
        val (s, r) = started()
        s.ready(r)
        s.partial(r, "你")
        val cancel = s.cancel()
        assertTrue(cancel.close)
        assertNull(cancel.commit)
        assertNull(s.results(r, "你好").commit)
        assertNull(s.timeout(r).commit)
    }

    @Test
    fun secondResultOfTheSameRoundIsIgnored() {
        val (s, r) = started()
        s.ready(r)
        assertEquals("你好", s.results(r, "你好").commit)
        assertNull(s.results(r, "你好").commit)
        assertNull(s.timeout(r).commit)
    }

    @Test
    fun noMatchWithoutPartialShowsNoSpeechAndCanRetry() {
        val (s, r) = started()
        s.ready(r)
        val step = s.error(r, VoiceCode.NO_MATCH)
        assertEquals(VoiceShow.NO_SPEECH, step.show)
        assertFalse(step.close)
        val again = s.begin(ways)
        assertEquals(VoiceShow.PREPARING, again.show)
        assertTrue(s.round > r)
    }

    @Test
    fun noMatchWithPartialSendsIt() {
        val (s, r) = started()
        s.ready(r)
        s.partial(r, "好")
        assertEquals("好", s.error(r, VoiceCode.NO_MATCH).commit)
    }

    /** Every number Android has, and our own two. */
    private val everyCode = (-1..15).toList()

    @Test
    fun aFailureBeforeAnythingWasHeardIsNeverShownFirst() {
        for (code in everyCode) {
            val (s, r) = started()
            val step = s.error(r, code)
            assertEquals("code $code", VoiceShow.PREPARING, step.show)
            assertTrue("code $code", step.start != null)
            assertTrue("code $code", step.startDelayMs > 0)
            assertTrue("code $code", step.cancelRecognizer)
            assertEquals("code $code", VoiceShow.SPEAK, s.ready(r).show)
        }
    }

    @Test
    fun aFailureAfterReadyAlsoStartsAgainUnlessNobodySpoke() {
        for (code in everyCode) {
            val (s, r) = started()
            s.ready(r)
            val step = s.error(r, code)
            if (code == VoiceCode.NO_MATCH || code == VoiceCode.SPEECH_TIMEOUT) {
                assertEquals("code $code", VoiceShow.NO_SPEECH, step.show)
            } else {
                assertEquals("code $code", VoiceShow.PREPARING, step.show)
            }
        }
    }

    @Test
    fun passingTroubleTriesTheSameWayOnceAndThenTheNext() {
        for (code in everyCode) {
            val (s, r) = started()
            val step = s.error(r, code)
            val expected = if (VoiceCode.passing(code)) offline else online
            assertEquals("code $code", expected, step.start)
            if (VoiceCode.passing(code)) assertEquals("code $code", online, s.error(r, code).start)
        }
    }

    @Test
    fun failsOnlyAfterEveryWayAndTellsWhich() {
        val (s, r) = started()
        assertEquals(online, s.error(r, VoiceCode.LANGUAGE_UNAVAILABLE).start)
        assertEquals(google, s.error(r, VoiceCode.LANGUAGE_NOT_SUPPORTED).start)
        val last = s.error(r, VoiceCode.LANGUAGE_NOT_SUPPORTED)
        assertEquals(VoiceShow.FAILED, last.show)
        assertNull(last.start)
        assertEquals(VoiceReason.LANGUAGE, last.failure?.reason)
        assertEquals(listOf(13, 12, 12), last.failure?.tries?.map { it.second })
        // The microphone can try again.
        assertEquals(VoiceShow.PREPARING, s.begin(ways).show)
    }

    @Test
    fun neverTriesForever() {
        for (code in everyCode) {
            val (s, r) = started()
            var starts = 1
            while (true) {
                val step = s.error(r, code)
                if (step.start == null) {
                    assertEquals("code $code", VoiceShow.FAILED, step.show)
                    break
                }
                starts += 1
                assertTrue("code $code", starts <= VoiceSession.MAX_TRIES)
            }
        }
    }

    @Test
    fun aSilentServiceIsGivenUpAfterTwoTries() {
        val (s, r) = started()
        assertEquals(online, s.timeout(r).start)
        val step = s.timeout(r)
        assertEquals(VoiceShow.FAILED, step.show)
        assertEquals(VoiceReason.SERVER, step.failure?.reason)
    }

    @Test
    fun theAnswerTimerDoesNothingOnceReady() {
        val (s, r) = started()
        s.ready(r)
        assertEquals(VoiceStep.NONE, s.timeout(r))
    }

    @Test
    fun aServiceThatNeverSaysReadyStillWorks() {
        val (s, r) = started()
        val step = s.partial(r, "你")
        assertEquals(VoiceShow.SPEAK, step.show)
        assertEquals("你好", s.results(r, "你好").commit)
    }

    @Test
    fun theWayThatHeardSomethingIsReportedOnce() {
        val (s, r) = started()
        s.error(r, VoiceCode.LANGUAGE_UNAVAILABLE)
        s.ready(r)
        assertEquals(online, s.partial(r, "你").worked)
        assertNull(s.partial(r, "你好").worked)
        assertNull(s.results(r, "你好").worked)
    }

    @Test
    fun aWayWithoutTheLanguageGoesLastNextTime() {
        val (s, r) = started()
        s.error(r, VoiceCode.LANGUAGE_UNAVAILABLE)
        s.cancel()
        assertEquals(online, s.begin(ways).start)
    }

    @Test
    fun cancelDuringTheTriesStopsThem() {
        val (s, r) = started()
        s.error(r, VoiceCode.BUSY)
        assertTrue(s.cancel().cancelRecognizer)
        assertEquals(VoiceStep.NONE, s.error(r, VoiceCode.BUSY))
        assertEquals(VoiceStep.NONE, s.timeout(r))
    }

    @Test
    fun failureAfterTheEndDoesNotListenAgain() {
        val (s, r) = started()
        s.ready(r)
        s.finish()
        val step = s.error(r, VoiceCode.NETWORK)
        assertEquals(VoiceShow.FAILED, step.show)
        assertNull(step.start)
        assertEquals(VoiceReason.NETWORK, step.failure?.reason)
    }

    @Test
    fun errorAfterSomethingWasHeardSendsIt() {
        for (code in everyCode) {
            val (s, r) = started()
            s.ready(r)
            s.partial(r, "明天見")
            val step = s.error(r, code)
            assertEquals("明天見", step.commit)
            assertNull(step.start)
        }
    }

    @Test
    fun oldRoundDoesNotTouchTheNewOne() {
        val (s, old) = started()
        s.ready(old)
        s.partial(old, "舊")
        s.cancel()
        s.begin(ways)
        val fresh = s.round
        assertNull(s.results(old, "舊的字").commit)
        assertEquals(VoiceStep.NONE, s.error(old, VoiceCode.CLIENT))
        s.ready(fresh)
        assertEquals("新的字", s.results(fresh, "新的字").commit)
    }

    @Test
    fun theOfflineOneGetsTheTimeItNeedsAndNothingElseIsTried() {
        val session = VoiceSession()
        session.begin(listOf(VoicePlan.OWN))
        val round = session.round
        session.ready(round)
        session.partial(round, "你")
        assertEquals(VoiceSession.OWN_WAIT_MS, session.finish().timeoutMs)
        assertEquals("你好", session.results(round, "你好").commit)

        session.begin(listOf(VoicePlan.OWN))
        session.ready(session.round)
        val broken = session.error(session.round, VoiceCode.MODEL)
        assertNull(broken.start)
        assertEquals(VoiceReason.MODEL, broken.failure?.reason)
    }
}
