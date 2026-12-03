package com.fskeyboard.ime.selection

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidatePreference
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.candidate.WordContinuations
import com.fskeyboard.ime.engine.ChiaKeyFrame

/**
 * Replaceable zhuyin row proposal.
 * [CandidateController] calls [propose] and then publishes the row.
 * A later ranker can replace [ChiaKeySelectionEngine] without owning the editor.
 */
internal interface SelectionEngine {
    fun propose(frame: ChiaKeyFrame, context: SelectionContext): SelectionResult
}

/**
 * What the open composition already knows when it asks for a row.
 * [recentText] is committed text the row may condition on (editor text when 靈犀 is
 * resident, otherwise the keyboard's recent commits).
 * [userPreference] is the same object publish uses for rank steps. [propose] does not
 * apply those steps: [com.fskeyboard.ime.candidate.CandidatePresenter] does, after this
 * returns, so a locked row is not sorted twice.
 * [rankLocked] asks the engine to leave its own order alone. 靈犀 also locks the result.
 */
internal data class SelectionContext(
    val reading: List<SyllableReading>,
    val recentText: String,
    val userPreference: CandidatePreference,
    val continuations: WordContinuations?,
    val rankLocked: Boolean,
)

/**
 * The row [propose] wants published.
 * [engineIndex] on each [Candidate] is unchanged from the source that produced it:
 * a ChiaKey frame row keeps its index for [com.fskeyboard.ime.engine.ZhuyinEngine.select],
 * and a synthetic row keeps a negative index.
 * [hint] is the untyped tail the bubble draws. [reorder] is set only when 靈犀 ran.
 */
internal data class SelectionResult(
    val candidates: List<Candidate>,
    val rankLocked: Boolean,
    val hint: String = "",
    val reorder: String? = null,
)
