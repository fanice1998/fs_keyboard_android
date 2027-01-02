package com.fskeyboard.ime.voice

/** Finds out from how likely a voice is in each piece of sound that somebody spoke and then stopped. */
internal class SpeechEnd {
    private var voiced = false
    private var voicedMs = 0
    private var quietMs = 0
    private var totalMs = 0

    /** Somebody really said something, not only a click or a cough. */
    val spoke: Boolean get() = voicedMs >= REAL_SPEECH_MS

    enum class Says { GO_ON, STOPPED, NOBODY }

    /** [chance] is from 0 to 100, for the next [ms] of sound. */
    fun hear(chance: Int, ms: Int): Says {
        // Once there is a voice, it takes more to believe that it is gone than it took to believe in it.
        voiced = chance >= if (voiced) STILL_VOICE else VOICE
        totalMs += ms
        if (voiced) {
            voicedMs += ms
            quietMs = 0
        } else {
            quietMs += ms
        }
        return when {
            !spoke -> if (totalMs >= NOBODY_MS) Says.NOBODY else Says.GO_ON
            quietMs >= STOPPED_MS || totalMs >= LONGEST_MS -> Says.STOPPED
            else -> Says.GO_ON
        }
    }

    companion object {
        const val VOICE = 50
        const val STILL_VOICE = 35
        const val REAL_SPEECH_MS = 200

        /** People stop for about a second in the middle of a sentence. */
        const val STOPPED_MS = 1_500
        const val NOBODY_MS = 7_000

        /** A television in the room never stops. */
        const val LONGEST_MS = 180_000
    }
}
