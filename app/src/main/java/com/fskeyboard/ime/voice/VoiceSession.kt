package com.fskeyboard.ime.voice

/** What the screen says. */
internal enum class VoiceShow { PREPARING, SPEAK, NO_SPEECH, FAILED }

/** How a recognizer error should be treated. */
internal enum class VoiceError {
    /** Nothing was recognized, or nothing was said. */
    NO_MATCH,

    /** Worth one more try online. */
    RETRY,

    /** Everything else. */
    FAIL,
}

internal enum class VoicePhase { IDLE, PREPARING, LISTENING, FINISHING, DONE }

/**
 * What the owner must do after an event. A null field means "leave it".
 * [startOffline] starts a recognizer, offline or not. [commit] is sent once, then [close] leaves the screen.
 */
internal data class VoiceStep(
    val show: VoiceShow? = null,
    val partial: String? = null,
    val startOffline: Boolean? = null,
    val stopRecognizer: Boolean = false,
    val cancelRecognizer: Boolean = false,
    val armTimeout: Boolean = false,
    val commit: String? = null,
    val close: Boolean = false,
) {
    companion object {
        val NONE = VoiceStep()
    }
}

/**
 * One voice round at a time, with no Android classes. Every callback carries the round it
 * belongs to. A late callback from an older round is dropped, and a round sends at most once.
 */
internal class VoiceSession {
    var phase: VoicePhase = VoicePhase.IDLE
        private set
    var round: Int = 0
        private set

    private var partial = ""
    private var offline = true
    private var retried = false
    private var sent = false

    private fun live(round: Int): Boolean {
        return round == this.round &&
            (phase == VoicePhase.PREPARING || phase == VoicePhase.LISTENING || phase == VoicePhase.FINISHING)
    }

    /** A new round. Anything still running from before is now stale. */
    fun begin(): VoiceStep {
        round += 1
        phase = VoicePhase.PREPARING
        partial = ""
        offline = true
        retried = false
        sent = false
        return VoiceStep(show = VoiceShow.PREPARING, partial = "", startOffline = true, cancelRecognizer = true)
    }

    fun ready(round: Int): VoiceStep {
        if (!live(round) || phase != VoicePhase.PREPARING) return VoiceStep.NONE
        phase = VoicePhase.LISTENING
        return VoiceStep(show = VoiceShow.SPEAK)
    }

    fun partial(round: Int, text: String): VoiceStep {
        if (!live(round) || text.isEmpty()) return VoiceStep.NONE
        partial = text
        return VoiceStep(partial = text)
    }

    fun endOfSpeech(round: Int): VoiceStep {
        if (!live(round)) return VoiceStep.NONE
        if (phase == VoicePhase.LISTENING) phase = VoicePhase.FINISHING
        return VoiceStep.NONE
    }

    fun results(round: Int, text: String): VoiceStep {
        if (!live(round)) return VoiceStep.NONE
        return deliver(text.ifBlank { partial })
    }

    /** "Done" or the microphone while listening. */
    fun finish(): VoiceStep {
        return when (phase) {
            // Nothing can have been heard yet. Do not wait for a recognizer that is not ready.
            VoicePhase.PREPARING -> deliver(partial).copy(cancelRecognizer = true)
            VoicePhase.LISTENING, VoicePhase.FINISHING -> {
                phase = VoicePhase.FINISHING
                VoiceStep(stopRecognizer = true, armTimeout = true)
            }
            else -> VoiceStep.NONE
        }
    }

    /** The final result did not come in time. Send the last partial one. */
    fun timeout(round: Int): VoiceStep {
        if (!live(round) || phase != VoicePhase.FINISHING) return VoiceStep.NONE
        return deliver(partial).copy(cancelRecognizer = true)
    }

    /** Whatever was heard is thrown away. */
    fun cancel(): VoiceStep {
        val wasOpen = phase != VoicePhase.IDLE && phase != VoicePhase.DONE
        phase = VoicePhase.DONE
        sent = true
        partial = ""
        return if (wasOpen) VoiceStep(cancelRecognizer = true, close = true) else VoiceStep(close = true)
    }

    fun error(round: Int, kind: VoiceError): VoiceStep {
        if (!live(round)) return VoiceStep.NONE
        return when {
            kind == VoiceError.NO_MATCH -> deliver(partial)
            kind == VoiceError.RETRY && offline && !retried &&
                !(phase == VoicePhase.FINISHING && partial.isNotBlank()) -> {
                retried = true
                offline = false
                phase = VoicePhase.PREPARING
                VoiceStep(show = VoiceShow.PREPARING, startOffline = false)
            }
            // The user already asked to stop, so what was heard is still worth sending.
            phase == VoicePhase.FINISHING && partial.isNotBlank() -> deliver(partial)
            else -> {
                phase = VoicePhase.IDLE
                VoiceStep(show = VoiceShow.FAILED, cancelRecognizer = true)
            }
        }
    }

    /** The recognizer could not start at all. */
    fun failed(round: Int): VoiceStep = error(round, VoiceError.FAIL)

    private fun deliver(text: String): VoiceStep {
        if (sent) return VoiceStep.NONE
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            phase = VoicePhase.IDLE
            return VoiceStep(show = VoiceShow.NO_SPEECH)
        }
        sent = true
        phase = VoicePhase.DONE
        return VoiceStep(commit = trimmed, close = true)
    }
}
