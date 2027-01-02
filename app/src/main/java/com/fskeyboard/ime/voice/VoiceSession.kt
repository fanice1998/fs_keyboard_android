package com.fskeyboard.ime.voice

/** What the screen says. */
internal enum class VoiceShow { PREPARING, SPEAK, WORKING, NO_SPEECH, FAILED }

internal enum class VoicePhase { IDLE, PREPARING, LISTENING, FINISHING, DONE }

/**
 * What the owner must do after an event. A null field means "leave it".
 * [start] starts a recognizer after [startDelayMs]. [timeoutMs] is how long to wait before
 * [VoiceSession.timeout]. [worked] is a way that really heard something, worth remembering.
 * [failure] comes with [VoiceShow.FAILED]. [commit] is sent once, then [close] leaves the screen.
 */
internal data class VoiceStep(
    val show: VoiceShow? = null,
    val partial: String? = null,
    val start: VoicePlan? = null,
    val startDelayMs: Long = 0L,
    val stopRecognizer: Boolean = false,
    val cancelRecognizer: Boolean = false,
    val timeoutMs: Long? = null,
    val worked: VoicePlan? = null,
    val failure: VoiceFailure? = null,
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
 *
 * A failure before anything was heard is not shown. The round tries the next way by itself and
 * the screen stays on "preparing", until every way in the list has failed.
 */
internal class VoiceSession {
    var phase: VoicePhase = VoicePhase.IDLE
        private set
    var round: Int = 0
        private set

    private var partial = ""
    private var sent = false
    private var plans: List<VoicePlan> = emptyList()
    private var planIndex = 0
    private var triedAgain = false
    private var worked = false
    private val tries = ArrayList<Pair<VoicePlan, Int>>()

    /** Ways that cannot do the language. They go last in later rounds. */
    private val hopeless = HashSet<VoicePlan>()

    private val own: Boolean get() = plans.getOrNull(planIndex) == VoicePlan.OWN

    private fun live(round: Int): Boolean {
        return round == this.round &&
            (phase == VoicePhase.PREPARING || phase == VoicePhase.LISTENING || phase == VoicePhase.FINISHING)
    }

    /** A new round over [ways], best first. Anything still running from before is now stale. */
    fun begin(ways: List<VoicePlan>): VoiceStep {
        round += 1
        partial = ""
        sent = false
        worked = false
        triedAgain = false
        planIndex = 0
        tries.clear()
        plans = ways.distinct().sortedBy { it in hopeless }
        val first = plans.firstOrNull() ?: return fail()
        phase = VoicePhase.PREPARING
        return VoiceStep(
            show = VoiceShow.PREPARING,
            partial = "",
            start = first,
            timeoutMs = ANSWER_WAIT_MS,
            cancelRecognizer = true,
        )
    }

    fun ready(round: Int): VoiceStep {
        if (!live(round) || phase != VoicePhase.PREPARING) return VoiceStep.NONE
        phase = VoicePhase.LISTENING
        return VoiceStep(show = VoiceShow.SPEAK)
    }

    fun partial(round: Int, text: String): VoiceStep {
        if (!live(round) || text.isBlank()) return VoiceStep.NONE
        partial = text
        // Some services never say that they are ready.
        val show = if (phase == VoicePhase.PREPARING) VoiceShow.SPEAK else null
        if (show != null) phase = VoicePhase.LISTENING
        return VoiceStep(show = show, partial = text, worked = noteWorked())
    }

    fun endOfSpeech(round: Int): VoiceStep {
        if (!live(round) || phase != VoicePhase.LISTENING) return VoiceStep.NONE
        phase = VoicePhase.FINISHING
        // The microphone is closed now, so the screen must not go on inviting speech. A service
        // that never sends the final result must not leave the screen waiting either.
        return VoiceStep(show = VoiceShow.WORKING, timeoutMs = if (own) OWN_WAIT_MS else RESULT_WAIT_MS)
    }

    fun results(round: Int, text: String): VoiceStep {
        if (!live(round)) return VoiceStep.NONE
        val good = if (text.isNotBlank()) noteWorked() else null
        return deliver(text.ifBlank { partial }).copy(worked = good)
    }

    /** "Done" or the microphone while listening. */
    fun finish(): VoiceStep {
        return when (phase) {
            // Nothing can have been heard yet. Do not wait for a recognizer that is not ready.
            VoicePhase.PREPARING -> deliver(partial).copy(cancelRecognizer = true)
            VoicePhase.LISTENING, VoicePhase.FINISHING -> {
                phase = VoicePhase.FINISHING
                VoiceStep(show = VoiceShow.WORKING, stopRecognizer = true, timeoutMs = if (own) OWN_WAIT_MS else DONE_WAIT_MS)
            }
            else -> VoiceStep.NONE
        }
    }

    /** Nothing came in time: no answer to a start, or no final result. */
    fun timeout(round: Int): VoiceStep {
        if (!live(round)) return VoiceStep.NONE
        return when (phase) {
            VoicePhase.PREPARING -> next(VoiceCode.NO_ANSWER)
            VoicePhase.FINISHING -> deliver(partial).copy(cancelRecognizer = true)
            else -> VoiceStep.NONE
        }
    }

    /** Whatever was heard is thrown away. */
    fun cancel(): VoiceStep {
        val wasOpen = phase != VoicePhase.IDLE && phase != VoicePhase.DONE
        phase = VoicePhase.DONE
        sent = true
        partial = ""
        return if (wasOpen) VoiceStep(cancelRecognizer = true, close = true) else VoiceStep(close = true)
    }

    /** [code] is the recognizer's own number, or one of [VoiceCode]. */
    fun error(round: Int, code: Int): VoiceStep {
        if (!live(round)) return VoiceStep.NONE
        // What was already heard is worth more than an error message or another start.
        if (partial.isNotBlank()) return deliver(partial)
        // The microphone was open and nobody spoke. Before that it is a failed start like any other.
        if (VoiceCode.nothingHeard(code) && phase != VoicePhase.PREPARING) return deliver("")
        // The user has stopped talking, so listening again would hear nothing.
        if (phase == VoicePhase.FINISHING) {
            note(code)
            return fail()
        }
        return next(code)
    }

    private fun noteWorked(): VoicePlan? {
        if (worked) return null
        worked = true
        return plans.getOrNull(planIndex)
    }

    private fun note(code: Int) {
        val plan = plans[planIndex]
        tries += plan to code
        if (VoiceCode.language(code)) hopeless += plan
    }

    /** The same way once more when the trouble may pass, otherwise the next one. */
    private fun next(code: Int): VoiceStep {
        note(code)
        if (VoiceCode.passing(code) && !triedAgain) {
            triedAgain = true
        } else {
            triedAgain = false
            planIndex += 1
        }
        val silent = tries.count { it.second == VoiceCode.NO_ANSWER }
        val plan = plans.getOrNull(planIndex)
        if (plan == null || tries.size >= MAX_TRIES || silent >= MAX_SILENT) return fail()
        phase = VoicePhase.PREPARING
        // The old recognizer lets go of the microphone a moment after it is destroyed. Starting
        // in the same breath is answered with "busy".
        val delay = if (triedAgain) AGAIN_DELAY_MS else NEXT_DELAY_MS
        return VoiceStep(
            show = VoiceShow.PREPARING,
            start = plan,
            startDelayMs = delay,
            timeoutMs = delay + ANSWER_WAIT_MS,
            cancelRecognizer = true,
        )
    }

    private fun fail(): VoiceStep {
        phase = VoicePhase.IDLE
        return VoiceStep(show = VoiceShow.FAILED, failure = VoiceFailure(tries.toList()), cancelRecognizer = true)
    }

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

    companion object {
        /** After the user pressed done. */
        const val DONE_WAIT_MS = 3_000L

        /** After the recognizer heard the end by itself. An online result can take longer. */
        const val RESULT_WAIT_MS = 8_000L

        /** The phone is still at work on what was said, and nothing else would finish it. A slow one needs longer after a long speech. */
        const val OWN_WAIT_MS = 20_000L

        /** For a start to be answered at all. */
        const val ANSWER_WAIT_MS = 4_000L

        const val AGAIN_DELAY_MS = 400L
        const val NEXT_DELAY_MS = 200L

        const val MAX_TRIES = 6
        const val MAX_SILENT = 2
    }
}
