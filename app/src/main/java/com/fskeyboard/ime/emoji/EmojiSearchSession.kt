package com.fskeyboard.ime.emoji

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidateSource
import com.fskeyboard.ime.candidate.CandidateUiState
import com.fskeyboard.ime.candidate.ImeUiState
import com.fskeyboard.ime.compose.ZhuyinCompositionSession
import com.fskeyboard.ime.compose.ZhuyinHost
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.KeyPrior
import com.fskeyboard.ime.keyboard.ZhuyinCorrector
import com.fskeyboard.ime.selection.Decoder
import com.fskeyboard.ime.selection.ZhuyinSelection

/**
 * Typing in the emoji search. Zhuyin is composed and picked like anywhere else, by a composition of its
 * own whose text ends here: nothing typed in the search reaches the field, the records for training or
 * the learned words. While it is open the keyboard underneath stays on its emoji page.
 *
 * One row takes turns. While bopomofo is open it holds the words to pick, and otherwise the emoji for
 * [text], or with nothing typed the ones used lately.
 */
internal class EmojiSearchSession(
    decoder: Decoder?,
    corrector: ZhuyinCorrector? = null,
    correctionEnabled: () -> Boolean = { true },
    private val prior: KeyPrior? = null,
    /** The emoji for a word, the best first. */
    private val find: (String) -> List<String>,
    /** What to offer before anything is typed. */
    private val recent: () -> List<String>,
    /** Said when a word has no emoji. */
    private val nothingFound: String,
    /** Something on screen changed. */
    private val onChange: () -> Unit,
    /** An emoji goes into the field. The search stays open for the next one. */
    private val onPick: (String) -> Unit,
    /** Back to the emoji page. */
    private val onExit: () -> Unit,
) {
    var open = false
        private set

    /** The words picked or typed so far, without the bopomofo still open. */
    private val text = StringBuilder()
    private var letters = KeyboardMode.ZHUYIN
    private var row = EngineSnapshot()

    /** The emoji for [foundFor]. Null after anything they depend on changed. */
    private var found: List<String>? = null
    private var foundFor = ""

    private val zhuyin = ZhuyinCompositionSession(
        following = { emptyList() },
        selection = ZhuyinSelection(decoder),
        decoder = decoder,
        corrector = corrector,
        correctionEnabled = correctionEnabled,
        keyPrior = prior,
        host = object : ZhuyinHost {
            override fun mode(): KeyboardMode = letters
            override fun commit(text: String) = append(text)
            override fun apply(snapshot: EngineSnapshot) {
                row = snapshot
                onChange()
            }
            override fun edit(block: () -> Unit) = block()
            override fun promote(candidate: Candidate) = Unit
            override fun rememberPhrase(candidate: Candidate) = Unit
            override fun savePreference() = Unit
            override fun createdMatching(reading: String): List<Candidate> = emptyList()
            override fun refreshIdleSuggestions() = Unit
        },
    )

    /** Opens an empty search on the letters the emoji page was opened from. */
    fun open(base: KeyboardMode) {
        letters = if (base == KeyboardMode.LATIN) KeyboardMode.LATIN else KeyboardMode.ZHUYIN
        clear()
        open = true
        onChange()
    }

    /** Forgets the search. The caller shows what comes next. */
    fun close() {
        open = false
        clear()
    }

    private fun clear() {
        zhuyin.dropChain()
        row = EngineSnapshot()
        text.setLength(0)
        found = null
    }

    /** The words or the list of emoji arrived after the search was opened. */
    fun reload() {
        if (!open) return
        found = null
        if (zhuyin.hasComposition) zhuyin.reload() else onChange()
    }

    fun nextKeyPrior(): Map<String, Float>? = if (letters == KeyboardMode.ZHUYIN) zhuyin.nextKeyPrior() else null

    fun nextTouchPrior(): Map<String, Float>? = if (letters == KeyboardMode.ZHUYIN) zhuyin.nextTouchPrior() else null

    /** Whether delete still has something to take, so a held key knows when to stop. */
    fun canDelete(): Boolean = zhuyin.hasComposition || text.isNotEmpty()

    /** Every key of the search. None is passed on, so an unknown one does nothing. */
    fun onKey(action: KeyAction) {
        when (action) {
            is KeyAction.Bopomofo -> zhuyin.onKey(action)
            is KeyAction.Character -> {
                append(action.value.toString())
                onChange()
            }
            KeyAction.Space -> if (!zhuyin.onSpace() && text.isNotEmpty() && text.last() != ' ') {
                append(" ")
                onChange()
            }
            KeyAction.Backspace -> delete()
            KeyAction.Enter -> if (!zhuyin.onEnter()) emoji().firstOrNull()?.let(::pick)
            KeyAction.NextKeyboard -> switchLetters(
                if (letters == KeyboardMode.ZHUYIN) KeyboardMode.LATIN else KeyboardMode.ZHUYIN,
            )
            is KeyAction.SetMode -> when {
                action.mode == KeyboardMode.EMOJI -> onExit()
                action.mode.isLetters -> switchLetters(action.mode)
            }
            else -> Unit
        }
    }

    fun onCandidate(candidate: Candidate) {
        if (candidate.source == CandidateSource.EMOJI) pick(candidate.text) else zhuyin.acceptCandidate(candidate)
    }

    /** The order stays until something else is searched: the emoji must not move from under the finger. */
    private fun pick(emoji: String) = onPick(emoji)

    private fun delete() {
        if (zhuyin.onBackspace() || text.isEmpty()) return
        text.setLength(text.offsetByCodePoints(text.length, -1))
        onChange()
    }

    private fun switchLetters(next: KeyboardMode) {
        if (next == letters) return
        zhuyin.finish()
        letters = next
        onChange()
    }

    private fun append(more: String) {
        if (text.length + more.length <= MAX_LENGTH) text.append(more)
    }

    private fun emoji(): List<String> {
        val query = text.toString().trim()
        found?.let { if (foundFor == query) return it }
        foundFor = query
        return (if (query.isEmpty()) recent() else find(query)).also { found = it }
    }

    /** What to show while [under], the emoji page, waits for the search to end. */
    fun ui(under: ImeUiState): ImeUiState {
        val composing = zhuyin.hasComposition
        val candidates = if (composing) {
            CandidateUiState(row.candidates, openSyllables = zhuyin.openSyllables)
        } else {
            val emoji = emoji().map { Candidate(text = it, source = CandidateSource.EMOJI, span = 0) }
            CandidateUiState(emoji, message = if (emoji.isEmpty() && text.isNotBlank()) nothingFound else "")
        }
        return under.copy(
            mode = letters,
            base = letters,
            candidates = candidates,
            hasUnconfirmedText = composing,
            preview = text.toString() + zhuyin.previewComposing + zhuyin.previewReading,
            emojiSearch = true,
        )
    }

    private companion object {
        /** More than any word in the list. */
        const val MAX_LENGTH = 40
    }
}
