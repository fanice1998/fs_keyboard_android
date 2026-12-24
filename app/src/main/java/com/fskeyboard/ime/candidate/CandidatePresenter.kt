package com.fskeyboard.ime.candidate

import android.util.Log
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.latency.KeyStages

/**
 * Orders one snapshot and hands it to the bar, all on the key thread.
 *
 * A row the selection engine ranked itself ([EngineSnapshot.rankLocked]) is shown as it is.
 * Every other row gets the user's preference, then the length bands. The candidates are not
 * copied, so [Candidate.engineIndex] stays the value the engine expects.
 */
internal class CandidatePresenter(
    private val preference: CandidatePreference,
    private val closed: () -> Boolean,
    private val dropUnusedHabits: () -> Boolean,
    private val savePreference: () -> Unit,
    private val onPresented: (List<Candidate>) -> Unit,
) {
    var presented: List<Candidate> = emptyList()
        private set

    fun show(candidates: List<Candidate>) {
        presented = candidates
    }

    fun publish(snapshot: EngineSnapshot?, mode: KeyboardMode, base: KeyboardMode) {
        if (closed()) return
        if (snapshot != null) {
            val shown = when {
                mode == KeyboardMode.ZHUYIN || mode == KeyboardMode.HANDWRITING -> snapshot.candidates
                mode == KeyboardMode.LATIN || (mode.isSymbols && base == KeyboardMode.LATIN) ->
                    snapshot.candidates
                else -> emptyList()
            }
            if (mode == KeyboardMode.ZHUYIN && preference.remembersAny()) {
                if (preference.noteShown(shown, dropUnusedHabits())) savePreference()
            }
            val rankStart = System.nanoTime()
            presented = if (snapshot.rankLocked) shown else prefer(shown, snapshot.readingSyllables)
            // logd is a binder call. A line on every key holds the frame that shows that key.
            // Unit tests throw from the Log stub. A slow lookup must still publish.
            if (snapshot.decodeMillis >= SLOW_LOOKUP_MS) {
                runCatching {
                    Log.i(TAG, "latency lookup=${snapshot.decodeMillis}ms candidates=${snapshot.candidates.size}")
                }
            }
            KeyStages.noteRank(System.nanoTime() - rankStart)
        }
        onPresented(presented)
    }

    /** Preference, then length bands. */
    private fun prefer(items: List<Candidate>, syllables: Int): List<Candidate> {
        return LengthBand.order(preference.apply(items), syllables, preference::isCreated)
    }

    private companion object {
        const val TAG = "FsKeyboard"
        const val SLOW_LOOKUP_MS = 5L
    }
}
