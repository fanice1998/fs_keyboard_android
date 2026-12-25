package com.fskeyboard.ime.compose

import com.fskeyboard.ime.candidate.BopomofoChain
import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.coversOpenSyllables
import com.fskeyboard.ime.candidate.CandidateSource
import com.fskeyboard.ime.candidate.EditedReading
import com.fskeyboard.ime.candidate.ReadingEdit
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.ZhuyinClass
import com.fskeyboard.ime.keyboard.ZhuyinCorrector
import com.fskeyboard.ime.keyboard.ZhuyinPhonology
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.latency.KeyStages
import com.fskeyboard.ime.selection.Cause
import com.fskeyboard.ime.selection.Decoder
import com.fskeyboard.ime.selection.KEY_BUDGET_NS
import com.fskeyboard.ime.selection.SelectionRequest
import com.fskeyboard.ime.selection.SelectionResult
import com.fskeyboard.ime.selection.ZhuyinSelection
import com.fskeyboard.ime.selection.withoutOpenReading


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

    /** Text this keyboard just sent into the field, newest last, for the selection record. Not read from the field. */
    fun recentCommitted(): String = ""

    /** Device log: a key whose row took longer than its budget. */
    fun slowKey(millis: Long, reorder: String) {}
}

/**
 * Bopomofo composition for one field.
 * English composition stays on the controller.
 */
internal class ZhuyinCompositionSession(
    /** Words that may come after a text. */
    private val following: (String) -> List<String>,
    private val host: ZhuyinHost,
    private val selection: ZhuyinSelection,
    private val decoder: Decoder? = null,
    /** Layer 1 mistyped-key repair. Null leaves the typed keys alone. */
    private val corrector: ZhuyinCorrector? = null,
    private val correctionEnabled: () -> Boolean = { true },
    /** Layer 2: which key is likely next. Null gives no prior. */
    private val keyPrior: com.fskeyboard.ime.keyboard.KeyPrior? = null,
    /** Layer 3: the local touch record learns which key a touch was meant for. Null records nothing. */
    private val touchLog: com.fskeyboard.ime.keyboard.TouchLog? = null,
    /** The local selection record for training. Null records nothing. */
    private val selectionLog: com.fskeyboard.ime.keyboard.SelectionLog? = null,
    /** What the keys do while the caret is inside the bopomofo. */
    private val edits: ReadingEdit = ReadingEdit(null),
) : Composer {
    /** A held delete left the row empty. [refreshAfterHold] or the next lookup fills it. */
    private var rowOwed = false

    /**
     * The bopomofo still open. A composition is this chain plus [chosenPrefix], the Hanzi
     * already tapped in front of it. A tap that leaves only Hanzi writes them at once.
     * [chosenSpans] records the bopomofo that produced each of those Hanzi, latest last,
     * so backspace can put that reading back in front of whatever is still open.
     */
    private val chain = BopomofoChain()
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

    /** Characters of the open bopomofo in front of the caret. Null is the end, where typing leaves it. */
    private var caret: Int? = null

    private var keyStartedNs = 0L
    private var lastReorder = "skip"

    init {
        selection.onUpdate = { row ->
            if (!chain.isEmpty && host.mode() == KeyboardMode.ZHUYIN) present(chain.text, row, late = true)
        }
    }

    var previewComposing: String = ""
        private set
    var previewReading: String = ""
        private set

    /** Where the caret stands in [previewComposing] plus [previewReading]. Null at the end. */
    val previewCaret: Int?
        get() = caret?.let { previewComposing.length + it }

    /** Syllables still open. The candidate row uses this to accent the chip Enter commits. */
    var openSyllables: Int = 0
        private set

    /** For the selection record: text sent before this composition began, the row's first sentence, and the taps. */
    private var recordContext: String? = null
    private var recordFirst: String? = null
    private var recordPicks = 0
    private var shownCandidates: List<Candidate> = emptyList()

    /** The last recorded line, in memory only, and whether the commit now running is its own. */
    private val fix = SelectionFix()
    private var ownCommit = false

    val hasComposition: Boolean
        get() = !chain.isEmpty || chosenPrefix.isNotEmpty()

    /** The caret stands inside the bopomofo, or in front of it. */
    val caretInside: Boolean
        get() = caret != null

    /** The last delete took something out. False in front of the bopomofo, so a hold can stop there. */
    var deleteMoved = true
        private set

    /** The open bopomofo as text a glide can move in, behind any chosen Hanzi. Null when there is none. */
    fun caretTarget(): CompositionCaret? {
        if (chain.isEmpty) return null
        val text = chain.text
        return CompositionCaret(
            text = text,
            caret = caret ?: text.length,
            visualOffset = chosenPrefix.length,
            length = chosenPrefix.length + text.length,
        )
    }

    /** Moves the caret only. The bopomofo and the row stay as they are until a key edits them. */
    fun moveCaret(next: Int) {
        caret = next.coerceAtLeast(0).takeIf { it < chain.text.length }
    }

    /**
     * How likely each zhuyin key is next, going by the syllable still open. Cached per syllable, so it is a lookup.
     * Null while the caret is inside: a key there corrects something, so it is taken as pressed.
     */
    fun nextKeyPrior(): Map<String, Float>? = if (caretInside) null else keyPrior?.weights(chain.openBody())

    /**
     * [nextKeyPrior], but the words typed so far have a say too. It decides which key a touch on a border is.
     * What the finger may have meant besides that key keeps to [nextKeyPrior], because the decoder weighs the
     * words itself. Kept until the reading changes, since one touch asks more than once.
     */
    fun nextTouchPrior(): Map<String, Float>? {
        val prior = keyPrior ?: return null
        if (caretInside) return null
        val reading = chain.readings()
        val sent = if (reading.isEmpty()) host.recentCommitted() else ""
        touchPrior?.let { if (it.reading == reading && it.sent == sent) return it.weights }
        val words = selection.nextGlyphs(reading, sent)
        val weights = if (words == null) prior.weights(chain.openBody()) else prior.weights(chain.openBody(), words)
        // Without the words it may only be too early for them.
        if (words != null) touchPrior = TouchPrior(reading, sent, weights)
        return weights
    }

    private class TouchPrior(val reading: List<SyllableReading>, val sent: String, val weights: Map<String, Float>)

    private var touchPrior: TouchPrior? = null

    /** Forgets the composition without writing it. */
    fun dropChain() {
        clearChain()
    }

    override fun onKey(action: KeyAction): Boolean {
        if (action !is KeyAction.Bopomofo) return false
        if (host.mode() != KeyboardMode.ZHUYIN) return false
        keyStartedNs = System.nanoTime()
        if (selectionLog?.recording == true && recordContext == null) recordContext = host.recentCommitted()
        val glyph = action.label.firstOrNull() ?: return true
        // The preview keeps the typed bopomofo and tone marks until a candidate is tapped.
        // The router gap stops here so compose is only the append.
        KeyStages.finishRouterGap()
        val composeStart = System.nanoTime()
        caret?.let { at ->
            val edited = edits.insert(chain.readings(), at, glyph, action.nearby)
            if (edited == null) keyStartedNs = 0L else showEdited(edited)
            return true
        }
        val priorSize = chain.size
        restoreTypedKeys()
        val held = chain.append(glyph, action.nearby)
        if (held) {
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
        if (host.mode() != KeyboardMode.ZHUYIN || !hasComposition) return false
        if (chain.isEmpty) {
            commitChosenPrefix(trailing = " ")
            host.refreshIdleSuggestions()
            return true
        }
        caret?.let { at ->
            edits.markLevel(chain.readings(), at)?.let { showEdited(it) }
            return true
        }
        // A syllable is still open, so space marks 平聲 instead of committing.
        chain.markLevel()
        correctChain(closeLast = true)
        showHeld()
        return true
    }

    /**
     * True when the key was consumed and the field text must stay.
     * [repeat] is true while the delete key is held down. Selecting words for a reading that the next
     * repeat shortens again only delays that repeat, so a repeat empties the row and
     * [refreshAfterHold] selects once for what is left.
     */
    fun onBackspace(repeat: Boolean = false): Boolean {
        deleteMoved = true
        val consumed = backspaceKey(repeat)
        if (!consumed && !hasComposition && fix.line != null) {
            // The controller deletes the character before the caret next.
            if (selectionLog?.recording == true && host.mode() == KeyboardMode.ZHUYIN) {
                fix.noteDelete(host.recentCommitted().lastOrNull())
            } else {
                fix.clear()
            }
        }
        return consumed
    }

    /** The hold ended: one full selection for the reading that is left. */
    fun refreshAfterHold() {
        if (!rowOwed) return
        rowOwed = false
        if (host.mode() != KeyboardMode.ZHUYIN || !hasComposition) return
        keyStartedNs = 0L
        reload()
    }

    private fun backspaceKey(repeat: Boolean): Boolean {
        if (host.mode() != KeyboardMode.ZHUYIN) return false
        caret?.let { at ->
            deleteAt(at, repeat)
            return true
        }
        if (undoCorrection()) {
            showLess(repeat)
            return true
        }
        if (chosenSpans.isNotEmpty() && !chain.isEmpty) {
            restoreLatestChosen()
            host.edit { showLess(repeat) }
            return true
        }
        if (!chain.isEmpty) {
            touchLog?.markDeleted()
            chain.backspace()
            when {
                !chain.isEmpty -> showLess(repeat)
                chosenPrefix.isNotEmpty() -> commitChosenPrefix()
                else -> showNothing()
            }
            return true
        }
        if (chosenPrefix.isNotEmpty()) {
            chosenPrefix.deleteCharAt(chosenPrefix.lastIndex)
            if (chosenPrefix.isEmpty()) {
                clearChain()
                host.apply(EngineSnapshot())
            } else {
                host.edit { present("", NO_ROW) }
            }
            return true
        }
        return false
    }

    /**
     * Delete with the caret inside. In front of the first glyph is chosen Hanzi or the field's own text: the Hanzi
     * goes back to its bopomofo as it does for a delete at the end, and the field is left alone.
     */
    private fun deleteAt(at: Int, repeat: Boolean) {
        val edited = edits.delete(chain.readings(), at)
        when {
            edited != null && edited.readings.isEmpty() && chosenPrefix.isNotEmpty() -> {
                chain.clear()
                commitChosenPrefix()
            }
            edited != null -> showEdited(edited, repeat)
            chosenSpans.isNotEmpty() -> {
                val before = chain.text.length
                restoreLatestChosen()
                moveCaret(chain.text.length - before)
                host.edit { showLess(repeat) }
            }
            else -> deleteMoved = false
        }
    }

    /**
     * Shows bopomofo that was edited at the caret. From here on it stays as the user put it: no repair rewrites it.
     * The row starts over, since what it held still may be the very part that was wrong.
     */
    private fun showEdited(edited: EditedReading, repeat: Boolean? = null) {
        chain.clear()
        chain.insertFront(edited.readings)
        correction = null
        declined = true
        // The touches no longer line up with the keys, so nothing may be learned from them.
        touchLog?.endRun()
        moveCaret(edited.caret)
        selection.clear()
        when {
            chain.isEmpty -> showNothing()
            repeat != null -> showLess(repeat)
            else -> showHeld()
        }
    }

    /** The reading after a delete. A repeat of a hold looks nothing up and leaves the row empty. */
    private fun showLess(repeat: Boolean) {
        if (repeat) {
            selection.clear()
            present(chain.text, NO_ROW)
            rowOwed = true
        } else {
            showHeld(Cause.DELETE)
        }
    }

    /**
     * True when Enter committed the open composition instead of the editor action.
     * Open bopomofo becomes the first Hanzi that covers every typed syllable once the
     * lexicon is resident. A next word stays on its own chip.
     */
    fun onEnter(): Boolean {
        if (host.mode() != KeyboardMode.ZHUYIN || !hasComposition) return false
        commitComposition()
        return true
    }

    /**
     * Takes a row of the open composition. False when this candidate belongs to English,
     * the clipboard or an idle suggestion.
     */
    fun acceptCandidate(candidate: Candidate): Boolean {
        if (candidate.source != CandidateSource.SYNTHETIC || chain.isEmpty) return false
        acceptPartial(candidate)
        return true
    }

    /** Commits the segment on screen. Punctuation and leaving zhuyin use the same conversion as Enter. */
    fun finish() {
        commitComposition()
    }

    /**
     * Writes the open composition.
     * The first row that covers the bopomofo replaces it. Without a lexicon the letters stay.
     * [acceptPartial] edits on its own, so this does not wrap that call in [ZhuyinHost.edit].
     */
    private fun commitComposition() {
        if (!chain.isEmpty && correctChain(closeLast = true)) showHeld()
        refreshAfterHold()
        val reading = chain.text
        if (reading.isNotEmpty() && selection.ready) {
            val target = shownCandidates.firstOrNull { it.coversOpenSyllables(chain.size) }
            if (target != null) {
                acceptPartial(target, manual = false)
                return
            }
        }
        val text = chosenPrefix.toString() + reading
        host.edit {
            clearChain()
            if (text.isNotEmpty()) host.commit(text)
            host.apply(EngineSnapshot())
        }
    }

    /** Looks the open reading up again: the lexicon arrived, or a word's rank changed. */
    fun reload() {
        if (chain.isEmpty) showNothing() else showHeld()
    }

    /** No bopomofo is open. Chosen Hanzi, if any, stay. */
    private fun showNothing() {
        selection.clear()
        if (chosenPrefix.isNotEmpty()) {
            present("", NO_ROW)
            return
        }
        previewComposing = ""
        previewReading = ""
        noteShown(emptyList())
        host.apply(EngineSnapshot())
    }

    /**
     * Joins chain syllables that only split because the phonology cannot extend one glyph
     * into the next — ㄚ is a FINAL and ㄧ a MEDIAL, so ㄚㄧㄢ arrives as ㄚ + ㄧㄢ even
     * though the lexicon knows the single syllable ㄚㄧㄢ. Only a join the lexicon
     * has as one syllable is kept; the last syllable keeps its
     * tone. An earlier syllable already toned, or no engine, leaves the chain as typed.
     */
    private fun mergeChainSyllables() {
        val lexicon = decoder?.takeIf { it.ready } ?: return
        val readings = chain.readings()
        if (readings.size < 2) return
        if (readings.dropLast(1).any { it.tone != ZhuyinTone.NONE }) return
        val tone = readings.last().tone
        val body = buildString { for (reading in readings) append(reading.body) }
        val known = try {
            lexicon.isSyllable(SyllableReading(body, tone))
        } catch (_: Exception) {
            false
        }
        if (!known) return
        chain.clear()
        chain.insertFront(listOf(readings.reduce(SyllableReading::joined)))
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
     * Chosen Hanzi stays in front of that reading.
     */
    private fun showHeld(cause: Cause = Cause.TYPE) {
        val lookupStart = System.nanoTime()
        val row = selection.select(SelectionRequest(readingForLookup(chain.readings()), cause, keyStartedNs))
        KeyStages.noteLookup(System.nanoTime() - lookupStart)
        present(chain.text, row)
    }

    /**
     * Chosen Hanzi, then the bopomofo still open, and the row for it.
     * A [late] row is for a reading already on screen, so one that changes nothing is not drawn.
     */
    private fun present(reading: String, row: SelectionResult, late: Boolean = false) {
        row.reorder?.let { lastReorder = it }
        val gapStart = System.nanoTime()
        val rows = if (row === NO_ROW) emptyList() else withCreated(reading, withNextWordChips(row.candidates))
        KeyStages.addGap(System.nanoTime() - gapStart)
        if (late && rows == shownCandidates) return
        val hanzi = chosenPrefix.toString()
        val shown = hanzi + reading
        previewComposing = hanzi
        previewReading = reading
        noteShown(rows)
        host.apply(
            EngineSnapshot(
                preedit = shown,
                composingPreview = shown,
                candidates = rows,
                rankLocked = row.rankLocked,
            ),
        )
        finishKeyClock()
    }

    /**
     * Next-word chips while bopomofo is still open. The committed context is read with the
     * open reading stripped, so a trailing non-Han character does not empty [following].
     * The chips close the row. Enter skips them (completion = true), and the span of each covers
     * every open syllable, so a tap commits the whole word and drops the unfinished reading.
     * When the typed syllables are a prefix of one of a next word's real readings, only the
     * matching words stay; when nothing matches, or no reading is known, the full list stays.
     */
    private fun withNextWordChips(candidates: List<Candidate>): List<Candidate> {
        if (chain.isEmpty) return candidates
        val syllables = chain.readings().map { it.marked }
        val next = following(withoutOpenReading(selection.context, syllables))
        if (next.isEmpty()) return candidates
        val partial = chain.text
        val matched = next.filter { word -> decoder?.readingsOf(word).orEmpty().any { it.startsWith(partial) } }
        val kept = if (matched.isEmpty()) next else matched
        return candidates + kept.distinct().map { word ->
            Candidate(
                text = word,
                decoded = true,
                source = CandidateSource.SYNTHETIC,
                span = chain.size,
                completion = true,
            )
        }
    }

    /** The row on screen, and how many syllables of it Enter must cover. */
    private fun noteShown(rows: List<Candidate>) {
        shownCandidates = rows
        openSyllables = chain.size
        rowOwed = false
    }

    private fun finishKeyClock() {
        val started = keyStartedNs
        if (started == 0L) return
        keyStartedNs = 0L
        val total = System.nanoTime() - started
        if (total > KEY_BUDGET_NS && selection.ready) host.slowKey(total / 1_000_000, lastReorder)
    }

    /** A phrase the user assembled leads the row. */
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
        return added + candidates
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
                source = CandidateSource.SYNTHETIC,
                span = chosenSpans.sumOf { it.reading.size }.coerceAtLeast(1),
                reading = reading,
            ),
        )
        host.savePreference()
    }

    private fun acceptPartial(candidate: Candidate, manual: Boolean = true) {
        caret = null
        selection.clear()
        if (recordFirst == null) {
            recordFirst = shownCandidates.firstOrNull { !it.completion }?.text.orEmpty()
        }
        if (manual) recordPicks++
        val span = candidate.span.coerceAtLeast(1)
        val covered = chain.readings().take(span)
        chain.dropFront(span.coerceAtMost(chain.size))
        if (candidate.decoded && candidate.reading.isNotEmpty()) {
            selection.remember(candidate)
        }
        if (touchLog != null && covered.isNotEmpty() && candidate.decoded) {
            touchLog.resolve(covered.flatMap { it.keys }.joinToString("") { it.glyph.toString() }, candidate.reading)
        }
        if (covered.isNotEmpty()) chosenSpans.add(ChosenSpan(candidate.text, covered))
        chosenPrefix.append(candidate.text)
        if (candidate.source != CandidateSource.CLIPBOARD) {
            host.promote(candidate)
            host.savePreference()
        }
        if (chain.isEmpty) {
            commitChosenPrefix()
        } else {
            host.edit { showHeld() }
        }
    }

    private fun commitChosenPrefix(trailing: String = "") {
        val text = chosenPrefix.toString()
        if (text.isEmpty() && trailing.isEmpty()) return
        recordSelection(text)
        rememberAssembledPhrase()
        host.edit {
            clearChain()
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
        selection.clear()
    }

    private fun clearChain() {
        selection.clear()
        touchLog?.endRun()
        chain.clear()
        caret = null
        correction = null
        declined = false
        chosenPrefix.setLength(0)
        chosenSpans.clear()
        recordContext = null
        recordFirst = null
        recordPicks = 0
        previewComposing = ""
        previewReading = ""
        shownCandidates = emptyList()
        openSyllables = 0
        rowOwed = false
    }

    private companion object {
        /** Nothing is looked up for this moment, so the row stays empty. */
        val NO_ROW = SelectionResult(emptyList(), rankLocked = false)
    }

    private class Correction(val typed: List<SyllableReading>, val fixed: List<SyllableReading>)

    /** Hanzi the user picked, and the syllables they had typed for it. */
    private class ChosenSpan(val text: String, val reading: List<SyllableReading>)
}
