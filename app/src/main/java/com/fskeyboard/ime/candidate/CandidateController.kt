package com.fskeyboard.ime.candidate

import android.content.Context
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.util.TypedValue
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.R
import com.fskeyboard.ime.compose.CompositionCaret
import com.fskeyboard.ime.compose.EnglishCompositionSession
import com.fskeyboard.ime.compose.EnglishHost
import com.fskeyboard.ime.compose.ZhuyinCompositionSession
import com.fskeyboard.ime.keyboard.SyllableTable
import com.fskeyboard.ime.keyboard.ZhuyinCorrector
import com.fskeyboard.ime.keyboard.ZhuyinPhonology
import com.fskeyboard.ime.compose.ZhuyinHost
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.glide.GlideHost
import com.fskeyboard.ime.glide.GlideStroke
import com.fskeyboard.ime.glide.GlideTyping
import com.fskeyboard.ime.keyboard.ComputerKey
import com.fskeyboard.ime.keyboard.ComputerModifiers
import com.fskeyboard.ime.keyboard.CursorMotion
import com.fskeyboard.ime.keyboard.EnterActions
import com.fskeyboard.ime.keyboard.composingSelection
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeySignal
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.KeyboardSwitch
import com.fskeyboard.ime.keyboard.NumberPad
import com.fskeyboard.ime.keyboard.ShiftMode
import com.fskeyboard.ime.keyboard.SignalKey
import com.fskeyboard.ime.keyboard.computerKeyCode
import com.fskeyboard.ime.keyboard.fnFunctionKeyCode
import com.fskeyboard.ime.keyboard.keySignal
import com.fskeyboard.ime.keyboard.signalKey
import com.fskeyboard.ime.latency.KeyStages
import com.fskeyboard.ime.lexicon.AssetLexicon
import com.fskeyboard.ime.lexicon.FsLexicon
import com.fskeyboard.ime.otp.MailOtpBox
import com.fskeyboard.ime.otp.OtpCode
import com.fskeyboard.ime.otp.OtpExtractor
import com.fskeyboard.ime.otp.OtpFieldKind
import com.fskeyboard.ime.otp.OtpHint
import com.fskeyboard.ime.otp.mayTakeMailCode
import com.fskeyboard.ime.otp.otpFieldKind
import com.fskeyboard.ime.otp.otpHint
import com.fskeyboard.ime.otp.takesLetters
import com.fskeyboard.ime.selection.Decoder
import com.fskeyboard.ime.selection.DelayedJob
import com.fskeyboard.ime.selection.KeyReadings
import com.fskeyboard.ime.selection.PickMemory
import com.fskeyboard.ime.selection.ZhuyinSelection
import com.fskeyboard.ime.selection.withoutOpenReading
import com.fskeyboard.ime.session.EditorSession
import com.fskeyboard.ime.session.FieldReports
import com.fskeyboard.ime.session.lastCharacterLength
import com.fskeyboard.ime.settings.KeyboardPreferences
import com.fskeyboard.ime.state.CompositionLeave
import com.fskeyboard.ime.state.KeyFate
import com.fskeyboard.ime.state.KeyState
import com.fskeyboard.ime.state.LatinStateController
import com.fskeyboard.ime.state.NumberStateController
import com.fskeyboard.ime.state.SymbolStateController
import com.fskeyboard.ime.state.ZhuyinStateController
import com.fskeyboard.ime.state.modeLeave
import com.fskeyboard.ime.traced
import java.io.File
import java.util.concurrent.Executors

internal class CandidateController(
    private val context: Context,
    connection: () -> InputConnection?,
    private val editorInfo: () -> EditorInfo?,
    private val onUi: (ImeUiState) -> Unit,
    private val post: (Runnable) -> Unit = { runnable ->
        Handler(Looper.getMainLooper()).post(runnable)
    },
    private val letterMode: () -> KeyboardMode = { KeyboardMode.ZHUYIN },
    private val clipboard: () -> ClipOffer? = { readClipboard(context) },
    /** Whether the OTP chip is offered. Read from KeyboardPreferences by the service. */
    private val otpEnabled: () -> Boolean = { true },
    /** How long after a copy the clipboard chip is offered, or null for no limit. Read from KeyboardPreferences by the service. */
    clipShowMillis: () -> Long? = { null },
    /** Takes the clipboard chip away when its time is up while the keyboard is open. */
    clipTimer: DelayedJob? = null,
    now: () -> Long = System::currentTimeMillis,
    /** Whether a mistyped bopomofo key is repaired. Read from KeyboardPreferences by the service. */
    private val correctionEnabled: () -> Boolean = { true },
    continuations: WordContinuations? = null,
    private val userLexicon: FsLexicon? = null,
    /** Turns bopomofo into words. Null offers only the bopomofo. */
    private val decoder: Decoder? = null,
    /** Whether 會意 orders the next words by the text in front. Read from KeyboardPreferences by the service. */
    private val nextWordsByContext: () -> Boolean = { false },
    /** What the trades in use and the user's own list add to the English words. Asked on a thread of its own. */
    private val tradeEnglish: () -> List<EnglishWord> = { emptyList() },
    /** Layer 3: the touch record and the neighbour readings it feeds the sentence decoder. */
    private val touchLearning: com.fskeyboard.ime.keyboard.TouchLearning? = null,
    private val selectionLog: com.fskeyboard.ime.keyboard.SelectionLog? = null,
    /** Keep the front of a long sentence still until typing pauses. Off, every row is the engine's own. */
    holdSentenceFront: Boolean = false,
    /** What a chip says, in the language of the interface now. The second value goes into the text. */
    private val words: (Int, String) -> String = { id, part -> context.getString(id, part) },
    /** Opens a packaged file. Unit tests have no assets. */
    private val openAsset: (String) -> java.io.InputStream = { context.assets.open(it) },
    /** Where glides over the letter keys are read. Null is a thread of their own. */
    glideRunner: ((Runnable) -> Unit)? = null,
    /** Width of a text under a glide. Null measures with a Paint, which unit tests do not have. */
    private val glideWidth: ((String) -> Float)? = null,
) {
    /** Ctrl, Alt, Fn, and Meta chosen from an English swipe, until the next key. */
    var onComputerModifiers: (Set<ComputerKey>) -> Unit = {}

    /** Modifiers locked by a hold. They stay after the finger lifts. */
    var onLockedModifiers: (Set<ComputerKey>) -> Unit = {}

    /** The user switched between zhuyin and Latin. An email field does not call this. */
    var onLetterMode: (KeyboardMode) -> Unit = {}

    /**
     * The user switched to the handwriting keyboard, or from it to letters. Opening it with the
     * pen or the tool on the candidate bar is for this field only and does not call this.
     */
    var onHandwritingChosen: (Boolean) -> Unit = {}

    /** Whether the user's keyboard is handwriting, so the next field opens on it. */
    var handwritingChosen: () -> Boolean = { false }

    private val modifiers = ComputerModifiers()
    private var mode = KeyboardMode.ZHUYIN

    /** The letter keyboard the symbol pages return to. */
    private var base = KeyboardMode.ZHUYIN

    /** The symbol or emoji page that is open was opened from handwriting, and returns there. */
    private var openedFromHandwriting = false

    /** This field opens in Latin by itself, not because the user types in English. */
    private var inLatinField = false
    private val latinFields = LatinFields()

    /** The keyboard in use, looking through its symbol and emoji pages. */
    private val home: KeyboardMode
        get() = if (mode == KeyboardMode.HANDWRITING || openedFromHandwriting) KeyboardMode.HANDWRITING else base

    /** Set only while [mode] is the digit pad. A key cannot turn this on. */
    private var numberPad = NumberPad.NONE

    /**
     * Non-zero while a commit and the composing text that replaces it are one edit.
     * The editor reports the commit with no composing span, and that report must
     * not drop syllables that are still being chosen.
     */
    private var editDepth = 0

    /** The last characters this keyboard committed, for choosing particles. */
    private val recent = StringBuilder()

    private val englishLexicon = EnglishLexicon()
    private val preference = CandidatePreference()
    private val preferenceFile by lazy { File(context.filesDir, LearnedFiles.PREFERENCE) }
    private var spaceUndo: SpaceUndo? = null
    private val symbolFrequency = SymbolFrequency()
    private val emailSuggest = EmailSuggest()
    private val englishWorker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "fskeyboard-english").apply { isDaemon = true }
    }
    private var closed = false

    /** close() came before the startup files were applied. The worker stops after the deferred saves. */
    private var shutdownAfterStartup = false

    /** Files that exist but could not be read. This process never writes them, so a later start can read them. */
    private val unreadable: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val editor = EditorSession(connection).apply {
        onWritten = { text -> if (mayLearn()) onTyped?.invoke(text) }
        isTerminal = ::inTerminal
    }

    /**
     * Told of the text that was typed, once it is in the field to stay. Not in a field with a password,
     * nor in one that asks not to be learned from.
     */
    var onTyped: ((String) -> Unit)? = null

    /** Told of the open reading and the first word for it, each time a row is shown. */
    var onRow: ((List<SyllableReading>, String?) -> Unit)? = null

    /** Drops what is open, so an example does not join it. */
    fun dropOpen() {
        cancelComposition()
    }

    /** Types bopomofo keys as if they were pressed, for the page to try the trades on. */
    fun typeZhuyin(key: KeyAction.Bopomofo) {
        if (mode != KeyboardMode.ZHUYIN) onKey(KeyAction.SetMode(KeyboardMode.ZHUYIN))
        onKey(key)
    }
    private val lexiconStore = AssetLexicon(
        context = context,
        post = post,
        worker = englishWorker,
        continuations = continuations,
    )
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val picks = PickMemory()
    private val selection = ZhuyinSelection(
        decoder = decoder,
        picks = picks,
        onLearned = { savePickMemory() },
        mayLearn = { mayLearn() },
        slips = touchLearning?.let { learning -> { readings -> learning.slips(readings) } },
        textBefore = {
            try {
                val text = editor.textBefore(64)?.toString().orEmpty()
                // The bopomofo is cut at the caret there, so it would not be known as the open reading.
                if (zhuyinCaretInside()) text.trimEnd { ZhuyinPhonology.classify(it) != null } else text
            } catch (_: Exception) {
                ""
            }
        },
        later = DelayedJob(
            postDelayed = { job, ms -> mainHandler.postDelayed(job, ms) },
            removeCallbacks = { job -> mainHandler.removeCallbacks(job) },
        ).takeIf { touchLearning != null || holdSentenceFront },
        holdFront = holdSentenceFront,
        deleteKeyDown = { deleteDown },
    )
    private val pickMemoryFile by lazy { File(context.filesDir, LearnedFiles.PICKS) }
    private val presenter = CandidatePresenter(
        preference = preference,
        closed = { closed },
        dropUnusedHabits = { dropUnusedHabits() },
        savePreference = { savePreference() },
        onPresented = { onUi(ui(it)) },
    )
    private val syllableTable: SyllableTable? = try {
        openAsset(SyllableTable.ASSET).use { SyllableTable.read(it) }
    } catch (_: Exception) {
        null
    }

    /** [selection] is made before the session it asks about. */
    private fun zhuyinCaretInside(): Boolean = zhuyin.caretInside

    private val zhuyin: ZhuyinCompositionSession = ZhuyinCompositionSession(
        following = lexiconStore::following,
        selection = selection,
        decoder = decoder,
        corrector = syllableTable?.let { ZhuyinCorrector(it) },
        correctionEnabled = correctionEnabled,
        keyPrior = syllableTable?.let { com.fskeyboard.ime.keyboard.KeyPrior(it) },
        touchLog = touchLearning?.log,
        selectionLog = selectionLog,
        edits = ReadingEdit(syllableTable),
        host = object : ZhuyinHost {
            override fun mode(): KeyboardMode = this@CandidateController.mode
            override fun commit(text: String) = this@CandidateController.commit(text)
            override fun apply(snapshot: EngineSnapshot) = this@CandidateController.apply(snapshot)
            override fun edit(block: () -> Unit) = this@CandidateController.edit(block)
            override fun promote(candidate: Candidate) {
                if (mayLearn()) preference.promote(candidate)
            }
            override fun rememberPhrase(candidate: Candidate) {
                if (!mayLearn()) return
                preference.remember(candidate)
                rememberUserRow(candidate)
            }
            override fun savePreference() = this@CandidateController.savePreference()
            override fun createdMatching(reading: String): List<Candidate> = preference.createdMatching(reading)
            override fun refreshIdleSuggestions() = this@CandidateController.refreshIdleSuggestions()
            override fun recentCommitted(): String = recent.toString()
            override fun slowKey(millis: Long, reorder: String) {
                Log.i(TAG, "key-to-row ms=$millis reorder=$reorder")
            }
        },
    )
    private val englishHost = object : EnglishHost {
        override fun editorInfo(): EditorInfo? = this@CandidateController.editorInfo()
        override fun textBefore(n: Int): String? {
            loadEnglish()
            return editor.textBefore(n)?.toString()
        }
        override fun textAfter(n: Int): String? {
            return try {
                editor.textAfter(n)?.toString()
            } catch (_: Exception) {
                null
            }
        }
        override fun deleteBefore(n: Int) {
            if (n > 0) editor.deleteBefore(n)
        }
        override fun batch(block: () -> Unit) = editor.batch(block)
        override fun commit(text: String) = this@CandidateController.commit(text)
        override fun acceptCommitted(text: String) = this@CandidateController.acceptCommitted(text)
        override fun apply(snapshot: EngineSnapshot) = this@CandidateController.apply(snapshot)
        override fun finishComposing() = editor.finishComposing()
        override fun clearUnderline() = editor.clearUnderline()
        override fun clearOwnedCaretSpan() {
            ownedCaretSpan = null
        }
        override fun presented(): List<Candidate> = presenter.presented
        override fun publish(snapshot: EngineSnapshot) {
            presenter.show(snapshot.candidates)
            presenter.publish(snapshot, mode, base)
        }
        override fun showClearedWord() {
            presenter.show(emptyList())
            editor.clearUnderline()
            presenter.publish(EngineSnapshot(), mode, base)
        }
        override fun refreshIdleSuggestions() = this@CandidateController.refreshIdleSuggestions()
        override fun deleteHeld(): Boolean = this@CandidateController.deleteHeld
        override fun showEmailDomainsAfterAt() = this@CandidateController.showEmailDomainsAfterAt()
        override fun isEmailContext(): Boolean = this@CandidateController.isEmailContext()
        override fun isEmailContext(before: String): Boolean =
            emailSuggest.hasEmailContext(before, editorInfo())
        override fun beforeUsername(): String = this@CandidateController.beforeUsername()
        override fun learnEnglish(word: String, weight: Int) =
            this@CandidateController.learnEnglish(word, weight)
        override fun recordEmail(choice: String, username: String) =
            this@CandidateController.recordEmail(choice, username)
        override fun emailCandidates(typed: String, before: String, limit: Int): List<String> {
            return emailSuggest.candidates(typed, before, limit)
        }
        override fun learnSymbol(symbol: String) {
            this@CandidateController.learnSymbol(textBeforeCursor(), symbol)
        }
        override fun noteSpaceUndo(typed: String, committed: String) {
            spaceUndo = SpaceUndo.English(typed, committed)
        }
    }
    private val english = EnglishCompositionSession(
        lexicon = englishLexicon,
        host = englishHost,
    )
    private val zhuyinState = ZhuyinStateController(zhuyin) { deleteHeld }
    private val latinState = LatinStateController(english, englishHost)
    private val symbolState = SymbolStateController(english) {
        home == KeyboardMode.LATIN && EnglishInputPolicy.shouldCompose(editorInfo())
    }
    private val numberState = NumberStateController { commit(it) }
    /** Reads glides over the letter keys. Its thread starts with the first one. */
    private val glideWorker = lazy {
        Executors.newSingleThreadExecutor { job -> Thread(job, "fskeyboard-glide").apply { isDaemon = true } }
    }
    private val glideTyping = GlideTyping(
        host = object : GlideHost {
            override fun isZhuyin(): Boolean = mode == KeyboardMode.ZHUYIN
            override fun open() = zhuyin.beforeGlide()
            override fun context(): String = withoutOpenReading(textBeforeCursor(), zhuyin.beforeGlide())
            override fun glideWords() = decoder?.glideWords()
            override fun syllables(): Collection<String> = syllableTable?.tonelessSyllables.orEmpty()
            override fun englishWords() = readAssetLines(ENGLISH_ASSET).orEmpty().mapNotNull(EnglishLexicon::countedWord)
            override fun ownWords() = englishLexicon.userEntries().filter { it.second >= EnglishLexicon.USER_MIN_COUNT }.map { it.first }
            override fun showGuesses(texts: List<String>) {
                presenter.show(texts.map { Candidate(text = it, source = CandidateSource.SUGGESTION, span = 0) })
                presenter.publish(null, mode, base)
            }
            override fun typeZhuyin(syllables: List<SyllableReading>, ways: KeyReadings) = zhuyin.onGlide(syllables, ways)
            override fun typeEnglish(words: List<String>) = english.glide(words)
            override fun typedNothing() = reloadCandidates()
        },
        inBackground = glideRunner ?: { job -> glideWorker.value.execute(job) },
        post = post,
    )
    private val userEnglishFile by lazy { File(context.filesDir, LearnedFiles.ENGLISH) }
    private val symbolFile by lazy { File(context.filesDir, LearnedFiles.SYMBOLS) }
    private val emailHistoryFile by lazy { File(context.filesDir, LearnedFiles.EMAILS) }
    @Volatile private var englishLoaded = false
    @Volatile private var preferenceLoaded = false
    @Volatile private var symbolsLoaded = false
    @Volatile private var startupFilesQueued = false

    /**
     * False until the startup snapshot has been applied on this thread.
     * Saves before that would persist an empty table plus one new row and
     * wipe the file the snapshot has not read yet.
     */
    @Volatile private var startupApplied = false
    private val forgetAfterStartup = LinkedHashSet<LearnedPart>()
    @Volatile private var preferenceDirty = false
    @Volatile private var symbolsDirty = false
    @Volatile private var englishDirty = false
    @Volatile private var emailDirty = false
    /**
     * True only after the packaged English list was applied.
     * [EnglishLexicon.load] replaces that list. [EnglishLexicon.loadUser] and
     * [EmailSuggest.loadHistory] add onto words and domains learned earlier in
     * this session; they do not clear them.
     * When the asset is missing this stays false for the rest of the process.
     * [flushDeferredSaves] then does not write the user-English or email files,
     * so the rows learned this session stay in memory and are not saved.
     */
    @Volatile private var englishMerged = false
    private var cursorSession: CursorSession? = null
    private var composingGlide = false
    private var glideOrigin = 0
    private var glideText = ""
    private var glideBase = -1
    private var glideVisualOffset = 0

    /**
     * Inclusive caret positions of the composing text, remembered while a glide
     * calls setSelection. A late selection update from that call still lies inside
     * the word, and must not drop the composition.
     */
    private var ownedCaretSpan: IntRange? = null

    /** Widths for a space glide. Created on the first glide so unit tests never touch Paint. */
    private val caretPaint: Paint by lazy {
        Paint().apply {
            textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                16f,
                context.resources.displayMetrics,
            )
        }
    }
    private var selStart = -1
    private var selEnd = -1
    private var compositionSpanStart = -1
    private var compositionSpanEnd = -1

    /** Clipboard read for this field. Cleared from the row once the user types. */
    private var clipOffer: ClipOffer? = null
    private var clipVisible = false
    private val clipChipTime = ClipChipTime(clipShowMillis, clipTimer, now, onExpired = { hideClipboard() })

    /**
     * One-time passcode extracted from the clipboard, or null. Set by
     * [refreshOtp] (called on field start and when the system clipboard
     * changes). CONTRACT for sub-agent B: populate in [refreshOtp] and
     * [refreshClipboard], offer a [CandidateSource.OTP] chip in
     * [clipboardCandidates], and commit only [OtpCode.code] in [onCandidate].
     */
    internal var otpOffer: OtpCode? = null

    /** Kind of the focused field, computed once in [onStartInput]. */
    internal var otpFieldKind: OtpFieldKind = OtpFieldKind.NONE

    /**
     * Re-reads the clipboard and extracts an OTP. Called by the service on
     * [onStartInput] (through [refreshClipboard]) and when the system clipboard
     * changes. The offer is kept only when the setting is on and the code is
     * still fresh; the row is republished either way so a stale chip disappears.
     */
    fun refreshOtp() {
        val extracted = if (otpEnabled()) {
            try {
                val offer = clipboard()
                val text = offer?.text
                if (text == null || (text == usedOtpText && offer.copiedAt == usedOtpCopiedAt)) {
                    null
                } else {
                    OtpExtractor.extractOtp(
                        text,
                        copiedTime(offer, text),
                        lenient = otpFieldKind == OtpFieldKind.OTP,
                        letters = otpFieldKind == OtpFieldKind.OTP && takesLetters(editorInfo()),
                    )?.copy(sensitive = offer.sensitive)
                }
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
        val copied = extracted?.takeIf { it.isFresh() }
        val mailed = if (otpEnabled()) mailCodeForField() else null
        // The later of the two: the user just did that.
        otpOffer = if (mailed != null && (copied == null || mailed.foundAt > copied.foundAt)) mailed else copied
        presenter.publish(null, mode, base)
    }

    /** Codes read from mail notifications, or null while that setting is off. */
    internal var mailCodes: MailOtpBox? = null

    /** The mail's code when this field can take it. */
    private fun mailCodeForField(): OtpCode? {
        val code = mailCodes?.current() ?: return null
        val info = editorInfo()
        if (otpFieldKind == OtpFieldKind.NONE && !mayTakeMailCode(info)) return null
        return code.takeIf { takesLetters(info) || it.code.all { char -> char in '0'..'9' } }
    }

    /**
     * How many system inline autofill suggestions the candidate bar shows. While
     * there are any, the clipboard OTP chip is hidden so the same code is not offered twice.
     */
    var inlineSuggestionCount: Int = 0
        set(value) {
            val count = value.coerceAtLeast(0)
            if (field == count) return
            field = count
            presenter.publish(null, mode, base)
        }

    /** Text of the clip whose code was already filled in; it is not offered again. */
    private var usedOtpText: String? = null
    private var usedOtpCopiedAt: Long? = null

    /** Fallback clock: when this process first saw the current clip text. */
    private var seenText: String? = null
    private var seenAt = 0L

    /** The system copy time, or when this process first saw [text]. */
    private fun copiedTime(offer: ClipOffer, text: String): Long {
        offer.copiedAt?.let { return it }
        if (text != seenText) {
            seenText = text
            seenAt = System.currentTimeMillis()
        }
        return seenAt
    }

    fun start() {
        applySavedLetterMode()
        // English, preference, and symbol files are read off the main thread.
        // Until they publish, the in-memory tables stay empty, which is the
        // same as a missing file: keys still commit.
        queueStartupFiles()
        if (startupApplied) loadTradeEnglish()
        loadWordContinuations()
        presenter.publish(null, mode, base)
    }

    private fun queueStartupFiles() {
        if (startupFilesQueued) return
        startupFilesQueued = true
        try {
            englishWorker.execute {
                // Merges into the table, so a pick made before this ran is kept.
                readNamedFile { pickMemoryFile }?.let { lines -> picks.load(lines) }
                val snapshot = try {
                    readStartupSnapshot()
                } catch (error: Throwable) {
                    runCatching { Log.e(TAG, "startup files failed", error) }
                    null
                }
                post {
                    // After close() the tables are still merged, so the deferred saves keep the old rows.
                    val merged = snapshot != null
                    if (snapshot != null) applyStartupSnapshot(snapshot)
                    startupApplied = true
                    // A failed read must not flush the session-only table over the files.
                    if (merged) flushDeferredSaves()
                    forgetAfterStartup.toList().forEach(::forgetLearned)
                    forgetAfterStartup.clear()
                    // After the packaged words, which its order needs.
                    loadTradeEnglish()
                    if (closed && shutdownAfterStartup) englishWorker.shutdown()
                }
            }
        } catch (_: Exception) {
            // The executor is already shut down. Read here so a late start still finishes.
            startupFilesQueued = false
            loadEnglish()
            loadCandidatePreference()
            loadSymbolFrequency()
            startupApplied = true
            flushDeferredSaves()
        }
    }

    /** Settings cleared [part]: drops the copy in memory too, and what a save queued before this one wrote back. */
    fun forgetLearned(part: LearnedPart) {
        if (startupFilesQueued && !startupApplied) {
            // The worker may have read the files already.
            forgetAfterStartup += part
            return
        }
        when (part) {
            LearnedPart.WORDS -> {
                picks.clear()
                preference.load(emptyList())
            }
            LearnedPart.TYPING -> {
                englishLexicon.forgetUser()
                symbolFrequency.load(emptyList())
                emailSuggest.forgetHistory()
            }
            // Nothing of these is kept here.
            LearnedPart.EMOJI, LearnedPart.TOUCHES, LearnedPart.LOGS -> return
        }
        try {
            englishWorker.execute { runCatching { part.deleteFiles(context.filesDir) } }
        } catch (_: Exception) {
            // The worker is closed, so no save is waiting either.
        }
    }

    fun close() {
        closed = true
        clipChipTime.cancel()
        glideTyping.forget()
        if (glideWorker.isInitialized()) glideWorker.value.shutdown()
        selection.close()
        endCursor()
        if (startupFilesQueued && !startupApplied) {
            // The startup post still has to merge the files and write what was learned.
            shutdownAfterStartup = true
        } else {
            englishWorker.shutdown()
        }
    }

    fun onStartInput(restarting: Boolean) {
        glideTyping.forget()
        dropDeletePress()
        zhuyin.dropFixable()
        val info = editorInfo()
        otpFieldKind = otpFieldKind(info)
        selStart = info?.initialSelStart ?: -1
        selEnd = info?.initialSelEnd ?: -1
        editor.startInput(selStart, selEnd)
        noOwnText = null
        if (!restarting) {
            recent.setLength(0)
        }
        cancelComposition()
        clearModifiers()
        refreshClipboard(restarting)
        applySavedLetterMode()
        numberPad = NumberPad.NONE
        openedFromHandwriting = false
        val latin = emailSuggest.isEmailField(info) || EnglishInputPolicy.opensLatin(info)
        inLatinField = latin
        if (latin) {
            // This field opens in Latin. That must not replace the keyboard the user chose.
            val opens = latinFields.modeFor(info, restarting)
            base = if (opens.isLetters) opens else KeyboardMode.LATIN
            mode = if (opens == KeyboardMode.HANDWRITING && handwritingListed()) opens else base
        } else {
            info?.let { NumberPad.from(it.inputType) }?.let { pad ->
                mode = KeyboardMode.NUMBER
                numberPad = pad
            }
            if (mode != KeyboardMode.NUMBER && handwritingChosen() && handwritingListed()) {
                mode = KeyboardMode.HANDWRITING
            }
        }
        presenter.publish(null, mode, base)
        refreshIdleSuggestions()
    }

    fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        if (newSelStart != oldSelStart || newSelEnd != oldSelEnd) editor.caretMoved()
        val kind = editor.reports.reported(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        selStart = newSelStart
        selEnd = newSelEnd
        if (editDepth > 0) return
        zhuyin.noteCaret(newSelStart, newSelEnd, candidatesStart >= 0)
        if (kind == FieldReports.Kind.PAST) {
            // The field has gone on since. What is open now is not what this tells of.
            editor.reports.now?.let { now ->
                selStart = now.start
                selEnd = now.end
            }
            return
        }
        if (candidatesStart >= 0 && candidatesEnd >= candidatesStart && english.active) {
            compositionSpanStart = candidatesStart
            compositionSpanEnd = candidatesEnd
        }
        if (candidatesStart == -1 && candidatesEnd == -1) {
            compositionSpanStart = -1
            compositionSpanEnd = -1
            val owned = ownedCaretSpan
            val inWord = owned != null && newSelStart == newSelEnd && newSelStart in owned
            if (composingGlide || inWord) {
                val gone = inWord && kind == FieldReports.Kind.NEWS && !editor.keepsWord(owned!!.first, newSelStart)
                if (!gone) return
                endCursor()
            }
            ownedCaretSpan = null
            var changed = false
            if (english.active) {
                english.clear()
                changed = true
            }
            if (zhuyin.hasComposition) {
                val ended = editor.reports.endedWord
                // Only the app's mark on it is gone. Half a sentence of bopomofo is no use as plain text.
                if (ended != null && editor.keepsWord(ended.wordStart, newSelStart)) return
                zhuyin.dropChain()
                changed = true
            }
            if (changed) {
                // Keys typed since then may have opened a word in the app again. Both sides start anew.
                editor.finishComposing()
                logState("dropped")
                presenter.show(emptyList())
                presenter.publish(EngineSnapshot(), mode, base)
            }
            if (cursorSession == null && !zhuyin.hasComposition && !english.active && newSelStart == newSelEnd) {
                refreshIdleSuggestions()
            }
        } else if (english.active && newSelStart == newSelEnd &&
            compositionSpanStart >= 0 && newSelStart >= compositionSpanStart && newSelStart <= compositionSpanEnd
        ) {
            english.moveCaret(newSelStart - candidatesStart)
        } else if (kind == FieldReports.Kind.NEWS && english.active && !composingGlide &&
            candidatesStart >= 0 && (newSelStart !in candidatesStart..candidatesEnd || newSelEnd !in candidatesStart..candidatesEnd)
        ) {
            // The caret was put elsewhere in the text. The word stays there as it is, and keys act where the caret is.
            english.clear()
            editor.finishComposing()
            presenter.show(emptyList())
            presenter.publish(EngineSnapshot(), mode, base)
            if (newSelStart == newSelEnd) refreshIdleSuggestions()
        }
    }

    fun onFinishInput() {
        glideTyping.settle()
        glideTyping.forget()
        dropDeletePress()
        clipChipTime.cancel()
        zhuyin.dropFixable()
        endCursor()
        english.finish(trailing = "", takePrediction = false)
        cancelComposition()
        selStart = -1
        selEnd = -1
    }

    /** Space can glide the editor caret, or the caret inside zhuyin or an English word. */
    fun canMoveCursor(): Boolean = !closed

    /** Which zhuyin key is likely next, for the keyboard's touch sensing. Null when not zhuyin. */
    fun nextKeyPrior(): Map<String, Float>? = if (mode == KeyboardMode.ZHUYIN) zhuyin.nextKeyPrior() else null

    /** The same with the words typed so far, for deciding which key a touch is. */
    fun nextTouchPrior(): Map<String, Float>? = if (mode == KeyboardMode.ZHUYIN) zhuyin.nextTouchPrior() else null

    /**
     * Takes the editor text once. Later samples reuse it, so a drag does not re-read the field.
     * While zhuyin or an English word is open, the glide stays inside that composition and
     * does not read the field. False when there is nothing to move; the space bar then stays a tap.
     */
    fun beginCursor(): Boolean {
        glideTyping.settle()
        spaceUndo = null
        if (!canMoveCursor()) return false
        composingCaret()?.let { target ->
            glideText = target.text
            glideOrigin = target.caret.coerceIn(0, glideText.length)
            glideVisualOffset = target.visualOffset
            glideBase = compositionAnchor(glideVisualOffset + glideOrigin)
            rememberOwnedSpan(glideBase, target.length)
            composingGlide = true
            cursorSession = null
            return true
        }
        if (zhuyin.hasComposition) {
            // Only chosen Hanzi, which has no caret of its own. The glide is taken and moves nothing.
            glideText = ""
            glideOrigin = 0
            glideVisualOffset = 0
            glideBase = compositionAnchor(0)
            rememberOwnedSpan(glideBase, 0)
            composingGlide = true
            cursorSession = null
            return true
        }
        // The caret of a terminal cannot be put anywhere, so the slide would only cost the space.
        if (inTerminal()) return false
        val session = readCursor() ?: return false
        dismissSuggestions()
        cursorSession = session
        glideOrigin = (session.cursor - session.startOffset).coerceIn(0, session.text.length)
        composingGlide = false
        return true
    }

    /**
     * [dxPx] and [dyPx] are pixels from where the glide engaged.
     * False when the snapped caret did not move.
     */
    fun moveCursor(dxPx: Float, dyPx: Float): Boolean {
        if (composingGlide) return moveComposingCaret(dxPx, dyPx)
        val session = cursorSession ?: return false
        val moved = CursorMotion.nearest(
            session.text,
            glideOrigin,
            dxPx,
            dyPx,
            ::textWidth,
            lineHeight(),
        )
        val absolute = session.startOffset + moved
        if (absolute == session.cursor) return false
        val applied = try {
            editor.setSelection(absolute, absolute)
        } catch (_: Exception) {
            false
        }
        if (!applied) return false
        session.cursor = absolute
        return true
    }

    /** The glide moves inside the bopomofo, so the keyboard keeps showing it clearly. */
    fun glidesInReading(): Boolean = composingGlide && !english.active && zhuyin.hasComposition

    fun endCursor() {
        cursorSession = null
        composingGlide = false
        glideText = ""
        glideBase = -1
    }

    /** The 手寫鍵盤 switch: handwriting is one of the keyboards to switch between. */
    var handwritingKeyboardOn: () -> Boolean = { true }

    /** The 用筆書寫 switch: the pen opens handwriting, whether or not it is in the list. */
    var penWritingOn: () -> Boolean = { true }

    private fun inPassword(): Boolean = EnglishInputPolicy.isPassword(editorInfo())

    /** Asked before anything typed in this field is remembered. */
    private fun mayLearn(): Boolean = EnglishInputPolicy.mayLearn(editorInfo())

    /** Whether the globe key reaches handwriting in this field. Its list shows the same. */
    fun handwritingListed(): Boolean = handwritingKeyboardOn() && !inPassword()

    /** The keyboard the globe key's list marks as the current one. */
    fun currentKeyboard(): KeyboardMode = home

    /**
     * Switches to [next], one of [KeyboardSwitch.list], and keeps it for the fields to come. In a field that
     * opens in Latin by itself, only that field keeps it.
     */
    fun chooseKeyboard(next: KeyboardMode) {
        if (closed || mode == KeyboardMode.NUMBER) return
        if (next == KeyboardMode.HANDWRITING) {
            if (!handwritingListed()) return
            if (inLatinField) latinFields.note(editorInfo(), next) else if (!handwritingChosen()) onHandwritingChosen(true)
        }
        setMode(next)
    }

    /** The first handwriting candidate goes in, as Enter does for zhuyin. False when there is none. */
    fun takeFirstInk(): Boolean {
        if (closed || mode != KeyboardMode.HANDWRITING) return false
        onCandidate(presenter.presented.firstOrNull() ?: return false)
        return true
    }

    /** Runs after a handwriting candidate was committed, so the panel can wipe its strokes. */
    var onHandwritingPick: () -> Unit = {}

    /** The handwriting panel's recognition result. Ignored once the keyboard has left that panel. */
    fun showHandwritingCandidates(texts: List<String>) {
        if (closed || mode != KeyboardMode.HANDWRITING) return
        val list = texts.mapIndexed { index, text ->
            Candidate(text = text, source = CandidateSource.SUGGESTION, span = 0)
        }
        presenter.show(list)
        presenter.publish(EngineSnapshot(candidates = list), mode, base)
    }

    /** Text before the caret for the recognizer's pre-context. */
    fun handwritingContext(): String = try {
        editor.textBefore(com.fskeyboard.ime.ink.InkRequest.PRE_CONTEXT_MAX)?.toString().orEmpty()
    } catch (_: Exception) {
        ""
    }

    /** Whether a finger that goes on from a letter key draws words in this field. Asked for every touch, so it reads nothing. */
    fun canGlideType(zhuyinOn: Boolean, englishOn: Boolean): Boolean = when {
        closed || modifiers.isActive() -> false
        mode == KeyboardMode.ZHUYIN -> zhuyinOn && !inPassword() && selection.ready
        mode == KeyboardMode.LATIN ->
            englishOn && EnglishInputPolicy.shouldCompose(editorInfo()) && !emailSuggest.isEmailField(editorInfo())
        else -> false
    }

    /** A finger draws over the letter keys. [ended] when the glide is over, or a word of it. */
    fun onGlide(stroke: GlideStroke, ended: Boolean) {
        if (closed || !mode.isLetters) return
        spaceUndo = null
        zhuyin.dropFixable()
        if (!ended) {
            glideTyping.moving(stroke)
            return
        }
        hideClipboard()
        glideTyping.ended(stroke)
    }

    /** The glide was broken off, or the finger went back to the key it came from. */
    fun onGlideDropped() {
        if (!closed) glideTyping.dropped()
    }

    fun onKey(action: KeyAction) {
        glideTyping.settle()
        spaceUndo = null
        if (action !is KeyAction.Backspace && deleteHeld) {
            deleteHeld = false
            refreshOwed = true
        }
        // Only the delete key and new bopomofo keep the last sent line correctable.
        if ((action !is KeyAction.Backspace && action !is KeyAction.Bopomofo) || modifiers.isActive()) {
            zhuyin.dropFixable()
        }
        if (action is KeyAction.Computer) {
            onComputer(action)
            return
        }
        if (modifiers.isActive() && sendModified(action)) return
        // Latin only. A symbol page dismisses the row, then the word is drawn again.
        val typingEnglish = mode == KeyboardMode.LATIN &&
            EnglishInputPolicy.shouldCompose(editorInfo()) &&
            (english.active || (action is KeyAction.Character && action.value.isLetter()))
        if (refreshOwed) {
            // These keys look their own row up. Any other key may need the row the hold left out.
            val looksUp = action is KeyAction.Backspace || action is KeyAction.Bopomofo || typingEnglish
            if (looksUp) refreshOwed = false else refreshAfterHold()
        }
        if (action !is KeyAction.Bopomofo && !typingEnglish) dismissSuggestions()
        when (action) {
            is KeyAction.Punctuation -> deliverPunctuation(action.text)
            is KeyAction.SetMode -> setMode(action.mode)
            KeyAction.NextKeyboard -> chooseKeyboard(KeyboardSwitch.next(home, base, handwritingListed()))
            KeyAction.Shift, KeyAction.KeyboardList, KeyAction.ClearInk, is KeyAction.Panel -> Unit
            KeyAction.Backspace -> deliverBackspace()
            else -> {
                if (action is KeyAction.Space || action is KeyAction.Character ||
                    action is KeyAction.Bopomofo
                ) {
                    hideClipboard()
                }
                when (stateFor(mode).handle(action)) {
                    KeyFate.Consumed -> Unit
                    KeyFate.Continue -> deliverUnconsumed(action)
                }
            }
        }
    }

    private fun stateFor(mode: KeyboardMode): KeyState = when (mode) {
        KeyboardMode.ZHUYIN -> zhuyinState
        KeyboardMode.LATIN -> latinState
        KeyboardMode.SYMBOLS, KeyboardMode.SYMBOLS_MORE -> symbolState
        KeyboardMode.NUMBER -> numberState
        KeyboardMode.EMOJI -> symbolState // emoji grid commits directly; no composing state needed
        KeyboardMode.HANDWRITING -> symbolState // punctuation, space, delete and enter
    }

    /**
     * Locks [key] after a long press, or unlocks it when that key is tapped again.
     * Releasing the finger does not call this with down false.
     */
    fun setModifierHeld(key: ComputerKey, down: Boolean) {
        modifiers.hold(key, down)
        publishModifiers()
    }

    /**
     * A symbol is typed and a tap-armed modifier is cleared. A held modifier stays.
     * A modifier waits. Any other computer key is delivered, then the tap-armed ones clear.
     */
    private fun onComputer(action: KeyAction.Computer) {
        val key = action.key
        val symbol = key.symbol
        if (symbol != null) {
            clearLatched()
            deliverPunctuation(symbol.toString())
            return
        }
        if (key.modifier && !action.repeating) {
            modifiers.toggle(key)
            publishModifiers()
            return
        }
        if (key.modifier) {
            dismissSuggestions()
            hideClipboard()
            if (english.active) english.finish(trailing = "", takePrediction = false)
            if (mode == KeyboardMode.ZHUYIN && zhuyin.hasComposition) zhuyin.finish()
            editor.sendDownUp(key.keyCode, modifiers.metaState() or key.metaState)
            return
        }
        dismissSuggestions()
        hideClipboard()
        if (english.active) english.finish(trailing = "", takePrediction = false)
        if (mode == KeyboardMode.ZHUYIN && zhuyin.hasComposition) zhuyin.finish()
        val kind = signalKey(key)
        if (kind == null) {
            editor.sendDownUp(key.keyCode, modifiers.metaState())
        } else {
            val signal = keySignal(
                kind,
                signalType(),
                action.shift,
                modifiers.metaState(),
            )
            when (signal) {
                is KeySignal.Event -> editor.sendDownUp(signal.keyCode, signal.meta)
                is KeySignal.Surrounding -> if (!clearSelection()) {
                    if (signal.after > 0) editor.deleteForward() else editor.deleteOne()
                }
            }
        }
        clearLatched()
    }

    /**
     * The next letter, space, enter, or backspace after Ctrl, Alt, Fn, or Meta.
     * Fn plus 1–9, 0, o, or p sends F1–F12. The function key itself is the event,
     * so that press does not also carry the Fn meta. Another latched modifier stays.
     * Returns false when this key has no key code, so the normal path still runs.
     */
    private fun sendModified(action: KeyAction): Boolean {
        if (action is KeyAction.Backspace) {
            val signal = keySignal(
                SignalKey.BACKSPACE,
                signalType(),
                ShiftMode.OFF,
                modifiers.metaState(),
            )
            if (signal !is KeySignal.Event) return false
            dismissSuggestions()
            hideClipboard()
            if (english.active) english.finish(trailing = "", takePrediction = false)
            if (mode == KeyboardMode.ZHUYIN && zhuyin.hasComposition) zhuyin.finish()
            editor.sendDownUp(signal.keyCode, signal.meta)
            clearLatched()
            return true
        }
        val fnFunction = (action as? KeyAction.Character)
            ?.takeIf { modifiers.has(ComputerKey.FN) }
            ?.let { fnFunctionKeyCode(it.value) }
        val shift = fnFunction == null &&
            action is KeyAction.Character &&
            action.value.isLetter() &&
            action.value.isUpperCase()
        val keyCode = fnFunction ?: when (action) {
            is KeyAction.Character -> computerKeyCode(action.value)
            KeyAction.Space -> KeyEvent.KEYCODE_SPACE
            KeyAction.Enter -> KeyEvent.KEYCODE_ENTER
            else -> null
        }
        if (keyCode == null) {
            clearLatched()
            return false
        }
        dismissSuggestions()
        hideClipboard()
        if (english.active) english.finish(trailing = "", takePrediction = false)
        if (mode == KeyboardMode.ZHUYIN && zhuyin.hasComposition) zhuyin.finish()
        val meta = modifiers.metaState(shift).let { state ->
            if (fnFunction != null) state and ComputerKey.FN.metaState.inv() else state
        }
        editor.sendDownUp(keyCode, meta)
        clearLatched()
        return true
    }

    /** Drops a tap-armed modifier. A locked modifier stays until its key is tapped again. */
    private fun clearLatched() {
        if (!modifiers.hasLatched()) return
        modifiers.clearLatched()
        publishModifiers()
    }

    private fun clearModifiers() {
        if (!modifiers.isActive()) return
        modifiers.clear()
        publishModifiers()
    }

    private fun publishModifiers() {
        onComputerModifiers(modifiers.active())
        onLockedModifiers(modifiers.locked())
    }

    /**
     * Chooses [candidate] for the front syllables it spans. The rest stays to be chosen.
     * A suggestion, offered with nothing typed, is committed as it is.
     */
    fun onCandidate(candidate: Candidate) {
        glideTyping.settle()
        // Only what was written. The clipboard and code chips show here too and go their own way.
        if (mode == KeyboardMode.HANDWRITING && candidate.source == CandidateSource.SUGGESTION) {
            hideClipboard()
            commit(candidate.text)
            presenter.show(emptyList())
            presenter.publish(EngineSnapshot(), mode, base)
            onHandwritingPick()
            return
        }
        if (candidate.source == CandidateSource.CLIPBOARD) {
            pasteClipboard()
            return
        }
        if (candidate.source == CandidateSource.OTP) {
            val used = otpOffer ?: return
            commit(used.code, typed = false)
            if (used.fromMail) {
                mailCodes?.markUsed()
                otpOffer = null
                presenter.publish(null, mode, base)
                return
            }
            // Used once; the same clip text must not be offered again in this process.
            usedOtpText = used.source
            usedOtpCopiedAt = try {
                clipboard()?.copiedAt
            } catch (_: Exception) {
                null
            }
            otpOffer = null
            presenter.publish(null, mode, base)
            return
        }
        if (candidate.source == CandidateSource.UPDATE) {
            updateOffer?.let { offer -> onInstallUpdate?.invoke(offer) }
            return
        }
        if (zhuyin.acceptCandidate(candidate)) return
        // The symbol pages keep the open English word, so a pick there replaces it too.
        if ((mode == KeyboardMode.LATIN || mode.isSymbols) && english.active) {
            english.acceptCandidate(candidate)
            return
        }
        if (mode != KeyboardMode.ZHUYIN || !zhuyin.hasComposition) {
            val isEmail = isEmailContext()
            val text = candidate.text
            commit(text)
            if (isEmail) {
                recordEmail(text, beforeUsername())
            }
            if (isSymbol(text)) learnSymbol(textBeforeCursor(), text)
            refreshIdleSuggestions()
        }
    }

    /** The tool on the candidate bar. This field only. */
    fun openHandwriting() {
        if (!closed && handwritingListed()) setMode(KeyboardMode.HANDWRITING)
    }

    /** The pen's side button, or a pen tap on the field. This field only, and also while it is not in the list. */
    fun openHandwritingByPen() {
        if (!closed && penWritingOn()) setMode(KeyboardMode.HANDWRITING)
    }

    /**
     * Leaving zhuyin commits what was typed, the way Enter does.
     * The digit pad is not in this path. A field opens it, and the next field closes it.
     * [modeLeave] is not asked about the digit pad or a switch onto the same mode.
     */
    private fun setMode(next: KeyboardMode) {
        glideTyping.settle()
        if (next == KeyboardMode.NUMBER || mode == KeyboardMode.NUMBER) return
        if (next == mode) return
        if (next == KeyboardMode.HANDWRITING && inPassword()) return
        val fromHandwriting = home == KeyboardMode.HANDWRITING
        val leave = modeLeave(mode, next)
        if (leave.english == CompositionLeave.COMMIT_TYPED) {
            english.finish(trailing = "", takePrediction = false)
        }
        clearModifiers()
        if (leave.zhuyin == CompositionLeave.COMMIT_TYPED && zhuyin.hasComposition) {
            zhuyin.finish()
        }
        // A field that opened in Latin by itself says nothing about the keyboard for the other fields.
        if (next.isLetters && next != base && !inLatinField) onLetterMode(next)
        if (next.isLetters) base = next
        openedFromHandwriting = fromHandwriting && !next.isLetters && next != KeyboardMode.HANDWRITING
        if (fromHandwriting && next.isLetters && handwritingChosen() && !inLatinField) onHandwritingChosen(false)
        // Not handwriting: the pen opens that for one time.
        if (inLatinField && next.isLetters) latinFields.note(editorInfo(), next)
        mode = next
        presenter.show(emptyList())
        presenter.publish(null, mode, base)
    }

    /**
     * Punctuation and a computer-key symbol. An open English word is finished with [text]
     * and not committed again, even when the field text does not match the word.
     */
    private fun deliverPunctuation(text: String) {
        if (english.active) {
            english.finish(trailing = text, takePrediction = false)
            return
        }
        if (mode == KeyboardMode.ZHUYIN && zhuyin.hasComposition) {
            zhuyin.finish()
        }
        commit(text)
        if (isSymbol(text)) learnSymbol(textBeforeCursor(), text)
        refreshIdleSuggestions()
    }

    /** Keys the current state did not take. Punctuation and email domains are not handled here. */
    private fun deliverUnconsumed(action: KeyAction) {
        when (action) {
            KeyAction.Enter -> performEnter()
            KeyAction.Space -> {
                commit(" ")
                refreshIdleSuggestions()
                spaceUndo = SpaceUndo.Space
            }
            is KeyAction.Character -> commit(action.value.toString())
            is KeyAction.Bopomofo -> commit(action.label)
            else -> Unit
        }
    }

    /** False when the last backspace changed nothing, so a hold can stop. */
    fun backspaceProgress(): Boolean = backspaceMoved

    private var backspaceMoved = true

    /** From the touch on the delete key until [endDeletePress]. */
    private var deleteDown = false

    /**
     * The delete key is held and repeating. Each repeat then only deletes: no selection, no
     * completions, no next words. A lookup per repeat would be thrown away by the next one, and it
     * runs on the thread that has to send that next one.
     */
    private var deleteHeld = false

    /** A hold ended and its one lookup has not run yet. */
    private var refreshOwed = false

    /** A new press of the delete key, not a repeat of a hold. */
    fun beginDeletePress() {
        glideTyping.settle()
        deleteDown = true
        editor.beginDeletePress()
    }

    /** The next backspace is a repeat of the press that is still down. */
    fun beginDeleteHold() {
        deleteDown = true
        deleteHeld = true
        refreshOwed = false
    }

    /** The finger left the delete key. After a hold the row is looked up once, for what is left. */
    fun endDeletePress() {
        deleteDown = false
        if (!deleteHeld) {
            if (!closed) selection.deleteReleased()
            return
        }
        deleteHeld = false
        refreshOwed = true
        // After this touch event, so the key is drawn released first.
        post { if (refreshOwed) refreshAfterHold() }
    }

    private fun refreshAfterHold() {
        refreshOwed = false
        if (closed) return
        when {
            zhuyin.hasComposition -> zhuyin.refreshAfterHold()
            english.active -> english.reload()
            else -> refreshIdleSuggestions()
        }
    }

    /** The field changed or the keyboard closed under the finger. */
    private fun dropDeletePress() {
        deleteDown = false
        deleteHeld = false
        refreshOwed = false
    }

    /** Null unless the delete record is on. */
    var deleteLog: com.fskeyboard.ime.keyboard.DeleteLog? = null

    private var deleteResult = "changed"

    /** The word open here and the one in the app had come apart. No text, only that it happened. */
    private fun logState(what: String) {
        deleteLog?.state(System.currentTimeMillis(), mode.name, what, editorInfo()?.packageName)
    }

    private fun deliverBackspace() {
        backspaceMoved = true
        english.consumedBackspace = false
        val composition = if (english.active) english.caretInfo() else "none"
        val mended = editor.mendedWords
        deleteResult = "changed"
        deliverBackspaceNow()
        if (editor.mendedWords != mended) deleteResult += "+mended"
        deleteLog?.finish(composition, deleteResult, editorInfo()?.packageName)
    }

    private fun deliverBackspaceNow() {
        if (mode != KeyboardMode.ZHUYIN) zhuyin.dropFixable()
        if ((mode == KeyboardMode.LATIN || mode.isSymbols) && clearSelection()) {
            backspaceMoved = true
            deleteResult = "selection"
            return
        }
        // While reports are on their way, the last one tells where the caret was, not where it is.
        if (english.active && !editor.reports.behind) {
            english.alignCaretToField(selStart, selEnd, compositionSpanStart, compositionSpanEnd)
        }
        when (stateFor(mode).handle(KeyAction.Backspace)) {
            KeyFate.Consumed -> {
                backspaceMoved = when {
                    english.consumedBackspace -> english.backspaceMoved()
                    mode == KeyboardMode.ZHUYIN -> zhuyin.deleteMoved
                    else -> true
                }
                deleteResult = "composition"
            }
            KeyFate.Continue -> backspaceMoved = deleteFieldBeforeCaret()
        }
    }

    /** False when there is no field. A key event counts as progress. A selection clear does too. */
    private fun deleteFieldBeforeCaret(): Boolean {
        if (!editor.hasField()) {
            deleteResult = "no-field"
            return false
        }
        val signal = keySignal(
            SignalKey.BACKSPACE,
            signalType(),
            ShiftMode.OFF,
            modifiers.metaState(),
        )
        return when (signal) {
            is KeySignal.Event -> {
                deleteResult = "key-event"
                editor.sendDownUp(signal.keyCode, signal.meta)
                clearLatched()
                true
            }
            is KeySignal.Surrounding -> {
                if (clearSelection()) return true
                val progressed = editor.deleteOne()
                deleteResult = editor.lastDeleteOutcome.label
                if (progressed) recent.setLength(recent.length - lastCharacterLength(recent))
                progressed
            }
        }
    }

    /** What the field in front answered to [inTerminal]. Null until it was asked. */
    private var noOwnText: Boolean? = null

    /**
     * A field that passes what it is given on to a program, as a terminal does, and has no text of its own. What can
     * be read there is what the program printed, which follows a key some time later. Looking there right after a
     * delete tells nothing about it. Such a field says that it wants no suggestions, and has no text to extract.
     */
    private fun inTerminal(): Boolean {
        noOwnText?.let { return it }
        if (!EnglishInputPolicy.wantsPlainKeys(editorInfo())) return false
        // No answer at all can also be an app that is busy. That is asked again the next time.
        if (editor.textBefore(1) == null) return false
        return (editor.extractedText(1) == null).also { noOwnText = it }
    }

    /** The input type that decides how a delete is sent. A terminal gets the key, like a field without a type. */
    private fun signalType(): Int = if (inTerminal()) InputType.TYPE_NULL else editorInfo()?.inputType ?: 0

    /** True when a selection was removed. A neighboring character is left in place. */
    private fun clearSelection(): Boolean {
        val selected = try {
            editor.selectedText()
        } catch (_: Exception) {
            null
        }
        val hasSelection = !selected.isNullOrEmpty() || (selStart >= 0 && selEnd >= 0 && selStart != selEnd)
        if (!hasSelection) return false
        editor.commitText("")
        // The word was in the selection, or the app ends it now. The next letter must not write it again.
        english.clear()
        selStart = -1
        selEnd = -1
        recent.setLength(0)
        return true
    }

    /**
     * Next words after the Han text at the caret, then symbols learned after that word.
     * A space, no text, or a selection leaves the row empty. Composition and the English
     * word keep their own candidates.
     */
    private fun refreshIdleSuggestions() {
        if (deleteHeld) return
        if (closed || zhuyin.hasComposition || english.active || !mode.isLetters || cursorSession != null || composingGlide) {
            // Typing cancels what 會意 was doing, so it is asked again once the row is idle.
            orderingFor = null
            return
        }
        if (selStart >= 0 && selEnd >= 0 && selStart != selEnd) return
        val before = textBeforeCursor()
        val words = idleWords(before)
        val symbols = symbolFrequency.predict(before)
        val candidates = ArrayList<Candidate>(words.size + symbols.size)
        var index = 0
        for (text in words) {
            index += 1
            candidates.add(idleSuggestion(text, index))
        }
        for (text in symbols) {
            index += 1
            candidates.add(idleSuggestion(text, index))
        }
        updateOffer?.let { candidates.add(0, updateChip(it)) }
        if (candidates == presenter.presented) return
        presenter.show(candidates)
        presenter.publish(EngineSnapshot(candidates = candidates), mode, base)
    }

    /** The words 會意 put in order, and the text they came for. */
    private var orderedWords: Pair<String, List<String>>? = null

    /** The text 會意 is working on now. */
    private var orderingFor: String? = null

    /**
     * The next words for [before]: the tables' at once, then, with [nextWordsByContext], those 會意 puts in order,
     * which come a moment later and show the row again. Not where the keyboard may not learn, as in a password.
     */
    private fun idleWords(before: String): List<String> {
        val tables = lexiconStore.following(before)
        if (!nextWordsByContext() || !mayLearn() || !orderable(before)) return tables
        orderedWords?.let { (text, words) -> if (text == before) return words }
        if (orderingFor != before) {
            orderingFor = before
            decoder?.nextWords(before, lexiconStore.following(before, NEXT_WORDS_FROM_TABLES)) { words ->
                orderingFor = null
                orderedWords = before to words
                refreshIdleSuggestions()
            }
        }
        return tables
    }

    /** Han text that does not end in a space or a line break. */
    private fun orderable(before: String): Boolean =
        before.isNotEmpty() && !before.last().isWhitespace() && before.codePoints().anyMatch(Character::isIdeographic)

    private fun idleSuggestion(text: String, index: Int): Candidate {
        return Candidate(
            text = text,
            source = CandidateSource.SUGGESTION,
            span = 0,
        )
    }

    /** A newer release the keyboard-open check found. Drawn as the first idle chip. */
    private var updateOffer: com.fskeyboard.ime.update.UpdateOffer? = null

    /** Runs when the update chip is tapped. The service downloads and installs from here. */
    var onInstallUpdate: ((com.fskeyboard.ime.update.UpdateOffer) -> Unit)? = null

    /** Remembers a newer release, or clears the chip when the installed build is current. */
    fun offerUpdate(update: com.fskeyboard.ime.update.UpdateOffer?) {
        if (updateOffer == update) return
        updateOffer = update
        refreshIdleSuggestions()
    }

    private fun updateChip(update: com.fskeyboard.ime.update.UpdateOffer): Candidate {
        return Candidate(
            text = words(R.string.update_chip, update.version),
            // Not an engine row and not a ranked suggestion, so no path reads this index.
            source = CandidateSource.UPDATE,
            span = 0,
        )
    }

    /** The field text before the caret, or the characters this keyboard just committed. */
    private fun textBeforeCursor(): String {
        return try {
            editor.textBefore(64)?.toString() ?: recent.toString()
        } catch (_: Exception) {
            recent.toString()
        }
    }

    private fun learnSymbol(before: String, symbol: String) {
        // [before] is what the field holds, so in a password field it is the password.
        if (closed || !mayLearn() || !symbolFrequency.learn(before, symbol)) return
        if (!startupApplied) {
            symbolsDirty = true
            return
        }
        writeSymbolFile(symbolFrequency.serialize())
    }

    private fun loadSymbolFrequency() {
        if (symbolsLoaded || startupFilesQueued) return
        symbolsLoaded = true
        applySymbolLines(readFileLines(symbolFile))
    }

    /** Reads lexicon.bin off the main thread. A missing file leaves the row without next words. */
    private fun loadWordContinuations() {
        lexiconStore.ensureContinuations(stillOpen = { !closed }) {
            refreshIdleSuggestions()
        }
    }

    /** Drops symbol suggestions once the user does something else. */
    private fun dismissSuggestions() {
        if (zhuyin.hasComposition || presenter.presented.isEmpty()) return
        presenter.show(emptyList())
        presenter.publish(EngineSnapshot(), mode, base)
    }

    private fun remember(text: String) {
        recent.append(text)
        if (recent.length > RECENT_CHARS) recent.delete(0, recent.length - RECENT_CHARS)
    }

    private fun performEnter() {
        hideClipboard()
        val choice = EnterActions.choose(editorInfo())
        if (!choice.newline) {
            val acted = editor.performAction(choice.actionId) ?: return
            if (acted) {
                recent.setLength(0)
                return
            }
        } else if (!editor.hasField()) {
            return
        }
        if (choice.newline) {
            commit("\n")
            refreshIdleSuggestions()
        }
    }

    private fun apply(snapshot: EngineSnapshot) {
        val inline = snapshot.composingPreview.ifEmpty { snapshot.preedit }
        presenter.publish(snapshot, mode, base)
        if (closed) return
        onRow?.invoke(if (snapshot.preedit.isEmpty()) emptyList() else zhuyin.reading(), presenter.presented.firstOrNull()?.text)
        if (!editor.hasField()) return
        val composingStart = System.nanoTime()
        val mended = editor.mendedWords
        traced("ime.setComposing") {
            if (inline.isNotEmpty()) {
                editor.setComposing(inline)
                val caret = visualCaret(inline)
                if (caret >= inline.length) ownedCaretSpan = null else placeComposingCaret(inline, caret)
            } else {
                ownedCaretSpan = null
                editor.clearUnderline()
            }
        }
        KeyStages.noteComposing(System.nanoTime() - composingStart)
        if (editor.mendedWords != mended) logState("mended")
    }

    /** Caret inside the underlined text. The end means setComposingText already placed it. */
    private fun visualCaret(inline: String): Int {
        val target = composingCaret() ?: return inline.length
        if (target.length != inline.length || !inline.endsWith(target.text)) return inline.length
        return (target.visualOffset + target.caret).coerceIn(0, inline.length)
    }

    /** The open word a caret can move in: an English word, or bopomofo. */
    private fun composingCaret(): CompositionCaret? =
        english.caretTarget() ?: if (mode == KeyboardMode.ZHUYIN) zhuyin.caretTarget() else null

    /**
     * setComposingText leaves the caret at the end of [text]. A caret in the middle
     * is then moved with setSelection. A missing extract skips that; the next insert
     * still rewrites the whole composing string.
     */
    private fun placeComposingCaret(text: String, caret: Int) {
        val extracted = try {
            editor.extractedText(MAX_EXTRACT)
        } catch (_: Exception) {
            null
        } ?: return
        val absolute = composingSelection(extracted.selectionEnd, text.length, caret) ?: return
        val start = absolute - caret
        ownedCaretSpan = start..(start + text.length)
        try {
            editor.setSelection(absolute, absolute)
        } catch (_: Exception) {
            // The buffer caret is already updated. The next key writes it again.
        }
    }

    private fun moveComposingCaret(dxPx: Float, dyPx: Float): Boolean {
        val next = CursorMotion.nearest(glideText, glideOrigin, dxPx, dyPx, ::textWidth, lineHeight())
        val target = composingCaret() ?: return false
        if (next == target.caret) return false
        if (english.active) english.moveCaret(next) else zhuyin.moveCaret(next)
        val anchor = glideBase
        if (anchor >= 0) {
            try {
                editor.setSelection(anchor + glideVisualOffset + next, anchor + glideVisualOffset + next)
            } catch (_: Exception) {
                // The next key rewrites the composing text and places the caret.
            }
        }
        // The bubble shows the caret in the bopomofo.
        if (!english.active) presenter.publish(null, mode, base)
        return true
    }

    /** Absolute start of the composing text, assuming the editor caret is at [caret] inside it. */
    private fun compositionAnchor(caret: Int): Int {
        val session = readCursor() ?: return -1
        val start = session.cursor - caret
        return if (start < 0) -1 else start
    }

    private fun rememberOwnedSpan(start: Int, length: Int) {
        ownedCaretSpan = if (start < 0) null else start..(start + length)
    }

    private fun textWidth(text: String): Float = glideWidth?.invoke(text) ?: caretPaint.measureText(text)

    private fun lineHeight(): Float = if (glideWidth != null) 1f else caretPaint.fontSpacing.coerceAtLeast(1f)

    private fun commit(text: String, typed: Boolean = true) {
        hideClipboard()
        zhuyin.noteForeignCommit()
        if (typed) editor.commitText(text) else editor.insertText(text)
        remember(text)
    }

    /**
     * Drops the clipboard chip once the user types, or once its time is up. Deleting back to an
     * empty field does not bring it back; the next time the keyboard opens reads the clip again.
     * A tap on the chip does not come through here, so the chip stays for another paste.
     * The OTP chip stays: it ends when used, expired, replaced or the field ends.
     */
    private fun hideClipboard() {
        if (!clipVisible) return
        clipVisible = false
        presenter.publish(null, mode, base)
    }

    /** Drops the chip after the system clipboard was cleared. The next open reads it again. */
    fun dismissClipboard() {
        clipOffer = null
        otpOffer = null
        if (!clipVisible) return
        clipVisible = false
        presenter.publish(null, mode, base)
    }

    /** Commits the cached offer, not the short chip label, and leaves the chip up. */
    private fun pasteClipboard() {
        val offer = clipOffer ?: return
        if (!editor.hasField()) return
        if (pasteClip(editor, offer, editorInfo())) clipChipTime.notePasted(offer)
    }

    /**
     * The clipboard button of the idle bar: reads the clip now and pastes it, however old it is.
     * Changes no chip state.
     */
    fun pasteFromTool() {
        val offer = try {
            clipboard()
        } catch (_: Exception) {
            null
        } ?: return
        if (!editor.hasField()) return
        pasteClip(editor, offer, editorInfo())
    }

    private fun refreshClipboard(restarting: Boolean) {
        val stillUp = restarting && clipVisible
        clipOffer = try {
            clipboard()
        } catch (_: Exception) {
            null
        }
        clipVisible = clipOffer?.let { clipChipTime.open(it, stillUp) } ?: false
        refreshOtp()
    }

    /** Restores the saved letter keyboard without writing the preference again. */
    private fun applySavedLetterMode() {
        val saved = try {
            letterMode()
        } catch (_: Exception) {
            return
        }
        if (!saved.isLetters) return
        mode = saved
        base = saved
    }

    private fun loadEnglish() {
        if (englishLoaded || startupFilesQueued) return
        englishLoaded = true
        val english = readAssetLines(ENGLISH_ASSET)
        applyEnglishLines(
            english,
            if (english != null) readFileLines(userEnglishFile) else null,
            if (english != null) readFileLines(emailHistoryFile) else null,
        )
    }

    private fun showEmailDomainsAfterAt() {
        val before = editor.textBefore(64)?.toString().orEmpty()
        val domains = emailSuggest.candidates("", before, ENGLISH_CANDIDATES)
        val candidates = domains.mapIndexed { index, text ->
            Candidate(
                text = text,
                source = CandidateSource.SUGGESTION,
                span = 0,
            )
        }
        if (candidates.isNotEmpty()) {
            presenter.show(candidates)
            presenter.publish(EngineSnapshot(candidates = candidates), mode, base)
        }
    }

    private fun acceptCommitted(text: String) {
        presenter.show(emptyList())
        if (text.isNotEmpty()) commit(text)
        clearComposing()
        presenter.publish(EngineSnapshot(), mode, base)
    }

    private fun clearComposing() {
        editor.finishComposing()
    }

    /**
     * Drops an in-progress word. An empty field is left untouched: [android.view.inputmethod.InputConnection.setComposingText]
     * with an empty string replaces the current selection, which deletes a browser address bar
     * that selected its text when focused.
     */
    private fun cancelComposition() {
        val discard = zhuyin.hasComposition || english.active
        zhuyin.dropChain()
        english.clear()
        presenter.show(emptyList())
        if (!discard) return
        editor.clearUnderline()
    }

    private fun ui(candidates: List<Candidate>): ImeUiState {
        val lookedUp = shownCandidates(mode, candidates)
        val hasUnconfirmed = (mode == KeyboardMode.ZHUYIN && zhuyin.hasComposition) || english.active ||
            (mode == KeyboardMode.HANDWRITING && lookedUp.isNotEmpty())
        val visible = if (lookedUp.isEmpty() && !hasUnconfirmed) clipboardCandidates() else lookedUp
        return ImeUiState(
            mode = mode,
            base = base,
            home = home,
            candidates = CandidateUiState(
                candidates = visible,
                message = if (visible.isEmpty()) statusMessage() else "",
                openSyllables = if (mode == KeyboardMode.ZHUYIN) zhuyin.openSyllables else 0,
            ),
            hasUnconfirmedText = hasUnconfirmed,
            numberPad = if (mode == KeyboardMode.NUMBER) numberPad else NumberPad.NONE,
            preview = if (mode == KeyboardMode.ZHUYIN) {
                compositionText(zhuyin.previewComposing, zhuyin.previewReading)
            } else {
                ""
            },
            previewCaret = if (mode == KeyboardMode.ZHUYIN) zhuyin.previewCaret else null,
        )
    }

    /**
     * The OTP chip first, then the clipboard chip. The OTP chip shows on a letter
     * keyboard and the number pad while it is fresh, typed or not. The clipboard
     * chip is only on a letter keyboard before the user has typed.
     */
    private fun clipboardCandidates(): List<Candidate> {
        val chips = ArrayList<Candidate>(2)
        val otp = otpOffer
        if (otp != null && !otp.isFresh()) otpOffer = null
        val hint = otpHint(
            // A mail's code is only offered where the field can take it.
            if (otp?.fromMail == true) OtpFieldKind.OTP else otpFieldKind,
            inlineSuggestionCount,
            otp?.takeIf { it.isFresh() }?.code,
            otp?.fitsUnlabeledField == true,
        )
        // Only one hint: inline autofill, or the clipboard code, never both
        // and never the plain clipboard chip next to a code chip.
        if (hint == OtpHint.INLINE) return chips
        val typing = mode.isLetters || mode == KeyboardMode.HANDWRITING
        if (otp != null && hint == OtpHint.CLIP_OTP && (typing || mode == KeyboardMode.NUMBER)) {
            chips.add(
                Candidate(
                    text = words(R.string.otp_chip_label, otp.code),
                    source = CandidateSource.OTP,
                    span = 0,
                ),
            )
        }
        if (hint == OtpHint.CLIP_OTP) return chips
        val offer = clipOffer
        if (offer != null && clipVisible && typing) {
            chips.add(
                Candidate(
                    text = if (offer.text == null) words(R.string.clipboard_image, "") else offer.label,
                    source = CandidateSource.CLIPBOARD,
                    span = 0,
                    clipboardImageUri = offer.imageUri,
                ),
            )
        }
        return chips
    }

    private fun readCursor(): CursorSession? {
        if (!editor.hasField()) return null
        return try {
            val extracted = editor.extractedText(MAX_EXTRACT)
            val extractedText = extracted?.text?.toString()
            val selection = extracted?.selectionEnd ?: -1
            if (extracted != null && extractedText != null && selection >= 0) {
                return CursorSession(extractedText, extracted.startOffset, selection)
            }
            val before = editor.textBefore(MAX_EXTRACT)?.toString() ?: return null
            val after = editor.textAfter(MAX_EXTRACT)?.toString() ?: return null
            // A full before-cursor read is an absolute offset. A capped one is not.
            if (before.length >= MAX_EXTRACT) return null
            CursorSession(before + after, startOffset = 0, cursor = before.length)
        } catch (_: Exception) {
            null
        }
    }

    private fun isEmailContext(): Boolean {
        val before = editor.textBefore(64)?.toString().orEmpty()
        return emailSuggest.hasEmailContext(before, editorInfo())
    }

    private fun beforeUsername(): String {
        val before = editor.textBefore(64)?.toString().orEmpty()
        val at = before.lastIndexOf('@')
        if (at <= 0) return ""
        val sub = before.substring(0, at)
        return sub.substringAfterLast(' ', sub).substringAfterLast('\n', sub)
    }

    private fun recordEmail(choice: String, username: String) {
        if (!mayLearn()) return
        emailSuggest.recordChoice(choice, username)
        saveEmailHistory()
    }

    private fun learnEnglish(word: String, weight: Int = 1) {
        if (!mayLearn() || !EnglishInputPolicy.shouldCompose(editorInfo())) return
        if (!englishLexicon.learn(word, weight)) return
        saveOnWorker("english word", { userEnglishFile }) { file ->
            file.appendText("${word.trim()}\t$weight\n")
        }
    }

    /** The trades in use have changed, or their words have. */
    fun loadTradeEnglish() {
        try {
            englishWorker.execute {
                val words = runCatching(tradeEnglish).onFailure { Log.w(TAG, "no English words of the trades", it) }.getOrDefault(emptyList())
                val ranking = englishLexicon.ranked(words)
                post { if (!closed) englishLexicon.use(ranking) }
            }
        } catch (_: Exception) {
            // Closed.
        }
    }

    private fun loadCandidatePreference() {
        if (preferenceLoaded || startupFilesQueued) return
        preferenceLoaded = true
        applyPreferenceLines(readFileLines(preferenceFile))
    }

    private class StartupSnapshot(
        val english: List<String>?,
        val userEnglish: List<String>?,
        val email: List<String>?,
        val preference: List<String>?,
        val symbols: List<String>?,
    )

    /** File bytes only. Safe on the startup thread. Null lists mean "nothing to apply". */
    private fun readStartupSnapshot(): StartupSnapshot {
        // Not only after the update: an old backup can bring the file back.
        runCatching { File(context.filesDir, LearnedFiles.OLD_SYMBOLS).delete() }
        val english = readAssetLines(ENGLISH_ASSET)
        return StartupSnapshot(
            english = english,
            userEnglish = if (english != null) readNamedFile { userEnglishFile } else null,
            email = if (english != null) readNamedFile { emailHistoryFile } else null,
            preference = readNamedFile { preferenceFile },
            symbols = readNamedFile { symbolFile },
        )
    }

    /** [file] may touch filesDir. A missing directory is an empty list, not a crash. */
    private fun readNamedFile(file: () -> File): List<String>? {
        return try {
            readFileLines(file())
        } catch (_: Exception) {
            null
        }
    }

    private fun readAssetLines(name: String): List<String>? {
        return try {
            openAsset(name).bufferedReader().use { it.readLines() }
        } catch (_: Exception) {
            null
        }
    }

    /** Null for a missing file and for one that could not be read. Only the second is marked [unreadable]. */
    private fun readFileLines(file: File): List<String>? {
        return try {
            if (!file.exists()) return null
            if (!file.isFile) {
                markUnreadable(file)
                return null
            }
            file.bufferedReader().use { it.readLines() }
        } catch (_: Exception) {
            markUnreadable(file)
            null
        }
    }

    private fun markUnreadable(file: File) {
        unreadable.add(file.path)
        runCatching { Log.w(TAG, "cannot read ${file.name}; it is left unchanged in this session") }
    }

    /** Runs [block] on the worker unless [file] was unreadable. A closed worker only costs a log line. */
    private fun saveOnWorker(label: String, file: () -> File, block: (File) -> Unit) {
        try {
            englishWorker.execute {
                try {
                    val target = file()
                    if (unreadable.contains(target.path)) {
                        runCatching { Log.w(TAG, "skip saving $label: ${target.name} was unreadable") }
                        return@execute
                    }
                    target.parentFile?.mkdirs()
                    block(target)
                } catch (e: Throwable) {
                    runCatching { Log.e(TAG, "failed to save $label", e) }
                }
            }
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "worker is closed; $label stays in memory", e) }
        }
    }

    private fun applyStartupSnapshot(snapshot: StartupSnapshot) {
        if (!englishLoaded) {
            englishLoaded = true
            applyEnglishLines(snapshot.english, snapshot.userEnglish, snapshot.email)
        }
        if (!preferenceLoaded) {
            preferenceLoaded = true
            applyPreferenceLines(snapshot.preference)
        }
        if (!symbolsLoaded) {
            symbolsLoaded = true
            applySymbolLines(snapshot.symbols)
        }
        val loaded = snapshot.english != null || snapshot.preference != null || snapshot.symbols != null
        if (!closed && loaded && !zhuyin.hasComposition && !english.active) {
            refreshIdleSuggestions()
        }
    }

    private fun applyEnglishLines(english: List<String>?, user: List<String>?, email: List<String>?) {
        try {
            // A missing asset skips the user list and the email history too.
            // englishMerged stays false, and those deferred saves are not written.
            if (english == null) return
            // load replaces the packaged list. loadUser and loadHistory add on.
            englishLexicon.load(english)
            if (user != null) englishLexicon.loadUser(user)
            if (email != null) emailSuggest.loadHistory(email)
            englishMerged = true
        } catch (_: Exception) {
            // The letters still go into the field. The bar just has no completions.
        }
    }

    private fun applyPreferenceLines(lines: List<String>?) {
        val pending = if (preferenceDirty) preference.serialize() else emptyList()
        try {
            if (lines == null) return
            preference.load(lines)
            if (pending.isNotEmpty()) preference.mergeLines(pending)
        } catch (_: Exception) {
            // The row still shows the lexicon order.
        }
    }

    private fun applySymbolLines(lines: List<String>?) {
        val pending = if (symbolsDirty) symbolFrequency.serialize() else emptyList()
        try {
            if (lines == null) return
            symbolFrequency.load(lines)
            if (pending.isNotEmpty()) symbolFrequency.addLines(pending)
        } catch (_: Exception) {
            // The row simply has no learned symbols until the next one is typed.
        }
    }

    /**
     * Delete is for a phrase the user assembled, and for an English suggestion.
     * A base zhuyin row only moves up or down.
     */
    fun canForgetCandidate(candidate: Candidate): Boolean {
        if (adjustsEnglish(candidate)) return true
        if (selection.remembers(candidate)) return true
        return preference.isCreated(candidate)
    }

    /** One step up or down, or forget a word the user added. The text in the editor stays. */
    fun adjustCandidate(candidate: Candidate, weight: CandidateWeight) {
        if (closed || candidate.source == CandidateSource.CLIPBOARD) return
        val englishWord = adjustsEnglish(candidate)
        when (weight) {
            CandidateWeight.PROMOTE -> {
                if (englishWord) englishLexicon.learn(candidate.text)
                preference.promote(candidate)
            }
            CandidateWeight.DEMOTE -> {
                if (englishWord) englishLexicon.demote(candidate.text)
                preference.demote(candidate)
            }
            CandidateWeight.HIDE -> {
                // Also drops what was learned from picks, under every context.
                selection.forget(candidate)
                if (englishWord) {
                    englishLexicon.forget(candidate.text)
                    preference.hide(candidate)
                } else if (preference.forget(candidate)) {
                    // Drop the assembled phrase, including the same text composed again from pieces.
                    removeUserRow(candidate)
                    preference.hide(candidate)
                }
            }
        }
        savePreference()
        if (englishWord) rewriteUserEnglish()
        reloadCandidates()
    }

    /**
     * Undoes the space tap that armed voice input.
     * A finished zhuyin phrase is deleted. Its syllables are not rebuilt.
     */
    fun revertLastSpaceTap() {
        val undo = spaceUndo ?: return
        spaceUndo = null
        when (undo) {
            SpaceUndo.Space -> {
                editor.deleteBefore(1)
                trimRecent(1)
            }
            is SpaceUndo.English -> {
                editor.deleteBefore(undo.committed.length)
                trimRecent(undo.committed.length)
                english.restore(undo.typed)
            }
        }
    }

    /** Inserts dictated text. An open word is committed first so the underline does not swallow it. */
    fun commitVoice(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || closed) return
        glideTyping.settle()
        if (english.active) english.finish(trailing = " ", takePrediction = false)
        if (mode == KeyboardMode.ZHUYIN && zhuyin.hasComposition) {
            zhuyin.finish()
            commit(" ")
        }
        commit(trimmed)
        refreshIdleSuggestions()
    }

    private fun adjustsEnglish(candidate: Candidate): Boolean {
        val letters = if (mode.isLetters) mode else base
        if (letters != KeyboardMode.LATIN) return false
        return english.adjusts(candidate)
    }

    private fun reloadCandidates() {
        when {
            zhuyin.hasComposition -> zhuyin.reload()
            english.active -> english.reload()
            else -> {
                presenter.show(emptyList())
                refreshIdleSuggestions()
            }
        }
    }

    private fun savePreference() {
        if (!startupApplied) {
            preferenceDirty = true
            return
        }
        writePreferenceFile(preference.serialize())
    }

    private fun rewriteUserEnglish() {
        if (!startupApplied) {
            englishDirty = true
            return
        }
        writeEnglishFile(englishLexicon.userEntries())
    }

    private fun trimRecent(count: Int) {
        val drop = count.coerceAtMost(recent.length)
        if (drop > 0) recent.setLength(recent.length - drop)
    }

    private sealed interface SpaceUndo {
        data object Space : SpaceUndo
        data class English(val typed: String, val committed: String) : SpaceUndo
    }

    private fun saveEmailHistory() {
        if (!startupApplied) {
            emailDirty = true
            return
        }
        writeEmailFile(emailSuggest.serializeHistory())
    }

    /** Writes the session rows that arrived before the startup files, after those files are in memory. */
    private fun flushDeferredSaves() {
        if (symbolsDirty) {
            symbolsDirty = false
            writeSymbolFile(symbolFrequency.serialize())
        }
        if (preferenceDirty) {
            preferenceDirty = false
            writePreferenceFile(preference.serialize())
        }
        // Missing English asset: leave the files alone for the rest of this process.
        if (englishDirty && englishMerged) {
            englishDirty = false
            writeEnglishFile(englishLexicon.userEntries())
        }
        if (emailDirty && englishMerged) {
            emailDirty = false
            writeEmailFile(emailSuggest.serializeHistory())
        }
    }

    private fun writeSymbolFile(lines: List<String>) {
        saveOnWorker("symbol frequency", { symbolFile }) { file ->
            file.writeText(lines.joinToString("\n", postfix = "\n"))
        }
    }

    /**
     * Lines are taken on the worker, after the startup load queued ahead of this task,
     * so an early save cannot overwrite the file with a table that is not loaded yet.
     */
    private fun savePickMemory() {
        saveOnWorker("picked words", { pickMemoryFile }) { file ->
            val lines = picks.serialize()
            file.writeText(if (lines.isEmpty()) "" else lines.joinToString("\n", postfix = "\n"))
        }
    }

    private fun writePreferenceFile(lines: List<String>) {
        saveOnWorker("candidate preference", { preferenceFile }) { file ->
            file.writeText(if (lines.isEmpty()) "" else lines.joinToString("\n", postfix = "\n"))
        }
    }

    private fun writeEnglishFile(lines: List<Pair<String, Int>>) {
        saveOnWorker("english words", { userEnglishFile }) { file ->
            file.writeText(lines.joinToString("") { "${it.first}\t${it.second}\n" })
        }
    }

    private fun writeEmailFile(lines: List<String>) {
        saveOnWorker("email history", { emailHistoryFile }) { file ->
            file.writeText(lines.joinToString("") { "$it\n" })
        }
    }

    private companion object {
        const val TAG = "FsKeyboard"
        const val RECENT_CHARS = 32
        const val MAX_EXTRACT = 20_000
        const val ENGLISH_CANDIDATES = 8
        const val ENGLISH_ASSET = "lexicon/english.tsv"
        const val FS_LEXICON_FILE = FsLexicon.FILE_NAME

        /** An assembled phrase has no lexicon score. Rank steps stay on [CandidatePreference]. */
        const val USER_PHRASE_WEIGHT = 0.0

        /** Words the tables give 會意 to put in order. */
        const val NEXT_WORDS_FROM_TABLES = 20
    }

    private class CursorSession(val text: String, val startOffset: Int, var cursor: Int)


    /** On unless the settings screen turns it off, or the preference store cannot be read. */
    private fun dropUnusedHabits(): Boolean {
        return try {
            KeyboardPreferences(context).forgetUnusedPredictions()
        } catch (_: Exception) {
            true
        }
    }


    private fun edit(block: () -> Unit) {
        editDepth += 1
        try {
            editor.batch(block)
        } finally {
            editDepth -= 1
        }
    }

    /**
     * The word engine is open, or its words changed. A key that came before that shows the bopomofo or an
     * older word; ask for its row again so the right one replaces it without another key.
     */
    fun onDecoderReady() {
        // The trades in use may be others now.
        loadTradeEnglish()
        post {
            if (closed || mode != KeyboardMode.ZHUYIN) return@post
            if (zhuyin.hasComposition) zhuyin.reloadAfresh()
        }
    }

    /** Writes the phrase the user assembled. A missing files directory is ignored in tests. */
    private fun rememberUserRow(candidate: Candidate) {
        val lexicon = userLexicon
        if (lexicon != null) {
            lexicon.addUser(candidate.reading, candidate.text, USER_PHRASE_WEIGHT)
            return
        }
        runCatching {
            FsLexicon(File(context.filesDir, FS_LEXICON_FILE)).addUser(
                candidate.reading,
                candidate.text,
                USER_PHRASE_WEIGHT,
            )
        }
    }

    private fun removeUserRow(candidate: Candidate) {
        val lexicon = userLexicon
        if (lexicon != null) {
            lexicon.removeUser(candidate.reading, candidate.text)
            return
        }
        runCatching {
            FsLexicon(File(context.filesDir, FS_LEXICON_FILE)).removeUser(candidate.reading, candidate.text)
        }
    }

    private fun statusMessage(): String = ""
}
