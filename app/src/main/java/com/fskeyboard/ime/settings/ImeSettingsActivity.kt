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
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.RadioGroup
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
import com.fskeyboard.ime.ui.loadAppearance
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

    // Appearance page
    private lateinit var alphaSeek: SeekBar
    private lateinit var alphaValue: TextView
    private lateinit var backgroundColorButton: Button
    private lateinit var keyFillButton: Button
    private lateinit var keyBorderSwitch: Switch
    private lateinit var keyBorderColorButton: Button
    private lateinit var keyLabelButton: Button
    private lateinit var animationGroup: RadioGroup
    private lateinit var candidateBarButton: Button
    private lateinit var candidateSelectedButton: Button
    private lateinit var candidateUnselectedButton: Button
    private lateinit var candidateTextButton: Button
    private lateinit var imagePick: Button
    private lateinit var imageClear: Button
    private lateinit var contrastNote: TextView
    private var bindingAppearance = false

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

    // Image copy
    private var progressDialog: AlertDialog? = null
    private val copyCancelled = AtomicBoolean(false)
    private val onImageBusy: () -> Unit = { if (::imagePick.isInitialized) imagePick.isEnabled = false }
    private val onImageIdle: () -> Unit = { if (::imagePick.isInitialized) imagePick.isEnabled = true }

    private val previewCandidates = CandidateUiState(
        candidates = listOf(
            Candidate("你", engineIndex = 0),
            Candidate("妳", engineIndex = 1),
            Candidate("泥", engineIndex = 2),
        ),
    )

    private var settingsRoot: View? = null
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
        initKeyboardPage()
        initAppearancePage()
        initInputPage()
        initSystemPage()
        initGesturesPage()

        showPage(if (openedFromStylusSettings()) SettingsPage.GESTURES else SettingsPage.ROOT)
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

    private fun showPage(page: SettingsPage) {
        currentPage = page
        menuView.visibility = if (page == SettingsPage.ROOT) View.VISIBLE else View.GONE
        pageKeyboard.visibility = if (page == SettingsPage.KEYBOARD) View.VISIBLE else View.GONE
        pageAppearance.visibility = if (page == SettingsPage.APPEARANCE) View.VISIBLE else View.GONE
        pageInput.visibility = if (page == SettingsPage.INPUT) View.VISIBLE else View.GONE
        pageSystem.visibility = if (page == SettingsPage.SYSTEM) View.VISIBLE else View.GONE
        pageGestures.visibility = if (page == SettingsPage.GESTURES) View.VISIBLE else View.GONE
        // Scroll to top when entering a sub-page
        val target = when (page) {
            SettingsPage.ROOT -> menuView
            SettingsPage.KEYBOARD -> pageKeyboard
            SettingsPage.APPEARANCE -> pageAppearance
            SettingsPage.INPUT -> pageInput
            SettingsPage.SYSTEM -> pageSystem
            SettingsPage.GESTURES -> pageGestures
        }
        target.post { (target as? android.widget.ScrollView)?.smoothScrollTo(0, 0) }
        if (page == SettingsPage.SYSTEM) showLatency()
        if (page == SettingsPage.GESTURES) playGestureDemos()
    }

    private fun bindBackButtons() {
        for (page in listOf(pageKeyboard, pageAppearance, pageInput, pageSystem)) {
            page.findViewById<Button>(R.id.page_back)?.setOnClickListener { showPage(SettingsPage.ROOT) }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (currentPage == SettingsPage.GESTURES) {
            showPage(SettingsPage.INPUT)
        } else if (currentPage != SettingsPage.ROOT) {
            showPage(SettingsPage.ROOT)
        } else {
            super.onBackPressed()
        }
    }

    // ---------------------------------------------------------------
    // Keyboard page
    // ---------------------------------------------------------------

    private fun initKeyboardPage() {
        bindBackButtons()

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
        val stack = LinearLayout(this).apply {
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
        host.addView(
            keyboard,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        editorKeyboard = keyboard
        pageKeyboard.findViewById<Button>(R.id.computer_key_reset).setOnClickListener {
            updateComputerMap(ComputerKeyMap.DEFAULT)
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
        val inkTheme = pageAppearance.findViewById<Switch>(R.id.ink_theme_switch)
        inkTheme.isChecked = keyboardPreferences.keyboardTheme().id == KeyboardTheme.INK
        inkTheme.setOnCheckedChangeListener { _, checked ->
            val theme = if (checked) KeyboardTheme.ink() else KeyboardTheme.paper()
            keyboardPreferences.setKeyboardTheme(theme)
            if (::previewKeyboard.isInitialized) {
                previewKeyboard.theme = theme
                refreshAppearance()
            }
        }

        backgroundColorButton = pageAppearance.findViewById(R.id.appearance_background_color)
        keyFillButton = pageAppearance.findViewById(R.id.appearance_key_fill)
        keyBorderSwitch = pageAppearance.findViewById(R.id.appearance_key_border)
        keyBorderColorButton = pageAppearance.findViewById(R.id.appearance_key_border_color)
        keyLabelButton = pageAppearance.findViewById(R.id.appearance_key_label)
        animationGroup = pageAppearance.findViewById(R.id.appearance_animation)
        candidateBarButton = pageAppearance.findViewById(R.id.appearance_candidate_bar)
        candidateSelectedButton = pageAppearance.findViewById(R.id.appearance_candidate_selected)
        candidateUnselectedButton = pageAppearance.findViewById(R.id.appearance_candidate_unselected)
        candidateTextButton = pageAppearance.findViewById(R.id.appearance_candidate_text)
        imagePick = pageAppearance.findViewById(R.id.appearance_image_pick)
        imageClear = pageAppearance.findViewById(R.id.appearance_image_clear)
        contrastNote = pageAppearance.findViewById(R.id.appearance_contrast_note)
        alphaValue = pageAppearance.findViewById(R.id.appearance_alpha_value)
        alphaSeek = pageAppearance.findViewById(R.id.appearance_alpha)
        alphaSeek.min = 0
        alphaSeek.max = 100
        backgroundColorButton.setOnClickListener {
            chooseAppearanceColor(KeyboardPreferences.KEY_BACKGROUND_COLOR, backgroundColorButton.text.toString())
        }
        keyFillButton.setOnClickListener {
            chooseAppearanceColor(KeyboardPreferences.KEY_KEY_FILL_COLOR, keyFillButton.text.toString())
        }
        keyBorderColorButton.setOnClickListener {
            chooseAppearanceColor(KeyboardPreferences.KEY_KEY_BORDER_COLOR, keyBorderColorButton.text.toString())
        }
        keyLabelButton.setOnClickListener {
            chooseAppearanceColor(KeyboardPreferences.KEY_KEY_LABEL_COLOR, keyLabelButton.text.toString())
        }
        candidateBarButton.setOnClickListener {
            chooseAppearanceColor(KeyboardPreferences.KEY_CANDIDATE_BAR, candidateBarButton.text.toString())
        }
        candidateSelectedButton.setOnClickListener {
            chooseAppearanceColor(KeyboardPreferences.KEY_CANDIDATE_SELECTED, candidateSelectedButton.text.toString())
        }
        candidateUnselectedButton.setOnClickListener {
            chooseAppearanceColor(KeyboardPreferences.KEY_CANDIDATE_UNSELECTED, candidateUnselectedButton.text.toString())
        }
        candidateTextButton.setOnClickListener {
            chooseAppearanceColor(KeyboardPreferences.KEY_CANDIDATE_TEXT, candidateTextButton.text.toString())
        }
        keyBorderSwitch.setOnCheckedChangeListener { _, checked ->
            if (bindingAppearance) return@setOnCheckedChangeListener
            keyboardPreferences.setKeyBorderEnabled(checked)
            refreshAppearance()
        }
        animationGroup.setOnCheckedChangeListener { _, checkedId ->
            if (bindingAppearance) return@setOnCheckedChangeListener
            keyboardPreferences.setKeyAnimation(animationOf(checkedId))
            refreshAppearance()
            previewKeyboard.playAnimationSample()
        }
        alphaSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                showAlpha(progress)
                if (!fromUser || bindingAppearance) return
                keyboardPreferences.setKeyboardAlpha(progress)
                refreshAppearance()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                keyboardPreferences.setKeyboardAlpha(seekBar.progress, flush = true)
                showAlpha(seekBar.progress)
                refreshAppearance()
            }
        })
        imagePick.setOnClickListener { pickBackground() }
        imagePick.isEnabled = AppearancePipeline.isIdle()
        AppearancePipeline.onActive = onImageBusy
        AppearancePipeline.onIdle = onImageIdle
        imageClear.setOnClickListener { clearBackgroundImage() }
        pageAppearance.findViewById<Button>(R.id.appearance_reset).setOnClickListener { resetAppearance() }
        refreshAppearance()
    }

    private fun showAlpha(percent: Int) {
        alphaValue.text = getString(R.string.appearance_alpha_value, percent)
    }

    private fun refreshAppearance() {
        if (!::previewKeyboard.isInitialized || !::previewBar.isInitialized) return
        val loaded = loadAppearance(this)
        val night = isNightMode()
        val theme = keyboardPreferences.keyboardTheme()
        val resolved = resolveKeyboard(theme, night, loaded, appearanceDir(this))
        val chrome = CandidateChrome.resolve(night, loaded)
        previewKeyboard.applyAppearance(resolved, night)
        val image = resolved.imageFile?.takeIf { it.isFile }
        if (image != null) {
            AppearanceImageCache.attach(previewKeyboard)
            AppearancePipeline.ensureLoaded(image)
        } else {
            AppearanceImageCache.detach(previewKeyboard)
            previewKeyboard.setBackgroundBitmap(null, Long.MIN_VALUE)
        }
        previewBar.render(previewCandidates, chrome)
        refreshEditor(loaded, night)
        if (!::alphaSeek.isInitialized) return
        bindingAppearance = true
        val percent = loaded.alphaPercent ?: 100
        alphaSeek.progress = percent
        showAlpha(percent)
        keyBorderSwitch.isChecked = loaded.keyBorderEnabled ?: (theme.borderDp > 0)
        animationGroup.check(animationId(loaded.animation ?: KeyAnimation.NONE))
        paintSwatch(backgroundColorButton, resolved.palette.background)
        paintSwatch(keyFillButton, resolved.palette.key)
        paintSwatch(keyBorderColorButton, resolved.borderColor)
        paintSwatch(keyLabelButton, resolved.labelColor)
        paintSwatch(candidateBarButton, chrome.bar)
        paintSwatch(candidateSelectedButton, chrome.selected)
        paintSwatch(candidateUnselectedButton, chrome.unselected)
        paintSwatch(candidateTextButton, chrome.text)
        imageClear.visibility = if (loaded.imageName != null) View.VISIBLE else View.GONE
        val lowContrast = colorsMatch(resolved.labelColor, resolved.palette.key) ||
            colorsMatch(chrome.text, chrome.unselected)
        contrastNote.visibility = if (lowContrast) View.VISIBLE else View.GONE
        bindingAppearance = false
    }

    /** Paper until a key fill, border, label, or animation key exists. No theme lookup here. */
    private fun refreshEditor(overrides: AppearanceOverrides, night: Boolean) {
        if (!::editorKeyboard.isInitialized) return
        val resolved = editorResolved(overrides, night)
        if (resolved == null) editorKeyboard.clearAppearance() else editorKeyboard.applyAppearance(resolved, night)
    }

    private fun paintSwatch(button: Button, color: Int) {
        button.setBackgroundColor(color)
        button.setTextColor(haloColor(color))
    }

    private fun chooseAppearanceColor(key: String, title: String) {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), 0)
        }
        val grid = GridLayout(this).apply { columnCount = 6 }
        val hex = EditText(this).apply {
            hint = getString(R.string.appearance_hex_hint)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        lateinit var dialog: AlertDialog
        appearanceSwatches().forEachIndexed { index, color ->
            val swatch = View(this).apply {
                setBackgroundColor(color)
                setOnClickListener {
                    keyboardPreferences.setAppearanceColor(key, color)
                    dialog.dismiss()
                    refreshAppearance()
                }
            }
            val params = GridLayout.LayoutParams(
                GridLayout.spec(index / 6),
                GridLayout.spec(index % 6, 1f),
            )
            params.width = 0
            params.height = dp(36)
            params.setMargins(dp(4), dp(4), dp(4), dp(4))
            grid.addView(swatch, params)
        }
        column.addView(grid)
        column.addView(hex)
        dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(column)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val parsed = parseHexColor(hex.text?.toString().orEmpty()) ?: return@setOnClickListener
                keyboardPreferences.setAppearanceColor(key, parsed)
                dialog.dismiss()
                refreshAppearance()
            }
        }
        dialog.show()
    }

    private fun animationOf(checkedId: Int): KeyAnimation = when (checkedId) {
        R.id.appearance_animation_pop -> KeyAnimation.POP
        R.id.appearance_animation_ripple -> KeyAnimation.RIPPLE
        R.id.appearance_animation_flash -> KeyAnimation.FLASH
        R.id.appearance_animation_sink -> KeyAnimation.SINK
        else -> KeyAnimation.NONE
    }

    private fun animationId(animation: KeyAnimation): Int = when (animation) {
        KeyAnimation.NONE -> R.id.appearance_animation_none
        KeyAnimation.POP -> R.id.appearance_animation_pop
        KeyAnimation.RIPPLE -> R.id.appearance_animation_ripple
        KeyAnimation.FLASH -> R.id.appearance_animation_flash
        KeyAnimation.SINK -> R.id.appearance_animation_sink
    }

    @Suppress("DEPRECATION")
    private fun pickBackground() {
        if (!AppearancePipeline.isIdle()) return
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_BACKGROUND)
    }

    private fun startBackgroundCopy(uri: android.net.Uri) {
        if (!AppearancePipeline.isIdle() || isFinishing) return
        val gen = System.currentTimeMillis()
        copyCancelled.set(false)
        AppearancePipeline.beginGeneration(gen)
        val dir = appearanceDir(this)
        val incoming = File(dir, "incoming-$gen")
        val ok = File(dir, "incoming-$gen.ok")
        showImageProgress()
        Thread({
            val result = try {
                contentResolver.openInputStream(uri)?.use { input ->
                    copyAppearanceStream(input, incoming, ok, copyCancelled)
                } ?: CopyResult.CANCELLED
            } catch (_: Throwable) {
                CopyResult.CANCELLED
            }
            if (result != CopyResult.COPIED) {
                incoming.delete()
                ok.delete()
                File(dir, "abandoned-$gen").apply {
                    parentFile?.mkdirs()
                    if (!exists()) createNewFile()
                }
            }
            runOnUiThread {
                if (result == CopyResult.COPIED) {
                    dismissImageProgress()
                    AppearancePipeline.finish(gen, applicationContext)
                } else {
                    if (result == CopyResult.TOO_LARGE && !isDestroyed) {
                        Toast.makeText(this, R.string.appearance_image_too_large, Toast.LENGTH_SHORT).show()
                    }
                    dismissImageProgress()
                    AppearancePipeline.dropGeneration(gen, dir)
                }
            }
        }, "fskeyboard-appearance-copy").start()
    }

    private fun clearBackgroundImage() {
        copyCancelled.set(true)
        dismissImageProgress()
        AppearancePipeline.requestOfficialDelete(appearanceDir(this))
        keyboardPreferences.setBackgroundImageName(null, flush = true)
        refreshAppearance()
    }

    private fun resetAppearance() {
        copyCancelled.set(true)
        dismissImageProgress()
        AppearancePipeline.requestOfficialDelete(appearanceDir(this))
        keyboardPreferences.clearAppearance(KeyboardPreferences.APPEARANCE_KEYS, flush = true)
        refreshAppearance()
    }

    private fun showImageProgress() {
        if (progressDialog?.isShowing == true) return
        val dialog = AlertDialog.Builder(this)
            .setMessage(R.string.appearance_image_reading)
            .setCancelable(false)
            .create()
        progressDialog = dialog
        dialog.show()
    }

    private fun dismissImageProgress() {
        val dialog = progressDialog ?: return
        progressDialog = null
        if (dialog.isShowing) dialog.dismiss()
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
        val touchSwitch = pageInput.findViewById<Switch>(R.id.touch_log_switch)
        touchSwitch.isChecked = keyboardPreferences.touchLogEnabled()
        touchSwitch.setOnCheckedChangeListener { _, checked ->
            keyboardPreferences.setTouchLogEnabled(checked)
        }
        val touchFile = java.io.File(filesDir, com.fskeyboard.ime.keyboard.TouchLog.FILE_NAME)
        val touchCount = pageInput.findViewById<TextView>(R.id.touch_log_count)
        fun showTouchCount() {
            touchCount.text = getString(
                R.string.touch_log_count,
                com.fskeyboard.ime.keyboard.TouchLog.count(touchFile),
            )
        }
        showTouchCount()
        pageInput.findViewById<android.widget.Button>(R.id.touch_log_clear).setOnClickListener {
            touchFile.delete()
            keyboardPreferences.noteTouchLogCleared()
            showTouchCount()
        }
        val selectionSwitch = pageInput.findViewById<Switch>(R.id.selection_log_switch)
        selectionSwitch.isChecked = keyboardPreferences.selectionLogEnabled()
        selectionSwitch.setOnCheckedChangeListener { _, checked ->
            keyboardPreferences.setSelectionLogEnabled(checked)
        }
        val selectionFile = File(filesDir, com.fskeyboard.ime.keyboard.SelectionLog.FILE_NAME)
        val selectionCount = pageInput.findViewById<TextView>(R.id.selection_log_count)
        selectionCount.text = getString(
            R.string.selection_log_count,
            com.fskeyboard.ime.keyboard.SelectionLog.count(selectionFile),
        )
        pageInput.findViewById<Button>(R.id.selection_log_clear).setOnClickListener {
            selectionFile.delete()
            keyboardPreferences.noteSelectionLogCleared()
            selectionCount.text = getString(R.string.selection_log_count, 0)
        }
        pageInput.findViewById<Button>(R.id.selection_log_export).setOnClickListener {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, "selection-log.txt")
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_EXPORT_SELECTION)
        }
        val deleteSwitch = pageInput.findViewById<Switch>(R.id.delete_log_switch)
        deleteSwitch.isChecked = keyboardPreferences.deleteLogEnabled()
        deleteSwitch.setOnCheckedChangeListener { _, checked ->
            keyboardPreferences.setDeleteLogEnabled(checked)
        }
        val deleteFile = File(filesDir, com.fskeyboard.ime.keyboard.DeleteLog.FILE_NAME)
        val deleteCount = pageInput.findViewById<TextView>(R.id.delete_log_count)
        deleteCount.text = getString(
            R.string.delete_log_count,
            com.fskeyboard.ime.keyboard.DeleteLog.count(deleteFile),
        )
        pageInput.findViewById<Button>(R.id.delete_log_clear).setOnClickListener {
            deleteFile.delete()
            keyboardPreferences.noteDeleteLogCleared()
            deleteCount.text = getString(R.string.delete_log_count, 0)
        }
        pageInput.findViewById<Button>(R.id.delete_log_export).setOnClickListener {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, "delete-log.txt")
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_EXPORT_DELETE)
        }
        val gestureSwitch = pageInput.findViewById<Switch>(R.id.gesture_log_switch)
        gestureSwitch.isChecked = keyboardPreferences.gestureLogEnabled()
        gestureSwitch.setOnCheckedChangeListener { _, checked ->
            keyboardPreferences.setGestureLogEnabled(checked)
        }
        val gestureFile = File(filesDir, com.fskeyboard.ime.handwriting.GestureLog.FILE_NAME)
        val gestureCount = pageInput.findViewById<TextView>(R.id.gesture_log_count)
        gestureCount.text = getString(
            R.string.gesture_log_count,
            com.fskeyboard.ime.handwriting.GestureLog.count(gestureFile),
        )
        pageInput.findViewById<Button>(R.id.gesture_log_clear).setOnClickListener {
            gestureFile.delete()
            keyboardPreferences.noteGestureLogCleared()
            gestureCount.text = getString(R.string.gesture_log_count, 0)
        }
        pageInput.findViewById<Button>(R.id.gesture_log_export).setOnClickListener {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, "gesture-log.txt")
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_EXPORT_GESTURE)
        }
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

    private fun initHandwritingSettings() {
        val enabled = pageInput.findViewById<Switch>(R.id.handwriting_switch)
        enabled.isChecked = keyboardPreferences.handwritingEnabled()
        enabled.setOnCheckedChangeListener { _, checked -> keyboardPreferences.setHandwritingEnabled(checked) }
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
        pageGestures.findViewById<Button>(R.id.page_back).setOnClickListener {
            showPage(SettingsPage.INPUT)
        }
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
        val ld = lexiconWorkLiveData
        val obs = lexiconWorkObserver
        if (ld != null && obs != null) ld.removeObserver(obs)
        settingsRoot?.viewTreeObserver?.let { observer ->
            if (observer.isAlive) observer.removeOnGlobalLayoutListener(onLayout)
        }
        // The copy thread sees this and abandons the generation only if .ok is not written yet.
        copyCancelled.set(true)
        dismissImageProgress()
        if (AppearancePipeline.onActive === onImageBusy) AppearancePipeline.onActive = null
        if (AppearancePipeline.onIdle === onImageIdle) AppearancePipeline.onIdle = null
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        showLatency()
        AppearancePipeline.scheduleRecovery(this)
    }

    override fun onPause() {
        if (::keyboardPreferences.isInitialized && ::heightSeek.isInitialized) {
            keyboardPreferences.setRowHeightDp(heightSeek.progress, flush = true)
        }
        if (::keyboardPreferences.isInitialized && ::landscapeSeek.isInitialized) {
            keyboardPreferences.setLandscapeRowHeightDp(landscapeSeek.progress, flush = true)
        }
        if (::keyboardPreferences.isInitialized && ::strengthSeek.isInitialized) {
            keyboardPreferences.setVibrationScale(strengthSeek.progress, flush = true)
        }
        if (::keyboardPreferences.isInitialized && ::alphaSeek.isInitialized &&
            keyboardPreferences.appearance().alphaPercent != null
        ) {
            keyboardPreferences.setKeyboardAlpha(alphaSeek.progress, flush = true)
        }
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
        startBackgroundCopy(uri)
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
            return SettingsPadding(bars.left, bars.top, bars.right, bars.bottom)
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
        const val REQUEST_BACKGROUND = 41
        const val REQUEST_EXPORT_SELECTION = 42
        const val REQUEST_EXPORT_DELETE = 43
        const val REQUEST_EXPORT_GESTURE = 44
        const val STYLUS_SETTINGS_ALIAS = ".settings.StylusHandwritingSettings"
    }
}
