package com.fskeyboard.ime.settings

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.fskeyboard.ime.R
import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidateBarView
import com.fskeyboard.ime.candidate.CandidateUiState
import com.fskeyboard.ime.keyboard.ComputerKey
import com.fskeyboard.ime.keyboard.ComputerKeyMap
import com.fskeyboard.ime.keyboard.KeyboardHeight
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.KeyboardView
import com.fskeyboard.ime.keyboard.SwipeDirection
import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.ThemeSpec
import com.fskeyboard.ime.ui.AppearanceImageCache
import com.fskeyboard.ime.ui.AppearanceOverrides
import com.fskeyboard.ime.ui.AppearancePipeline
import com.fskeyboard.ime.ui.CandidateChrome
import com.fskeyboard.ime.ui.CopyResult
import com.fskeyboard.ime.ui.KeyAnimation
import com.fskeyboard.ime.ui.KeyboardTheme
import com.fskeyboard.ime.ui.appearanceDir
import com.fskeyboard.ime.ui.appearanceSwatches
import com.fskeyboard.ime.ui.colorsMatch
import com.fskeyboard.ime.ui.copyAppearanceStream
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.editorResolved
import com.fskeyboard.ime.ui.haloColor
import com.fskeyboard.ime.ui.isNightMode
import com.fskeyboard.ime.ui.loadThemeSpec
import com.fskeyboard.ime.ui.parseHexColor
import com.fskeyboard.ime.ui.resolveKeyboard
import com.fskeyboard.ime.latency.KeyLatency
import com.fskeyboard.ime.rerank.RerankPreferences
import com.fskeyboard.ime.rerank.onnx.OnnxModelStore
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class ImeSettingsActivity : Activity() {
    private lateinit var keyboardPreferences: KeyboardPreferences

    // Navigation
    private var currentPage = SettingsPage.ROOT
    internal val backGate: SettingsBackGate by lazy(LazyThreadSafetyMode.NONE) {
        SettingsBackGate.of(this) { goBack() }
    }
    private lateinit var menuView: View
    private lateinit var pageKeyboard: View
    private lateinit var pageAppearance: View
    private lateinit var pageInput: View
    private lateinit var pageSystem: View
    private lateinit var pageGestures: View

    // Keyboard page
    private lateinit var heightSeek: SeekBar
    private lateinit var heightValue: TextView
    private lateinit var landscapeSeek: SeekBar
    private lateinit var landscapeValue: TextView
    private lateinit var strengthSeek: SeekBar
    private lateinit var strengthValue: TextView
    private lateinit var previewKeyboard: KeyboardView
    private lateinit var previewBar: CandidateBarView
    private lateinit var editorKeyboard: KeyboardView

    // Appearance page: the theme editor builds its own views inside the page.
    private var themeEditor: ThemeEditorPage? = null

    /** Where the editor was before the phone was turned. Only set while the screen is being built. */
    private var editorState: String? = null

    // System page
    private lateinit var latencyValue: TextView
    private var lexiconWorkLiveData: androidx.lifecycle.LiveData<List<androidx.work.WorkInfo>>? = null
    private var lexiconWorkObserver: androidx.lifecycle.Observer<List<androidx.work.WorkInfo>>? = null

    // Computer key editor
    private var editorMap = ComputerKeyMap.DEFAULT
    private var editorLetter: Char? = null
    private lateinit var letterLabel: TextView
    private lateinit var padCenter: TextView
    private val padButtons = linkedMapOf<SwipeDirection, Button>()
    private val padDirections: List<SwipeDirection?> = listOf(
        SwipeDirection.UP_LEFT,
        SwipeDirection.UP,
        SwipeDirection.UP_RIGHT,
        SwipeDirection.LEFT,
        null,
        SwipeDirection.RIGHT,
        SwipeDirection.DOWN_LEFT,
        SwipeDirection.DOWN,
        SwipeDirection.DOWN_RIGHT,
    )

    private val previewCandidates = CandidateUiState(
        candidates = listOf(
            Candidate("你", engineIndex = 0),
            Candidate("妳", engineIndex = 1),
            Candidate("泥", engineIndex = 2),
        ),
    )

    private var settingsRoot: View? = null

    /** The four records on the input page. */
    private var logRows: List<SettingsLogRow> = emptyList()
    private val onLayout = ViewTreeObserver.OnGlobalLayoutListener { applySafeArea() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.fskeyboard.ime.CrashLog.install(this)
        setContentView(R.layout.activity_ime_settings)
        val root = findViewById<View>(R.id.settings_root)
        settingsRoot = root
        root.setOnApplyWindowInsetsListener { _, insets ->
            applySafeArea()
            insets
        }
        root.viewTreeObserver.addOnGlobalLayoutListener(onLayout)
        root.requestApplyInsets()

        keyboardPreferences = KeyboardPreferences(this)

        menuView = findViewById(R.id.settings_menu)
        pageKeyboard = findViewById(R.id.page_keyboard)
        pageAppearance = findViewById(R.id.page_appearance)
        pageInput = findViewById(R.id.page_input)
        pageSystem = findViewById(R.id.page_system)
        pageGestures = findViewById(R.id.page_gestures)

        initMenu()
        bindBackButtons()
        initKeyboardPage()
        initAppearancePage()
        initInputPage()
        initSystemPage()
        initGesturesPage()

        // What the switches and sliders show comes from the preferences, never from a saved screen.
        // A saved one can be older, and putting it back would write the old value over the new one.
        dropSavedControls(root)
        val saved = savedInstanceState?.getString(STATE_PAGE)?.let { name -> SettingsPage.values().firstOrNull { it.name == name } }
        if (saved != null) {
            editorState = savedInstanceState?.getString(STATE_EDITOR)
            showPage(saved, entering = false)
            editorState = null
        } else {
            showPage(if (openedFromStylusSettings()) SettingsPage.GESTURES else SettingsPage.ROOT)
        }
    }

    /** The screen was already open. Only the stylus help asks for a page, so anything else stays where it is. */
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (openedFromStylusSettings()) showPage(SettingsPage.GESTURES)
    }

    /** A turn of the phone builds the screen again. It comes back to the same page and the same place. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PAGE, currentPage.name)
        if (currentPage == SettingsPage.APPEARANCE) outState.putString(STATE_EDITOR, themeEditor?.saveState())
    }

    /** The undo steps of the theme editor outlive a turn of the phone too. */
    @Deprecated("Deprecated in Java")
    override fun onRetainNonConfigurationInstance(): Any? =
        if (currentPage == SettingsPage.APPEARANCE) themeEditor?.keepSteps() else null

    private fun dropSavedControls(view: View) {
        if (view is CompoundButton || view is SeekBar) view.isSaveEnabled = false
        if (view is ViewGroup) for (i in 0 until view.childCount) dropSavedControls(view.getChildAt(i))
    }

    // ---------------------------------------------------------------
    // Navigation
    // ---------------------------------------------------------------

    private fun initMenu() {
        menuView.findViewById<View>(R.id.menu_appearance).setOnClickListener { showPage(SettingsPage.APPEARANCE) }
        menuView.findViewById<View>(R.id.menu_keyboard).setOnClickListener { showPage(SettingsPage.KEYBOARD) }
        menuView.findViewById<View>(R.id.menu_input).setOnClickListener { showPage(SettingsPage.INPUT) }
        menuView.findViewById<View>(R.id.menu_system).setOnClickListener { showPage(SettingsPage.SYSTEM) }
    }

    /**
     * [entering] is true when the page is opened from the one above it: it starts at the top. Going
     * back to a page, or turning the phone, leaves it where it was.
     */
    private fun showPage(page: SettingsPage, entering: Boolean = true) {
        val leavingAppearance = currentPage == SettingsPage.APPEARANCE && page != SettingsPage.APPEARANCE
        currentPage = page
        backGate.update(page.parent != null)
        menuView.visibility = if (page == SettingsPage.ROOT) View.VISIBLE else View.GONE
        pageKeyboard.visibility = if (page == SettingsPage.KEYBOARD) View.VISIBLE else View.GONE
        pageAppearance.visibility = if (page == SettingsPage.APPEARANCE) View.VISIBLE else View.GONE
        pageInput.visibility = if (page == SettingsPage.INPUT) View.VISIBLE else View.GONE
        pageSystem.visibility = if (page == SettingsPage.SYSTEM) View.VISIBLE else View.GONE
        pageGestures.visibility = if (page == SettingsPage.GESTURES) View.VISIBLE else View.GONE
        if (entering) startAtTop(viewOf(page))
        if (leavingAppearance) themeEditor?.onHidden()
        if (page == SettingsPage.APPEARANCE) {
            @Suppress("DEPRECATION")
            themeEditor?.onShown(editorState, if (entering) null else lastNonConfigurationInstance)
        }
        if (page == SettingsPage.KEYBOARD) {
            showStoredKeyboardSettings()
            refreshKeyboardPreview()
        }
        if (page == SettingsPage.INPUT) showStoredInputSettings()
        if (page == SettingsPage.SYSTEM) showLatency()
        if (page == SettingsPage.GESTURES) playGestureDemos()
    }

    private fun viewOf(page: SettingsPage): View = when (page) {
        SettingsPage.ROOT -> menuView
        SettingsPage.KEYBOARD -> pageKeyboard
        SettingsPage.APPEARANCE -> pageAppearance
        SettingsPage.INPUT -> pageInput
        SettingsPage.SYSTEM -> pageSystem
        SettingsPage.GESTURES -> pageGestures
    }

    /** At once, with no scrolling to watch. Again after the layout, which can put an old place back. */
    private fun startAtTop(page: View) {
        if (page !is ScrollView) return
        page.scrollTo(0, 0)
        page.post { page.scrollTo(0, 0) }
    }

    /**
     * One step back, the same for the button on the page and for the system. What is open inside the
     * page closes first, then the page goes to the one above it. False on the main menu.
     */
    private fun goBack(): Boolean {
        if (currentPage == SettingsPage.APPEARANCE && themeEditor?.onBack() == true) return true
        val up = currentPage.parent ?: return false
        showPage(up, entering = false)
        return true
    }

    private fun bindBackButtons() {
        for (page in listOf(pageKeyboard, pageAppearance, pageInput, pageGestures, pageSystem)) {
            page.findViewById<Button>(R.id.page_back).setOnClickListener { goBack() }
        }
    }

    /** Android 15 and earlier. Later versions call [backGate] instead. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!goBack()) super.onBackPressed()
    }

    // ---------------------------------------------------------------
    // Keyboard page
    // ---------------------------------------------------------------

    private fun initKeyboardPage() {
        val fullWidth = pageKeyboard.findViewById<Switch>(R.id.full_width_switch)
        fullWidth.isChecked = keyboardPreferences.fullWidthSymbols()
        fullWidth.setOnCheckedChangeListener { _, checked ->
            keyboardPreferences.setFullWidthSymbols(checked)
        }
        val zhuyinComputer = pageKeyboard.findViewById<Switch>(R.id.zhuyin_computer_layout_switch)
        zhuyinComputer.isChecked = keyboardPreferences.zhuyinComputerLayout()
        zhuyinComputer.setOnCheckedChangeListener { _, checked ->
            keyboardPreferences.setZhuyinComputerLayout(checked)
            previewKeyboard.zhuyinComputerLayout = checked
        }
        val latinTopNumber = pageKeyboard.findViewById<Switch>(R.id.latin_top_number_row_switch)
        latinTopNumber.isChecked = keyboardPreferences.latinTopNumberRow()
        latinTopNumber.setOnCheckedChangeListener { _, checked ->
            keyboardPreferences.setLatinTopNumberRow(checked)
            previewKeyboard.latinTopNumberRow = checked
            if (::editorKeyboard.isInitialized) editorKeyboard.latinTopNumberRow = checked
        }
        val computerEditor = pageKeyboard.findViewById<View>(R.id.computer_key_editor)
        val computerKeys = pageKeyboard.findViewById<Switch>(R.id.latin_computer_keys_switch)
        computerKeys.isChecked = keyboardPreferences.computerKeys()
        computerEditor.visibility = if (computerKeys.isChecked) View.VISIBLE else View.GONE
        computerKeys.setOnCheckedChangeListener { _, checked ->
            keyboardPreferences.setComputerKeys(checked)
            previewKeyboard.computerKeys = checked
            computerEditor.visibility = if (checked) View.VISIBLE else View.GONE
        }
        val vibration = pageKeyboard.findViewById<Switch>(R.id.vibration_switch)
        vibration.isChecked = keyboardPreferences.vibrationEnabled()
        vibration.setOnCheckedChangeListener { _, checked ->
            keyboardPreferences.setVibrationEnabled(checked)
            previewKeyboard.vibrationEnabled = checked
        }

        heightValue = pageKeyboard.findViewById(R.id.keyboard_height_value)
        heightSeek = pageKeyboard.findViewById(R.id.keyboard_height)
        heightSeek.min = KeyboardHeight.MIN_ROW_DP
        heightSeek.max = KeyboardHeight.MAX_ROW_DP
        val saved = keyboardPreferences.rowHeightDp()
        installPreview(saved)
        installComputerEditor(saved)
        heightSeek.progress = saved
        showHeight(saved)
        heightSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                previewKeyboard.rowHeightDp = progress
                if (::editorKeyboard.isInitialized) editorKeyboard.rowHeightDp = progress
                showHeight(progress)
                if (fromUser) keyboardPreferences.setRowHeightDp(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                keyboardPreferences.setRowHeightDp(seekBar.progress, flush = true)
                showHeight(seekBar.progress)
            }
        })
        landscapeValue = pageKeyboard.findViewById(R.id.keyboard_landscape_height_value)
        landscapeSeek = pageKeyboard.findViewById(R.id.keyboard_landscape_height)
        landscapeSeek.min = KeyboardHeight.MIN_LANDSCAPE_ROW_DP
        landscapeSeek.max = KeyboardHeight.MAX_LANDSCAPE_ROW_DP
        val savedLandscape = keyboardPreferences.landscapeRowHeightDp()
        previewKeyboard.landscapeRowDp = savedLandscape
        landscapeSeek.progress = savedLandscape
        showLandscapeHeight(savedLandscape)
        landscapeSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                previewKeyboard.landscapeRowDp = progress
                showLandscapeHeight(progress)
                if (fromUser) keyboardPreferences.setLandscapeRowHeightDp(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                keyboardPreferences.setLandscapeRowHeightDp(seekBar.progress, flush = true)
                showLandscapeHeight(seekBar.progress)
            }
        })
        strengthValue = pageKeyboard.findViewById(R.id.vibration_strength_value)
        strengthSeek = pageKeyboard.findViewById(R.id.vibration_strength)
        strengthSeek.min = 0
        strengthSeek.max = KeyboardPreferences.VIBRATION_SCALE_MAX
        val savedStrength = keyboardPreferences.vibrationScale()
        strengthSeek.progress = savedStrength
        showStrength(savedStrength)
        var sampled = savedStrength
        strengthSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                previewKeyboard.vibrationScale = progress / 100f
                showStrength(progress)
                if (!fromUser) return
                keyboardPreferences.setVibrationScale(progress)
                if (kotlin.math.abs(progress - sampled) < 8) return
                sampled = progress
                previewKeyboard.playVibrationSample()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                keyboardPreferences.setVibrationScale(seekBar.progress, flush = true)
                previewKeyboard.vibrationScale = seekBar.progress / 100f
                showStrength(seekBar.progress)
                sampled = seekBar.progress
                previewKeyboard.playVibrationSample()
            }
        })
    }

    /** The theme editor changes the height and the vibration too, so this page shows what is stored now. */
    private fun showStoredKeyboardSettings() {
        heightSeek.progress = keyboardPreferences.rowHeightDp()
        landscapeSeek.progress = keyboardPreferences.landscapeRowHeightDp()
        strengthSeek.progress = keyboardPreferences.vibrationScale()
        pageKeyboard.findViewById<Switch>(R.id.vibration_switch).isChecked = keyboardPreferences.vibrationEnabled()
    }

    /** The key preview switch is in the theme editor too. */
    private fun showStoredInputSettings() {
        pageInput.findViewById<Switch>(R.id.key_preview_switch).isChecked = keyboardPreferences.keyPreviewEnabled()
        refreshLogCounts()
    }

    private fun showStrength(percent: Int) {
        strengthValue.text = getString(R.string.vibration_strength_value, percent)
    }

    private fun showLandscapeHeight(rowDp: Int) {
        landscapeValue.text = getString(
            R.string.keyboard_landscape_height_value,
            KeyboardHeight.landscapePercent(rowDp),
        )
    }

    private fun showHeight(rowDp: Int) {
        heightValue.text = getString(
            R.string.keyboard_height_value,
            KeyboardHeight.percentOfDefault(rowDp),
        )
    }

    private fun installPreview(rowDp: Int) {
        val host = pageKeyboard.findViewById<LinearLayout>(R.id.keyboard_height_preview)
        val stack = ScrollThroughLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        val bar = CandidateBarView(this)
        previewBar = bar
        val keyboard = KeyboardView(this).apply {
            rowHeightDp = rowDp
            landscapeRowDp = keyboardPreferences.landscapeRowHeightDp()
            latinTopNumberRow = keyboardPreferences.latinTopNumberRow()
            zhuyinComputerLayout = keyboardPreferences.zhuyinComputerLayout()
            split = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            computerKeys = keyboardPreferences.computerKeys()
            fullWidthSymbols = keyboardPreferences.fullWidthSymbols()
            vibrationEnabled = keyboardPreferences.vibrationEnabled()
            vibrationScale = keyboardPreferences.vibrationScale() / 100f
            keyPreviewEnabled = keyboardPreferences.keyPreviewEnabled()
            theme = keyboardPreferences.keyboardTheme()
        }
        val width = LinearLayout.LayoutParams.MATCH_PARENT
        val height = LinearLayout.LayoutParams.WRAP_CONTENT
        // Landscape zhuyin puts the candidates in the middle, so the bar above is not drawn.
        if (!keyboard.split) stack.addView(bar, LinearLayout.LayoutParams(width, height))
        stack.addView(keyboard, LinearLayout.LayoutParams(width, height))
        host.addView(stack, LinearLayout.LayoutParams(width, height))
        previewKeyboard = keyboard
    }

    private fun installComputerEditor(rowDp: Int) {
        val host = pageKeyboard.findViewById<LinearLayout>(R.id.computer_key_keyboard)
        editorMap = keyboardPreferences.computerKeyMap()
        letterLabel = pageKeyboard.findViewById(R.id.computer_key_letter)
        val keyboard = KeyboardView(this).apply {
            rowHeightDp = rowDp
            latinTopNumberRow = keyboardPreferences.latinTopNumberRow()
            vibrationEnabled = false
            keyPreviewEnabled = false
            computerMap = editorMap
            computerKeys = true
            setMode(KeyboardMode.LATIN)
        }
        keyboard.onLetterPick = { letter ->
            editorLetter = letter
            keyboard.markedLetter = letter
            refreshComputerPad()
        }
        val through = ScrollThroughLayout(this)
        val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        through.addView(keyboard, params)
        host.addView(through, LinearLayout.LayoutParams(params))
        editorKeyboard = keyboard
        pageKeyboard.findViewById<Button>(R.id.computer_key_reset).setOnClickListener {
            AlertDialog.Builder(this)
                .setMessage(R.string.computer_key_reset_ask)
                .setPositiveButton(R.string.computer_key_reset) { _, _ -> updateComputerMap(ComputerKeyMap.DEFAULT) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        buildComputerPad()
    }

    private fun buildComputerPad() {
        val pad = pageKeyboard.findViewById<GridLayout>(R.id.computer_key_pad)
        pad.removeAllViews()
        padButtons.clear()
        padDirections.forEachIndexed { index, direction ->
            val row = index / 3
            val column = index % 3
            val view = if (direction == null) {
                TextView(this).apply {
                    gravity = Gravity.CENTER
                    textSize = 22f
                    minHeight = dp(64)
                    padCenter = this
                }
            } else {
                val swipe = direction
                Button(this).apply {
                    gravity = Gravity.CENTER
                    textSize = 13f
                    minHeight = dp(64)
                    minimumWidth = 0
                    minWidth = 0
                    setAllCaps(false)
                    transformationMethod = null
                    setOnClickListener { chooseComputerKey(swipe) }
                    padButtons[swipe] = this
                }
            }
            val params = GridLayout.LayoutParams(
                GridLayout.spec(row, 1),
                GridLayout.spec(column, 1, 1f),
            )
            params.width = 0
            params.height = GridLayout.LayoutParams.WRAP_CONTENT
            params.setMargins(dp(3), dp(3), dp(3), dp(3))
            pad.addView(view, params)
        }
        refreshComputerPad()
    }

    private fun keyFace(token: Char): String = when (token) {
        ComputerKeyMap.DELETE -> "⌫"
        else -> token.uppercaseChar().toString()
    }

    private fun refreshComputerPad() {
        val letter = editorLetter
        padCenter.text = letter?.let { keyFace(it) } ?: "·"
        letterLabel.text = if (letter == null) {
            getString(R.string.computer_key_pick_letter)
        } else {
            getString(R.string.computer_key_letter, keyFace(letter))
        }
        val swipes = letter?.let { editorMap.swipes(it) }.orEmpty()
        for ((direction, button) in padButtons) {
            val label = swipes[direction]?.label ?: "—"
            button.text = "${direction.arrow}\n$label"
        }
    }

    private fun chooseComputerKey(direction: SwipeDirection) {
        val letter = editorLetter
        if (letter == null) {
            Toast.makeText(this, R.string.computer_key_pick_letter, Toast.LENGTH_SHORT).show()
            return
        }
        val keys = ComputerKey.values()
        val items = ArrayList<String>(keys.size + 1)
        items += getString(R.string.computer_key_clear)
        for (key in keys) {
            val owner = editorMap.owner(key)
            val mine = owner != null && owner.letter == letter
            items += if (owner == null || mine) {
                key.label
            } else {
                getString(
                    R.string.computer_key_used,
                    key.label,
                    keyFace(owner.letter),
                    owner.direction.arrow,
                )
            }
        }
        AlertDialog.Builder(this)
            .setTitle(
                getString(
                    R.string.computer_key_assign_title,
                    keyFace(letter),
                    direction.arrow,
                ),
            )
            .setItems(items.toTypedArray()) { _, which ->
                if (which == 0) {
                    updateComputerMap(editorMap.clear(letter, direction))
                    return@setItems
                }
                val key = keys[which - 1]
                val owner = editorMap.owner(key)
                val mine = owner != null && owner.letter == letter
                if (owner != null && !mine) {
                    Toast.makeText(
                        this,
                        getString(
                            R.string.computer_key_taken,
                            key.label,
                            keyFace(owner.letter),
                            owner.direction.arrow,
                        ),
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@setItems
                }
                val next = editorMap.assign(letter, direction, key) ?: return@setItems
                updateComputerMap(next)
            }
            .show()
    }

    private fun updateComputerMap(map: ComputerKeyMap) {
        editorMap = map
        keyboardPreferences.setComputerKeyMap(map)
        editorKeyboard.computerMap = map
        refreshComputerPad()
    }

    // ---------------------------------------------------------------
    // Appearance page
    // ---------------------------------------------------------------

    private fun initAppearancePage() {
        val host = pageAppearance.findViewById<android.widget.FrameLayout>(R.id.theme_editor_host)
        val undo = pageAppearance.findViewById<View>(R.id.theme_undo)
        val editor = ThemeEditorPage(this, keyboardPreferences, host, undo, REQUEST_BACKGROUND)
        themeEditor = editor
        pageAppearance.findViewById<View>(R.id.theme_reset).setOnClickListener { editor.confirmReset() }
        refreshKeyboardPreview()
    }

    /**
     * The height preview and the computer-key editor on the keyboard page. They show the keys and
     * chips of the stored theme on a plain background, so the picture is only drawn in the editor.
     */
    private fun refreshKeyboardPreview() {
        if (!::previewKeyboard.isInitialized || !::previewBar.isInitialized) return
        val spec = loadThemeSpec(this)
        val night = isNightMode()
        val paper = ThemeSpec.of(KeyboardTheme.paper())
        val plain = spec.copy(
            light = spec.light.copy(background = paper.light.background, candidateBar = paper.light.candidateBar),
            dark = spec.dark.copy(background = paper.dark.background, candidateBar = paper.dark.candidateBar),
            shape = spec.shape.copy(
                backgroundKind = BackgroundKind.SOLID,
                windowAlphaPercent = 100,
                keyThroughPercent = 0,
                candidateThroughPercent = 0,
                candidateBarOwn = false,
            ),
        )
        val resolved = plain.resolved(night, null)
        previewKeyboard.applyAppearance(resolved, night)
        previewBar.render(previewCandidates, plain.candidateChrome(night))
        if (::editorKeyboard.isInitialized) editorKeyboard.applyAppearance(resolved, night)
    }

    // ---------------------------------------------------------------
    // Input behavior page
    // ---------------------------------------------------------------

    private fun initInputPage() {
        val keyPreview = pageInput.findViewById<Switch>(R.id.key_preview_switch)
        keyPreview.isChecked = keyboardPreferences.keyPreviewEnabled()
        keyPreview.setOnCheckedChangeListener { _, checked ->
            keyboardPreferences.setKeyPreviewEnabled(checked)
            previewKeyboard.keyPreviewEnabled = checked
        }
        val unusedHabit = pageInput.findViewById<Switch>(R.id.unused_habit_switch)
        unusedHabit.isChecked = keyboardPreferences.forgetUnusedPredictions()
        unusedHabit.setOnCheckedChangeListener { _, checked ->
            keyboardPreferences.setForgetUnusedPredictions(checked)
        }
        val preferences = RerankPreferences(this)
        val toggle = pageInput.findViewById<Switch>(R.id.rerank_switch)
        toggle.isChecked = preferences.isEnabled()
        toggle.setOnCheckedChangeListener { _, checked ->
            preferences.setEnabled(checked)
        }
        val model = pageInput.findViewById<TextView>(R.id.rerank_model)
        model.text = if (OnnxModelStore(this).hasModel()) {
            getString(R.string.rerank_model_ready)
        } else {
            getString(R.string.rerank_model_missing)
        }
        val correctionSwitch = pageInput.findViewById<Switch>(R.id.zhuyin_correction_switch)
        correctionSwitch.isChecked = keyboardPreferences.zhuyinCorrectionEnabled()
        correctionSwitch.setOnCheckedChangeListener { _, checked ->
            keyboardPreferences.setZhuyinCorrectionEnabled(checked)
        }
        val senseSwitch = pageInput.findViewById<Switch>(R.id.zhuyin_sense_switch)
        senseSwitch.isChecked = keyboardPreferences.senseByContextEnabled()
        senseSwitch.setOnCheckedChangeListener { _, checked ->
            keyboardPreferences.setSenseByContextEnabled(checked)
        }
        bindSwitch(R.id.touch_log_switch, keyboardPreferences.touchLogEnabled(), keyboardPreferences::setTouchLogEnabled)
        bindSwitch(R.id.selection_log_switch, keyboardPreferences.selectionLogEnabled(), keyboardPreferences::setSelectionLogEnabled)
        bindSwitch(R.id.delete_log_switch, keyboardPreferences.deleteLogEnabled(), keyboardPreferences::setDeleteLogEnabled)
        bindSwitch(R.id.gesture_log_switch, keyboardPreferences.gestureLogEnabled(), keyboardPreferences::setGestureLogEnabled)
        logRows = listOf(
            SettingsLogRow(
                File(filesDir, com.fskeyboard.ime.keyboard.TouchLog.FILE_NAME),
                { file -> com.fskeyboard.ime.keyboard.TouchLog.count(file) },
                R.string.touch_log_count,
                pageInput.findViewById(R.id.touch_log_count),
                pageInput.findViewById(R.id.touch_log_clear),
                null,
                keyboardPreferences::noteTouchLogCleared,
            ),
            SettingsLogRow(
                File(filesDir, com.fskeyboard.ime.keyboard.SelectionLog.FILE_NAME),
                { file -> com.fskeyboard.ime.keyboard.SelectionLog.count(file) },
                R.string.selection_log_count,
                pageInput.findViewById(R.id.selection_log_count),
                pageInput.findViewById(R.id.selection_log_clear),
                pageInput.findViewById(R.id.selection_log_export),
                keyboardPreferences::noteSelectionLogCleared,
            ),
            SettingsLogRow(
                File(filesDir, com.fskeyboard.ime.keyboard.DeleteLog.FILE_NAME),
                { file -> com.fskeyboard.ime.keyboard.DeleteLog.count(file) },
                R.string.delete_log_count,
                pageInput.findViewById(R.id.delete_log_count),
                pageInput.findViewById(R.id.delete_log_clear),
                pageInput.findViewById(R.id.delete_log_export),
                keyboardPreferences::noteDeleteLogCleared,
            ),
            SettingsLogRow(
                File(filesDir, com.fskeyboard.ime.handwriting.GestureLog.FILE_NAME),
                { file -> com.fskeyboard.ime.handwriting.GestureLog.count(file) },
                R.string.gesture_log_count,
                pageInput.findViewById(R.id.gesture_log_count),
                pageInput.findViewById(R.id.gesture_log_clear),
                pageInput.findViewById(R.id.gesture_log_export),
                keyboardPreferences::noteGestureLogCleared,
            ),
        )
        for (row in logRows) row.clear.setOnClickListener { askToClear(row) }
        bindExport(R.id.selection_log_export, "selection-log.txt", REQUEST_EXPORT_SELECTION)
        bindExport(R.id.delete_log_export, "delete-log.txt", REQUEST_EXPORT_DELETE)
        bindExport(R.id.gesture_log_export, "gesture-log.txt", REQUEST_EXPORT_GESTURE)
        val otpSwitch = pageInput.findViewById<Switch>(R.id.otp_switch)
        otpSwitch.isChecked = keyboardPreferences.otpDetectionEnabled()
        otpSwitch.setOnCheckedChangeListener { _, checked ->
            keyboardPreferences.setOtpDetectionEnabled(checked)
        }
        initHandwritingSettings()
        pageInput.findViewById<TextView>(R.id.handwriting_gestures_summary).text =
            GestureCatalog.summary()
        pageInput.findViewById<View>(R.id.handwriting_gestures_row).setOnClickListener {
            showPage(SettingsPage.GESTURES)
        }
    }

    private fun bindSwitch(id: Int, checked: Boolean, save: (Boolean) -> Unit) {
        val switch = pageInput.findViewById<Switch>(id)
        switch.isChecked = checked
        switch.setOnCheckedChangeListener { _, on -> save(on) }
    }

    private fun bindExport(id: Int, fileName: String, request: Int) {
        pageInput.findViewById<Button>(id).setOnClickListener {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, fileName)
            @Suppress("DEPRECATION")
            startActivityForResult(intent, request)
        }
    }

    /** A record that took weeks to collect must not go with one stray tap. */
    private fun askToClear(row: SettingsLogRow) {
        AlertDialog.Builder(this)
            .setTitle(row.clear.text)
            .setMessage(R.string.log_clear_ask)
            .setPositiveButton(R.string.log_clear_ok) { _, _ ->
                row.file.delete()
                row.onCleared()
                row.show(0)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * Typing goes on while this screen is in the background, so the counts are read again each time
     * the page shows. The files are read on another thread: the touch log alone can be 20,000 lines.
     */
    private fun refreshLogCounts() {
        val rows = logRows
        Thread({
            val counts = rows.map { it.count(it.file) }
            runOnUiThread {
                if (!isDestroyed) rows.forEachIndexed { i, row -> row.show(counts[i]) }
            }
        }, "fskeyboard-log-counts").start()
    }

    private fun initHandwritingSettings() {
        val enabled = pageInput.findViewById<Switch>(R.id.handwriting_switch)
        enabled.isChecked = keyboardPreferences.handwritingEnabled()
        enabled.setOnCheckedChangeListener { _, checked ->
            keyboardPreferences.setHandwritingEnabled(checked)
            Thread { com.fskeyboard.ime.switching.HandwritingSubtype.sync(applicationContext, checked) }.start()
        }
        val pen = pageInput.findViewById<Switch>(R.id.pen_writing_switch)
        pen.isChecked = keyboardPreferences.penWritingEnabled()
        pen.setOnCheckedChangeListener { _, checked -> keyboardPreferences.setPenWritingEnabled(checked) }
        val debug = pageInput.findViewById<Switch>(R.id.handwriting_debug_switch)
        debug.isChecked = keyboardPreferences.handwritingDebugEnabled()
        debug.setOnCheckedChangeListener { _, checked -> keyboardPreferences.setHandwritingDebugEnabled(checked) }
        bindInkModel(
            com.fskeyboard.ime.ink.InkLanguage.CHINESE,
            R.string.handwriting_zh_title,
            R.id.handwriting_zh_status,
            R.id.handwriting_zh_download,
            R.id.handwriting_zh_delete,
        )
        bindInkModel(
            com.fskeyboard.ime.ink.InkLanguage.ENGLISH,
            R.string.handwriting_en_title,
            R.id.handwriting_en_status,
            R.id.handwriting_en_download,
            R.id.handwriting_en_delete,
        )
    }

    private fun bindInkModel(
        language: com.fskeyboard.ime.ink.InkLanguage,
        title: Int,
        statusId: Int,
        downloadId: Int,
        deleteId: Int,
    ) {
        val status = pageInput.findViewById<TextView>(statusId)
        val download = pageInput.findViewById<Button>(downloadId)
        val delete = pageInput.findViewById<Button>(deleteId)
        fun show(state: Int) {
            status.text = getString(title) + "：" + getString(state)
        }
        fun refresh() {
            com.fskeyboard.ime.ink.InkModels.isDownloaded(language) { have ->
                show(if (have) R.string.handwriting_downloaded else R.string.handwriting_missing)
                download.isEnabled = !have
                delete.isEnabled = have
            }
        }
        download.setOnClickListener {
            show(R.string.handwriting_busy)
            download.isEnabled = false
            com.fskeyboard.ime.ink.InkModels.download(language) { result ->
                if (result.isSuccess && language == com.fskeyboard.ime.ink.InkLanguage.ENGLISH) {
                    keyboardPreferences.setHandwritingEnglishEnabled(true)
                }
                if (result.isFailure) show(R.string.handwriting_failed) else refresh()
                if (result.isFailure) download.isEnabled = true
            }
        }
        delete.setOnClickListener {
            show(R.string.handwriting_busy)
            delete.isEnabled = false
            com.fskeyboard.ime.ink.InkModels.delete(language) { result ->
                if (result.isSuccess && language == com.fskeyboard.ime.ink.InkLanguage.ENGLISH) {
                    keyboardPreferences.setHandwritingEnglishEnabled(false)
                }
                refresh()
            }
        }
        refresh()
    }

    // ---------------------------------------------------------------
    // Gestures help page
    // ---------------------------------------------------------------

    /** The system stylus settings opens the manifest alias, not the launcher entry. */
    private fun openedFromStylusSettings(): Boolean =
        intent?.component?.className?.endsWith(STYLUS_SETTINGS_ALIAS) == true

    private fun initGesturesPage() {
        val listed = GestureCatalog.listed()
        val intro = pageGestures.findViewById<TextView>(R.id.gestures_intro)
        val introText = GestureCatalog.introFor(listed.size)
        if (introText == null) {
            intro.visibility = View.GONE
        } else {
            intro.visibility = View.VISIBLE
            intro.setText(introText)
        }
        val columns = GestureColumns.count(
            resources.configuration.fontScale,
            resources.configuration.screenWidthDp,
        )
        val grid = pageGestures.findViewById<GridLayout>(R.id.gestures_grid)
        grid.removeAllViews()
        grid.columnCount = columns
        val inflater = layoutInflater
        listed.forEachIndexed { index, entry ->
            val card = inflater.inflate(R.layout.gesture_card, grid, false)
            card.findViewById<TextView>(R.id.gesture_name).setText(entry.name)
            card.findViewById<TextView>(R.id.gesture_desc).setText(entry.description)
            val demo = GestureDemoView(this)
            demo.bind(entry.demo, getString(entry.description))
            card.findViewById<android.widget.FrameLayout>(R.id.gesture_demo_host).addView(demo)
            // Cards in one row fill the row height, so the two stay level; the height itself is wrap_content.
            val params = GridLayout.LayoutParams(
                GridLayout.spec(index / columns, 1, GridLayout.FILL),
                GridLayout.spec(index % columns, 1, GridLayout.FILL, 1f),
            )
            params.width = 0
            params.height = GridLayout.LayoutParams.WRAP_CONTENT
            params.setMargins(dp(4), dp(4), dp(4), dp(4))
            grid.addView(card, params)
        }
    }

    private fun playGestureDemos() {
        val grid = pageGestures.findViewById<GridLayout>(R.id.gestures_grid)
        for (i in 0 until grid.childCount) {
            val host = grid.getChildAt(i).findViewById<android.widget.FrameLayout>(R.id.gesture_demo_host)
            (host.getChildAt(0) as? GestureDemoView)?.play()
        }
    }

    // ---------------------------------------------------------------
    // System page
    // ---------------------------------------------------------------

    private fun initSystemPage() {
        latencyValue = pageSystem.findViewById(R.id.key_latency_value)
        pageSystem.findViewById<Button>(R.id.key_latency_reset).setOnClickListener {
            KeyLatency.stats.clear()
            showLatency()
        }

        // 注音詞庫. Downloaded in the background via WorkManager so it survives
        // screen-off and leaving this page. We observe the unique work's LiveData.
        val lexiconStatus = pageSystem.findViewById<TextView>(R.id.lexicon_status)
        val lexiconButton = pageSystem.findViewById<Button>(R.id.lexicon_download)
        fun refreshLexiconUi() {
            try {
                if (com.fskeyboard.ime.lexicon.LexiconDownload.missing(this)) {
                    if (com.fskeyboard.ime.lexicon.LexiconDownload.isRunning(this)) {
                        lexiconStatus.text = getString(R.string.lexicon_downloading_plain)
                        lexiconButton.visibility = View.GONE
                    } else {
                        lexiconStatus.text = getString(R.string.lexicon_missing)
                        lexiconButton.visibility = View.VISIBLE
                        lexiconButton.isEnabled = true
                    }
                } else {
                    lexiconStatus.text = getString(R.string.lexicon_installed)
                    lexiconButton.visibility = View.GONE
                }
            } catch (_: Throwable) {
                lexiconStatus.text = getString(R.string.lexicon_failed)
                lexiconButton.visibility = View.VISIBLE
                lexiconButton.isEnabled = true
            }
        }
        lexiconButton.setOnClickListener {
            lexiconButton.isEnabled = false
            try {
                com.fskeyboard.ime.lexicon.LexiconDownload.download(this)
                lexiconStatus.text = getString(R.string.lexicon_downloading_plain)
            } catch (_: Throwable) {
                lexiconButton.isEnabled = true
                lexiconStatus.text = getString(R.string.lexicon_failed)
            }
        }
        refreshLexiconUi()
        // Observe the unique work: update the status text from progress/state.
        // android.app.Activity is not a LifecycleOwner, so use observeForever
        // and remove the observer in onDestroy.
        lexiconWorkObserver = androidx.lifecycle.Observer { infos ->
            val info = infos.firstOrNull() ?: return@Observer
            when (info.state) {
                androidx.work.WorkInfo.State.RUNNING -> {
                    val percent = info.progress.getInt("percent", -1)
                    lexiconStatus.text = if (percent >= 0) {
                        getString(R.string.lexicon_downloading, percent)
                    } else {
                        getString(R.string.lexicon_downloading_plain)
                    }
                    lexiconButton.visibility = View.GONE
                }
                androidx.work.WorkInfo.State.SUCCEEDED -> {
                    lexiconStatus.text = getString(R.string.lexicon_done)
                    lexiconButton.visibility = View.GONE
                }
                androidx.work.WorkInfo.State.FAILED,
                androidx.work.WorkInfo.State.CANCELLED -> {
                    refreshLexiconUi()
                    if (info.state == androidx.work.WorkInfo.State.FAILED) {
                        lexiconStatus.text = getString(R.string.lexicon_failed)
                    }
                }
                else -> { /* ENQUEUED / BLOCKED: keep current text */ }
            }
        }
        val ld = com.fskeyboard.ime.lexicon.LexiconDownload.workInfoLiveData(this)
        val obs = lexiconWorkObserver
        if (obs != null) ld.observeForever(obs)
        lexiconWorkLiveData = ld

        // 版本與更新. A manual check ignores the keyboard-open interval.
        val updater = com.fskeyboard.ime.update.AppUpdater(this)
        pageSystem.findViewById<TextView>(R.id.update_version_value).text =
            getString(R.string.update_installed, updater.installedVersion())
        bindCrashLog()
        val updateStatus = pageSystem.findViewById<TextView>(R.id.update_status)
        val updateInstall = pageSystem.findViewById<Button>(R.id.update_install)
        val updateCheck = pageSystem.findViewById<Button>(R.id.update_check)
        updateCheck.setOnClickListener {
            updateCheck.isEnabled = false
            updateStatus.text = getString(R.string.update_checking)
            updateInstall.visibility = View.GONE
            updater.checkNow { result ->
                updateCheck.isEnabled = true
                when (result) {
                    is com.fskeyboard.ime.update.CheckResult.Available -> {
                        updateStatus.text = getString(R.string.update_available, result.offer.version)
                        updateInstall.visibility = View.VISIBLE
                        updateInstall.setOnClickListener {
                            updateInstall.isEnabled = false
                            updateStatus.text = getString(R.string.update_downloading)
                            updater.install(result.offer) { ok ->
                                updateInstall.isEnabled = true
                                if (!ok) {
                                    updateStatus.text = getString(R.string.update_download_failed)
                                    Toast.makeText(this, R.string.update_download_failed, Toast.LENGTH_SHORT).show()
                                } else {
                                    // The system installer has the stage now.
                                    updateStatus.text = ""
                                }
                            }
                        }
                    }
                    is com.fskeyboard.ime.update.CheckResult.Current -> {
                        updateStatus.text = getString(R.string.update_current)
                        updateInstall.visibility = View.GONE
                    }
                    is com.fskeyboard.ime.update.CheckResult.Failed -> {
                        updateStatus.text = getString(R.string.update_failed)
                    }
                }
            }
        }
    }

    private fun showLatency() {
        if (!::latencyValue.isInitialized) return
        val summary = KeyLatency.stats.summary()
        latencyValue.text = if (summary == null) {
            getString(R.string.key_latency_empty)
        } else {
            getString(
                R.string.key_latency_value,
                summary.count,
                summary.p50Millis,
                summary.p95Millis,
                summary.p99Millis,
                summary.maxMillis,
            )
        }
    }

    // ---------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------

    override fun onDestroy() {
        backGate.update(false)
        val ld = lexiconWorkLiveData
        val obs = lexiconWorkObserver
        if (ld != null && obs != null) ld.removeObserver(obs)
        settingsRoot?.viewTreeObserver?.let { observer ->
            if (observer.isAlive) observer.removeOnGlobalLayoutListener(onLayout)
        }
        themeEditor?.release()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        showLatency()
        if (currentPage == SettingsPage.INPUT) refreshLogCounts()
        AppearancePipeline.scheduleRecovery(this)
        themeEditor?.onResumed()
    }

    override fun onPause() {
        themeEditor?.onPaused()
        super.onPause()
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_EXPORT_SELECTION && resultCode == RESULT_OK && !isFinishing) {
            data?.data?.let { exportSelectionLog(it) }
            return
        }
        if (requestCode == REQUEST_EXPORT_DELETE && resultCode == RESULT_OK && !isFinishing) {
            data?.data?.let { exportDeleteLog(it) }
            return
        }
        if (requestCode == REQUEST_EXPORT_GESTURE && resultCode == RESULT_OK && !isFinishing) {
            data?.data?.let { exportGestureLog(it) }
            return
        }
        if (requestCode != REQUEST_BACKGROUND || resultCode != RESULT_OK || isFinishing) return
        val uri = data?.data ?: return
        themeEditor?.onPhotoPicked(uri)
    }

    /** Copies the selection record to the file the user picked. Nothing else leaves the app. */
    private fun exportSelectionLog(uri: android.net.Uri) {
        val source = File(filesDir, com.fskeyboard.ime.keyboard.SelectionLog.FILE_NAME)
        Thread {
            val ok = runCatching {
                contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    if (source.isFile) source.inputStream().use { it.copyTo(out) }
                } != null
            }.getOrDefault(false)
            runOnUiThread {
                Toast.makeText(
                    this,
                    if (ok) R.string.selection_log_exported else R.string.selection_log_export_failed,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }.start()
    }

    /** Copies the pen gesture record to the file the user picked. Nothing else leaves the app. */
    private fun exportGestureLog(uri: android.net.Uri) {
        val source = File(filesDir, com.fskeyboard.ime.handwriting.GestureLog.FILE_NAME)
        Thread {
            val ok = runCatching {
                contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    if (source.isFile) source.inputStream().use { it.copyTo(out) }
                } != null
            }.getOrDefault(false)
            runOnUiThread {
                Toast.makeText(
                    this,
                    if (ok) R.string.selection_log_exported else R.string.selection_log_export_failed,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }.start()
    }

    /** Copies the delete record to the file the user picked. Nothing else leaves the app. */
    private fun exportDeleteLog(uri: android.net.Uri) {
        val source = File(filesDir, com.fskeyboard.ime.keyboard.DeleteLog.FILE_NAME)
        Thread {
            val ok = runCatching {
                contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    if (source.isFile) source.inputStream().use { it.copyTo(out) }
                } != null
            }.getOrDefault(false)
            runOnUiThread {
                Toast.makeText(
                    this,
                    if (ok) R.string.selection_log_exported else R.string.selection_log_export_failed,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }.start()
    }

    // ---------------------------------------------------------------
    // Safe area
    // ---------------------------------------------------------------

    private fun applySafeArea() {
        val root = settingsRoot ?: return
        val decor = window.decorView
        if (decor.width <= 0 || decor.height <= 0 || root.width <= 0 || root.height <= 0) return
        val location = IntArray(2)
        root.getLocationInWindow(location)
        val inset = systemInsets() ?: SettingsPadding(0, 0, 0, 0)
        val padding = SettingsSafeArea.padding(
            contentLeft = location[0],
            contentTop = location[1],
            contentRight = location[0] + root.width,
            contentBottom = location[1] + root.height,
            windowWidth = decor.width,
            windowHeight = decor.height,
            titleBottom = titleBottomInWindow(root),
            insetLeft = inset.left,
            insetTop = inset.top,
            insetRight = inset.right,
            insetBottom = inset.bottom,
        )
        if (
            root.paddingLeft == padding.left &&
            root.paddingTop == padding.top &&
            root.paddingRight == padding.right &&
            root.paddingBottom == padding.bottom
        ) {
            return
        }
        root.setPadding(padding.left, padding.top, padding.right, padding.bottom)
    }

    /** Bottom of a framework title that is not part of the settings content. */
    private fun titleBottomInWindow(content: View): Int {
        val decor = window.decorView
        var bottom = 0
        for (name in listOf("action_bar_container", "title_container", "action_bar")) {
            val id = resources.getIdentifier(name, "id", "android")
            if (id == 0) continue
            bottom = maxOf(bottom, outsideBottom(decor.findViewById<View>(id), content))
        }
        val title = decor.findViewById<View>(android.R.id.title)
        val titleParent = title?.parent as? View
        bottom = maxOf(
            bottom,
            outsideBottom(titleParent?.takeUnless { it === decor }, content),
            outsideBottom(title, content),
        )
        return bottom
    }

    private fun outsideBottom(view: View?, content: View): Int {
        if (view == null || view.visibility != View.VISIBLE || view.height <= 0) return 0
        var parent: View? = view
        while (parent != null) {
            if (parent === content) return 0
            parent = parent.parent as? View
        }
        val location = IntArray(2)
        view.getLocationInWindow(location)
        return location[1] + view.height
    }

    private fun systemInsets(): SettingsPadding? {
        val insets = window.decorView.rootWindowInsets ?: return null
        if (Build.VERSION.SDK_INT >= 30) {
            val bars = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            // Edge to edge, the system no longer shrinks the page for the keyboard. Only a box on this
            // page counts: a dialog has a window of its own.
            val typing = currentFocus is EditText && insets.isVisible(WindowInsets.Type.ime())
            val keyboard = if (typing) insets.getInsets(WindowInsets.Type.ime()).bottom else 0
            themeEditor?.setTyping(typing)
            return SettingsPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, keyboard))
        }
        @Suppress("DEPRECATION")
        var left = insets.systemWindowInsetLeft
        @Suppress("DEPRECATION")
        var top = insets.systemWindowInsetTop
        @Suppress("DEPRECATION")
        var right = insets.systemWindowInsetRight
        @Suppress("DEPRECATION")
        var bottom = insets.systemWindowInsetBottom
        if (Build.VERSION.SDK_INT >= 28) {
            val cutout = insets.displayCutout
            if (cutout != null) {
                left = maxOf(left, cutout.safeInsetLeft)
                top = maxOf(top, cutout.safeInsetTop)
                right = maxOf(right, cutout.safeInsetRight)
                bottom = maxOf(bottom, cutout.safeInsetBottom)
            }
        }
        return SettingsPadding(left, top, right, bottom)
    }

    /** Debug builds only. The file is filesDir/crash/last-crash.txt. A bad log stays off screen. */
    private fun bindCrashLog() {
        val section = pageSystem.findViewById<View>(R.id.crash_section)
        try {
            val debuggable = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
            val text = com.fskeyboard.ime.CrashLog.read(filesDir)
            if (!debuggable || text.isNullOrBlank()) {
                section.visibility = View.GONE
                return
            }
            section.visibility = View.VISIBLE
            pageSystem.findViewById<TextView>(R.id.crash_body).text = text
            pageSystem.findViewById<Button>(R.id.crash_share).setOnClickListener {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, getString(R.string.crash_section))
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                startActivity(Intent.createChooser(send, getString(R.string.crash_share)))
            }
        } catch (_: Throwable) {
            section.visibility = View.GONE
        }
    }

    private companion object {
        const val STATE_PAGE = "settings_page"
        const val STATE_EDITOR = "theme_editor"
        const val REQUEST_BACKGROUND = 41
        const val REQUEST_EXPORT_SELECTION = 42
        const val REQUEST_EXPORT_DELETE = 43
        const val REQUEST_EXPORT_GESTURE = 44
        const val STYLUS_SETTINGS_ALIAS = ".settings.StylusHandwritingSettings"
    }
}
