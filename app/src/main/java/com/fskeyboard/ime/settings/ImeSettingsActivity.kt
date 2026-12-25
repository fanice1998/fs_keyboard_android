package com.fskeyboard.ime.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import com.fskeyboard.ime.R
import com.fskeyboard.ime.language.InterfaceLanguage
import com.fskeyboard.ime.ui.AppearancePipeline

/**
 * The settings: a menu of categories in three groups, and a page for each. This class moves between the pages and
 * keeps them clear of the system bars. What a page holds is in its own [SettingsScreen].
 */
class ImeSettingsActivity : Activity() {
    private lateinit var prefs: KeyboardPreferences
    private lateinit var settingsRoot: FrameLayout
    private lateinit var summaries: SettingsSummaries
    private lateinit var records: RecordsScreen
    private lateinit var editor: ThemeScreen
    private lateinit var licenceText: LicenceTextScreen
    private val screens = LinkedHashMap<SettingsPage, SettingsScreen>()

    /** The menu on the left of the pages that have no preview there. Landscape only. */
    private val sideMenus = LinkedHashMap<SettingsPage, SettingsMenu>()

    private var currentPage = SettingsPage.ROOT
    internal val backGate: SettingsBackGate by lazy(LazyThreadSafetyMode.NONE) {
        SettingsBackGate.of(this) { goBack() }
    }
    internal val glass: SettingsGlass by lazy(LazyThreadSafetyMode.NONE) { SettingsGlass(this) }
    private lateinit var worn: SettingsTone
    private val onLayout = ViewTreeObserver.OnGlobalLayoutListener {
        applySafeArea()
        glass.moved()
    }
    private val onScroll = ViewTreeObserver.OnScrollChangedListener { glass.moved() }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        InterfaceLanguage.override(newBase)?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.fskeyboard.ime.CrashLog.install(this)
        prefs = KeyboardPreferences(this)
        worn = SettingsTone.refresh(this)
        window.setBackgroundDrawable(glass.backdrop)
        settingsRoot = FrameLayout(this).apply { id = R.id.settings_root }
        setContentView(settingsRoot)
        settingsRoot.setOnApplyWindowInsetsListener { _, insets ->
            applySafeArea()
            insets
        }
        settingsRoot.viewTreeObserver.addOnGlobalLayoutListener(onLayout)
        settingsRoot.viewTreeObserver.addOnScrollChangedListener(onScroll)
        settingsRoot.requestApplyInsets()
        buildScreens()

        val saved = savedInstanceState?.getString(STATE_PAGE)?.let { name -> SettingsPage.values().firstOrNull { it.name == name } }
        if (saved != null) {
            editor.savedState = savedInstanceState.getString(STATE_EDITOR)
            @Suppress("DEPRECATION")
            editor.savedSteps = lastNonConfigurationInstance
            licenceText.shown = LicenceText.values().firstOrNull { it.name == savedInstanceState.getString(STATE_LICENCE) } ?: LicenceText.APP
            showPage(saved, entering = false, moving = false)
        } else {
            showPage(if (openedFromStylusSettings()) SettingsPage.GESTURES else SettingsPage.ROOT, moving = false)
        }
    }

    private fun buildScreens() {
        val back: () -> Unit = { goBack() }
        val open: (SettingsPage) -> Unit = { showPage(it) }
        summaries = SettingsSummaries(this, prefs)
        editor = ThemeScreen(this, prefs, back, REQUEST_BACKGROUND)
        records = RecordsScreen(this, prefs, back, open)
        screens[SettingsPage.ROOT] = MenuScreen(this, prefs, summaries, open)
        screens[SettingsPage.APPEARANCE] = editor
        screens[SettingsPage.KEYBOARD] = LayoutScreen(this, prefs, back)
        screens[SettingsPage.FEEL] = editor
        screens[SettingsPage.PICK] = PickScreen(this, prefs, back)
        screens[SettingsPage.QUICK] = QuickScreen(this, prefs, back) { showPage(SettingsPage.DIRECTIONS) }
        screens[SettingsPage.DIRECTIONS] = DirectionsScreen(this, prefs, back)
        screens[SettingsPage.PEN] = PenScreen(this, prefs, back) { showPage(SettingsPage.GESTURES) }
        screens[SettingsPage.GESTURES] = GesturesScreen(this, prefs, back)
        screens[SettingsPage.LANGUAGE] = LanguageScreen(this, prefs, back)
        screens[SettingsPage.RECORDS] = records
        screens[SettingsPage.PRIVACY] = PrivacyScreen(this, prefs, back)
        screens[SettingsPage.ABOUT] = AboutScreen(this, prefs, back) { showPage(SettingsPage.LICENCES) }
        licenceText = LicenceTextScreen(this, prefs, back)
        screens[SettingsPage.LICENCES] = LicencesScreen(this, prefs, back) { text ->
            licenceText.shown = text
            showPage(SettingsPage.LICENCE_TEXT)
        }
        screens[SettingsPage.LICENCE_TEXT] = licenceText
        if (SettingsKit.isLandscape(this)) {
            for (page in WITH_SIDE_MENU) {
                val menu = SettingsMenu(this, summaries, named = false, open = open)
                sideMenus[page] = menu
                screens.getValue(page).view.aside(menu.view, scrolls = true)
            }
        }
        for (screen in screens.values.toSet()) {
            screen.view.visibility = View.GONE
            settingsRoot.addView(screen.view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
    }

    /** The stored theme changed: every page takes its colors, and stays where it is. */
    internal fun wearTheme() {
        val tone = SettingsTone.refresh(this)
        if (tone == worn) return
        worn = tone
        glass.wear(tone)
        retone(settingsRoot, tone)
    }

    /** The screen was already open. Only the stylus help asks for a page, so anything else stays where it is. */
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (openedFromStylusSettings()) showPage(SettingsPage.GESTURES)
    }

    /** The system stylus settings opens the manifest alias, not the launcher entry. */
    private fun openedFromStylusSettings(): Boolean =
        intent?.component?.className?.endsWith(STYLUS_SETTINGS_ALIAS) == true

    /** A turn of the phone builds the screen again. It comes back to the same page and the same place. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PAGE, currentPage.name)
        if (inEditor()) outState.putString(STATE_EDITOR, editor.saveState())
        outState.putString(STATE_LICENCE, licenceText.shown.name)
    }

    /** The undo steps of the theme editor outlive a turn of the phone too. */
    @Deprecated("Deprecated in Java")
    override fun onRetainNonConfigurationInstance(): Any? = if (inEditor()) editor.keepSteps() else null

    private fun inEditor(): Boolean = currentPage == SettingsPage.APPEARANCE || currentPage == SettingsPage.FEEL

    // ---------------------------------------------------------------
    // Navigation
    // ---------------------------------------------------------------

    /**
     * [entering] is true when the page is opened from the one above it: it starts at the top. Going
     * back to a page, or turning the phone, leaves it where it was. [moving] slides it in.
     */
    private fun showPage(page: SettingsPage, entering: Boolean = true, moving: Boolean = true) {
        val before = screens.getValue(currentPage)
        val next = screens.getValue(page)
        val opened = page != currentPage || next.view.visibility != View.VISIBLE
        if (opened && before.view.visibility == View.VISIBLE) before.onHidden()
        currentPage = page
        backGate.update(page.parent != null)
        for (screen in screens.values.toSet()) {
            if (screen !== next) {
                screen.view.animate().cancel()
                screen.view.visibility = View.GONE
            }
        }
        next.view.visibility = View.VISIBLE
        if (entering) next.view.startAtTop()
        sideMenus[page]?.refresh(page)
        if (next === editor) editor.feelOnly = page == SettingsPage.FEEL
        next.onShown()
        if (moving && opened) SettingsKit.slideIn(next.view, entering)
    }

    /**
     * One step back, the same for the button on the page and for the system. What is open inside the
     * page closes first, then the page goes to the one above it. False on the main menu.
     */
    private fun goBack(): Boolean {
        if (inEditor() && editor.onBack()) return true
        val up = currentPage.parent ?: return false
        showPage(up, entering = false)
        return true
    }

    /** Android 15 and earlier. Later versions call [backGate] instead. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!goBack()) super.onBackPressed()
    }

    // ---------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------

    override fun onDestroy() {
        backGate.update(false)
        settingsRoot.viewTreeObserver.let {
            if (it.isAlive) {
                it.removeOnGlobalLayoutListener(onLayout)
                it.removeOnScrollChangedListener(onScroll)
            }
        }
        for (screen in screens.values.toSet()) screen.release()
        glass.release()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        // The theme can be changed from the keyboard's toolbar while this is in the back.
        wearTheme()
        AppearancePipeline.scheduleRecovery(this)
        screens.getValue(currentPage).onResumed()
    }

    override fun onPause() {
        editor.onPaused()
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK || isFinishing) return
        if (records.onPlacePicked(requestCode, uri)) return
        if (requestCode == REQUEST_BACKGROUND) editor.onPhotoPicked(uri)
    }

    // ---------------------------------------------------------------
    // Safe area
    // ---------------------------------------------------------------

    private fun applySafeArea() {
        val root = settingsRoot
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
            editor.setTyping(typing)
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

    private companion object {
        const val STATE_PAGE = "settings_page"
        const val STATE_EDITOR = "theme_editor"
        const val STATE_LICENCE = "licence"
        const val REQUEST_BACKGROUND = 41
        const val STYLUS_SETTINGS_ALIAS = ".settings.StylusHandwritingSettings"

        /** The other pages have their preview on the left. */
        val WITH_SIDE_MENU = listOf(
            SettingsPage.PICK, SettingsPage.QUICK, SettingsPage.PEN, SettingsPage.GESTURES, SettingsPage.LANGUAGE,
            SettingsPage.RECORDS, SettingsPage.PRIVACY, SettingsPage.ABOUT, SettingsPage.LICENCES,
        )
    }
}
