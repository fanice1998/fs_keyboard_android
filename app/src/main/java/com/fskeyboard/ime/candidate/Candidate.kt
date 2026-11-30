package com.fskeyboard.ime.candidate

internal enum class CandidateSource {
    RIME,
    SYNTHETIC,

    /**
     * Offered with nothing being composed. It uses no syllables.
     * A Han word is the next word after the caret; anything else is a learned symbol.
     */
    SUGGESTION,

    /**
     * The clipboard chip. [Candidate.text] is only the short label.
     * The paste uses the offer cached by the controller.
     */
    CLIPBOARD,

    /**
     * The update chip the keyboard-open release check offers.
     * [Candidate.text] is the label drawn on the chip. A tap starts the
     * APK download instead of typing into the field.
     */
    UPDATE,

    /**
     * The one-time passcode chip extracted from the clipboard (SMS/email).
     * [Candidate.text] is the display label (e.g. "驗證碼 123456").
     * A tap commits only the digits, not the whole clipboard text.
     * The controller caches the [com.fskeyboard.ime.otp.OtpCode].
     */
    OTP,
}

/**
 * [engineIndex] is the zhuyin engine's index before reranking.
 * A candidate keeps that index so [com.fskeyboard.ime.engine.ZhuyinEngine.select]
 * can apply the choice.
 * A candidate invented by a reranker uses a negative index and [CandidateSource.SYNTHETIC].
 * [span] is how many syllables, from the front of the composition, the candidate uses.
 * [reading] is the lexicon reading it was found under; empty for one the lexicon did not give.
 * [clipboardImageUri] is set only for an image clipboard chip, so the row can draw a preview.
 */
internal data class Candidate(
    val text: String,
    val comment: String = "",
    val engineIndex: Int,
    val source: CandidateSource =
        if (engineIndex >= 0) CandidateSource.RIME else CandidateSource.SYNTHETIC,
    val span: Int = 1,
    val reading: String = "",
    val clipboardImageUri: String? = null,
    /** Unmatched onset, medial, or vowel. Lower is a fuller reading. */
    val extra: Int = 0,
    /**
     * A longer lexicon word on the left of the homophone row.
     * [text] is the whole predicted word a tap commits. The chip draws that Hanzi.
     */
    val completion: Boolean = false,
    /** Typed bopomofo for this prediction. The chip does not draw it. */
    val labelReading: String = "",
    /** Predicted characters after the typed part. The chip draws [text], not this tail. */
    val labelTail: String = "",
    /** The chip text is the typed bopomofo. Enter still prefers a Hanzi candidate. */
    val literal: Boolean = false,
)

/** The chip Enter commits: it covers every open syllable and is not the prediction. */
internal fun Candidate.coversOpenSyllables(openSyllables: Int): Boolean {
    return openSyllables > 0 &&
        !completion &&
        !literal &&
        source != CandidateSource.CLIPBOARD &&
        source != CandidateSource.OTP &&
        text.isNotEmpty() &&
        span == openSyllables
}

/** Index of the chip drawn with the accent. -1 when this row has nothing to emphasize. */
internal fun accentIndex(candidates: List<Candidate>, openSyllables: Int): Int {
    if (openSyllables > 0) return candidates.indexOfFirst { it.coversOpenSyllables(openSyllables) }
    return candidates.indexOfFirst {
        it.source != CandidateSource.CLIPBOARD &&
            it.source != CandidateSource.OTP &&
            !it.completion &&
            it.text.isNotEmpty()
    }
}

/** Every chip shows its Hanzi, including the prediction. A comment stays on the same label. */
internal fun Candidate.visibleLabel(): String {
    return if (comment.isEmpty()) text else "$text $comment"
}
