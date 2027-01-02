package com.fskeyboard.ime

import android.Manifest
import android.app.ActivityManager
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import java.lang.ref.WeakReference
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.util.Size
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.inline.InlinePresentationSpec
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.CursorAnchorInfo
import androidx.annotation.RequiresApi
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidateBarView
import com.fskeyboard.ime.candidate.CompositionPreviewPopup
import com.fskeyboard.ime.candidate.CandidateController
import com.fskeyboard.ime.candidate.CandidatePanelView
import com.fskeyboard.ime.candidate.CandidateSource
import com.fskeyboard.ime.candidate.CandidateUiState
import com.fskeyboard.ime.candidate.CenterCandidateView
import com.fskeyboard.ime.candidate.usesCenterCandidates
import com.fskeyboard.ime.candidate.CandidateWeightMenu
import com.fskeyboard.ime.candidate.ImeUiState
import com.fskeyboard.ime.candidate.LearnedPart
import com.fskeyboard.ime.candidate.clearSystemClipboard
import com.fskeyboard.ime.emoji.EmojiHistory
import com.fskeyboard.ime.emoji.EmojiKeyboardView
import com.fskeyboard.ime.emoji.EmojiRowView
import com.fskeyboard.ime.emoji.EmojiSearchHost
import java.io.File
import com.fskeyboard.ime.feixue.Feixue
import com.fskeyboard.ime.feixue.NewWords
import com.fskeyboard.ime.keyboard.EnterActions
import com.fskeyboard.ime.language.AppLanguage
import com.fskeyboard.ime.language.InterfaceLanguage
import com.fskeyboard.ime.keyboard.EnterChoice
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyIcon
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.KeyboardView
import com.fskeyboard.ime.latency.FrameLatencyProbe
import com.fskeyboard.ime.latency.KeyLatency
import com.fskeyboard.ime.latency.KeyStages
import com.fskeyboard.ime.ui.KeyboardInsets
import com.fskeyboard.ime.ui.KeyStage
import com.fskeyboard.ime.ui.PanelLook
import com.fskeyboard.ime.ui.applyLookToPanels
import com.fskeyboard.ime.candidate.BarMic
import com.fskeyboard.ime.keyboard.TapHaptics
import com.fskeyboard.ime.voice.Speech
import com.fskeyboard.ime.voice.SystemSpeech
import com.fskeyboard.ime.voice.VoiceEars
import com.fskeyboard.ime.voice.VoiceEngine
import com.fskeyboard.ime.voice.VoiceModel
import com.fskeyboard.ime.voice.VoiceModelState
import com.fskeyboard.ime.voice.VoiceNet
import com.fskeyboard.ime.voice.VoiceCode
import com.fskeyboard.ime.voice.VoiceField
import com.fskeyboard.ime.voice.VoiceGrantHub
import com.fskeyboard.ime.voice.VoicePlan
import com.fskeyboard.ime.voice.VoiceSession
import com.fskeyboard.ime.voice.VoiceShow
import com.fskeyboard.ime.voice.VoiceStep
import com.fskeyboard.ime.voice.VoiceInputView
import com.fskeyboard.ime.voice.VoicePermissionActivity
import com.fskeyboard.ime.voice.voiceFailureDetail
import com.fskeyboard.ime.voice.voiceFailureText
import com.fskeyboard.ime.selection.DelayedJob
import com.fskeyboard.ime.settings.KeyboardPreferences
import com.fskeyboard.ime.ui.AppearanceOverrides
import com.fskeyboard.ime.ui.AppearancePipeline
import com.fskeyboard.ime.ui.CandidateChrome
import com.fskeyboard.ime.ui.IdleTool
import com.fskeyboard.ime.ui.IdleTools
import com.fskeyboard.ime.ui.ReadingPlace
import com.fskeyboard.ime.settings.ImeSettingsActivity
import com.fskeyboard.ime.ui.BackdropParams
import com.fskeyboard.ime.ui.BackdropSource
import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.BackgroundSpacing
import com.fskeyboard.ime.ui.DailyImage
import com.fskeyboard.ime.ui.PatternSpec
import com.fskeyboard.ime.ui.ThemeBackdropDrawable
import com.fskeyboard.ime.ui.ThemeFrame
import com.fskeyboard.ime.ui.ThemeFrameLayout
import com.fskeyboard.ime.pet.PetHouse
import com.fskeyboard.ime.pet.PetKeeper
import com.fskeyboard.ime.pet.PetView
import com.fskeyboard.ime.pet.Pets
import com.fskeyboard.ime.scene.Scenes
import com.fskeyboard.ime.shop.Paid
import com.fskeyboard.ime.trade.ExampleTyping
import com.fskeyboard.ime.trade.TradeAsking
import com.fskeyboard.ime.trade.TradeUpdates
import com.fskeyboard.ime.trade.TradesInUse
import com.fskeyboard.ime.trade.TryOut
import com.fskeyboard.ime.ui.presetAssetPath
import com.fskeyboard.ime.ui.KeyboardPalette
import com.fskeyboard.ime.ui.KeyboardTheme
import com.fskeyboard.ime.ui.ResolvedKeyboard
import com.fskeyboard.ime.ui.appearanceDir
import com.fskeyboard.ime.ui.colorWithAlpha
import com.fskeyboard.ime.ui.isNightMode
import com.fskeyboard.ime.ui.ThemeSpec
import com.fskeyboard.ime.ui.ThemeShelfActions
import com.fskeyboard.ime.ui.loadThemeSpec
import com.fskeyboard.ime.ui.resolveKeyboard

class FsKeyboardService : InputMethodService() {
    private var touchLog: com.fskeyboard.ime.keyboard.TouchLog? = null
    private var selectionLog: com.fskeyboard.ime.keyboard.SelectionLog? = null
    private var deleteLog: com.fskeyboard.ime.keyboard.DeleteLog? = null
    private var seenDeleteClear = 0
    private var seenGestureClear = 0
    private var seenSelectionClear = 0
    private var seenTouchClear = 0
    private val seenLearnedClears = HashMap<LearnedPart, Int>()
    private val updater by lazy { com.fskeyboard.ime.update.AppUpdater(this) }
    private lateinit var controller: CandidateController
    private var keyboard: KeyboardView? = null
    private var emojiView: EmojiKeyboardView? = null
    private var handwritingView: com.fskeyboard.ime.handwriting.HandwritingView? = null
    private val keyboardList = com.fskeyboard.ime.switching.KeyboardListMenu()
    private var handwriting: com.fskeyboard.ime.handwriting.HandwritingSession? = null
    private var systemHandwriting: com.fskeyboard.ime.handwriting.SystemHandwritingSession? = null
    private var connectionlessActive = false
    private val emojiHistory by lazy { EmojiHistory(this) }
    private var emojiFinder: EmojiSearchHost? = null

    /** What the emoji search found. It takes turns with [candidateBar], in the same place. */
    private var emojiRow: EmojiRowView? = null
    private var themeSpec = ThemeSpec.of(KeyboardTheme.paper())
    private var panelColors = themeSpec.panelColors(false)
    private var candidateChrome = CandidateChrome.resolve(false, AppearanceOverrides.NONE)
    private var appearanceDirectory: File? = null
    private var windowMadeTranslucent = false
    private var savedWindowBackground: Drawable? = null
    private var backdrop: ThemeBackdropDrawable? = null
    private var backdropParams: BackdropParams? = null
    private var candidateBar: CandidateBarView? = null
    private val tradeAsking by lazy { TradeAsking(this) }
    private var compositionPreview: CompositionPreviewPopup? = null
    private var candidatePanel: CandidatePanelView? = null
    private var centerCandidates: CenterCandidateView? = null

    /** Landscape with two key groups: candidates are in the middle, the bar above is gone. */
    private var centerActive = false
    private var voiceView: VoiceInputView? = null

    /** Holds the keys and every panel that takes their place. */
    private var keyStage: KeyStage? = null
    private var speech: Speech? = null
    private val voiceModel by lazy { VoiceModel.of(this) }
    private val onVoiceModel: () -> Unit = { voiceModelChanged() }

    /** The phone's voice typing was picked while the offline model is still coming. That is not a choice to keep. */
    private var phoneForNow = false
    private val voice = VoiceSession()
    private var voiceTimeoutRound = 0
    private val voiceTimeout = Runnable { applyVoice(voice.timeout(voiceTimeoutRound)) }
    private var voicePlan: VoicePlan? = null
    private val voiceStart = Runnable { voicePlan?.let { startRecognizer(it) } }
    private val voiceHaptics by lazy { TapHaptics(this) }
    private var voiceOpen = false
    private var panelOpen = false

    /** The writing area on screen, and its session, know they are open. */
    private var inkShown = false
    private var lastClearance = -1
    private var lastNavigationBars = 0
    private var loggedClearance = Int.MIN_VALUE
    private var loggedDetail = ""
    private var inputRoot: LinearLayout? = null

    /** The pet on the space key. Null in a build that has no pets. */
    private var petHouse: PetHouse? = null
    private var navigationSpacer: View? = null
    private var latestInsets: WindowInsets? = null
    private var insetsListenerInstalled = false
    private var appliedInsetStamp = Long.MIN_VALUE
    private var navFrameResolved = false
    private var cachedImeNav: WeakReference<View>? = null
    private val navigationBarFramePx by lazy { navigationBarDimension("navigation_bar_frame_height") }
    private val navigationBarHeightPx by lazy { navigationBarDimension("navigation_bar_height") }
    /** What is on screen. During an emoji search that is not what the controller asked for, see [page]. */
    private var pending = ImeUiState()
    private var page = ImeUiState()
    /** Bumped on every response and clear, so a late inflate callback is ignored. */
    private var inlineGeneration = 0
    private var clipboardManager: ClipboardManager? = null
    /** Clipboard changes arrive on the main thread, where [CandidateController.refreshOtp] is safe. */
    private val clipChangedListener = ClipboardManager.OnPrimaryClipChangedListener {
        if (::controller.isInitialized) controller.refreshOtp()
    }
    private val latencyProbe = FrameLatencyProbe(KeyLatency.stats) { Log.i(TAG, it) }
    private var coldStartNanos = 0L
    @Volatile private var copyNanos = 0L
    private var framesWatched = false
    private val relayoutInsets = ViewTreeObserver.OnGlobalLayoutListener {
        val insets = latestInsets ?: return@OnGlobalLayoutListener
        if (insetStamp(insets) == appliedInsetStamp && navFrameResolved) {
            if (lastClearance >= 0) updateSpacer(lastClearance, lastNavigationBars)
            return@OnGlobalLayoutListener
        }
        applyNavigationInset(insets)
    }

    /** The interface language someone picked, or null for the phone's. */
    private var textLanguage: AppLanguage? = null

    /** The text of the keyboard in [textLanguage]. Null uses what the system gives. */
    private var languageResources: Resources? = null

    override fun getResources(): Resources = languageResources ?: super.getResources()

    /** Reads the picked language. True when it is another one than the views were built with. */
    private fun followLanguage(): Boolean {
        val now = InterfaceLanguage.chosen(this)
        if (now == textLanguage) return false
        textLanguage = now
        readLanguage()
        return true
    }

    private fun readLanguage() {
        languageResources = textLanguage?.let { InterfaceLanguage.context(baseContext, it).resources }
    }

    override fun onCreate() {
        coldStartNanos = System.nanoTime()
        KeyStages.logger = { message -> Log.i(TAG, message) }
        super.onCreate()
        followLanguage()
        VoiceGrantHub.onGranted = { onVoicePermissionGranted() }
        com.fskeyboard.ime.CrashLog.install(this)
        Paid.start(this)
        // Warm the in-memory model state used by the synchronous system handwriting check.
        com.fskeyboard.ime.ink.InkModels.isDownloaded(com.fskeyboard.ime.ink.InkLanguage.CHINESE) {}
        notePreviousExit()
        configureWindow()
        // Before anything is read, so that a clear from here on is seen as new.
        KeyboardPreferences(this).let { preferences ->
            seenTouchClear = preferences.touchLogClearCount()
            seenSelectionClear = preferences.selectionLogClearCount()
            seenDeleteClear = preferences.deleteLogClearCount()
            seenGestureClear = preferences.gestureLogClearCount()
            for (part in LearnedPart.entries) seenLearnedClears[part] = preferences.learnedClearCount(part)
        }
        // Layer 3: the touch record stays in this app's private files and is never sent anywhere.
        val touchLog = com.fskeyboard.ime.keyboard.TouchLog(
            java.io.File(filesDir, com.fskeyboard.ime.keyboard.TouchLog.FILE_NAME),
        )
        this.touchLog = touchLog
        // The selection record is off by default, stays in the same private files and is never sent anywhere.
        val selectionLog = com.fskeyboard.ime.keyboard.SelectionLog(
            java.io.File(filesDir, com.fskeyboard.ime.keyboard.SelectionLog.FILE_NAME),
        )
        this.selectionLog = selectionLog
        // The delete record is off by default, holds no field text and stays in the same private files.
        val deleteLog = com.fskeyboard.ime.keyboard.DeleteLog(
            java.io.File(filesDir, com.fskeyboard.ime.keyboard.DeleteLog.FILE_NAME),
        )
        this.deleteLog = deleteLog
        val syllableTable = try {
            assets.open(com.fskeyboard.ime.keyboard.SyllableTable.ASSET).use {
                com.fskeyboard.ime.keyboard.SyllableTable.read(it)
            }
        } catch (_: Exception) {
            null
        }
        emojiFinder = EmojiSearchHost(
            context = this,
            table = syllableTable,
            history = emojiHistory,
            correctionEnabled = { KeyboardPreferences(this).zhuyinCorrectionEnabled() },
            onChange = { renderAgain() },
            onPick = { typeEmoji(it) },
            onExit = { leaveEmojiSearch() },
        )
        val learning = com.fskeyboard.ime.keyboard.TouchLearning(
            log = touchLog,
            table = syllableTable,
            areas = { keyboard?.currentZhuyinAreas.orEmpty() },
            enabled = { KeyboardPreferences(this).zhuyinCorrectionEnabled() },
        )
        controller = CandidateController(
            context = this,
            connection = { currentInputConnection },
            editorInfo = { currentInputEditorInfo },
            onUi = ::render,
            letterMode = { KeyboardPreferences(this).letterMode() },
            otpEnabled = { KeyboardPreferences(this).otpDetectionEnabled() },
            clipShowMillis = { KeyboardPreferences(this).clipShowMillis() },
            clipTimer = Handler(Looper.getMainLooper()).let { handler ->
                DelayedJob({ job, ms -> handler.postDelayed(job, ms) }, { job -> handler.removeCallbacks(job) })
            },
            correctionEnabled = { KeyboardPreferences(this).zhuyinCorrectionEnabled() },
            decoder = Feixue.attach(this) { if (::controller.isInitialized) controller.onDecoderReady() },
            nextWordsByContext = { KeyboardPreferences(this).nextWordsByContext() },
            tradeEnglish = { TradesInUse(this).english() },
            touchLearning = learning,
            selectionLog = selectionLog,
            holdSentenceFront = true,
        )
        controller.deleteLog = deleteLog
        controller.onRow = { reading, first -> TryOut.page?.onRow(reading, first) }
        controller.onTyped = { text ->
            petHouse?.typed(text)
            tradeAsking.typed(text)
            // Whoever types has seen the question and has something else to do.
            stopAsking()
        }
        controller.handwritingKeyboardOn = { KeyboardPreferences(this).handwritingEnabled() }
        controller.penWritingOn = { KeyboardPreferences(this).penWritingEnabled() }
        controller.handwritingChosen = { KeyboardPreferences(this).handwritingChosen() }
        controller.onHandwritingChosen = { chosen ->
            KeyboardPreferences(this).setHandwritingChosen(chosen)
            tellSystem(chosen)
        }
        listHandwriting()
        controller.onInstallUpdate = { offer -> updater.install(offer) }
        controller.onLetterMode = { mode -> KeyboardPreferences(this).setLetterMode(mode) }
        controller.start()
        followMailCodes()
        // Live clipboard monitoring: a copied OTP shows up in the candidate bar at once.
        clipboardManager = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
        clipboardManager?.addPrimaryClipChangedListener(clipChangedListener)
    }

    /** Types the examples of the page to try the trades on. */
    private val examples = ExampleTyping(
        postDelayed = { job, ms -> Handler(Looper.getMainLooper()).postDelayed(job, ms) },
        dropOpen = { controller.dropOpen() },
        type = { controller.typeZhuyin(it) },
    )

    /** Codes from mail notifications show up at once, also while the keyboard is open. */
    private fun followMailCodes() {
        val on = KeyboardPreferences(this).mailOtpEnabled()
        val box = com.fskeyboard.ime.otp.MailOtpBox.shared
        controller.mailCodes = box.takeIf { on }
        box.onChange = if (on) ({ controller.refreshOtp() }) else null
    }

    override fun onDestroy() {
        com.fskeyboard.ime.otp.MailOtpBox.shared.onChange = null
        VoiceGrantHub.onGranted = null
        closeVoice(keepResume = true)
        clipboardManager?.removePrimaryClipChangedListener(clipChangedListener)
        clipboardManager = null
        compositionPreview?.release()
        compositionPreview = null
        backdrop?.release()
        (inputRoot as? ThemeFrameLayout)?.scene?.release()
        petHouse?.release()
        petHouse = null
        backdrop = null
        backdropParams = null
        destroySpeech()
        handwriting?.close()
        handwriting = null
        systemHandwriting?.close()
        systemHandwriting = null
        if (framesWatched) {
            runCatching { window?.window?.removeOnFrameMetricsAvailableListener(latencyProbe) }
            framesWatched = false
        }
        window?.window?.decorView?.viewTreeObserver?.let { observer ->
            if (observer.isAlive) observer.removeOnGlobalLayoutListener(relayoutInsets)
        }
        emojiFinder?.release()
        // The word engine stays in the process for the next service.
        if (::controller.isInitialized) {
            controller.close()
        }
        super.onDestroy()
    }

    /**
     * Gives the memory of the word engine back when the process is under real pressure
     * and the keyboard is not on screen. The next [onStartInputView] opens it again.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!shouldReleaseEngine(level, isInputViewShown)) return
        Feixue.release()
        VoiceEars.shared.release()
        Log.i(TAG, "word engine released trim=$level")
    }

    /** PSS and the Java heap, at most once a minute, off the main thread. */
    private fun logMemory() {
        val now = SystemClock.elapsedRealtime()
        if (!claimMemoryLog(now)) return
        Thread({
            val runtime = Runtime.getRuntime()
            val pss = runCatching { Debug.getPss() }.getOrDefault(-1L)
            Log.i(TAG, "mem pss=$pss total=${runtime.totalMemory()} free=${runtime.freeMemory()}")
        }, "fskeyboard-mem").apply { isDaemon = true }.start()
    }

    /** The last process exit, once, on API 30+. A missing record is not an error. */
    private fun notePreviousExit() {
        if (Build.VERSION.SDK_INT < 30) return
        if (!claimExitLog()) return
        Thread({
            if (Build.VERSION.SDK_INT < 30) return@Thread
            try {
                val manager = getSystemService(ACTIVITY_SERVICE) as? ActivityManager ?: return@Thread
                val last = manager.getHistoricalProcessExitReasons(packageName, 0, 1).firstOrNull()
                    ?: return@Thread
                Log.i(TAG, "last process exit reason=${last.reason} status=${last.status}")
            } catch (error: Throwable) {
                Log.w(TAG, "last process exit unavailable ${error.javaClass.simpleName}")
            }
        }, "fskeyboard-exit").apply { isDaemon = true }.start()
    }

    override fun onCreateInputView(): View {
        configureWindow()
        // The old screen goes away with its views, so its round must not report to the new one.
        voiceView?.removeCallbacks(voiceTimeout)
        voiceView?.removeCallbacks(voiceStart)
        voice.cancel()
        destroySpeech()
        voiceOpen = false
        panelOpen = false
        // The new writing area has to load its models itself.
        handwriting?.close()
        inkShown = false
        (inputRoot as? ThemeFrameLayout)?.scene?.release()
        petHouse?.release()
        petHouse = null
        val root = ThemeFrameLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        compositionPreview?.release()
        val bar = CandidateBarView(this).apply {
            onCandidate = { pickCandidate(it) }
            onExpand = { if (!voiceOpen) showPanel(!panelOpen) }
            onCandidateHold = { anchor, candidate -> showWeightMenu(anchor, candidate) }
            onClearClipboard = {
                if (clearSystemClipboard(this@FsKeyboardService)) controller.dismissClipboard()
            }
            onTool = { handleIdleTool(it) }
            onMic = { if (voiceOpen) voiceMic() else openVoice(undoSpace = false) }
            onTradeAnswer = ::answerTrade
        }
        candidateBar = bar
        // A rebuilt bar has no inline views; a stale count would hide the OTP chip.
        clearInlineSuggestions()
        compositionPreview = CompositionPreviewPopup(bar)
        candidatePanel = CandidatePanelView(this).apply {
            visibility = View.GONE
            onCandidate = {
                showPanel(false)
                pickCandidate(it)
            }
            onCandidateHold = { anchor, candidate -> showWeightMenu(anchor, candidate) }
        }
        centerCandidates = CenterCandidateView(this).apply {
            visibility = View.GONE
            onCandidate = { pickCandidate(it) }
            onCandidateHold = { anchor, candidate -> showWeightMenu(anchor, candidate) }
            onClearClipboard = {
                if (clearSystemClipboard(this@FsKeyboardService)) controller.dismissClipboard()
            }
        }
        keyboard = KeyboardView(this).apply {
            val preferences = KeyboardPreferences(this@FsKeyboardService)
            rowHeightDp = preferences.rowHeightDp()
            fullWidthSymbols = preferences.fullWidthSymbols()
            latinTopNumberRow = preferences.latinTopNumberRow()
            zhuyinComputerLayout = preferences.zhuyinComputerLayout()
            split = isLandscape()
            computerKeys = preferences.computerKeys()
            computerMap = preferences.computerKeyMap()
            keyPreviewEnabled = preferences.keyPreviewEnabled()
            theme = preferences.keyboardTheme()
            onTyped = latencyProbe::keyHandled
            onPenSideButton = { controller.openHandwritingByPen() }
            writing = { handwritingView?.let { it.visibility == View.VISIBLE && it.drawing } == true }
            keyPrior = {
                val search = emojiFinder?.open
                when {
                    !preferences.senseByContextEnabled() -> null
                    search != null -> search.nextKeyPrior()
                    else -> controller.nextKeyPrior()
                }
            }
            touchPrior = {
                val search = emojiFinder?.open
                when {
                    !preferences.senseByContextEnabled() -> null
                    search != null -> search.nextTouchPrior()
                    else -> controller.nextTouchPrior()
                }
            }
            onTouchSample = { label, dx, dy -> if (!pending.emojiSearch) touchLog?.record(label, dx, dy) }
            wireHeldKeys(this)
            val glideZhuyin = preferences.glideZhuyin()
            // With the shortcuts on, a swipe over an English key already means something.
            val glideEnglish = preferences.glideEnglish() && !preferences.computerKeys()
            glideAllowed = { !pending.emojiSearch && controller.canGlideType(glideZhuyin, glideEnglish) }
            onGlide = { stroke, ended -> controller.onGlide(stroke, ended) }
            onGlideDropped = { controller.onGlideDropped() }
            glidePauseMs = preferences.glidePause().millis
            glideTrailShown = preferences.glideTrail()
            onKey = { action ->
                when {
                    action == KeyAction.KeyboardList -> showKeyboardList()
                    // What is searched for never gets to the controller, so it cannot get into the field.
                    pending.emojiSearch -> emojiFinder?.open?.onKey(action)
                    pending.mode == KeyboardMode.HANDWRITING -> handwritingKey(action)
                    else -> controller.onKey(action)
                }
            }
            enterChoice = EnterActions.choose(currentInputEditorInfo)
        }
        voiceView = VoiceInputView(this).apply {
            visibility = View.GONE
            onMic = { voiceMic() }
            onCancel = { closeVoice() }
            onDone = { applyVoice(voice.finish()) }
            onBack = { closeVoice() }
            onGet = { voiceModel.download() }
            onEngine = { chooseEngine(it) }
        }
        controller.onComputerModifiers = { armed ->
            keyboard?.armedComputerKeys = armed
        }
        controller.onLockedModifiers = { locked ->
            keyboard?.lockedComputerKeys = locked
        }
        keyboard?.onModifierHold = { key, down ->
            if (!pending.emojiSearch) controller.setModifierHeld(key, down)
        }
        val spacer = View(this)
        val initial = KeyboardInsets.resolve(
            left = 0,
            right = 0,
            reportedBottom = null,
            fallbackBottom = initialBottomClearance(),
        )
        val found = EmojiRowView(this).apply {
            visibility = View.GONE
            onPick = { emoji ->
                keyboard?.playKeySound()
                typeEmoji(emoji)
            }
        }
        emojiRow = found
        val strip = FrameLayout(this).apply {
            val match = FrameLayout.LayoutParams.MATCH_PARENT
            addView(bar, FrameLayout.LayoutParams(match, FrameLayout.LayoutParams.WRAP_CONTENT))
            addView(found, FrameLayout.LayoutParams(match, match))
        }
        root.addView(
            strip,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        // The panel and the voice screen lie over the keys. The stage keeps the keyboard height.
        val keys = KeyStage(this).apply {
            addView(
                keyboard,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            // Right over the keys, so every panel lies over it.
            if (Pets.all.isNotEmpty()) addPet(this, root, bar)
            addView(
                centerCandidates,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            addView(
                candidatePanel,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            addView(
                voiceView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            emojiView = EmojiKeyboardView(this@FsKeyboardService).apply {
                visibility = View.GONE
                rowHeightDp = KeyboardPreferences(this@FsKeyboardService).rowHeightDp()
                setHistory(emojiHistory.all())
                onPick = { emoji ->
                    typeEmoji(emoji)
                    setHistory(emojiHistory.all())
                }
                onSearch = { emojiFinder?.start(base = pending.base) }
                onLongPressRemove = { emoji ->
                    emojiHistory.remove(emoji)
                    setHistory(emojiHistory.all())
                }
                onExit = {
                    controller.onKey(KeyAction.SetMode(pending.home))
                }
                onKey = { action -> controller.onKey(action) }
                enterChoice = EnterActions.choose(currentInputEditorInfo)
                wireHeldKeys(this.keys)
            }
            addView(
                emojiView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            val ink = com.fskeyboard.ime.handwriting.HandwritingView(
                this@FsKeyboardService,
                checkNotNull(keyboard),
            ).apply {
                visibility = View.GONE
                onClear = { wipeInk() }
            }
            handwritingView = ink
            handwriting = com.fskeyboard.ime.handwriting.HandwritingSession(
                view = ink,
                preferences = { KeyboardPreferences(this@FsKeyboardService) },
                preContext = controller::handwritingContext,
                showCandidates = controller::showHandwritingCandidates,
            )
            controller.onHandwritingPick = { handwriting?.reset() }
            addView(
                ink,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        keyStage = keys
        root.scene.keysView = keys
        root.addView(
            keys,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        root.addView(
            spacer,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                initial.bottom,
            ),
        )
        inputRoot = root
        navigationSpacer = spacer
        themeSpec = loadThemeSpecToday()
        applyResolvedAppearance(decodeImage = true)
        AppearancePipeline.scheduleRecovery(this)
        window?.window?.decorView?.requestApplyInsets()
        watchFrames()
        renderAgain()
        return root
    }

    private fun addPet(keys: ViewGroup, root: ThemeFrameLayout, bar: View) {
        val view = PetView(this)
        keys.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        keyboard?.guest = view
        petHouse = PetHouse(root, view, PetKeeper(this)) { bar }
    }

    /** Asks about a trade when the keyboard opens and there is something to ask. */
    private fun askAboutTrade(info: EditorInfo?) {
        val bar = candidateBar ?: return
        bar.asking = tradeAsking.due?.takeIf { com.fskeyboard.ime.candidate.EnglishInputPolicy.mayLearn(info) && TryOut.page == null } ?: return
        renderAgain()
        if (bar.asks) tradeAsking.asked(checkNotNull(bar.asking)) else bar.asking = null
    }

    private fun answerTrade(yes: Boolean) {
        val trade = candidateBar?.asking ?: return
        if (yes) KeyboardPreferences(this).setTrade(trade, true)
        stopAsking()
        renderAgain()
    }

    private fun stopAsking() {
        candidateBar?.asking = null
    }

    /** Key latency is a measurement. A window that cannot report frames still types. */
    private fun watchFrames() {
        if (framesWatched) return
        val win = window?.window ?: return
        try {
            win.addOnFrameMetricsAvailableListener(latencyProbe, Handler(Looper.getMainLooper()))
            framesWatched = true
        } catch (error: RuntimeException) {
            Log.i(TAG, "frame metrics unavailable ${error.javaClass.simpleName}")
        }
    }

    private fun configureWindow() {
        val win = window?.window ?: return
        if (Build.VERSION.SDK_INT >= 30) {
            @Suppress("DEPRECATION")
            win.setDecorFitsSystemWindows(false)
            @Suppress("DEPRECATION")
            win.navigationBarColor = Color.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT >= 29) {
            win.isNavigationBarContrastEnforced = false
        }
        if (insetsListenerInstalled) return
        insetsListenerInstalled = true
        win.decorView.setOnApplyWindowInsetsListener { _, insets ->
            applyNavigationInset(insets)
            insets
        }
        win.decorView.viewTreeObserver.addOnGlobalLayoutListener(relayoutInsets)
    }

    private fun applyNavigationInset(insets: WindowInsets) {
        latestInsets = insets
        val stamp = insetStamp(insets)
        if (stamp != appliedInsetStamp) {
            navFrameResolved = false
            cachedImeNav = null
        }
        val root = inputRoot ?: return
        val spacer = navigationSpacer ?: return
        val embedded = embeddedNavigationBarHeight(allowSearch = !navFrameResolved)
        navFrameResolved = true
        appliedInsetStamp = stamp
        val frame = systemBarFrame()
        val samsung = isSamsung()
        val bottom = if (Build.VERSION.SDK_INT >= 30) {
            val bars = insets.getInsets(WindowInsets.Type.navigationBars())
            val cutout = insets.getInsets(WindowInsets.Type.displayCutout())
            val mandatory = insets.getInsets(WindowInsets.Type.mandatorySystemGestures())
            val tappable = insets.getInsets(WindowInsets.Type.tappableElement())
            val caption = insets.getInsets(WindowInsets.Type.captionBar())
            root.setPadding(
                maxOf(bars.left, cutout.left),
                0,
                maxOf(bars.right, cutout.right),
                0,
            )
            val clearance = KeyboardInsets.bottomClearance(
                navigationBars = bars.bottom,
                captionBar = caption.bottom,
                mandatoryGestures = mandatory.bottom,
                tappableElements = tappable.bottom,
                embeddedBar = embedded,
                systemFrame = frame,
                preferSystemFrame = samsung,
                landscape = isLandscape(),
            )
            logClearance(
                clearance,
                "nav=${bars.bottom} caption=${caption.bottom} mandatory=${mandatory.bottom} " +
                    "tappable=${tappable.bottom} embedded=$embedded frame=$frame samsung=$samsung " +
                    "landscape=${isLandscape()}",
            )
            clearance
        } else {
            @Suppress("DEPRECATION")
            val left = insets.systemWindowInsetLeft
            @Suppress("DEPRECATION")
            val right = insets.systemWindowInsetRight
            @Suppress("DEPRECATION")
            val bottomInset = insets.systemWindowInsetBottom
            root.setPadding(left, 0, right, 0)
            val clearance = KeyboardInsets.bottomClearance(
                navigationBars = bottomInset,
                captionBar = 0,
                mandatoryGestures = 0,
                tappableElements = 0,
                embeddedBar = embedded,
                systemFrame = frame,
                preferSystemFrame = samsung,
                landscape = isLandscape(),
            )
            logClearance(
                clearance,
                "nav=$bottomInset caption=0 mandatory=0 tappable=0 " +
                    "embedded=$embedded frame=$frame samsung=$samsung landscape=${isLandscape()}",
            )
            clearance
        }
        val navigationBars = if (Build.VERSION.SDK_INT >= 30) {
            insets.getInsets(WindowInsets.Type.navigationBars()).bottom
        } else {
            @Suppress("DEPRECATION")
            insets.systemWindowInsetBottom
        }
        lastClearance = bottom
        lastNavigationBars = navigationBars
        updateSpacer(bottom, navigationBars)
    }

    /** Height of the system's part of the strip under the keys. Below 0 before the first measure. */
    private var gestureStripPx = -1

    /** Landscape key growth comes out of this gap, down to the real navigation bar. */
    private fun updateSpacer(clearance: Int, navigationBars: Int) {
        val spacer = navigationSpacer ?: return
        val gesture = if (isLandscape()) {
            KeyboardInsets.landscapeSpacer(clearance, navigationBars, keyboard?.splitGrowthPx() ?: 0)
        } else {
            clearance
        }
        gestureStripPx = gesture
        // The theme's bottom space sits on top of the system bar's, and the background covers both.
        val height = gesture + BackgroundSpacing.bottomPx(themeSpec.shape.bottomPaddingDp, resources.displayMetrics.density)
        val params = spacer.layoutParams ?: return
        if (params.height == height) return
        params.height = height
        spacer.layoutParams = params
        // The system-bar wash covers the system's strip only, not the theme's own space above it.
        backdropParams?.let { backdrop?.configure(it.copy(bottomPx = gesture)) }
    }

    private fun logClearance(clearance: Int, detail: String) {
        if (clearance == loggedClearance && detail == loggedDetail) return
        loggedClearance = clearance
        loggedDetail = detail
        Log.i(TAG, "keyboard bottom clearance=$clearance $detail")
    }

    private fun initialBottomClearance(): Int {
        return KeyboardInsets.bottomClearance(
            navigationBars = navigationBarHeightPx,
            captionBar = 0,
            mandatoryGestures = 0,
            tappableElements = 0,
            embeddedBar = 0,
            systemFrame = systemBarFrame(),
            preferSystemFrame = isSamsung(),
            landscape = isLandscape(),
        )
    }

    /**
     * The saved theme, with today's picture when it asks for one. Only this copy changes; the saved
     * theme is not written. The day never goes back, even if the clock does. The picture itself is
     * prepared on the backdrop's worker, and the old one stays until it is ready.
     */
    private fun loadThemeSpecToday(): ThemeSpec {
        val saved = loadThemeSpec(this)
        if (!DailyImage.applies(saved)) return saved
        val now = System.currentTimeMillis()
        val today = DailyImage.dayNumber(now, java.util.TimeZone.getDefault().getOffset(now).toLong())
        val stored = KeyboardPreferences(this)
        val day = DailyImage.effectiveDay(today, stored.dailyImageDay())
        if (stored.dailyImageDay() != day) stored.setDailyImageDay(day)
        return DailyImage.apply(saved, day)
    }

    private fun isLandscape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun embeddedNavigationBarHeight(allowSearch: Boolean): Int {
        val decor = window?.window?.decorView as? ViewGroup ?: return 0
        val background = decor.findViewById<View>(android.R.id.navigationBarBackground)
            ?.takeIf { it.visibility == View.VISIBLE }
            ?.height ?: 0
        val cached = cachedImeNav?.get()?.takeIf { it.isAttachedToWindow }
        val frame = cached ?: if (allowSearch) {
            findImeNavigationFrame(decor)?.also { cachedImeNav = WeakReference(it) }
        } else {
            null
        }
        val imeNav = frame?.takeIf { it.visibility == View.VISIBLE }?.height ?: 0
        return maxOf(background, imeNav)
    }

    private fun findImeNavigationFrame(view: View): View? {
        if (view.javaClass.name == IME_NAVIGATION_FRAME) return view
        if (view !is ViewGroup) return null
        for (index in 0 until view.childCount) {
            findImeNavigationFrame(view.getChildAt(index))?.let { return it }
        }
        return null
    }

    private fun systemBarFrame(): Int = maxOf(navigationBarFramePx, navigationBarHeightPx)

    private fun insetStamp(insets: WindowInsets): Long {
        if (Build.VERSION.SDK_INT >= 30) {
            val bars = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            val caption = insets.getInsets(WindowInsets.Type.captionBar()).bottom
            val mandatory = insets.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom
            val tappable = insets.getInsets(WindowInsets.Type.tappableElement()).bottom
            return (bars.toLong() shl 48) or
                (caption.toLong() shl 32) or
                (mandatory.toLong() shl 16) or
                tappable.toLong()
        }
        @Suppress("DEPRECATION")
        return insets.systemWindowInsetBottom.toLong()
    }

    private fun navigationBarDimension(name: String): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        if (id == 0) return 0
        return try {
            resources.getDimensionPixelSize(id)
        } catch (_: Resources.NotFoundException) {
            0
        }
    }

    private fun isSamsung(): Boolean = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    /** A long press on the globe key. */
    private fun showKeyboardList() {
        val view = keyboard ?: return
        val globe = view.globeFace() ?: return
        keyboardList.show(
            anchor = view,
            globe = globe,
            keyboards = com.fskeyboard.ime.keyboard.KeyboardSwitch.list(controller.handwritingListed()),
            current = controller.currentKeyboard(),
            landscape = isLandscape(),
            chrome = candidateChrome,
            onPick = { mode -> afterInk { controller.chooseKeyboard(mode) } },
            onOthers = {
                (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)?.showInputMethodPicker()
            },
        )
    }

    /**
     * What delete and the space bar do while they are held. The keys of the letter keyboard and those
     * under the emoji go through here, so they cannot come to behave differently.
     */
    private fun wireHeldKeys(view: KeyboardView) = view.run {
        val preferences = KeyboardPreferences(this@FsKeyboardService)
        vibrationEnabled = preferences.vibrationEnabled()
        vibrationScale = preferences.vibrationScale() / 100f
        // The search has its own text. The cursor, a held delete and speech belong to the field.
        trackpadAllowed = { !pending.emojiSearch && controller.canMoveCursor() }
        onTrackpadStart = { controller.beginCursor() }
        onCursorGlide = { dx, dy -> controller.moveCursor(dx, dy) }
        onTrackpadActive = { active ->
            // A glide inside the bopomofo is watched there, so that stays clear.
            val fade = active && !controller.glidesInReading()
            val faded = if (fade) 0.35f else 1f
            candidateBar?.alpha = faded
            centerCandidates?.alpha = faded
            compositionPreview?.faded = fade
            emojiView?.faded = active
            if (!active) controller.endCursor()
        }
        backspaceProgress = { emojiFinder?.open?.canDelete() ?: (!inkWiped && controller.backspaceProgress()) }
        onDeletePress = {
            inkWiped = false
            if (!pending.emojiSearch) controller.beginDeletePress()
        }
        onDeleteHold = { if (!pending.emojiSearch) controller.beginDeleteHold() }
        onDeleteRelease = { controller.endDeletePress() }
        deleteLog = this@FsKeyboardService.deleteLog
        onVoice = { if (!pending.emojiSearch) openVoice(undoSpace = true) }
    }

    private fun pickCandidate(candidate: Candidate) {
        val search = emojiFinder?.open
        if (search != null) search.onCandidate(candidate) else controller.onCandidate(candidate)
    }

    private fun typeEmoji(emoji: String) {
        currentInputConnection?.commitText(emoji, 1)
        emojiHistory.record(emoji)
        fedDirectly(emoji)
    }

    /** For text that does not go through [controller], which tells of all other text by itself. */
    private fun fedDirectly(text: String) {
        if (com.fskeyboard.ime.candidate.EnglishInputPolicy.mayLearn(currentInputEditorInfo)) petHouse?.typed(text)
    }

    private fun leaveEmojiSearch() {
        if (emojiFinder?.stop() == true) renderAgain()
    }

    /** A delete press that only wiped the ink. Holding it must not go on into the text. */
    private var inkWiped = false

    private fun wipeInk() {
        handwriting?.reset()
        controller.showHandwritingCandidates(emptyList())
    }

    /**
     * A key of the handwriting keyboard. What is on the page counts as typed: delete takes it
     * away before any text, and every other key puts the first candidate in before its own act.
     * For space and Enter that is the act, the way they confirm zhuyin.
     */
    private fun handwritingKey(action: KeyAction) {
        when (action) {
            KeyAction.ClearInk -> wipeInk()
            KeyAction.Backspace -> if (handwriting?.hasInk == true) {
                inkWiped = true
                wipeInk()
            } else if (!inkWiped) {
                controller.onKey(action)
            }
            KeyAction.Space, KeyAction.Enter -> settleInk {
                if (!controller.takeFirstInk()) controller.onKey(action)
            }
            else -> afterInk { controller.onKey(action) }
        }
    }

    private fun afterInk(act: () -> Unit) = settleInk {
        controller.takeFirstInk()
        act()
    }

    private fun settleInk(act: () -> Unit) {
        val session = handwriting
        if (session == null || pending.mode != KeyboardMode.HANDWRITING) act() else session.settle(act)
    }

    /** Puts handwriting into the system's keyboard list, or takes it out, as the switch says. */
    private fun listHandwriting() {
        val preferences = KeyboardPreferences(this)
        val on = preferences.handwritingEnabled()
        val updated = try {
            preferences.noteAppUpdate(packageManager.getPackageInfo(packageName, 0).lastUpdateTime)
        } catch (_: Exception) {
            false
        }
        Thread {
            com.fskeyboard.ime.switching.HandwritingSubtype.sync(applicationContext, on)
            // The entry is new to the system after an update, so it has to be told the choice again.
            if (updated && on) Handler(Looper.getMainLooper()).post { if (KeyboardPreferences(this).handwritingChosen()) tellSystem(true) }
        }.start()
    }

    /** When this app last asked the system for one of its own subtypes. */
    private var askedSystemAt = 0L

    /** Moves the system's picker to the keyboard that was chosen here. */
    private fun tellSystem(handwriting: Boolean) {
        if (Build.VERSION.SDK_INT < 28) return
        val (id, subtype) = com.fskeyboard.ime.switching.HandwritingSubtype.target(this, handwriting) ?: return
        askedSystemAt = SystemClock.elapsedRealtime()
        try {
            switchInputMethod(id, subtype)
        } catch (error: RuntimeException) {
            Log.w(TAG, "switch subtype: ${error.javaClass.simpleName}")
        }
    }

    /** Takes over a pick made in the system's keyboard list. True when that changed the choice. */
    private fun followSystem(now: Boolean?): Boolean {
        val preferences = KeyboardPreferences(this)
        if (now == null || !preferences.handwritingEnabled()) return false
        val chosen = preferences.handwritingChosen()
        val next = com.fskeyboard.ime.keyboard.SystemKeyboardChoice
            .handwriting(now, preferences.handwritingSubtypeSeen(), chosen)
        if (now != preferences.handwritingSubtypeSeen()) preferences.setHandwritingSubtypeSeen(now)
        if (next == chosen) return false
        preferences.setHandwritingChosen(next)
        return true
    }

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: android.view.inputmethod.InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        if (!::controller.isInitialized) return
        val now = com.fskeyboard.ime.switching.HandwritingSubtype.isHandwriting(newSubtype) ?: return
        if (SystemClock.elapsedRealtime() - askedSystemAt < OWN_SWITCH_MS) {
            // The answer to our own request. A quick second switch may already have moved on.
            KeyboardPreferences(this).setHandwritingSubtypeSeen(now)
            return
        }
        if (!followSystem(now)) return
        if (now) {
            controller.chooseKeyboard(KeyboardMode.HANDWRITING)
        } else if (controller.currentKeyboard() == KeyboardMode.HANDWRITING) {
            controller.onKey(KeyAction.SetMode(pending.base))
        }
    }

    /**
     * Inline autofill (API 30+): the autofill service's suggestions, such as an SMS
     * code, show in the candidate bar. Null when the OTP setting is off or below API 30.
     */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        if (!KeyboardPreferences(this).otpDetectionEnabled()) return null
        val density = resources.displayMetrics.density
        val height = (INLINE_HEIGHT_DP * density).toInt()
        val spec = InlinePresentationSpec.Builder(
            Size((INLINE_MIN_WIDTH_DP * density).toInt(), height),
            Size((INLINE_MAX_WIDTH_DP * density).toInt(), height),
        ).build()
        return InlineSuggestionsRequest.Builder(listOf(spec))
            .setMaxSuggestionCount(INLINE_MAX_COUNT)
            .build()
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val suggestions = response.inlineSuggestions
        val generation = ++inlineGeneration
        val bar = candidateBar
        if (suggestions.isEmpty() || bar == null) {
            clearInlineSuggestions()
            return false
        }
        val size = Size(
            (INLINE_MAX_WIDTH_DP * resources.displayMetrics.density).toInt(),
            (INLINE_HEIGHT_DP * resources.displayMetrics.density).toInt(),
        )
        val views = arrayOfNulls<View>(suggestions.size)
        var pendingInflates = suggestions.size
        val executor = androidx.core.content.ContextCompat.getMainExecutor(this)
        suggestions.forEachIndexed { index, suggestion ->
            suggestion.inflate(this, size, executor) { content ->
                if (generation != inlineGeneration) return@inflate
                views[index] = content
                pendingInflates--
                if (pendingInflates > 0) return@inflate
                // Order is kept; a suggestion that failed to inflate is skipped.
                val ready = views.filterNotNull()
                candidateBar?.setInlineSuggestions(ready)
                updateBarVisibility()
                if (::controller.isInitialized) controller.inlineSuggestionCount = ready.size
            }
        }
        return true
    }

    /** Drops the old suggestion views and lets the clipboard OTP chip back in. */
    private fun clearInlineSuggestions() {
        inlineGeneration++
        candidateBar?.setInlineSuggestions(emptyList())
        updateBarVisibility()
        if (::controller.isInitialized) controller.inlineSuggestionCount = 0
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        // A new field: suggestions from the old one must not stay.
        if (!restarting) clearInlineSuggestions()
        super.onStartInput(attribute, restarting)
    }

    // ---- System stylus handwriting (API 33+). Older versions never call these. ----

    private fun systemHandwritingAllowed(): Boolean =
        !com.fskeyboard.ime.candidate.EnglishInputPolicy.isPassword(currentInputEditorInfo) &&
            KeyboardPreferences(this).penWritingEnabled()

    private fun systemSession(): com.fskeyboard.ime.handwriting.SystemHandwritingSession =
        systemHandwriting ?: com.fskeyboard.ime.handwriting.SystemHandwritingSession(
            this,
            object : com.fskeyboard.ime.handwriting.SystemHandwritingHost {
                override fun commit(text: String) {
                    // Connectionless: the text goes only through the system; otherwise commit directly.
                    if (connectionlessActive && Build.VERSION.SDK_INT >= 35) {
                        connectionlessActive = false
                        finishConnectionlessStylusHandwriting(text)
                    } else {
                        currentInputConnection?.commitText(text, 1)
                    }
                    fedDirectly(text)
                }

                override fun textBefore(): String =
                    currentInputConnection?.getTextBeforeCursor(
                        com.fskeyboard.ime.ink.InkRequest.PRE_CONTEXT_MAX,
                        0,
                    )?.toString().orEmpty()

                override fun deleteGesture(
                    area: com.fskeyboard.ime.handwriting.Box,
                    result: (Int) -> Unit,
                ) {
                    val ic = currentInputConnection
                    val info = currentInputEditorInfo
                    if (Build.VERSION.SDK_INT < 34 || ic == null || info == null ||
                        !info.supportedHandwritingGestures.contains(android.view.inputmethod.DeleteGesture::class.java)
                    ) {
                        result(com.fskeyboard.ime.handwriting.DELETE_GESTURE_UNSUPPORTED)
                        return
                    }
                    val gesture = android.view.inputmethod.DeleteGesture.Builder()
                        .setGranularity(android.view.inputmethod.HandwritingGesture.GRANULARITY_CHARACTER)
                        .setDeletionArea(android.graphics.RectF(area.left, area.top, area.right, area.bottom))
                        .build()
                    ic.performHandwritingGesture(gesture, mainExecutor) { code -> result(code) }
                }

                override fun selectGesture(
                    area: com.fskeyboard.ime.handwriting.Box,
                    result: (Int) -> Unit,
                ) {
                    val ic = currentInputConnection
                    val info = currentInputEditorInfo
                    if (Build.VERSION.SDK_INT < 34 || ic == null || info == null ||
                        !info.supportedHandwritingGestures.contains(android.view.inputmethod.SelectGesture::class.java)
                    ) {
                        result(com.fskeyboard.ime.handwriting.DELETE_GESTURE_UNSUPPORTED)
                        return
                    }
                    val gesture = android.view.inputmethod.SelectGesture.Builder()
                        .setGranularity(android.view.inputmethod.HandwritingGesture.GRANULARITY_CHARACTER)
                        .setSelectionArea(android.graphics.RectF(area.left, area.top, area.right, area.bottom))
                        .build()
                    ic.performHandwritingGesture(gesture, mainExecutor) { code -> result(code) }
                }

                override fun selectRange(start: Int, end: Int) {
                    currentInputConnection?.setSelection(start, end)
                }

                override fun isMultiLine(): Boolean =
                    (currentInputEditorInfo?.inputType ?: 0) and android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0

                override fun newlineAt(position: Int) {
                    val ic = currentInputConnection ?: return
                    ic.beginBatchEdit()
                    ic.setSelection(position, position)
                    ic.commitText("\n", 1)
                    ic.endBatchEdit()
                }

                override fun insertSpaceAt(position: Int) {
                    val ic = currentInputConnection ?: return
                    ic.beginBatchEdit()
                    ic.setSelection(position, position)
                    ic.commitText(" ", 1)
                    ic.endBatchEdit()
                }

                override fun removeRange(start: Int, end: Int) {
                    val ic = currentInputConnection ?: return
                    ic.beginBatchEdit()
                    ic.setSelection(start, end)
                    ic.commitText("", 1)
                    ic.endBatchEdit()
                }

                override fun requestTextBounds(
                    area: com.fskeyboard.ime.handwriting.Box,
                    result: (com.fskeyboard.ime.handwriting.TextBounds) -> Unit,
                ) {
                    val ic = currentInputConnection
                    if (Build.VERSION.SDK_INT < 34 || ic == null) {
                        result(
                            com.fskeyboard.ime.handwriting.TextBounds(
                                com.fskeyboard.ime.handwriting.TextBounds.UNSUPPORTED,
                                emptyList(),
                            ),
                        )
                        return
                    }
                    requestTextBoundsApi34(ic, area, result)
                }

                override fun editorGestures(): List<String> {
                    if (Build.VERSION.SDK_INT < 34) return emptyList()
                    return currentInputEditorInfo?.supportedHandwritingGestures?.map { it.simpleName.orEmpty() }.orEmpty()
                }

                override fun textAround(count: Int): Pair<String, String> {
                    val ic = currentInputConnection ?: return "" to ""
                    return (ic.getTextBeforeCursor(count, 0)?.toString().orEmpty()) to
                        (ic.getTextAfterCursor(count, 0)?.toString().orEmpty())
                }

                override fun applyDelete(plan: com.fskeyboard.ime.handwriting.DeletePlan) {
                    val ic = currentInputConnection ?: return
                    when (plan) {
                        is com.fskeyboard.ime.handwriting.DeletePlan.Surrounding ->
                            ic.deleteSurroundingText(plan.before, plan.after)
                        is com.fskeyboard.ime.handwriting.DeletePlan.Select -> {
                            ic.beginBatchEdit()
                            ic.setSelection(plan.start, plan.end)
                            ic.commitText("", 1)
                            ic.endBatchEdit()
                        }
                    }
                }

                override fun deleteBeforeCursor(count: Int) {
                    currentInputConnection?.deleteSurroundingText(count, 0)
                }

                override fun keyboardBounds(): com.fskeyboard.ime.handwriting.Box? {
                    // The visible keyboard (candidate bar + keys), not the decor view,
                    // which may include a transparent area above it.
                    val view = inputRoot ?: return null
                    if (!view.isShown) return null
                    val loc = IntArray(2)
                    view.getLocationOnScreen(loc)
                    return com.fskeyboard.ime.handwriting.Box(
                        loc[0].toFloat(),
                        loc[1].toFloat(),
                        (loc[0] + view.width).toFloat(),
                        (loc[1] + view.height).toFloat(),
                    )
                }

                override fun dispatchToKeyboard(event: MotionEvent) {
                    val decor = window?.window?.decorView ?: return
                    val loc = IntArray(2)
                    decor.getLocationOnScreen(loc)
                    val copy = MotionEvent.obtain(event)
                    copy.offsetLocation(event.rawX - event.x - loc[0], event.rawY - event.y - loc[1])
                    decor.dispatchTouchEvent(copy)
                    copy.recycle()
                }

                override fun finishHandwriting() {
                    if (Build.VERSION.SDK_INT >= 33) finishStylusHandwriting()
                }

                override fun monitorCursor(on: Boolean) {
                    currentInputConnection?.requestCursorUpdates(if (on) cursorUpdateMode() else 0)
                }

                override fun probeCharBoxes(
                    start: Int,
                    end: Int,
                    result: (Map<Int, com.fskeyboard.ime.handwriting.Box>) -> Unit,
                ) {
                    if (currentInputConnection == null || start < 0 || end <= start) {
                        result(emptyMap())
                        return
                    }
                    composingProbe().probe(start, end, result)
                }
            },
            englishEnabled = { KeyboardPreferences(this).handwritingEnglishEnabled() },
            gestureLog = gestureLog(),
        ).also { systemHandwriting = it }

    private var composingProbe: com.fskeyboard.ime.handwriting.ComposingProbe? = null

    private fun composingProbe(): com.fskeyboard.ime.handwriting.ComposingProbe =
        composingProbe ?: com.fskeyboard.ime.handwriting.ComposingProbe(
            object : com.fskeyboard.ime.handwriting.ComposingOps {
                override fun setComposingRegion(start: Int, end: Int) {
                    currentInputConnection?.setComposingRegion(start, end)
                }

                override fun requestCursorUpdate() {
                    currentInputConnection?.requestCursorUpdates(cursorUpdateMode())
                }

                override fun finishComposingText() {
                    currentInputConnection?.finishComposingText()
                }
            },
            object : com.fskeyboard.ime.handwriting.InkScheduler {
                private val handler = android.os.Handler(android.os.Looper.getMainLooper())
                override fun postDelayed(task: Runnable, delayMillis: Long) {
                    handler.postDelayed(task, delayMillis)
                }

                override fun cancel(task: Runnable) = handler.removeCallbacks(task)
            },
        ).also { composingProbe = it }

    /** Cursor update request: one now plus monitoring, with the filters the handwriting session reads. */
    private fun cursorUpdateMode(): Int {
        var m = InputConnection.CURSOR_UPDATE_IMMEDIATE or InputConnection.CURSOR_UPDATE_MONITOR
        if (Build.VERSION.SDK_INT >= 33) {
            m = m or InputConnection.CURSOR_UPDATE_FILTER_CHARACTER_BOUNDS or
                InputConnection.CURSOR_UPDATE_FILTER_INSERTION_MARKER or
                InputConnection.CURSOR_UPDATE_FILTER_EDITOR_BOUNDS or
                InputConnection.CURSOR_UPDATE_FILTER_TEXT_APPEARANCE
        }
        if (Build.VERSION.SDK_INT >= 34) m = m or InputConnection.CURSOR_UPDATE_FILTER_VISIBLE_LINE_BOUNDS
        return m
    }

    /** Hands the composing characters' boxes (screen coordinates) to a probe that waits for them. */
    private fun feedComposingProbe(info: CursorAnchorInfo) {
        val probe = composingProbe ?: return
        val text = info.composingText ?: return
        val start = info.composingTextStart
        val r = android.graphics.RectF()
        val boxes = HashMap<Int, com.fskeyboard.ime.handwriting.Box>()
        for (i in start until start + text.length) {
            val raw = info.getCharacterBounds(i) ?: continue
            r.set(raw)
            info.matrix.mapRect(r)
            if (r.width() > 0f && r.height() > 0f) {
                boxes[i] = com.fskeyboard.ime.handwriting.Box(r.left, r.top, r.right, r.bottom)
            }
        }
        probe.onComposing(start, text.length, boxes)
    }

    private var gestureLog: com.fskeyboard.ime.handwriting.GestureLog? = null

    private fun gestureLog(): com.fskeyboard.ime.handwriting.GestureLog =
        gestureLog ?: com.fskeyboard.ime.handwriting.GestureLog(
            java.io.File(filesDir, com.fskeyboard.ime.handwriting.GestureLog.FILE_NAME),
        ).also { gestureLog = it }

    /** The characters under [area] from the editor itself; works for text that is not composing. */
    @RequiresApi(34)
    private fun requestTextBoundsApi34(
        ic: InputConnection,
        area: com.fskeyboard.ime.handwriting.Box,
        result: (com.fskeyboard.ime.handwriting.TextBounds) -> Unit,
    ) {
        ic.requestTextBoundsInfo(android.graphics.RectF(area.left, area.top, area.right, area.bottom), mainExecutor) { r ->
            val boxes = ArrayList<com.fskeyboard.ime.handwriting.Box>()
            val offsets = ArrayList<Int>()
            val info = r.textBoundsInfo
            if (r.resultCode == android.view.inputmethod.TextBoundsInfoResult.CODE_SUCCESS && info != null) {
                val matrix = android.graphics.Matrix()
                info.getMatrix(matrix)
                val rect = android.graphics.RectF()
                val skip = android.view.inputmethod.TextBoundsInfo.FLAG_CHARACTER_WHITESPACE or
                    android.view.inputmethod.TextBoundsInfo.FLAG_CHARACTER_LINEFEED
                for (i in info.startIndex until info.endIndex) {
                    if (info.getCharacterFlags(i) and skip != 0) continue
                    info.getCharacterBounds(i, rect)
                    matrix.mapRect(rect)
                    if (rect.width() > 0f && rect.height() > 0f) {
                        boxes.add(com.fskeyboard.ime.handwriting.Box(rect.left, rect.top, rect.right, rect.bottom))
                        offsets.add(i)
                    }
                }
            }
            result(com.fskeyboard.ime.handwriting.TextBounds(r.resultCode, boxes, offsets))
        }
    }

    @SuppressLint("Override")
    @RequiresApi(33)
    override fun onPrepareStylusHandwriting() {
        super.onPrepareStylusHandwriting()
        // Refresh the in-memory model state for the synchronous check in onStartStylusHandwriting.
        com.fskeyboard.ime.ink.InkModels.isDownloaded(com.fskeyboard.ime.ink.InkLanguage.CHINESE) {}
        if (Build.VERSION.SDK_INT >= 34) {
            setStylusHandwritingSessionTimeout(java.time.Duration.ofSeconds(10))
        }
    }

    @SuppressLint("Override")
    @RequiresApi(33)
    override fun onStartStylusHandwriting(): Boolean {
        if (!systemHandwritingAllowed()) return false
        return systemSession().start(stylusHandwritingWindow)
    }

    @SuppressLint("Override")
    @RequiresApi(33)
    override fun onStylusHandwritingMotionEvent(motionEvent: MotionEvent) {
        super.onStylusHandwritingMotionEvent(motionEvent)
        systemHandwriting?.onMotionEvent(motionEvent)
    }

    override fun onUpdateCursorAnchorInfo(cursorAnchorInfo: CursorAnchorInfo) {
        super.onUpdateCursorAnchorInfo(cursorAnchorInfo)
        feedComposingProbe(cursorAnchorInfo)
        systemHandwriting?.onCursorAnchorInfo(cursorAnchorInfo)
    }

    @SuppressLint("Override")
    @RequiresApi(33)
    override fun onFinishStylusHandwriting() {
        connectionlessActive = false
        systemHandwriting?.stop()
        super.onFinishStylusHandwriting()
    }

    @SuppressLint("Override")
    @RequiresApi(35)
    override fun onStartConnectionlessStylusHandwriting(
        inputType: Int,
        cursorAnchorInfo: CursorAnchorInfo?,
    ): Boolean {
        if (!KeyboardPreferences(this).penWritingEnabled()) return false
        // Search-bar placeholders have no real editor, so a password check does not apply.
        connectionlessActive = true
        return systemSession().start(stylusHandwritingWindow)
    }

    @SuppressLint("Override")
    @RequiresApi(34)
    override fun onUpdateEditorToolType(toolType: Int) {
        super.onUpdateEditorToolType(toolType)
        if (toolType != MotionEvent.TOOL_TYPE_STYLUS) return
        if (!KeyboardPreferences(this).penAutoPanelEnabled() || !systemHandwritingAllowed()) return
        if (::controller.isInitialized) controller.openHandwritingByPen()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        // Nothing heard so far may reach the next field.
        closeVoice(keepResume = true)
        if (TryOut.keyboard === examples) TryOut.keyboard = null
        examples.stop()
        leaveEmojiSearch()
        keyboardList.dismiss()
        clearInlineSuggestions()
        touchLog?.let { log ->
            log.recording = false
            log.endRun()
            Thread { log.save() }.start()
        }
        selectionLog?.let { log ->
            log.recording = false
            Thread { log.save() }.start()
        }
        deleteLog?.let { log ->
            log.recording = false
            Thread { log.save() }.start()
        }
        petHouse?.save()
        stopAsking()
        tradeAsking.count()
        super.onFinishInputView(finishingInput)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // The language was changed in the settings since these views were made.
        if (followLanguage()) setInputView(onCreateInputView())
        Feixue.load()
        TryOut.keyboard = examples
        logMemory()
        setCandidatesViewShown(false)
        val preferences = KeyboardPreferences(this)
        for (part in LearnedPart.entries) {
            val cleared = preferences.learnedClearCount(part)
            if (seenLearnedClears.put(part, cleared) != cleared) controller.forgetLearned(part)
        }
        // Some apps say so only in the label, which the input type alone does not show.
        val password = com.fskeyboard.ime.candidate.EnglishInputPolicy.isPassword(info)
        touchLog?.let { log ->
            // Settings clears the record by bumping this counter and deleting the file.
            val cleared = preferences.touchLogClearCount()
            if (seenTouchClear != cleared) {
                log.clear()
                seenTouchClear = cleared
            }
            log.recording = !password && com.fskeyboard.ime.keyboard.TouchLog.shouldRecord(
                preferences.touchLogEnabled(),
                info?.inputType ?: 0,
                info?.imeOptions ?: 0,
            )
        }
        selectionLog?.let { log ->
            val cleared = preferences.selectionLogClearCount()
            if (seenSelectionClear != cleared) {
                log.clear()
                seenSelectionClear = cleared
            }
            log.recording = !password && com.fskeyboard.ime.keyboard.SelectionLog.shouldRecord(
                preferences.selectionLogEnabled(),
                info?.inputType ?: 0,
                info?.imeOptions ?: 0,
                com.fskeyboard.ime.otp.otpFieldKind(info) == com.fskeyboard.ime.otp.OtpFieldKind.OTP,
            )
        }
        gestureLog().let { log ->
            val cleared = preferences.gestureLogClearCount()
            if (seenGestureClear != cleared) {
                log.clear()
                seenGestureClear = cleared
            }
            log.recording = preferences.gestureLogEnabled() && !password &&
                com.fskeyboard.ime.otp.otpFieldKind(info) != com.fskeyboard.ime.otp.OtpFieldKind.OTP
        }
        deleteLog?.let { log ->
            val cleared = preferences.deleteLogClearCount()
            if (seenDeleteClear != cleared) {
                log.clear()
                seenDeleteClear = cleared
            }
            log.recording = !password && com.fskeyboard.ime.keyboard.DeleteLog.shouldRecord(
                preferences.deleteLogEnabled(),
                info?.inputType ?: 0,
                com.fskeyboard.ime.otp.otpFieldKind(info) == com.fskeyboard.ime.otp.OtpFieldKind.OTP,
            )
        }
        val rowDp = preferences.rowHeightDp()
        keyboard?.rowHeightDp = rowDp
        emojiView?.rowHeightDp = rowDp
        val landscapeRowDp = preferences.landscapeRowHeightDp()
        keyboard?.landscapeRowDp = landscapeRowDp
        emojiView?.landscapeRowDp = landscapeRowDp
        keyboard?.fullWidthSymbols = preferences.fullWidthSymbols()
        keyboard?.latinTopNumberRow = preferences.latinTopNumberRow()
        keyboard?.zhuyinComputerLayout = preferences.zhuyinComputerLayout()
        keyboard?.split = isLandscape()
        if (keyboard != null) renderAgain()
        keyboard?.computerKeys = preferences.computerKeys()
        keyboard?.computerMap = preferences.computerKeyMap()
        for (keys in listOfNotNull(keyboard, emojiView?.keys)) {
            keys.vibrationEnabled = preferences.vibrationEnabled()
            keys.vibrationScale = preferences.vibrationScale() / 100f
        }
        keyboard?.keyPreviewEnabled = preferences.keyPreviewEnabled()
        keyboard?.theme = preferences.keyboardTheme()
        // A trial ends here, before the theme is read. Some apps restart the field after every commit, and nothing may change while someone types.
        if (!restarting) Paid.settle(this)
        themeSpec = loadThemeSpecToday()
        applyResolvedAppearance(decodeImage = true)
        AppearancePipeline.scheduleRecovery(this)
        keyboard?.enterChoice = EnterActions.choose(info)
        keyboard?.clearShiftLock()
        followSystem(com.fskeyboard.ime.switching.HandwritingSubtype.current(this))
        followMailCodes()
        controller.onStartInput(restarting)
        // Some apps restart the field after every commit. The next character may be half written by then.
        if (restarting) handwriting?.recheck() else handwriting?.reset()
        // Re-check the clipboard when a field opens, in case it changed while hidden.
        controller.refreshOtp()
        // One GitHub check per interval. The result comes back on the main thread
        // and turns into the first idle chip when a newer release is out.
        updater.maybeCheck { offer -> controller.offerUpdate(offer) }
        NewWords(this).maybeUpdate(Feixue::newWordsChanged)
        TradeUpdates(this).maybeUpdate {
            Feixue.newWordsChanged()
            controller.loadTradeEnglish()
        }
        if (!restarting) askAboutTrade(info)
        window?.window?.decorView?.requestApplyInsets()
        latestInsets?.let(::applyNavigationInset)
        // The microphone permission may have just been granted for this very field.
        val granted = VoiceGrantHub.resume.take(
            fieldOf(info),
            SystemClock.elapsedRealtime(),
            com.fskeyboard.ime.candidate.EnglishInputPolicy.isPassword(info),
        )
        if (granted) openVoice(undoSpace = false)
    }

    override fun onWindowHidden() {
        closeVoice(keepResume = true)
        compositionPreview?.dismiss()
        super.onWindowHidden()
    }

    override fun onFinishInput() {
        closeVoice(keepResume = true)
        if (::controller.isInitialized) {
            controller.onFinishInput()
        }
        super.onFinishInput()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(
            oldSelStart,
            oldSelEnd,
            newSelStart,
            newSelEnd,
            candidatesStart,
            candidatesEnd,
        )
        if (::controller.isInitialized) {
            controller.onUpdateSelection(
                oldSelStart,
                oldSelEnd,
                newSelStart,
                newSelEnd,
                candidatesStart,
                candidatesEnd,
            )
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        // Built from the base again, so the new size and direction are in it before the views are made.
        readLanguage()
        super.onConfigurationChanged(newConfig)
        keyboard?.split = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (keyboard != null) renderAgain()
        if (keyboard != null) applyResolvedAppearance(decodeImage = false)
        latestInsets?.let(::applyNavigationInset)
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    /** Draws what the controller asked for, or the emoji search that is open over its emoji page. */
    private fun render(state: ImeUiState) {
        page = state
        // The other keyboards have no search, so leaving the emoji ends it.
        if (state.mode != KeyboardMode.EMOJI) emojiFinder?.stop()
        renderAgain()
    }

    private fun renderAgain() = draw(emojiFinder?.open?.ui(page) ?: page)

    private fun draw(state: ImeUiState) {
        val renderStart = System.nanoTime()
        pending = state
        traced("ime.render") {
            val emojiMode = state.mode == KeyboardMode.EMOJI
            // Label the switch-back key before the surface is shown. onExit
            // reads the same home (pending is this state).
            if (emojiMode) emojiView?.returnBase = state.home
            keyboard?.visibility = when {
                emojiMode -> View.GONE
                // The voice screen may be clear over a picture, so the keys must stay hidden under it.
                voiceOpen -> View.INVISIBLE
                // A clear list shows the picture, so the keys under it must not show through.
                panelOpen && candidateChrome.barFill ushr 24 == 0 -> View.INVISIBLE
                else -> View.VISIBLE
            }
            emojiView?.visibility = if (emojiMode) View.VISIBLE else View.GONE
            emojiView?.keepPage = state.emojiSearch
            keyboard?.emojiSearch = state.emojiSearch
            if (emojiMode) {
                emojiView?.setHistory(emojiHistory.all())
            } else {
                keyboard?.setMode(state.mode, state.base, state.numberPad, state.home)
            }
            showInk()
            val enterChoice = if (state.hasUnconfirmedText) {
                EnterChoice(confirming = true)
            } else {
                EnterActions.choose(currentInputEditorInfo)
            }
            keyboard?.enterChoice = enterChoice
            emojiView?.enterChoice = enterChoice
            centerActive = usesCenterCandidates(isLandscape(), state.mode)
            // The search shows what is typed wherever the theme puts a reading, or it could not be seen at all.
            val searching = if (state.emojiSearch) state.preview.ifEmpty { getString(R.string.emoji_search) } else ""
            showEmojiRow(state)
            if (centerActive) {
                // The reading and the candidates live in the middle. The bar only
                // stays for the autofill views, which are not ours to move.
                candidateBar?.render(CandidateUiState(), candidateChrome)
                compositionPreview?.hide()
                showPanel(false)
                centerCandidates?.visibility = if (voiceOpen) View.INVISIBLE else View.VISIBLE
                val message = state.candidates.message
                centerCandidates?.render(
                    // The message would take the place of what is searched for, so it goes behind that.
                    if (state.emojiSearch) state.candidates.copy(message = "") else state.candidates,
                    // Landscape keeps its own reading row. Only "off" applies there.
                    when {
                        state.emojiSearch -> if (message.isEmpty()) searching else "$searching　$message"
                        themeSpec.shape.readingPlace == ReadingPlace.OFF -> ""
                        else -> state.preview
                    },
                    candidateChrome,
                    caret = state.previewCaret,
                )
            } else {
                centerCandidates?.visibility = View.GONE
                centerCandidates?.render(CandidateUiState(), "", candidateChrome)
                val place = if (state.emojiSearch) ReadingPlace.BUBBLE else themeSpec.shape.readingPlace
                candidateBar?.render(
                    if (emojiRow?.visibility == View.VISIBLE) CandidateUiState() else state.candidates,
                    candidateChrome,
                    place = place,
                    readingText = state.preview,
                    caret = state.previewCaret,
                    idle = idleToolsNow(),
                    // No tools and no microphone beside the search. The bar keeps the height they give it.
                    composing = state.hasUnconfirmedText || state.emojiSearch,
                    mic = !state.emojiSearch && BarMic.showing(
                        state.mode,
                        state.hasUnconfirmedText,
                        com.fskeyboard.ime.candidate.EnglishInputPolicy.isPassword(currentInputEditorInfo),
                        state.candidates.message,
                    ),
                )
                // The floating bubble only shows while the theme puts the reading there.
                when {
                    state.emojiSearch ->
                        compositionPreview?.show(searching, KeyIcon.SEARCH, hint = state.preview.isEmpty())
                    place == ReadingPlace.BUBBLE -> compositionPreview?.show(state.preview, caret = state.previewCaret)
                    else -> compositionPreview?.hide()
                }
            }
            updateBarVisibility()
            val clipboardOnly = state.candidates.candidates.let { shown ->
                shown.isNotEmpty() && shown.all {
                    it.source == CandidateSource.CLIPBOARD || it.source == CandidateSource.OTP
                }
            }
            when {
                centerActive -> Unit
                emojiRow?.visibility == View.VISIBLE -> showPanel(false)
                state.candidates.candidates.isEmpty() || clipboardOnly -> showPanel(false)
                panelOpen -> candidatePanel?.render(
                    state.candidates.candidates,
                    state.candidates.openSyllables,
                    candidateChrome,
                )
            }
        }
        KeyStages.noteRender(System.nanoTime() - renderStart)
    }

    /**
     * The writing area over the keys of the handwriting keyboard. The voice screen ends what was
     * being written. The open candidate list only covers it, so the ink stays.
     */
    private fun showInk() {
        val view = handwritingView ?: return
        val shown = pending.mode == KeyboardMode.HANDWRITING && !voiceOpen
        view.visibility = when {
            !shown -> View.GONE
            panelOpen -> View.INVISIBLE
            else -> View.VISIBLE
        }
        if (shown == inkShown) return
        inkShown = shown
        if (shown) handwriting?.enter() else handwriting?.leave()
        view.refresh()
    }

    /** The tools for the bar while nothing is typed. Empty, and cheap, when the theme has none. */
    private fun idleToolsNow(): List<IdleTool> {
        val chosen = themeSpec.shape.idleTools
        if (chosen.isEmpty()) return emptyList()
        val password = com.fskeyboard.ime.candidate.EnglishInputPolicy.isPassword(currentInputEditorInfo)
        return IdleTools.visible(chosen, password, KeyboardPreferences(this).handwritingEnabled())
    }

    private fun handleIdleTool(tool: IdleTool) {
        when (tool) {
            IdleTool.EMOJI -> controller.onKey(KeyAction.SetMode(KeyboardMode.EMOJI))
            IdleTool.HANDWRITING -> controller.openHandwriting()
            IdleTool.VOICE -> openVoice(undoSpace = false)
            IdleTool.CLIPBOARD -> controller.pasteFromTool()
            IdleTool.SETTINGS -> startActivity(
                Intent(this, ImeSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            IdleTool.HIDE -> requestHideSelf(0)
            IdleTool.SWITCH_THEME -> {
                val message = when (val done = ThemeShelfActions.switchToNext(this)) {
                    is ThemeShelfActions.Switch.To -> {
                        themeSpec = loadThemeSpecToday()
                        applyResolvedAppearance(decodeImage = true)
                        getString(R.string.theme_switched, done.name)
                    }
                    ThemeShelfActions.Switch.Nothing -> null
                    ThemeShelfActions.Switch.Full -> getString(R.string.theme_switch_full)
                    ThemeShelfActions.Switch.Failed -> getString(R.string.theme_shelf_apply_failed)
                }
                if (message != null) android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** The bar above the keys shows only when it has something: candidates, or autofill in the middle mode. */
    private fun updateBarVisibility() {
        val bar = candidateBar ?: return
        bar.visibility = when {
            centerActive && !bar.hasInlineSuggestions -> View.GONE
            // Behind the emoji the bar still keeps the height, so the keys stay where they are.
            emojiRow?.visibility == View.VISIBLE -> View.INVISIBLE
            else -> View.VISIBLE
        }
    }

    /** The emoji a search found, in the place of the candidates. In landscape they go in the middle. */
    private fun showEmojiRow(state: ImeUiState) {
        val row = emojiRow ?: return
        val emoji = state.candidates.candidates
        val shown = state.emojiSearch && !centerActive && emoji.isNotEmpty() &&
            emoji.all { it.source == CandidateSource.EMOJI }
        if (shown) row.show(emoji.map { it.text }, candidateChrome.barFill)
        row.visibility = if (shown) View.VISIBLE else View.GONE
    }

    /** Opens every candidate over the keys. It stays closed while there are no candidates. */
    private fun showPanel(open: Boolean) {
        val candidates = pending.candidates.candidates
        panelOpen = open && candidates.isNotEmpty() && !centerActive
        if (panelOpen) {
            candidatePanel?.render(candidates, pending.candidates.openSyllables, candidateChrome)
        }
        candidatePanel?.visibility = if (panelOpen) View.VISIBLE else View.GONE
        candidateBar?.expanded = panelOpen
        showInk()
        if (!voiceOpen && pending.mode != KeyboardMode.EMOJI) {
            // INVISIBLE, not GONE: the height must not jump when the list opens or closes.
            keyboard?.visibility =
                if (panelOpen && candidateChrome.barFill ushr 24 == 0) View.INVISIBLE else View.VISIBLE
        }
    }

    private fun showWeightMenu(anchor: View, candidate: Candidate) {
        if (candidate.source == CandidateSource.CLIPBOARD || pending.emojiSearch) return
        CandidateWeightMenu.show(anchor, controller.canForgetCandidate(candidate), panelColors) { weight ->
            controller.adjustCandidate(candidate, weight)
        }
    }

    private fun fieldOf(info: EditorInfo?): VoiceField? {
        info ?: return null
        return VoiceField(info.packageName, info.fieldId, info.inputType)
    }

    /**
     * Shows the voice screen and starts listening. Only the space-bar gesture ([undoSpace]) takes back
     * the space that opened it; a tool or the bar's microphone is a plain tap and must not delete text.
     */
    private fun openVoice(undoSpace: Boolean) {
        if (::controller.isInitialized) {
            if (undoSpace) controller.revertLastSpaceTap()
            leaveEmojiSearch()
            // The emoji panel sits over the voice screen. Leave it first.
            if (pending.mode == KeyboardMode.EMOJI) controller.onKey(KeyAction.SetMode(pending.home))
            // What was written goes in before what will be said.
            if (pending.mode == KeyboardMode.HANDWRITING) controller.takeFirstInk()
        }
        showPanel(false)
        voiceOpen = true
        voiceModel.watch(onVoiceModel)
        showInk()
        keyboard?.visibility = View.INVISIBLE
        if (centerActive) centerCandidates?.visibility = View.INVISIBLE
        val view = voiceView ?: return
        view.visibility = View.VISIBLE
        val password = com.fskeyboard.ime.candidate.EnglishInputPolicy.isPassword(currentInputEditorInfo)
        if (undoSpace && password) {
            // A password field from the gesture keeps the old behavior: no listening until the microphone is pressed.
            val engine = showEngine()
            if (engine == VoiceEngine.OWN && voiceModel.state != VoiceModelState.Ready) return showVoiceModel()
            showVoiceIdle(if (engine == VoiceEngine.OWN || SystemSpeech.available(this)) "" else getString(R.string.voice_unavailable))
            return
        }
        beginListening()
    }

    /** The offline model hears Chinese only, so English typing always goes to the phone's service. */
    private fun ownVoicePossible(): Boolean = VoiceNet.available && voiceLanguage().startsWith("zh")

    private fun engineNow(): VoiceEngine = when {
        !ownVoicePossible() || phoneForNow -> VoiceEngine.PHONE
        else -> KeyboardPreferences(this).voiceEngine()
    }

    /** Puts the switch where it belongs and answers what it is on. */
    private fun showEngine(): VoiceEngine = engineNow().also { voiceView?.engine = if (ownVoicePossible()) it else null }

    /** The switch on the voice screen. What was being said goes to nobody, and the other engine starts at once. */
    private fun chooseEngine(engine: VoiceEngine) {
        phoneForNow = engine == VoiceEngine.PHONE && voiceModel.state is VoiceModelState.Coming
        if (!phoneForNow) KeyboardPreferences(this).setVoiceEngine(engine)
        voice.cancel()
        voiceView?.removeCallbacks(voiceTimeout)
        voiceView?.removeCallbacks(voiceStart)
        destroySpeech()
        beginListening()
    }

    private fun voiceModelChanged() {
        if (voiceModel.state == VoiceModelState.Ready) phoneForNow = false
        val view = voiceView ?: return
        // While the phone's service is in use, the download goes on without a word.
        if (!voiceOpen || view.listening || view.engine != VoiceEngine.OWN) return
        if (voiceModel.state == VoiceModelState.Ready) showVoiceIdle(getString(R.string.voice_model_ready)) else showVoiceModel()
    }

    /** The voice screen while the offline model is not on the phone. */
    private fun showVoiceModel() {
        val view = voiceView ?: return
        val state = voiceModel.state
        val (message, detail) = when (state) {
            is VoiceModelState.Coming -> getString(R.string.voice_model_coming, state.percent) to getString(R.string.voice_model_coming_note)
            VoiceModelState.Failed -> getString(R.string.voice_model_failed) to getString(R.string.voice_model_failed_note)
            else -> getString(R.string.voice_model_missing) to getString(R.string.voice_model_missing_note)
        }
        showVoiceIdle(message, detail)
        view.downloadMegabytes = voiceModel.downloadMegabytes
        view.model = state
    }

    private fun showVoiceIdle(message: String, detail: String = "") {
        val view = voiceView ?: return
        view.ready = false
        view.listening = false
        view.model = null
        view.partial = ""
        view.detail = detail
        view.message = message
    }

    /** The screen's microphone: stops a round that is running, or starts one. */
    private fun voiceMic() {
        val view = voiceView ?: return
        if (view.listening) applyVoice(voice.finish()) else beginListening()
    }

    private fun beginListening() {
        val engine = showEngine()
        if (engine == VoiceEngine.OWN && voiceModel.state != VoiceModelState.Ready) return showVoiceModel()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showVoiceIdle(getString(R.string.voice_permission))
            val field = fieldOf(currentInputEditorInfo) ?: VoiceField(null, 0, 0)
            VoiceGrantHub.resume.ask(field, SystemClock.elapsedRealtime())
            val intent = Intent(this, VoicePermissionActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            return
        }
        if (engine == VoiceEngine.OWN) {
            applyVoice(voice.begin(listOf(VoicePlan.OWN)))
            return
        }
        if (!SystemSpeech.available(this)) {
            showVoiceIdle(getString(R.string.voice_unavailable))
            return
        }
        applyVoice(voice.begin(phoneSpeech().plans(voiceLanguage())))
    }

    /**
     * The permission page answered. It is still in front, and leaving it usually restarts the input
     * view, which resumes by itself. This covers the voice screen that stayed up the whole time.
     */
    private fun onVoicePermissionGranted() {
        voiceView?.postDelayed({ resumeOpenVoice() }, 500L)
    }

    private fun resumeOpenVoice() {
        if (!voiceOpen || !isInputViewShown) return
        val granted = VoiceGrantHub.resume.take(
            fieldOf(currentInputEditorInfo),
            SystemClock.elapsedRealtime(),
            com.fskeyboard.ime.candidate.EnglishInputPolicy.isPassword(currentInputEditorInfo),
        )
        if (granted) beginListening()
    }

    /** Carries out what [VoiceSession] decided. */
    private fun applyVoice(step: VoiceStep) {
        val view = voiceView ?: return
        step.partial?.let { view.partial = it }
        when (step.show) {
            VoiceShow.PREPARING -> {
                view.model = null
                view.listening = true
                view.ready = false
                view.detail = ""
                view.message = getString(R.string.voice_preparing)
            }
            VoiceShow.SPEAK -> {
                view.listening = true
                view.ready = true
                view.message = getString(R.string.voice_speak)
                buzzVoice()
            }
            VoiceShow.WORKING -> {
                view.ready = false
                view.message = getString(R.string.voice_working)
            }
            VoiceShow.NO_SPEECH -> showVoiceIdle(getString(R.string.voice_no_speech))
            VoiceShow.FAILED -> showVoiceIdle(voiceFailureText(this, step.failure), voiceFailureDetail(this, step.failure))
            null -> Unit
        }
        if (step.cancelRecognizer) {
            view.removeCallbacks(voiceStart)
            speech?.cancel()
        }
        if (step.stopRecognizer) speech?.stop()
        step.worked?.takeIf { it != VoicePlan.OWN }?.let { phoneSpeech().remember(voiceLanguage(), it) }
        step.timeoutMs?.let { wait ->
            voiceTimeoutRound = voice.round
            view.removeCallbacks(voiceTimeout)
            view.postDelayed(voiceTimeout, wait)
        }
        // Last of the waiting parts: a start that fails at once comes back in here.
        step.start?.let { plan ->
            voicePlan = plan
            if (step.startDelayMs > 0) view.postDelayed(voiceStart, step.startDelayMs) else startRecognizer(plan)
        }
        val text = step.commit
        if (text != null && ::controller.isInitialized) controller.commitVoice(text)
        if (step.close) closeVoice()
    }

    private fun phoneSpeech(): SystemSpeech = speech as? SystemSpeech ?: SystemSpeech(this).also {
        destroySpeech()
        speech = it
    }

    private fun speechFor(plan: VoicePlan): Speech {
        if (plan != VoicePlan.OWN) return phoneSpeech()
        destroySpeech()
        return VoiceEars.speech(voiceModel, filesDir).also { speech = it }
    }

    private fun voiceLanguage(): String = keyboard?.voiceLanguageTag() ?: "zh-TW"

    private fun startRecognizer(plan: VoicePlan) {
        val round = voice.round
        val started = speechFor(plan).start(
            voiceLanguage(),
            plan,
            object : Speech.Listener {
                override fun onReady() = applyVoice(voice.ready(round))
                override fun onPartial(text: String) = applyVoice(voice.partial(round, text))
                override fun onEnd() = applyVoice(voice.endOfSpeech(round))
                override fun onResults(text: String) = applyVoice(voice.results(round, text))
                override fun onError(code: Int) = applyVoice(voice.error(round, code))
            },
        )
        if (!started) applyVoice(voice.error(round, VoiceCode.NOT_STARTED))
    }

    private fun buzzVoice() {
        val preferences = KeyboardPreferences(this)
        if (!preferences.vibrationEnabled()) return
        voiceHaptics.tap(preferences.vibrationScale() / 100f)
    }

    /**
     * Leaves the voice screen and stops listening. [keepResume] is for the keyboard going away:
     * a permission request in flight must survive that.
     */
    private fun closeVoice(keepResume: Boolean = false) {
        if (!keepResume) VoiceGrantHub.resume.clear()
        voice.cancel()
        voiceView?.removeCallbacks(voiceTimeout)
        voiceView?.removeCallbacks(voiceStart)
        destroySpeech()
        if (!voiceOpen) return
        voiceOpen = false
        voiceModel.unwatch(onVoiceModel)
        voiceView?.postDelayed({ VoiceEars.shared.releaseIdle() }, VoiceEars.IDLE_MS + 1_000L)
        voiceView?.listening = false
        voiceView?.model = null
        voiceView?.ready = false
        voiceView?.partial = ""
        voiceView?.message = ""
        voiceView?.visibility = View.GONE
        keyboard?.visibility = View.VISIBLE
        showInk()
        if (centerActive) centerCandidates?.visibility = View.VISIBLE
    }

    private fun destroySpeech() {
        speech?.destroy()
        speech = null
    }

    private fun applyResolvedAppearance(decodeImage: Boolean) {
        val night = isNightMode()
        val dir = if (decodeImage) {
            appearanceDir(this).also { appearanceDirectory = it }
        } else {
            appearanceDirectory
        }
        val resolved = themeSpec.resolved(night, dir)
        candidateChrome = themeSpec.candidateChrome(night)
        val scene = Scenes.of(themeSpec.scene)
        (inputRoot as? ThemeFrameLayout)?.scene?.use(scene, night)
        keyboard?.applyAppearance(resolved, night)
        applyPanelLook(themeSpec.panelLook(night, resolved))
        applyFrame(night)
        petHouse?.refresh(night, com.fskeyboard.ime.candidate.EnglishInputPolicy.isPassword(currentInputEditorInfo))
        // The bottom space is part of the strip under the keys, so it follows the theme too.
        if (lastClearance >= 0) updateSpacer(lastClearance, lastNavigationBars)
        val params = backdropFor(resolved, night)
        keyboard?.backdropOutside = params != null
        applyWindowChrome(resolved, params)
        if (inputRoot != null) renderAgain()
    }

    /** Top corner radius in pixels. 0 when the frame is off, so nothing is rounded then. */
    private fun frameCornerPx(): Float {
        val shape = themeSpec.shape
        if (!shape.frameEnabled) return 0f
        return shape.frameCornerDp * resources.displayMetrics.density
    }

    private fun applyFrame(night: Boolean) {
        val shape = themeSpec.shape
        val density = resources.displayMetrics.density
        val corner = frameCornerPx()
        (inputRoot as? ThemeFrameLayout)?.setFrame(
            shape.frameEnabled,
            themeSpec.side(night).frame,
            ThemeFrame.strokePx(shape.frameDp, density),
            corner,
        )
        compositionPreview?.cornerInsetPx = corner.toInt()
    }

    /**
     * What the container behind the keyboard should draw, or null when a plain color is enough.
     * A gradient needs the container. A picture does too, unless this side has none to show.
     */
    private fun backdropFor(resolved: ResolvedKeyboard, night: Boolean): BackdropParams? {
        val side = themeSpec.side(night)
        val shape = themeSpec.shape
        val landscape = isLandscape()
        val image = themeSpec.image(night)
        val source: BackdropSource? = if (shape.backgroundKind == BackgroundKind.IMAGE) {
            val preset = image.presetId
            if (preset != null) {
                BackdropSource.Asset(presetAssetPath(preset, night))
            } else {
                resolved.imageFile?.takeIf { it.isFile }?.let { BackdropSource.Disk(it, it.lastModified()) }
            }
        } else {
            null
        }
        val kind = when {
            shape.backgroundKind == BackgroundKind.IMAGE && source == null -> BackgroundKind.SOLID
            else -> shape.backgroundKind
        }
        val cornerPx = frameCornerPx()
        // A plain color only needs the container when the top corners are round.
        val density = resources.displayMetrics.density
        val patternSpec = PatternSpec.of(shape, side, density)
        if (kind == BackgroundKind.SOLID && cornerPx <= 0f && !patternSpec.active) {
            backdropParams = null
            return null
        }
        val params = BackdropParams(
            kind = kind,
            night = night,
            landscape = landscape,
            bottomPx = if (gestureStripPx >= 0) gestureStripPx else navigationSpacer?.layoutParams?.height ?: 0,
            background = side.background,
            backgroundEnd = side.backgroundEnd,
            dimPercent = shape.dimPercent,
            blur = shape.blur,
            source = source,
            position = image.position(landscape),
            cornerPx = cornerPx,
            gradientAngle = shape.gradientAngle,
            pattern = patternSpec,
        )
        backdropParams = params
        return params
    }

    private fun applyWindowChrome(resolved: ResolvedKeyboard, params: BackdropParams?) {
        val win = window?.window
        val root = inputRoot ?: return
        val alpha = resolved.alphaPercent
        // Round corners show the app behind, so the window must be clear even at full opacity.
        val rounded = (params?.cornerPx ?: 0f) > 0f
        if (alpha >= 100 && !rounded) {
            if (windowMadeTranslucent && win != null) {
                win.setFormat(PixelFormat.OPAQUE)
                win.setBackgroundDrawable(savedWindowBackground)
                windowMadeTranslucent = false
            }
        } else if (win != null && !windowMadeTranslucent) {
            val styled = win.context.theme.obtainStyledAttributes(intArrayOf(android.R.attr.windowBackground))
            savedWindowBackground = styled.getDrawable(0)
            styled.recycle()
            win.setFormat(PixelFormat.TRANSLUCENT)
            win.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            windowMadeTranslucent = true
        }
        navigationSpacer?.background = null
        if (params != null) {
            val drawable = backdrop ?: ThemeBackdropDrawable(this).also { backdrop = it }
            drawable.alpha = (alpha.coerceIn(0, 100) * 255) / 100
            drawable.configure(params)
            if (root.background !== drawable) root.background = drawable
            return
        }
        backdrop?.configure(
            BackdropParams(
                kind = BackgroundKind.SOLID,
                night = false,
                landscape = false,
                bottomPx = 0,
                background = 0,
                backgroundEnd = 0,
                dimPercent = 0,
                blur = 0,
                source = null,
                position = com.fskeyboard.ime.ui.ImagePosition(),
            ),
        )
        if (alpha >= 100) {
            // The theme's own color, so the strip under the keys matches them and the editor's preview.
            root.setBackgroundColor(resolved.palette.background)
        } else {
            root.setBackgroundColor(colorWithAlpha(resolved.palette.background, alpha))
        }
    }

    /** Every panel reads the same theme. Called whenever the theme or the night mode is applied. */
    private fun applyPanelLook(look: PanelLook) {
        panelColors = look.colors
        keyStage?.applyLookToPanels(look)
        compositionPreview?.colors = look.colors
    }

    private companion object {
        const val TAG = "FsKeyboard"
        const val INLINE_MAX_COUNT = 3

        /** How long the system may take to answer our own subtype switch. */
        const val OWN_SWITCH_MS = 1000L
        const val INLINE_HEIGHT_DP = 36
        const val INLINE_MIN_WIDTH_DP = 100
        const val INLINE_MAX_WIDTH_DP = 200
        const val IME_NAVIGATION_FRAME =
            "android.inputmethodservice.navigationbar.NavigationBarFrame"

        private var lastMemoryLogMs = Long.MIN_VALUE
        private val exitLogged = java.util.concurrent.atomic.AtomicBoolean(false)

        @Synchronized
        fun claimMemoryLog(nowMs: Long): Boolean {
            if (!memoryLogDue(lastMemoryLogMs, nowMs)) return false
            lastMemoryLogMs = nowMs
            return true
        }

        fun claimExitLog(): Boolean = exitLogged.compareAndSet(false, true)
    }
}
