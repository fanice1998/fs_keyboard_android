package com.fskeyboard.ime.compose

import com.fskeyboard.ime.candidate.BopomofoChain
import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.coversOpenSyllables
import com.fskeyboard.ime.lingxi.LINGXI_CANDIDATE
import com.fskeyboard.ime.lingxi.LINGXI_KEY_BUDGET_NS
import com.fskeyboard.ime.lingxi.LingxiSlot
import com.fskeyboard.ime.lingxi.withoutOpenReading
import com.fskeyboard.ime.candidate.CandidateSource
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.candidate.ZhuyinComposition
import com.fskeyboard.ime.engine.ChiaKeyFrame
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.engine.ZhuyinEngine
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.ZhuyinClass
import com.fskeyboard.ime.keyboard.ZhuyinCorrector
import com.fskeyboard.ime.keyboard.ZhuyinPhonology
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.latency.KeyStages
import com.fskeyboard.ime.latency.Phase0Timing
import com.fskeyboard.ime.lexicon.Lexicon
import com.fskeyboard.ime.selection.SelectionResult
import com.fskeyboard.ime.selection.StableFront

private const val ZHUYIN_SUPPLEMENT_LIMIT = 8

/** One composition. A key that is not bopomofo returns false and the controller continues. */
internal interface Composer {
    fun onKey(action: KeyAction): Boolean
}

/** What the zhuyin session still asks the controller to do. Field writes go through [com.fskeyboard.ime.session.EditorSession]. */
internal interface ZhuyinHost {
    fun mode(): KeyboardMode
    fun commit(text: String)
    fun apply(snapshot: EngineSnapshot)
    fun edit(block: () -> Unit)
    fun promote(candidate: Candidate)
    fun rememberPhrase(candidate: Candidate)
    fun savePreference()
    fun createdMatching(reading: String): List<Candidate>
    fun refreshIdleSuggestions()

    /** Committed text before the caret, for the select model. Empty in tests that do not type into a field. */
    fun committedContext(): String = ""

    /** Text this keyboard just sent into the field, newest last, for the selection record. Not read from the field. */
    fun recentCommitted(): String = ""

    /** Device log for the key-to-row clock. Tests leave this empty. */
    fun lingxiLine(message: String) {}

    /**
     * The row for [reading], or the ChiaKey frame rows when [reading] is empty.
     * The controller calls [com.fskeyboard.ime.selection.SelectionEngine.propose] and returns it.
     */
    fun propose(
        frame: ChiaKeyFrame,
        reading: List<SyllableReading>,
        rankLocked: Boolean,
    ): SelectionResult

    /** The bopomofo key clock, so a 靈犀 deadline still starts where the key started. */
    fun noteKeyStarted(nanos: Long) {}

    /** Stores a 靈犀 pick under its reading. Partial-lexicon rows do not call this. */
    fun rememberSelection(candidate: Candidate) {}

    /** Clears the bubble tail. Remembered 靈犀 picks stay for this field. */
    fun resetSelection() {}

    /** A pick or a clear changed the reading, so a background reorder for the old one is stale. */
    fun invalidateSelection() {}

    /** The next [propose] comes from a delete key: look up the typed reading only, no neighbour-key readings. */
    fun noteDeleting() {}

    /** True from the touch on the delete key until the finger lifts. */
    fun deleteKeyDown(): Boolean = false
}

/**
 * Bopomofo composition for one field.
 * [com.fskeyboard.ime.keyboard.ZhuyinComposer] is the syllable buffer, not this type.
 * English composition stays on the controller.
 */
internal class ZhuyinCompositionSession(
    private val engine: ZhuyinEngine,
    private val lexicon: Lexicon,
    private val host: ZhuyinHost,
    private val lingxi: LingxiSlot? = null,
    /** Layer 1 mistyped-key repair. Null leaves the typed keys alone. */
    private val corrector: ZhuyinCorrector? = null,
    private val correctionEnabled: () -> Boolean = { true },
    /** Layer 2: which key is likely next. Null gives no prior. */
    private val keyPrior: com.fskeyboard.ime.keyboard.KeyPrior? = null,
    /** Layer 3: the local touch record learns which key a touch was meant for. Null records nothing. */
    private val touchLog: com.fskeyboard.ime.keyboard.TouchLog? = null,
    /** The local selection record for training. Null records nothing. */
    private val selectionLog: com.fskeyboard.ime.keyboard.SelectionLog? = null,
    /** Redoes the full selection once deleting stops. Null never redoes it. */
    private val settle: DeleteSettle? = null,
    /** Shows the engine's own sentence once typing pauses. Null leaves every row as the engine gave it. */
    private val pause: DeleteSettle? = null,
) : Composer {
    /** Keeps the front of a long sentence still between pauses. */
    private val stable: StableFront? = pause?.let { StableFront() }
    private var deleting = false

    /** This delete is a repeat of a hold: change the reading, look nothing up and show no candidates. */
    private var held = false

    /** A held delete left the row empty. [refreshAfterHold] or the next lookup fills it. */
    private var rowOwed = false

    /** The [settle] time passed while the finger was still down. [deleteReleased] redoes this reading. */
    private var redoOwed: List<SyllableReading>? = null
    private val composition = ZhuyinComposition()
    private var frame = ChiaKeyFrame.parse("")

    /**
     * Syllables typed without a tone between them.
     * While [holdingSentence] is set, this chain is the whole reading and the engine
     * no longer owns those keys. One open syllable still goes to the engine, so the
     * next initial continues in that walker.
     * A finished one-syllable tone is copied into [pendingTone] before its chain is
     * released. The next syllable keeps that tone on [enginePrefix] until the whole
     * composition is held. [mirrored] is the open chain's engine keys.
     * [enginePrefixKeys] counts keys already in the engine for [enginePrefix].
     * [chosenPrefix] is Hanzi already tapped while bopomofo is still open. It stays
     * in front of [chain]. A tap that leaves only Hanzi writes them at once.
     * [chosenSpans] records the bopomofo that produced each of those Hanzi, latest last,
     * so backspace can put that reading back in front of whatever is still open.
     */
    private val chain = BopomofoChain()
    private var holdingSentence = false
    private var mirrored = 0
    private val enginePrefix = ArrayList<SyllableReading>()
    private var enginePrefixKeys = 0
    private var pendingTone: List<SyllableReading> = emptyList()
    private var pendingToneText = ""
    private val chosenPrefix = StringBuilder()
    private val chosenSpans = ArrayList<ChosenSpan>()

    /**
     * The last repair: the keys as typed, and the chain the repair left. It only counts
     * while the chain still equals [Correction.fixed]; any other edit drops it.
     * The next key starts again from the typed keys, so a repair made before the
     * syllable was finished can change its mind. [declined] is set when the user backspaced
     * a repair away; no more repairs until the composition is empty.
     */
    private var correction: Correction? = null
    private var declined = false

    private var keyStartedNs = 0L
    private var servedByLingxi = false
    private var lastReorder = "skip"

    var previewComposing: String = ""
        private set
    var previewReading: String = ""
        private set

    /** Untyped tail of a lexicon word. Drawn on the bubble only. */
    var previewHint: String = ""
        private set

    /** Syllables still open. The candidate row uses this to accent the chip Enter commits. */
    var openSyllables: Int = 0
        private set

    private var offeredHint = ""

    /** For the selection record: text sent before this composition began, the row's first sentence, and the taps. */
    private var recordContext: String? = null
    private var recordFirst: String? = null
    private var recordPicks = 0
    private var shownCandidates: List<Candidate> = emptyList()

    /** The last recorded line, in memory only, and whether the commit now running is its own. */
    private val fix = SelectionFix()
    private var ownCommit = false

    val hasComposition: Boolean
        get() = frame.active || holdingSentence || !chain.isEmpty || pendingTone.isNotEmpty() ||
            chosenPrefix.isNotEmpty()

    /**
     * How likely each zhuyin key is next, from the syllable still open in the chain.
     * Cached per open syllable, so it is a lookup per touch.
     */
    fun nextKeyPrior(): Map<String, Float>? = keyPrior?.weights(chain.openBody())

    fun pendingText(): String = composition.pending.text

    fun pendingCaret(): Int = composition.pending.caret

    fun chosenTextLength(): Int = composition.chosenText.length

    fun compositionLength(): Int = composition.text.length

    fun movePendingCaret(next: Int) {
        composition.pending.moveCaret(next)
    }

    fun resetEngine() {
        engine.reset()
    }

    fun clearFrame() {
        frame = ChiaKeyFrame.parse("")
    }

    /** Drops the chain and the unused syllable buffer. The engine frame stays. */
    fun cancelSettle() {
        settle?.cancel()
        pause?.cancel()
    }

    fun dropChain() {
        composition.clear()
        clearChain()
    }

    override fun onKey(action: KeyAction): Boolean {
        if (action !is KeyAction.Bopomofo) return false
        settle?.cancel()
        if (host.mode() != KeyboardMode.ZHUYIN) return false
        if (!engine.ready) return true
        keyStartedNs = System.nanoTime()
        if (selectionLog?.recording == true && recordContext == null) recordContext = host.recentCommitted()
        val glyph = action.label.firstOrNull() ?: return true
        // The preview keeps the typed bopomofo and tone marks until a candidate is tapped.
        // The router gap stops here so compose is only the append.
        KeyStages.finishRouterGap()
        val composeStart = System.nanoTime()
        val priorSize = chain.size
        restoreTypedKeys()
        val held = chain.append(glyph, action.nearby)
        if (held) {
            holdingSentence = true
            mergeChainSyllables()
            correctChain(closeLast = ZhuyinPhonology.classify(glyph) == ZhuyinClass.TONE)
            dropStaleCorrection(priorSize)
        }
        KeyStages.noteCompose(System.nanoTime() - composeStart)
        if (!held) {
            keyStartedNs = 0L
            return true
        }
        showHeld()
        return true
    }

    /**
     * Space while a composition is open. False when this keyboard is not holding zhuyin,
     * so the controller can commit an ASCII space.
     */
    fun onSpace(): Boolean {
        settle?.cancel()
        if (host.mode() != KeyboardMode.ZHUYIN || !hasComposition) return false
        if (chosenPrefix.isNotEmpty() && !openZhuyinSyllable()) {
            commitChosenPrefix(trailing = " ")
            host.refreshIdleSuggestions()
            return true
        }
        if (!holdingSentence && !chain.isEmpty && !chain.lastToneChosen()) {
            holdComposition(mirrored)
        }
        if (holdingSentence) {
            chain.markLevel()
            correctChain(closeLast = true)
            showHeld()
        }
        return true
    }

    /**
     * True when the key was consumed and the field text must stay.
     * [repeat] is true while the delete key is held down. Selecting words for a reading that the next
     * repeat shortens again only delays that repeat, so a repeat empties the row and
     * [refreshAfterHold] selects once for what is left.
     */
    fun onBackspace(repeat: Boolean = false): Boolean {
        settle?.cancel()
        redoOwed = null
        // A reorder still running for the longer reading must not come back into the empty row.
        if (repeat && !rowOwed) host.invalidateSelection()
        deleting = true
        held = repeat
        val consumed = try {
            backspaceKey()
        } finally {
            deleting = false
            held = false
        }
        if (!consumed && !hasComposition && fix.line != null) {
            // The controller deletes the character before the caret next.
            if (selectionLog?.recording == true && host.mode() == KeyboardMode.ZHUYIN) {
                fix.noteDelete(host.recentCommitted().lastOrNull())
            } else {
                fix.clear()
            }
        }
        if (!repeat && consumed && holdingSentence && !chain.isEmpty && settle != null) {
            val typed = chain.readings()
            settle.arm {
                // A hold is about to start. The full lookup now would only delay its first repeat.
                if (host.deleteKeyDown()) redoOwed = typed else redoAfterDelete(typed)
            }
        }
        return consumed
    }

    /** The finger left the delete key without holding it long enough to repeat. */
    fun deleteReleased() {
        val typed = redoOwed ?: return
        redoOwed = null
        redoAfterDelete(typed)
    }

    /** The hold ended: one full selection for the reading that is left. */
    fun refreshAfterHold() {
        if (!rowOwed) return
        rowOwed = false
        if (host.mode() != KeyboardMode.ZHUYIN || !hasComposition) return
        keyStartedNs = 0L
        reload()
    }

    /**
     * Deleting stopped. The row so far skipped the neighbour-key readings; redo it with them,
     * and redraw only when it differs. Does nothing if anything else touched the reading since.
     */
    private fun redoAfterDelete(typed: List<SyllableReading>) {
        if (host.mode() != KeyboardMode.ZHUYIN || !holdingSentence || chain.isEmpty) return
        if (chain.readings() != typed) return
        keyStartedNs = 0L
        val found = offer(typed)
        val rows = withCreated(chain.text, withNextWordChips(found))
        if (rows == shownCandidates) {
            servedByLingxi = false
            return
        }
        presentComposition(chain.text, found)
    }

    private fun backspaceKey(): Boolean {
        if (host.mode() != KeyboardMode.ZHUYIN) return false
        if (undoCorrection()) {
            showHeld()
            return true
        }
        if (chosenSpans.isNotEmpty() && !chain.isEmpty) {
            restoreLatestChosen()
            return true
        }
        if (holdingSentence) {
            touchLog?.markDeleted()
            chain.backspace()
            if (chain.isEmpty) {
                holdingSentence = false
                if (chosenPrefix.isNotEmpty()) commitChosenPrefix() else showFrame()
            } else {
                showHeld()
            }
            return true
        }
        if (frame.active) {
            frame = engine.handleKey(8)
            clearPendingTone()
            if (chain.isEmpty) {
                enginePrefix.clear()
                enginePrefixKeys = 0
            } else {
                touchLog?.markDeleted()
                chain.backspace()
            }
            mirrored = chain.text.length
            showFrame()
            return true
        }
        if (pendingTone.isNotEmpty()) {
            clearPendingTone()
            mirrored = 0
            showFrame()
            return true
        }
        if (chosenPrefix.isNotEmpty() && chain.isEmpty && !frame.active) {
            chosenPrefix.deleteCharAt(chosenPrefix.lastIndex)
            if (chosenPrefix.isEmpty()) {
                clearChain()
                frame = ChiaKeyFrame.parse("")
                host.apply(EngineSnapshot())
            } else {
                host.edit { presentComposition("", emptyList()) }
            }
            return true
        }
        if (hasComposition) return true
        return false
    }

    /**
     * True when Enter committed the open composition instead of the editor action.
     * With 靈犀, open bopomofo becomes the first Hanzi that covers every typed syllable.
     * The partial lexicon keeps the typed letters. The prediction stays on its own chip.
     */
    fun onEnter(): Boolean {
        if (host.mode() != KeyboardMode.ZHUYIN || !hasComposition) return false
        commitComposition()
        return true
    }

    /**
     * A partial phrase or an engine row. Clipboard and the lexicon chip are not handled here.
     * False when this candidate belongs to English or an idle suggestion.
     */
    fun acceptCandidate(candidate: Candidate): Boolean {
        settle?.cancel()
        host.invalidateSelection()
        forgetFront()
        if (candidate.source == CandidateSource.SYNTHETIC &&
            (holdingSentence || !chain.isEmpty || pendingTone.isNotEmpty())
        ) {
            acceptPartial(candidate)
            return true
        }
        if (frame.active && candidate.engineIndex >= 0) {
            frame = engine.select(candidate.engineIndex)
            // The chain still holds the syllable select just consumed.
            enginePrefix.clear()
            enginePrefixKeys = 0
            chain.clear()
            mirrored = 0
            holdingSentence = false
            clearPendingTone()
            showFrame()
            return true
        }
        return false
    }

    /** Commits the segment on screen. Punctuation and leaving zhuyin use the same conversion as Enter. */
    fun finish() {
        commitComposition()
    }

    /**
     * Writes the open composition.
     * 靈犀 replaces the bopomofo with a covering Hanzi. The partial lexicon keeps the letters.
     * [acceptPartial] edits on its own, so this does not wrap that call in [ZhuyinHost.edit].
     */
    private fun commitComposition() {
        settle?.cancel()
        if (holdingSentence && correctChain(closeLast = true)) showHeld()
        refreshAfterHold()
        val reading = if (!chain.isEmpty) chain.text else pendingToneText
        if (reading.isNotEmpty() && lingxi?.engine != null) {
            val target = shownCandidates.firstOrNull { it.coversOpenSyllables(openSyllableCount()) }
            if (target != null) {
                acceptPartial(target, manual = false)
                return
            }
        }
        val text = chosenPrefix.toString() + reading
        host.edit {
            clearChain()
            frame = ChiaKeyFrame.parse("")
            if (text.isNotEmpty()) host.commit(text)
            engine.reset()
            host.apply(EngineSnapshot())
        }
    }

    private fun openSyllableCount(): Int {
        return when {
            !chain.isEmpty -> chain.size
            pendingTone.isNotEmpty() -> pendingTone.size
            else -> 0
        }
    }

    fun reload() {
        if (holdingSentence || !chain.isEmpty) showHeld() else showFrame()
    }

    fun afterPartialLexicon() {
        when {
            holdingSentence -> showHeld()
            !chain.isEmpty && !chain.lastToneChosen() -> showFrame()
            pendingTone.isNotEmpty() -> showFrame()
        }
    }

    private fun showFrame() {
        if (frame.committed.isNotEmpty()) {
            val text = frame.committed
            frame = ChiaKeyFrame.parse("")
            clearChain()
            host.commit(text)
            engine.acknowledge()
            host.apply(EngineSnapshot())
            return
        }
        val typedReading = when {
            !chain.isEmpty -> chain.text
            pendingToneText.isNotEmpty() -> pendingToneText
            else -> ""
        }
        if (typedReading.isNotEmpty() || chosenPrefix.isNotEmpty()) {
            if (frame.composing.isNotEmpty()) frame = frame.copy(composing = "")
            val readings = if (!chain.isEmpty) chain.readings() else pendingTone
            val offered = if (readings.isEmpty()) emptyList() else offer(readings)
            presentComposition(typedReading, offered)
            return
        }
        val engineCandidates = host.propose(frame, emptyList(), rankLocked = false).candidates
        val toneOffer = engineCandidates.isEmpty() && pendingTone.isNotEmpty()
        val candidates = when {
            engineCandidates.isNotEmpty() -> engineCandidates
            toneOffer -> offer(pendingTone)
            !chain.isEmpty && !chain.lastToneChosen() -> offer(chain.readings())
            else -> emptyList()
        }
        if (chosenPrefix.isNotEmpty()) {
            if (frame.composing.isNotEmpty()) frame = frame.copy(composing = "")
            val reading = when {
                !chain.isEmpty -> chain.text
                toneOffer -> pendingToneText
                else -> ""
            }
            presentComposition(reading, if (reading.isEmpty()) emptyList() else candidates)
            return
        }
        val inline = if (toneOffer && frame.composing.isEmpty()) pendingToneText else frame.display
        val bubbleReading = when {
            !chain.isEmpty -> chain.text
            toneOffer && frame.composing.isEmpty() -> pendingToneText
            else -> frame.reading
        }
        previewComposing = frame.composing
        previewReading = bubbleReading
        previewHint = ""
        noteShown(candidates)
        host.apply(
            EngineSnapshot(
                preedit = inline,
                composingPreview = inline,
                candidates = candidates,
            ),
        )
    }

    /**
     * Joins chain syllables that only split because the phonology cannot extend one glyph
     * into the next — ㄚ is a FINAL and ㄧ a MEDIAL, so ㄚㄧㄢ arrives as ㄚ + ㄧㄢ even
     * though the lexicon knows the single syllable ㄚㄧㄢ. Only a join the Lingxi lexicon
     * holds as one complete syllable (extra == 0) is kept; the last syllable keeps its
     * tone. An earlier syllable already toned, or no engine, leaves the chain as typed.
     */
    private fun mergeChainSyllables() {
        val engine = lingxi?.engine ?: return
        val readings = chain.readings()
        if (readings.size < 2) return
        if (readings.dropLast(1).any { it.tone != ZhuyinTone.NONE }) return
        val tone = readings.last().tone
        val body = buildString { for (reading in readings) append(reading.body) }
        val hits = try {
            engine.exactHits(listOf(body + tone.mark), booleanArrayOf(!tone.chosen), includeSupplements = false)
        } catch (_: Exception) {
            return
        }
        if (hits.none { it.extra == 0 }) return
        val nearby = readings.flatMap { reading ->
            List(reading.body.length) { reading.nearby.getOrNull(it) ?: emptyList() }
        }
        chain.clear()
        chain.insertFront(listOf(SyllableReading(body, tone, nearby)))
    }

    /** The chain still holds what the last repair left, so its typed keys can come back. */
    private fun liveCorrection(): Correction? {
        val current = correction ?: return null
        if (chain.readings() == current.fixed) return current
        correction = null
        return null
    }

    /** Puts the typed keys back before the next key is added, so the repair is judged again. */
    private fun restoreTypedKeys() {
        if (chain.isEmpty) declined = false
        val current = liveCorrection() ?: return
        correction = null
        chain.clear()
        chain.insertFront(current.typed)
    }

    /** True when the open syllable(s) were rewritten. Illegal ones only, and only with a neighbour key. */
    private fun correctChain(closeLast: Boolean): Boolean {
        val fixer = corrector ?: return false
        if (declined || !correctionEnabled()) return false
        val typed = chain.readings()
        val fixed = fixer.correct(typed, closeLast) ?: return false
        chain.clear()
        chain.insertFront(fixed)
        correction = Correction(typed, chain.readings())
        return true
    }

    /**
     * Only the key that made a repair may be backspaced back to the typed keys.
     * When every changed syllable lies before the one this key touched, the repair is
     * older: keep the repaired reading and let backspace delete the last key.
     */
    private fun dropStaleCorrection(priorSize: Int) {
        val current = correction ?: return
        val from = (priorSize - 1).coerceAtLeast(0)
        val fresh = current.typed.size != current.fixed.size ||
            current.fixed.indices.any { it >= from && current.typed[it] != current.fixed[it] }
        if (!fresh) correction = null
    }

    /**
     * After a declined repair the preview keeps the typed keys, but closed illegal syllables
     * are looked up with the corrector's best swap so the row can still convert the sentence.
     * A result that changes the syllable count is ignored, so spans stay in step with the chain.
     */
    private fun readingForLookup(readings: List<SyllableReading>): List<SyllableReading> {
        val fixer = corrector ?: return readings
        if (!declined || !correctionEnabled()) return readings
        val fixed = fixer.correct(readings, closeLast = false) ?: return readings
        return if (fixed.size == readings.size) fixed else readings
    }

    /** The backspace right after a repair brings the typed keys back and deletes nothing. */
    private fun undoCorrection(): Boolean {
        val current = liveCorrection() ?: return false
        correction = null
        declined = true
        chain.clear()
        chain.insertFront(current.typed)
        return true
    }

    /**
     * The held reading, underlined in the editor and shown in the bubble.
     * Engine composing text is a prediction, not the bopomofo still open.
     * Chosen Hanzi stays in front of that reading.
     */
    private fun showHeld() {
        if (frame.composing.isNotEmpty()) frame = frame.copy(composing = "")
        val readings = chain.readings()
        val lookupStart = System.nanoTime()
        val found = offer(readings)
        val lookupNanos = System.nanoTime() - lookupStart
        KeyStages.noteLookup(lookupNanos)
        // Null in production. The phase 0 harness reads the same interval noteLookup just stored.
        Phase0Timing.onLookupNanos?.invoke(lookupNanos)
        presentComposition(chain.text, found)
    }

    /**
     * Chosen Hanzi, then the bopomofo still open. [frame.composing] is not part of it.
     */
    private fun presentComposition(reading: String, candidates: List<Candidate>) {
        val hanzi = chosenPrefix.toString()
        val shown = hanzi + reading
        previewComposing = hanzi
        previewReading = reading
        previewHint = if (reading.isEmpty()) "" else offeredHint
        val gapStart = System.nanoTime()
        val rows = if (held) emptyList() else withCreated(reading, withNextWordChips(candidates))
        KeyStages.addGap(System.nanoTime() - gapStart)
        noteShown(rows)
        host.apply(
            EngineSnapshot(
                preedit = shown,
                composingPreview = shown,
                candidates = rows,
                readingSyllables = chain.size,
                rankLocked = servedByLingxi,
            ),
        )
        finishKeyClock()
        servedByLingxi = false
    }

    /**
     * Next-word chips while bopomofo is still open. The committed context is read with the
     * open reading stripped, so a trailing non-Han character does not empty [Lexicon.following].
     * Each chip is a gray completion (completion = true, so Enter skips it) whose span covers
     * every open syllable, so a tap commits the whole word and drops the unfinished reading.
     * When the typed syllables are a prefix of one of a next word's real readings, only the
     * matching words stay; when nothing matches, or no reading is known, the full list stays.
     */
    private fun withNextWordChips(candidates: List<Candidate>): List<Candidate> {
        if (chain.isEmpty) return candidates
        val syllables = chain.readings().map { it.body + it.tone.mark }
        val context = withoutOpenReading(host.committedContext(), syllables)
        val next = lexicon.following(context)
        if (next.isEmpty()) return candidates
        val partial = chain.text
        val engine = lingxi?.engine
        val matched = if (engine != null) {
            next.filter { surface -> engine.readingsOf(surface).any { it.startsWith(partial) } }
        } else {
            emptyList()
        }
        val kept = if (matched.isEmpty()) next else matched
        val have = HashSet<String>()
        for (candidate in candidates) if (candidate.completion) have += candidate.text
        val chips = ArrayList<Candidate>(kept.size)
        for (surface in kept) {
            if (!have.add(surface)) continue
            chips += Candidate(
                text = surface,
                engineIndex = LINGXI_CANDIDATE,
                source = CandidateSource.SYNTHETIC,
                span = chain.size,
                completion = true,
            )
        }
        if (chips.isEmpty()) return candidates
        return candidates + chips
    }

    /**
     * A background reorder finished for the reading still on screen. The selection engine only
     * calls this while no key, pick or clear came after the row it replaces, and the check here
     * keeps a composition that is gone from being redrawn.
     */
    fun applyDeferred(result: SelectionResult) {
        if (chain.isEmpty || host.mode() != KeyboardMode.ZHUYIN) return
        result.reorder?.let { lastReorder = it }
        show(if (stable == null) result else stable.reordered(result) ?: return)
    }

    /** Typing paused: the sentence held still so far gives way to the engine's own. */
    private fun showOwnSentence() {
        if (chain.isEmpty || host.mode() != KeyboardMode.ZHUYIN) return
        show(stable?.settle() ?: return)
    }

    private fun show(result: SelectionResult) {
        offeredHint = result.hint
        servedByLingxi = result.rankLocked
        presentComposition(chain.text, result.candidates)
    }

    private fun forgetFront() {
        pause?.cancel()
        stable?.clear()
    }

    /**
     * 靈犀 rows when the pack is resident. Otherwise the partial lexicon.
     * An unfinished next syllable keeps the previous row, so the bar does not blank mid-word.
     * The controller's [ZhuyinHost.propose] owns that lookup.
     */
    private fun offer(readings: List<SyllableReading>): List<Candidate> {
        pause?.cancel()
        if (readings.isEmpty()) {
            stable?.clear()
            // lookup used to clear the tail even when there was nothing to read.
            host.resetSelection()
            offeredHint = ""
            return emptyList()
        }
        if (held) {
            // The row is empty until the hold ends, so there is no front to keep.
            stable?.clear()
            offeredHint = ""
            return emptyList()
        }
        host.noteKeyStarted(keyStartedNs)
        if (deleting) host.noteDeleting()
        val asked = readingForLookup(readings)
        val proposed = host.propose(frame, asked, rankLocked = false)
        val result = stable?.typed(asked, proposed) ?: proposed
        // A delete is followed by [redoAfterDelete], which asks the engine again and shows that.
        if (!deleting || settle == null) pause?.arm { showOwnSentence() }
        result.reorder?.let { lastReorder = it }
        offeredHint = result.hint
        servedByLingxi = result.rankLocked
        return result.candidates
    }

    private fun appendSupplements(
        rows: ArrayList<Candidate>,
        syllables: List<String>,
        openTone: BooleanArray,
    ) {
        val engine = lingxi?.engine ?: return
        val seen = ArrayList<String>()
        for (row in rows) {
            if (!row.completion) seen += row.text
        }
        val ranked = try {
            engine.topSupplements(syllables, openTone, seen, ZHUYIN_SUPPLEMENT_LIMIT)
        } catch (_: Exception) {
            return
        }
        val reading = buildString(syllables.sumOf { it.length }) {
            for (syllable in syllables) append(syllable)
        }
        for (hit in ranked) {
            rows += Candidate(
                text = hit.surface,
                engineIndex = LINGXI_CANDIDATE,
                source = CandidateSource.SYNTHETIC,
                span = syllables.size,
                reading = reading,
            )
        }
    }

    /** The row on screen, and how many syllables of it Enter must cover. */
    private fun noteShown(rows: List<Candidate>) {
        shownCandidates = rows
        openSyllables = openSyllableCount()
        rowOwed = held
    }

    private fun finishKeyClock() {
        val started = keyStartedNs
        if (started == 0L) return
        keyStartedNs = 0L
        val total = System.nanoTime() - started
        if (total > LINGXI_KEY_BUDGET_NS) {
            lingxi?.engine?.let { eng ->
                val msg = "lingxi key-to-row ms=${total / 1_000_000} reorder=$lastReorder"
                host.lingxiLine(msg)
            }
        }
    }

    /** A phrase the user assembled sits after a prediction chip and ahead of the homophones. */
    private fun withCreated(reading: String, candidates: List<Candidate>): List<Candidate> {
        val extra = host.createdMatching(reading)
        if (extra.isEmpty()) return candidates
        val known = HashSet<String>(candidates.size)
        for (candidate in candidates) known += candidate.reading + "\t" + candidate.text
        val added = ArrayList<Candidate>()
        for (candidate in extra) {
            val id = candidate.reading + "\t" + candidate.text
            if (!known.add(id)) continue
            added += candidate.copy(span = syllableCount(candidate.reading))
        }
        if (added.isEmpty()) return candidates
        val completion = ArrayList<Candidate>()
        val rest = ArrayList<Candidate>()
        for (candidate in candidates) {
            if (candidate.completion) completion += candidate else rest += candidate
        }
        return completion + added + rest
    }

    private fun syllableCount(reading: String): Int {
        val parsed = BopomofoChain()
        for (ch in reading) parsed.append(ch)
        return parsed.size.coerceAtLeast(1)
    }

    /** Several picks joined into one phrase. One lexicon row is not a created word. */
    private fun rememberAssembledPhrase() {
        if (chosenSpans.size < 2) return
        val text = chosenPrefix.toString()
        if (text.isEmpty()) return
        val reading = buildString {
            for (span in chosenSpans) {
                for (syllable in span.reading) {
                    append(syllable.body)
                    append(syllable.tone.mark)
                }
            }
        }
        if (reading.isEmpty()) return
        host.rememberPhrase(
            Candidate(
                text = text,
                engineIndex = -1,
                source = CandidateSource.SYNTHETIC,
                span = chosenSpans.sumOf { it.reading.size }.coerceAtLeast(1),
                reading = reading,
            ),
        )
        host.savePreference()
    }

    private fun acceptPartial(candidate: Candidate, manual: Boolean = true) {
        if (recordFirst == null) {
            recordFirst = shownCandidates.firstOrNull { !it.completion }?.text.orEmpty()
        }
        if (manual) recordPicks++
        val span = candidate.span.coerceAtLeast(1)
        val covered = when {
            !chain.isEmpty -> chain.readings().take(span.coerceAtMost(chain.size))
            else -> pendingTone.take(span.coerceAtMost(pendingTone.size))
        }
        if (!holdingSentence) {
            repeat(mirrored + enginePrefixKeys) { frame = engine.handleKey(8) }
            mirrored = 0
            enginePrefix.clear()
            enginePrefixKeys = 0
            clearPendingTone()
            if (frame.reading.isEmpty()) frame = ChiaKeyFrame.parse("")
        }
        chain.dropFront(span.coerceAtMost(chain.size))
        if (chain.isEmpty) {
            holdingSentence = false
            if (frame.reading.isEmpty()) frame = ChiaKeyFrame.parse("")
        }
        if (candidate.engineIndex == LINGXI_CANDIDATE && candidate.reading.isNotEmpty()) {
            host.rememberSelection(candidate)
        }
        if (touchLog != null && covered.isNotEmpty() && candidate.engineIndex == LINGXI_CANDIDATE) {
            val typed = covered.joinToString("") { it.body + it.tone.mark }
            touchLog.resolve(typed, candidate.labelReading.ifEmpty { candidate.reading })
        }
        if (covered.isNotEmpty()) chosenSpans.add(ChosenSpan(candidate.text, covered))
        chosenPrefix.append(candidate.text)
        if (candidate.source != CandidateSource.CLIPBOARD) {
            host.promote(candidate)
            host.savePreference()
        }
        if (chain.isEmpty && pendingTone.isEmpty() && frame.reading.isEmpty()) {
            commitChosenPrefix()
            return
        }
        host.edit {
            if (!chain.isEmpty) showHeld() else presentComposition("", emptyList())
        }
    }

    private fun commitChosenPrefix(trailing: String = "") {
        val text = chosenPrefix.toString()
        if (text.isEmpty() && trailing.isEmpty()) return
        recordSelection(text)
        rememberAssembledPhrase()
        host.edit {
            clearChain()
            frame = ChiaKeyFrame.parse("")
            engine.reset()
            if (text.isNotEmpty()) {
                ownCommit = true
                try {
                    host.commit(text)
                } finally {
                    ownCommit = false
                }
            }
            if (trailing.isNotEmpty()) host.commit(trailing)
            host.apply(EngineSnapshot())
        }
    }

    /** One line for the selection record: only a sentence made of picked Hanzi, with the zhuyin that gave it. */
    private fun recordSelection(sentence: String) {
        val log = selectionLog ?: return
        if (!log.recording || sentence.isEmpty() || chosenSpans.isEmpty()) {
            fix.clear()
            return
        }
        val readings = chosenSpans.flatMap { it.reading }
        val syllables = readings.map { com.fskeyboard.ime.keyboard.SelectionLog.syllableText(it.body, it.tone) }
        val bodies = readings.map { it.body }
        val zhuyin = syllables.joinToString(" ")
        val context = recordContext.orEmpty()
        val first = recordFirst.orEmpty()
        // Syllables only line up with characters when each character has one.
        val aligned = syllables.size == sentence.length
        val old = fix.line
        val fixed = if (aligned && old != null && log.lastLine() == old.raw) {
            fix.merge(sentence, syllables, bodies, recordPicks)
        } else {
            null
        }
        val written = if (fixed != null) {
            log.replaceLast(old!!.raw, fixed.context, fixed.sentence, fixed.zhuyin, fixed.first, fixed.picks)
        } else {
            log.record(context, sentence, zhuyin, first, recordPicks)
        }
        val raw = if (written) log.lastLine() else null
        if (raw == null || !aligned) {
            fix.clear()
        } else if (fixed != null) {
            fix.keep(FixableLine(fixed.context, fixed.sentence, fixed.syllables, fixed.bodies, fixed.first, fixed.picks, raw))
        } else {
            fix.keep(FixableLine(context, sentence, syllables, bodies, first, recordPicks, raw))
        }
    }

    /** Anything but the delete key or new bopomofo happened: the last sent line can no longer be corrected. */
    fun dropFixable() {
        fix.clear()
    }

    /** Text was sent that is not this session's own sentence. */
    fun noteForeignCommit() {
        if (!ownCommit) fix.clear()
    }

    /** The editor reported its caret. A composing span is ours and says nothing. */
    fun noteCaret(start: Int, end: Int, composing: Boolean) {
        fix.noteCaret(start, end, composing)
    }

    private fun restoreLatestChosen() {
        val span = chosenSpans.removeAt(chosenSpans.lastIndex)
        val prefix = chosenPrefix.toString()
        if (span.text.isNotEmpty() && prefix.endsWith(span.text)) {
            chosenPrefix.setLength(prefix.length - span.text.length)
        } else if (chosenPrefix.isNotEmpty()) {
            chosenPrefix.deleteCharAt(chosenPrefix.lastIndex)
        }
        if (span.reading.isNotEmpty()) {
            chain.insertFront(span.reading)
        }
        forgetFront()
        holdingSentence = true
        host.edit { showHeld() }
    }

    /** A syllable is still open, so space marks 平聲 instead of committing. */
    private fun openZhuyinSyllable(): Boolean {
        return holdingSentence || !chain.isEmpty || pendingTone.isNotEmpty() || frame.active
    }

    /**
     * The engine frame is no longer the source of the open reading. The chain is.
     * [count] is the number of keys the engine already has for the open chain.
     */
    private fun holdComposition(count: Int) {
        holdingSentence = true
        mirrored = count
        if (count > 0) {
            repeat(count) { frame = engine.handleKey(8) }
        }
        if (frame.reading.isEmpty()) frame = ChiaKeyFrame.parse("")
    }

    private fun clearPendingTone() {
        pendingTone = emptyList()
        pendingToneText = ""
    }

    private fun clearChain() {
        settle?.cancel()
        host.invalidateSelection()
        forgetFront()
        touchLog?.endRun()
        chain.clear()
        correction = null
        declined = false
        holdingSentence = false
        mirrored = 0
        enginePrefix.clear()
        enginePrefixKeys = 0
        clearPendingTone()
        chosenPrefix.setLength(0)
        chosenSpans.clear()
        recordContext = null
        recordFirst = null
        recordPicks = 0
        previewComposing = ""
        previewReading = ""
        previewHint = ""
        offeredHint = ""
        host.resetSelection()
        shownCandidates = emptyList()
        openSyllables = 0
        rowOwed = false
        redoOwed = null
    }

    private class Correction(val typed: List<SyllableReading>, val fixed: List<SyllableReading>)

    /** Hanzi the user picked, and the syllables they had typed for it. */
    private class ChosenSpan(val text: String, val reading: List<SyllableReading>)
}
