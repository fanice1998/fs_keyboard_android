package com.fskeyboard.ime.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSessionTest {
    private fun started(): Pair<VoiceSession, Int> {
        val session = VoiceSession()
        val step = session.begin()
        assertEquals(VoiceShow.PREPARING, step.show)
        assertEquals(true, step.startOffline)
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
        val step = s.error(r, VoiceError.NO_MATCH)
        assertEquals(VoiceShow.NO_SPEECH, step.show)
        assertFalse(step.close)
        val again = s.begin()
        assertEquals(VoiceShow.PREPARING, again.show)
        assertTrue(s.round > r)
    }

    @Test
    fun noMatchWithPartialSendsIt() {
        val (s, r) = started()
        s.ready(r)
        s.partial(r, "好")
        assertEquals("好", s.error(r, VoiceError.NO_MATCH).commit)
    }

    @Test
    fun offlineFailureRetriesOnlineOnce() {
        val (s, r) = started()
        val retry = s.error(r, VoiceError.RETRY)
        assertEquals(false, retry.startOffline)
        assertNull(retry.show?.takeIf { it == VoiceShow.FAILED })
        val second = s.error(r, VoiceError.RETRY)
        assertEquals(VoiceShow.FAILED, second.show)
        assertNull(second.startOffline)
    }

    @Test
    fun endOfSpeechStopsInvitingSpeechAndNeverHangs() {
        val (s, r) = started()
        s.ready(r)
        s.partial(r, "你好")
        val end = s.endOfSpeech(r)
        assertEquals(VoiceShow.WORKING, end.show)
        assertEquals(VoiceSession.RESULT_WAIT_MS, end.timeoutMs)
        assertEquals("你好", s.timeout(r).commit)
    }

    @Test
    fun errorAfterSomethingWasHeardSendsIt() {
        for (kind in listOf(VoiceError.RETRY, VoiceError.FAIL)) {
            val (s, r) = started()
            s.ready(r)
            s.partial(r, "明天見")
            val step = s.error(r, kind)
            assertEquals("明天見", step.commit)
            assertNull(step.startOffline)
        }
    }

    @Test
    fun offlineFailureAfterTheEndDoesNotListenAgainAndTheNextRoundGoesOnline() {
        val (s, r) = started()
        s.ready(r)
        s.finish()
        val step = s.error(r, VoiceError.RETRY)
        assertEquals(VoiceShow.FAILED, step.show)
        assertNull(step.startOffline)
        assertEquals(false, s.begin().startOffline)
    }

    @Test
    fun otherErrorsFailAtOnce() {
        val (s, r) = started()
        assertEquals(VoiceShow.FAILED, s.error(r, VoiceError.FAIL).show)
        // The microphone can try again.
        assertEquals(VoiceShow.PREPARING, s.begin().show)
    }

    @Test
    fun oldRoundDoesNotTouchTheNewOne() {
        val (s, old) = started()
        s.ready(old)
        s.partial(old, "舊")
        s.cancel()
        s.begin()
        val fresh = s.round
        assertNull(s.results(old, "舊的字").commit)
        assertEquals(VoiceStep.NONE, s.error(old, VoiceError.FAIL))
        s.ready(fresh)
        assertEquals("新的字", s.results(fresh, "新的字").commit)
    }
}
