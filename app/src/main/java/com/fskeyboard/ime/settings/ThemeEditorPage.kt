package com.fskeyboard.ime.settings

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.fskeyboard.ime.R
import com.fskeyboard.ime.pet.Pets
import com.fskeyboard.ime.scene.Scenes
import com.fskeyboard.ime.shop.Paid
import com.fskeyboard.ime.ui.AppearancePipeline
import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.BackgroundPattern
import com.fskeyboard.ime.ui.BackgroundPatterns
import com.fskeyboard.ime.ui.GradientAngle
import com.fskeyboard.ime.ui.CandidateLook
import com.fskeyboard.ime.ui.CandidateRules
import com.fskeyboard.ime.ui.CandidateStyle
import com.fskeyboard.ime.ui.IdleTool
import com.fskeyboard.ime.ui.ReadingPlace
import com.fskeyboard.ime.ui.KeyAnimation
import com.fskeyboard.ime.ui.KeyEffects
import com.fskeyboard.ime.ui.KeySound
import com.fskeyboard.ime.ui.KeyBorderStyle
import com.fskeyboard.ime.ui.CornerHint
import com.fskeyboard.ime.ui.CornerKind
import com.fskeyboard.ime.ui.KeyFonts
import com.fskeyboard.ime.ui.KeyText
import com.fskeyboard.ime.ui.LabelAlign
import com.fskeyboard.ime.ui.LabelBacking
import com.fskeyboard.ime.ui.LabelFont
import com.fskeyboard.ime.ui.KeyGroup
import com.fskeyboard.ime.ui.KeyLayout
import com.fskeyboard.ime.ui.KeyLook
import com.fskeyboard.ime.ui.ThemeShape
import com.fskeyboard.ime.ui.KeyboardTheme
import com.fskeyboard.ime.ui.PHOTO_SIDE_DARK
import com.fskeyboard.ime.ui.PHOTO_SIDE_LIGHT
import com.fskeyboard.ime.ui.PRESET_IMAGE_IDS
import com.fskeyboard.ime.ui.CopyResult
import com.fskeyboard.ime.ui.ThemePresets
import com.fskeyboard.ime.ui.ThemeSpec
import com.fskeyboard.ime.ui.ZoneMode
import com.fskeyboard.ime.ui.appearanceDir
import com.fskeyboard.ime.ui.copyAppearanceStream
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.imageAvailable
import com.fskeyboard.ime.ui.isNightMode
import com.fskeyboard.ime.ui.loadThemeSpec
import com.fskeyboard.ime.ui.presetAssetPath
import com.fskeyboard.ime.ui.BackdropSource
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The theme editor: a preview that stays put, and settings under it that scroll. It opens on its
 * home, a list of what can be changed, and each entry is a page of its own. Everything reads
 * and writes one [ThemeSpec]. A change shows in the preview and is saved at once; the keyboard
 * picks it up the next time it opens, as it did before.
 */
internal class ThemeEditorPage(
    private val activity: Activity,
    private val prefs: KeyboardPreferences,
    private val content: FrameLayout,
    private val undoButton: View,
    /** The end of the page's header, for the choices that belong to the preview. */
    private val tools: LinearLayout,
    private val photoRequestCode: Int,
    /** The title, and the question under it or 0. */
    private val onTitle: (Int, Int) -> Unit = { _, _ -> },
    /** Opens the shop, or with true what was bought in it. */
    private val openShop: (Boolean) -> Unit = {},
) : ThemePositionHost {
    private var current: ThemeSpec = loadThemeSpec(activity)
    private var night: Boolean = activity.isNightMode()
    private val nav = ThemeEditorNav()
    private var panelChoice = PreviewPanel.ZHUYIN
    private var expanded = false
    private var undo = ThemeUndoStack()
    private var released = false
    private var active = false
    private var typing = false

    /** The strength that was last felt while the vibration slider moved. */
    private var felt = 0

    private val deviceLandscape: Boolean =
        activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private val preview = ThemePreview(activity).apply { withPet = true }
    private val editorRoot = LinearLayout(activity)
    private val previewBox = FrameLayout(activity)
    private val sectionRow = FrameLayout(activity)

    /** What slides when a page of the editor opens or closes. The preview stays where it is. */
    private val moving = SettingsKit.column(activity)
    private val legibilityBox = LinearLayout(activity)
    private val page = SettingsKit.column(activity)

    /** Where the rows of the item being built go. Each item has its own part of a card. */
    private var list = SettingsKit.column(activity)

    /** Only the feel rows, and back leaves the editor. */
    private var feelOnly = false

    /** How far the home was scrolled when one of its pages was opened. */
    private var homeScroll = 0
    private val listScroll = ScrollView(activity)
    private val legibilityText = TextView(activity)
    private val legibilityFix: TextView
    private var positionScreen: ThemeImagePositionScreen? = null

    private val shelf = ThemeShelfPanel(
        ThemeShelfHost(
            activity = activity,
            spec = { current },
            night = { night },
            edit = { change -> edit { change(it) } },
            rebuild = { rebuildList() },
            refresh = { persist(flush = true); refreshAll() },
            legible = { made -> legibleBoth(made) },
            pictureSource = { themeBackdropSource(current, night, dir()) },
            themeColors = { themeColors() },
            released = { released },
        ),
    )

    private val pets = PetPanel(activity, { night }) {
        rebuildList()
        refreshPreview()
        preview.greetPet()
    }

    private val shopPictures = ShopPictures(activity)
    private val shop = ShopViews(activity, shopPictures)

    // Own photo import
    private var progressDialog: AlertDialog? = null
    private val copyCancelled = AtomicBoolean(false)
    private var pickTile: View? = null
    private val thumbs = HashMap<String, Bitmap>()

    private val onImageBusy: () -> Unit = { pickTile?.isEnabled = false }
    private val onImageIdle: () -> Unit = { pickTile?.isEnabled = true }
    private val onPhotoApplied: (Boolean) -> Unit = { appliedNight -> photoApplied(appliedNight) }

    init {
        legibilityText.apply {
            textSize = 15f
            toned(TonePart.TEXT) { setTextColor(it.text) }
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        legibilityFix = ThemeViews.button(activity, activity.getString(R.string.theme_legibility_fix)) { fixLegibility() }
        build()
        undoButton.setOnClickListener { undoOnce() }
        AppearancePipeline.onActive = onImageBusy
        AppearancePipeline.onIdle = onImageIdle
        AppearancePipeline.onPhotoApplied = onPhotoApplied
    }

    // ---------------------------------------------------------------
    // Layout
    // ---------------------------------------------------------------

    private fun build() {
        editorRoot.orientation = if (deviceLandscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        preview.rowDp = prefs.rowHeightDp()
        preview.landscapeRowDp = prefs.landscapeRowHeightDp()
        preview.virtualWidthPx = activity.resources.displayMetrics.widthPixels
        if (!deviceLandscape) {
            // Leaves room for the settings under it, on short phones too.
            preview.maxHeightPx = (activity.resources.displayMetrics.heightPixels * PREVIEW_SHARE).toInt()
        }
        preview.contentDescription = activity.getString(R.string.theme_preview_description)
        preview.onTapTarget = { target, group -> onPreviewTapped(target, group) }

        previewBox.apply {
            SettingsGlass.pane(this)
            clipToOutline = true
            addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val edge = activity.dp(SettingsKit.EDGE_DP)
        moving.addView(
            sectionRow,
            SettingsKit.fullWidth().apply { setMargins(edge, 0, edge, activity.dp(10)) },
        )
        page.setPadding(0, activity.dp(2), 0, activity.dp(32))
        listScroll.addView(page, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        moving.addView(listScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        legibilityBox.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = activity.dp(SettingsKit.ROW_DP)
            SettingsGlass.pane(this)
            setPadding(activity.dp(SettingsKit.ROW_PAD_DP), activity.dp(8), activity.dp(12), activity.dp(8))
            addView(legibilityText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(
                legibilityFix,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { marginStart = activity.dp(8) },
            )
        }
        val right = SettingsKit.column(activity)
        right.addView(moving, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        right.addView(legibilityBox, SettingsKit.fullWidth().apply { setMargins(edge, activity.dp(8), edge, activity.dp(10)) })

        if (deviceLandscape) {
            // The preview on the left stays whole. The settings on the right scroll by themselves.
            val holder = FrameLayout(activity).apply {
                setPadding(edge, activity.dp(4), 0, activity.dp(16))
                addView(previewBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            val leftScroll = ScrollView(activity).apply { addView(holder) }
            editorRoot.addView(leftScroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            editorRoot.addView(right, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        } else {
            editorRoot.addView(previewBox, SettingsKit.fullWidth().apply { setMargins(edge, 0, edge, activity.dp(10)) })
            editorRoot.addView(right, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        content.addView(editorRoot, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    // ---------------------------------------------------------------
    // Lifecycle, called by the settings activity
    // ---------------------------------------------------------------

    /**
     * The page was opened. Starts from what is stored, with a fresh undo list. After the phone was
     * turned, [state] is what [saveState] gave and [kept] what [keepSteps] gave, and the page is
     * back where it was.
     */
    fun onShown(state: String? = null, kept: Any? = null, tab: ThemeTab? = null) {
        if (released) return
        active = true
        current = loadThemeSpec(activity)
        night = activity.isNightMode()
        preview.rowDp = prefs.rowHeightDp()
        preview.landscapeRowDp = prefs.landscapeRowHeightDp()
        preview.applyRows(prefs)
        undo.clear()
        closePosition()
        val place = ThemeEditorPlace.decode(state)
        // The feel page is this editor with only its feel rows. The theme page starts on its home.
        feelOnly = tab == ThemeTab.FEEL
        if (tab != null) nav.selectTab(tab) else nav.goHome()
        homeScroll = 0
        if (place != null) {
            nav.restore(place)
            night = place.night
            panelChoice = PreviewPanel.values().firstOrNull { it.name == place.panel } ?: panelChoice
            expanded = place.expanded
        }
        if (kept is KeptSteps) {
            undo = kept.undo
            shelf.adoptPhotoSteps(kept.photos)
        }
        refreshAll()
        preview.setActive(true)
        if (place == null) {
            startAtTop()
            return
        }
        listScroll.post { listScroll.scrollTo(0, place.scroll) }
        if (place.positionOpen && imageAvailable(current.image(night), dir(), night)) openPosition()
    }

    /** Where the user is on the page, for [onShown] after the phone was turned. */
    fun saveState(): String = ThemeEditorPlace(
        tab = nav.tab.name,
        sections = nav.remembered().map { it.name },
        keyGroup = nav.keyGroup.name,
        panel = panelChoice.name,
        night = night,
        expanded = expanded,
        scroll = listScroll.scrollY,
        positionOpen = positionScreen != null,
        home = nav.home,
    ).encode()

    private class KeptSteps(val undo: ThemeUndoStack, val photos: Map<ThemeSpec, String>)

    /** The undo steps, and the photos that go with them. */
    fun keepSteps(): Any = KeptSteps(undo, shelf.photoSteps())

    /** The page was left. */
    fun onHidden() {
        // Saves a text that is still being typed.
        activity.currentFocus?.clearFocus()
        active = false
        onPaused()
    }

    /**
     * The activity paused. The bubble is its own window, so it comes down. Edits are saved as they
     * are made, so nothing is written here: a photo may be saved in the background just now.
     */
    fun onPaused() {
        if (released) return
        // The boxes are built again after a turn of the phone, so a text still being typed is saved now.
        if (activity.isChangingConfigurations) activity.currentFocus?.clearFocus()
        preview.setActive(false)
        positionScreen?.setActive(false)
    }

    fun onResumed() {
        if (released || !active) return
        val screen = positionScreen
        if (screen != null) screen.setActive(true) else preview.setActive(true)
    }

    /** True when back was used here: to close the position screen, or to return to the editor's home. */
    fun onBack(): Boolean {
        if (positionScreen != null) {
            closePosition()
            return true
        }
        if (feelOnly || nav.home) return false
        // Saves a text that is still being typed.
        activity.currentFocus?.clearFocus()
        nav.goHome()
        refreshAll()
        val back = homeScroll
        listScroll.scrollTo(0, back)
        listScroll.post { listScroll.scrollTo(0, back) }
        SettingsKit.slideIn(moving, entering = false)
        return true
    }

    fun release() {
        if (released) return
        released = true
        copyCancelled.set(true)
        dismissProgress()
        closePosition()
        shelf.release()
        pets.release()
        shopPictures.release()
        preview.release()
        if (AppearancePipeline.onActive === onImageBusy) AppearancePipeline.onActive = null
        if (AppearancePipeline.onIdle === onImageIdle) AppearancePipeline.onIdle = null
        if (AppearancePipeline.onPhotoApplied === onPhotoApplied) AppearancePipeline.onPhotoApplied = null
    }

    // ---------------------------------------------------------------
    // Editing
    // ---------------------------------------------------------------

    /** The settings pages wear the colors of the stored theme too. */
    private fun onStored() {
        (activity as? ImeSettingsActivity)?.wearTheme()
    }

    private fun persist(flush: Boolean) {
        prefs.setThemeSpec(current, flush)
        if (flush) onStored()
    }

    /** One change, one undo step. */
    private fun edit(rebuildList: Boolean = true, change: (ThemeSpec) -> ThemeSpec) {
        val before = current
        val after = change(before)
        if (after == before) return
        undo.record(before, after)
        current = after
        persist(flush = true)
        refreshPreview()
        refreshLegibility()
        if (rebuildList) {
            rebuildSections()
            rebuildList()
        }
        updateUndo()
    }

    private fun undoOnce() {
        val previous = undo.undo() ?: return
        shelf.beforeUndoTo(previous)
        current = previous
        persist(flush = true)
        refreshAll()
    }

    private fun updateUndo() {
        val can = undo.canUndo()
        undoButton.isEnabled = can
        undoButton.alpha = if (can) 1f else 0.4f
    }

    fun confirmReset() {
        AlertDialog.Builder(activity)
            .setMessage(R.string.theme_reset_message)
            .setPositiveButton(R.string.theme_reset_ok) { _, _ -> reset() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun reset() {
        copyCancelled.set(true)
        dismissProgress()
        AppearancePipeline.requestOfficialDelete(dir())
        prefs.setKeyboardTheme(KeyboardTheme.paper())
        prefs.resetThemeSpec(flush = true)
        current = prefs.themeSpec()
        onStored()
        undo.clear()
        refreshAll()
    }

    // ThemePositionHost

    override fun spec(): ThemeSpec = current

    override fun night(): Boolean = night

    override fun dir(): File = appearanceDir(activity)

    override fun rowDp(): Int = prefs.rowHeightDp()

    override fun landscapeRowDp(): Int = prefs.landscapeRowHeightDp()

    override fun beginStep() {
        undo.begin(current)
    }

    override fun setSpec(spec: ThemeSpec) {
        current = spec
        persist(flush = false)
    }

    override fun endStep() {
        undo.end(current)
        persist(flush = true)
        updateUndo()
    }

    override fun oneShot(change: (ThemeSpec) -> ThemeSpec) {
        val before = current
        val after = change(before)
        if (after == before) return
        undo.record(before, after)
        current = after
        persist(flush = true)
        updateUndo()
    }

    // ---------------------------------------------------------------
    // Refresh
    // ---------------------------------------------------------------

    private fun previewPanel(): PreviewPanel = if (nav.tab == ThemeTab.CANDIDATES) PreviewPanel.CANDIDATES else panelChoice

    private fun refreshAll() {
        rebuildTools()
        rebuildSections()
        rebuildList()
        refreshPreview()
        refreshLegibility()
        updateUndo()
    }

    private fun refreshPreview() {
        if (released) return
        preview.tapPlaysAnimation = nav.tab == ThemeTab.FEEL
        val idle = ThemeEditorRules.previewIdle(nav.tab, nav.section(current.shape))
        preview.bind(current, night, deviceLandscape, previewPanel(), expanded, dir(), idle)
    }

    private val panels = listOf(
        PreviewPanel.ZHUYIN to R.string.theme_panel_zhuyin,
        PreviewPanel.ENGLISH to R.string.theme_panel_english,
        PreviewPanel.NUMBER to R.string.theme_panel_number,
        PreviewPanel.SYMBOLS to R.string.theme_panel_symbols,
        PreviewPanel.EMOJI to R.string.theme_panel_emoji,
        PreviewPanel.HANDWRITING to R.string.theme_panel_handwriting,
        PreviewPanel.VOICE to R.string.theme_panel_voice,
    )

    private fun showPanel(index: Int) {
        panelChoice = panels[index].first
        rebuildTools()
        if (nav.home) rebuildList()
        refreshPreview()
    }

    /** The title, and beside it which keyboard the preview shows and which side is edited. */
    private fun rebuildTools() {
        onTitle(
            when {
                positionScreen != null -> R.string.theme_position_title
                nav.home -> R.string.menu_appearance
                nav.tab == ThemeTab.THEME -> sectionName(nav.section(current.shape) ?: ThemeSection.THEME_SHELF)
                else -> tabName(nav.tab)
            },
            when {
                positionScreen != null -> 0
                nav.home -> R.string.menu_appearance_asks
                nav.tab == ThemeTab.FEEL -> R.string.menu_feel_asks
                else -> 0
            },
        )
        tools.removeAllViews()
        // Placing a picture is about one side only, and has its own way to see portrait and landscape.
        undoButton.visibility = if (positionScreen == null) View.VISIBLE else View.GONE
        if (positionScreen != null) return
        // The home has the keyboards as a row of their own, and the candidate bar is on all of them.
        if (!nav.home && nav.tab != ThemeTab.CANDIDATES) {
            val size = activity.dp(SettingsKit.TARGET_DP)
            val shown = s(panels.first { it.first == panelChoice }.second)
            val pick = SettingsKit.iconButton(
                activity, R.id.theme_panel_pick, R.drawable.settings_ic_keyboard, activity.getString(R.string.theme_panel_pick, shown),
            )
            pick.setOnClickListener { openPanels(pick) }
            tools.addView(pick, LinearLayout.LayoutParams(size, size))
        }
        val full = listOf(s(R.string.theme_side_light), s(R.string.theme_side_dark))
        // Large text leaves no room for both words beside the title.
        val short = activity.resources.configuration.fontScale > LARGE_TEXT
        val sides = ThemeViews.segment(activity, if (short) full.map { it.take(1) } else full, if (night) 1 else 0, full) { index ->
            night = index == 1
            refreshAll()
        }
        tools.addView(sides, LinearLayout.LayoutParams(activity.dp(SIDES_DP), ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun openPanels(anchor: View) {
        PopupMenu(activity, anchor).apply {
            panels.forEachIndexed { index, (panel, name) ->
                menu.add(0, index, index, name).isChecked = panel == panelChoice
            }
            menu.setGroupCheckable(0, true, true)
            menu.findItem(panels.indexOfFirst { it.first == panelChoice })?.isChecked = true
            setOnMenuItemClickListener { item ->
                showPanel(item.itemId)
                true
            }
            show()
        }
    }

    private fun tabName(tab: ThemeTab): Int = when (tab) {
        ThemeTab.THEME -> R.string.theme_tab_theme
        ThemeTab.BACKGROUND -> R.string.theme_tab_background
        ThemeTab.KEYS -> R.string.theme_tab_keys
        ThemeTab.TEXT -> R.string.theme_tab_text
        ThemeTab.CANDIDATES -> R.string.theme_tab_candidates
        ThemeTab.FEEL -> R.string.menu_feel
    }

    private fun sectionName(section: ThemeSection): Int = when (section) {
        ThemeSection.THEME_SHELF -> R.string.theme_section_shelf
        ThemeSection.THEME_QUICK -> R.string.theme_section_quick
        ThemeSection.THEME_SHARE -> R.string.theme_section_share
        ThemeSection.BACKGROUND_IMAGE -> R.string.theme_section_image
        ThemeSection.BACKGROUND_PATTERN -> R.string.theme_section_pattern
        ThemeSection.BACKGROUND_FRAME -> R.string.theme_section_frame
        ThemeSection.KEYS_STYLE -> R.string.theme_section_key_style
        ThemeSection.KEYS_DEPTH -> R.string.theme_section_key_depth
        ThemeSection.KEYS_COLORS -> R.string.theme_section_key_colors
        ThemeSection.KEYS_BORDER -> R.string.theme_section_key_border
        ThemeSection.TEXT_FONT -> R.string.theme_section_font
        ThemeSection.TEXT_SIZE -> R.string.theme_section_size
        ThemeSection.TEXT_ZONES -> R.string.theme_section_zones
        ThemeSection.TEXT_HINTS -> R.string.theme_section_hints
        ThemeSection.CANDIDATES_STYLE -> R.string.theme_section_cand_style
        ThemeSection.CANDIDATES_COLORS -> R.string.theme_section_cand_colors
        ThemeSection.CANDIDATES_READING -> R.string.theme_section_cand_reading
        ThemeSection.CANDIDATES_TOOLS -> R.string.theme_section_cand_tools
        ThemeSection.FEEL_ANIMATION -> R.string.theme_section_animation
        ThemeSection.FEEL_VIBRATION -> R.string.theme_section_vibration
        ThemeSection.FEEL_SOUND -> R.string.theme_section_sound
    }

    private fun rebuildSections() {
        nav.fixTab(current.shape)
        sectionRow.removeAllViews()
        val sections = ThemeEditorRules.sections(nav.tab, current.shape)
        // Each part of the theme tab is a page of its own, and the feel rows are all on one page.
        val show = !nav.home && nav.tab != ThemeTab.THEME && nav.tab != ThemeTab.FEEL && sections.size > 1 && !typing
        sectionRow.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return
        sectionRow.addView(
            ThemeViews.tabBar(activity, sections.map { s(sectionName(it)) }, sections.indexOf(nav.section(current.shape))) { index ->
                nav.select(sections[index])
                rebuildSections()
                rebuildList()
                refreshPreview()
                startAtTop()
            },
        )
    }

    private fun startAtTop() {
        listScroll.scrollTo(0, 0)
        listScroll.post { listScroll.scrollTo(0, 0) }
    }

    /**
     * The phone's keyboard is up for a box in the list. Half the screen is gone, so what is not
     * needed while typing makes room, and the box is brought back into view.
     */
    fun setTyping(on: Boolean) {
        if (typing == on || released) return
        typing = on
        rebuildSections()
        // The space key's text shows on the preview. A theme code does not.
        if (!deviceLandscape) previewBox.visibility = if (on && nav.tab == ThemeTab.THEME) View.GONE else View.VISIBLE
        if (!on) return
        listScroll.post {
            val box = activity.currentFocus ?: return@post
            box.requestRectangleOnScreen(android.graphics.Rect(0, 0, box.width, box.height), true)
        }
    }

    /** Opens one page of the editor from its home, or another page from the preview. */
    private fun openPage(section: ThemeSection? = null, tab: ThemeTab? = null) {
        val before = nav.tab
        if (nav.home) homeScroll = listScroll.scrollY
        val slide = nav.home || before != (section?.tab ?: tab)
        if (section != null) nav.select(section) else if (tab != null) nav.selectTab(tab)
        refreshAll()
        startAtTop()
        if (slide) SettingsKit.slideIn(moving, entering = true)
    }

    private fun onPreviewTapped(target: PreviewTarget, group: KeyGroup?) {
        if (feelOnly) return
        val section = PreviewJump.section(target, nav.tab) ?: return
        // The tapped kind of key is chosen too, so the colors on show are the ones that were tapped.
        val picked = PreviewJump.keyGroup(target, group)
        val groupChanged = picked != null && picked != nav.keyGroup
        if (picked != null) nav.keyGroup = picked
        if (!groupChanged && !nav.home && nav.tab == section.tab && nav.section(current.shape) == section) return
        openPage(section)
    }

    private fun rebuildList() {
        val keep = listScroll.scrollY
        val rows = ChipScroller.places(page)
        page.removeAllViews()
        pickTile = null
        val section = nav.section(current.shape)
        addSceneNote()
        when {
            nav.home -> addHome()
            nav.tab == ThemeTab.FEEL ->
                for (part in ThemeEditorRules.sections(ThemeTab.FEEL, current.shape)) addSection(part, sectionName(part))
            section != null -> addSection(section, 0)
        }
        ChipScroller.restore(page, rows)
        listScroll.post { listScroll.scrollTo(0, keep) }
    }

    /** The options of these pages do nothing to a keyboard that a scene draws, so the page says so and offers the way back. */
    private fun addSceneNote() {
        val scene = Scenes.of(current.scene) ?: return
        if (nav.home || nav.tab == ThemeTab.THEME) return
        val sound = nav.tab == ThemeTab.FEEL
        val note = if (sound) R.string.theme_scene_feel_note else R.string.theme_scene_note
        page.addView(ThemeViews.note(activity, activity.getString(note, s(scene.title))), SettingsKit.fullWidth())
        if (sound) return
        page.addView(
            ThemeViews.button(activity, s(R.string.theme_scene_leave)) { edit { it.copy(scene = null) } },
            ThemeViews.inset(activity, top = 0),
        )
    }

    /** What the editor opens on: whole themes to pick from, and the parts that can be changed. */
    private fun addHome() {
        page.addView(
            ThemeViews.chipStrip(activity, panels.map { s(it.second) }, panels.indexOfFirst { it.first == panelChoice }) { showPanel(it) },
            SettingsKit.fullWidth().apply { bottomMargin = activity.dp(14) },
        )
        val edge = activity.dp(SettingsKit.EDGE_DP)
        fun put(part: View?) {
            if (part != null) page.addView(part, SettingsKit.fullWidth().apply { setMargins(edge, 0, edge, activity.dp(14)) })
        }
        if (Paid.hasShop) put(shop.news({ openShop(false) }) { rebuildList() })
        if (Scenes.all.isNotEmpty()) {
            addName(R.string.theme_home_scenes, gap = 0)
            shelf.addScenes(page)
            if (Paid.hasShop) put(shop.door { openShop(false) })
        }
        if (Pets.all.any { Paid.isOpen(it.id) }) {
            addName(R.string.pet_home, gap = if (Scenes.all.isEmpty()) 0 else 8)
            pets.add(page)
        }
        addName(R.string.theme_home_colors, gap = if (Scenes.all.isEmpty() && Pets.all.isEmpty()) 0 else 8)
        shelf.addColorSets(page)
        addName(R.string.theme_home_themes, gap = 8)
        shelf.addStrip(page)
        val shape = current.shape
        addGroup(R.string.theme_home_own, gap = 8) {
            link(R.id.theme_open_background, 0, R.string.theme_tab_background) { openPage(tab = ThemeTab.BACKGROUND) }.summary = s(
                when (shape.backgroundKind) {
                    BackgroundKind.IMAGE -> R.string.theme_kind_image
                    BackgroundKind.SOLID -> R.string.theme_kind_solid
                    BackgroundKind.GRADIENT -> R.string.theme_kind_gradient
                },
            )
            link(R.id.theme_open_keys, 0, R.string.theme_tab_keys) { openPage(tab = ThemeTab.KEYS) }.summary = layoutNames()[KeyLayout.values().indexOf(shape.keyLayout)]
            link(R.id.theme_open_text, 0, R.string.theme_tab_text) { openPage(tab = ThemeTab.TEXT) }.summary = fontNames()[LabelFont.values().indexOf(shape.labelFont)]
            link(R.id.theme_open_candidates, 0, R.string.theme_tab_candidates) { openPage(tab = ThemeTab.CANDIDATES) }.summary =
                candidateNames()[CandidateStyle.values().indexOf(shape.candidateStyle)]
        }
        addGroup(R.string.theme_home_whole, gap = SettingsKit.SECTION_GAP_DP) {
            link(R.id.theme_open_shelf, 0, R.string.theme_section_shelf) { openPage(ThemeSection.THEME_SHELF) }.summary = s(R.string.theme_home_shelf_note)
            link(R.id.theme_open_quick, 0, R.string.theme_section_quick) { openPage(ThemeSection.THEME_QUICK) }.summary = s(R.string.theme_home_quick_note)
            link(R.id.theme_open_share, 0, R.string.theme_section_share) { openPage(ThemeSection.THEME_SHARE) }.summary = s(R.string.theme_home_share_note)
            val reset = SettingsKit.textButton(activity, R.id.theme_reset, s(R.string.theme_reset), danger = true).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                textSize = SettingsKit.NAME_SP
                minimumHeight = activity.dp(56)
                setPadding(activity.dp(SettingsKit.ROW_PAD_DP), 0, activity.dp(SettingsKit.ROW_PAD_DP), 0)
                SettingsKit.rowBack(this)
                setOnClickListener { confirmReset() }
            }
            addView(reset, SettingsKit.fullWidth())
        }
        if (Paid.hasShop && Paid.mine.isNotEmpty()) {
            addGroup(R.string.shop_mine_section, gap = SettingsKit.SECTION_GAP_DP) {
                link(R.id.look_mine_row, 0, R.string.shop_mine) { openShop(true) }.summary = s(R.string.shop_mine_note)
            }
        }
    }

    /** The name of a group that is not on a card. */
    private fun addName(name: Int, gap: Int) {
        val edge = activity.dp(SettingsKit.EDGE_DP)
        page.addView(SettingsSection(activity, name), SettingsKit.fullWidth().apply { setMargins(edge, activity.dp(gap), edge, 0) })
    }

    private fun addGroup(name: Int, gap: Int, build: SettingsCard.() -> Unit) {
        val group = SettingsSection(activity, name)
        group.card(build)
        val edge = activity.dp(SettingsKit.EDGE_DP)
        page.addView(group, SettingsKit.fullWidth().apply { setMargins(edge, activity.dp(gap), edge, 0) })
    }

    /** The rows of [section] on one card, under [name] when the page has more than one section. */
    private fun addSection(section: ThemeSection, name: Int) {
        addGroup(name, gap = if (page.childCount == 0) 0 else SettingsKit.SECTION_GAP_DP) {
            // The tools only show while nothing is typed, so there are no candidates to open.
            if (section.tab == ThemeTab.CANDIDATES && section != ThemeSection.CANDIDATES_TOOLS) addView(expandRow(), SettingsKit.fullWidth())
            for (item in ThemeEditorRules.items(section, current.shape, nav.keyGroup)) {
                list = SettingsKit.column(activity)
                addView(list, SettingsKit.fullWidth())
                addItem(item)
            }
        }
    }

    /** Whether the preview shows the candidates closed or open. */
    private fun expandRow(): View = SettingsKit.column(activity).apply {
        addView(ThemeViews.heading(activity, s(R.string.theme_cand_preview)))
        addView(
            ThemeViews.chipRow(
                activity,
                listOf(s(R.string.theme_panel_collapse), s(R.string.theme_panel_expand)),
                if (expanded) 1 else 0,
            ) { index ->
                expanded = index == 1
                rebuildList()
                refreshPreview()
            },
        )
    }

    private fun layoutNames(): List<String> = listOf(
        s(R.string.theme_layout_split),
        s(R.string.theme_layout_joined),
        s(R.string.theme_layout_grid),
        s(R.string.theme_layout_cap),
        s(R.string.theme_layout_bare),
    )

    private fun fontNames(): List<String> = listOf(
        s(R.string.theme_font_sans),
        s(R.string.theme_font_round),
        s(R.string.theme_font_soft),
        s(R.string.theme_font_kai),
        s(R.string.theme_font_serif),
    )

    private fun candidateNames(): List<String> = listOf(
        s(R.string.theme_cand_style_chip),
        s(R.string.theme_cand_style_line),
        s(R.string.theme_cand_style_divider),
        s(R.string.theme_cand_style_plain),
    )

    // ---------------------------------------------------------------
    // Rows
    // ---------------------------------------------------------------

    private fun side() = current.side(night)

    private fun s(id: Int): String = activity.getString(id)

    private fun addItem(item: ThemeItem) {
        val shape = current.shape
        when (item) {
            ThemeItem.BACKGROUND_KIND -> {
                val kinds = listOf(BackgroundKind.IMAGE, BackgroundKind.SOLID, BackgroundKind.GRADIENT)
                list.addView(ThemeViews.heading(activity, s(R.string.theme_bg_kind)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(s(R.string.theme_kind_image), s(R.string.theme_kind_solid), s(R.string.theme_kind_gradient)),
                        kinds.indexOf(shape.backgroundKind),
                    ) { index ->
                        val ready = imageAvailable(current.image(night), dir(), night)
                        edit { ThemeEdits.setKind(it, night, kinds[index], ready) }
                    },
                )
            }
            ThemeItem.BACKGROUND_THUMBS -> addThumbnails()
            ThemeItem.BACKGROUND_ADJUST -> list.addView(
                ThemeViews.button(activity, s(R.string.theme_adjust_position)) { openPosition() },
                ThemeViews.inset(activity),
            )
            ThemeItem.BACKGROUND_COLOR -> addColor(R.string.theme_bg_color, side().background) { spec, c ->
                ThemeEdits.solidColor(spec, night, c)
            }
            ThemeItem.GRADIENT_TOP -> addColor(R.string.theme_gradient_top, side().background) { spec, c ->
                ThemeEdits.gradientTop(spec, night, c)
            }
            ThemeItem.GRADIENT_BOTTOM -> addColor(R.string.theme_gradient_bottom, side().backgroundEnd) { spec, c ->
                ThemeEdits.gradientBottom(spec, night, c)
            }
            ThemeItem.GRADIENT_ANGLE -> {
                val angles = GradientAngle.values().toList()
                list.addView(ThemeViews.heading(activity, s(R.string.theme_gradient_angle)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(
                            s(R.string.theme_gradient_vertical),
                            s(R.string.theme_gradient_diagonal),
                            s(R.string.theme_gradient_horizontal),
                        ),
                        angles.indexOf(shape.gradientAngle),
                    ) { index -> edit { ThemeEdits.gradientAngle(it, angles[index]) } },
                )
            }
            ThemeItem.DAILY_IMAGE -> list.addView(
                ThemeViews.switchRow(activity, s(R.string.theme_daily_image), shape.dailyImage, s(R.string.theme_daily_image_note)) { on ->
                    edit { ThemeEdits.dailyImage(it, on) }
                },
            )
            ThemeItem.PATTERN_KIND -> {
                val kinds = BackgroundPattern.values().toList()
                list.addView(ThemeViews.heading(activity, s(R.string.theme_pattern)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(
                            s(R.string.theme_pattern_none),
                            s(R.string.theme_pattern_dots),
                            s(R.string.theme_pattern_grid),
                            s(R.string.theme_pattern_stripes),
                            s(R.string.theme_pattern_snow),
                        ),
                        kinds.indexOf(shape.pattern),
                    ) { index -> edit { ThemeEdits.pattern(it, kinds[index]) } },
                )
            }
            ThemeItem.PATTERN_COLOR -> addColor(R.string.theme_pattern_color, side().patternColor) { spec, c ->
                ThemeEdits.patternColor(spec, night, c)
            }
            ThemeItem.PATTERN_PERCENT -> addSlider(
                R.string.theme_pattern_percent,
                BackgroundPatterns.PERCENT_MIN,
                BackgroundPatterns.PERCENT_MAX,
                shape.patternPercent,
                "%",
            ) { spec, v -> ThemeEdits.patternPercent(spec, v) }
            ThemeItem.PATTERN_SIZE -> addSlider(
                R.string.theme_pattern_size,
                BackgroundPatterns.SIZE_MIN_DP,
                BackgroundPatterns.SIZE_MAX_DP,
                shape.patternSizeDp,
                " dp",
            ) { spec, v -> ThemeEdits.patternSize(spec, v) }
            ThemeItem.DIM -> addSlider(R.string.theme_dim, 0, 80, shape.dimPercent, "%") { spec, v ->
                ThemeEdits.withShape(spec) { it.copy(dimPercent = v) }
            }
            ThemeItem.BLUR -> addSlider(R.string.theme_blur, 0, 12, shape.blur, "") { spec, v ->
                ThemeEdits.withShape(spec) { it.copy(blur = v) }
            }
            ThemeItem.KEY_THROUGH -> addSlider(R.string.theme_key_through, 0, 80, shape.keyThroughPercent, "%") { spec, v ->
                ThemeEdits.withShape(spec) { it.copy(keyThroughPercent = v) }
            }
            ThemeItem.WINDOW_ALPHA -> addSlider(R.string.theme_window_alpha, 0, 100, shape.windowAlphaPercent, "%") { spec, v ->
                ThemeEdits.withShape(spec) { it.copy(windowAlphaPercent = v) }
            }

            ThemeItem.FRAME_STYLE -> {
                list.addView(ThemeViews.heading(activity, s(R.string.theme_frame_style)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(s(R.string.theme_frame_none), s(R.string.theme_frame_edge)),
                        if (shape.frameEnabled) 1 else 0,
                    ) { index -> edit { ThemeEdits.withShape(it) { sh -> sh.copy(frameEnabled = index == 1) } } },
                )
            }
            ThemeItem.FRAME_THICKNESS -> addHalfDpSlider(R.string.theme_frame_thickness, 1, 10, shape.frameDp) { spec, dp ->
                ThemeEdits.withShape(spec) { it.copy(frameDp = dp) }
            }
            ThemeItem.FRAME_CORNER -> addSlider(R.string.theme_frame_corner, 0, 32, shape.frameCornerDp, " dp") { spec, v ->
                ThemeEdits.withShape(spec) { it.copy(frameCornerDp = v) }
            }
            ThemeItem.FRAME_COLOR -> addColor(R.string.theme_frame_color, side().frame) { spec, c ->
                ThemeEdits.frameColor(spec, night, c)
            }

            ThemeItem.KEY_PREVIEW_SWITCH -> list.addView(
                ThemeViews.switchRow(activity, s(R.string.key_preview_switch), prefs.keyPreviewEnabled()) { on ->
                    prefs.setKeyPreviewEnabled(on)
                },
            )
            ThemeItem.VIBRATION_SWITCH -> list.addView(
                ThemeViews.switchRow(activity, s(R.string.vibration_switch), prefs.vibrationEnabled()) { on ->
                    prefs.setVibrationEnabled(on)
                },
            )
            ThemeItem.VIBRATION_STRENGTH -> list.addView(
                ThemeViews.slider(
                    activity,
                    s(R.string.vibration_strength_label),
                    0,
                    KeyboardPreferences.VIBRATION_SCALE_MAX,
                    prefs.vibrationScale(),
                    describe = { activity.getString(R.string.percent, it) },
                    begin = {},
                    change = { v ->
                        prefs.setVibrationScale(v)
                        if (kotlin.math.abs(v - felt) >= VIBRATION_STEP) feel(v)
                    },
                    end = {
                        prefs.setVibrationScale(prefs.vibrationScale(), flush = true)
                        feel(prefs.vibrationScale())
                    },
                ),
            )

            ThemeItem.START_STYLE -> {
                val styles = StartingStyle.values().toList()
                list.addView(ThemeViews.heading(activity, s(R.string.theme_start_style)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(s(R.string.theme_start_paper), s(R.string.theme_start_ink)),
                        styles.indexOf(ThemeEdits.matchingStyle(current)),
                    ) { index -> edit { ThemeEdits.startingStyle(it, styles[index]) } },
                )
            }
            ThemeItem.KEY_LAYOUT -> {
                val layouts = KeyLayout.values().toList()
                val names = layoutNames()
                list.addView(ThemeViews.heading(activity, s(R.string.theme_key_layout)))
                list.addView(
                    ThemeViews.layoutPicker(activity, layouts, names, layouts.indexOf(shape.keyLayout), side()) { index ->
                        edit { ThemeEdits.keyLayout(it, layouts[index]) }
                    },
                )
            }
            ThemeItem.KEY_CORNER_KIND -> {
                val kinds = CornerKind.values().toList()
                list.addView(ThemeViews.heading(activity, s(R.string.theme_corner_kind)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(s(R.string.theme_corner_round), s(R.string.theme_corner_cut), s(R.string.theme_corner_leaf)),
                        kinds.indexOf(shape.cornerKind),
                    ) { index -> edit { ThemeEdits.cornerKind(it, kinds[index]) } },
                )
            }
            ThemeItem.KEY_GAP_X -> addSlider(
                R.string.theme_key_gap_x,
                0,
                ThemeShape.MAX_GAP_DP,
                if (shape.keyGapXDp < 0) KeyLook.DEFAULT_GAP_DP else shape.keyGapXDp,
                " dp",
            ) { spec, v -> ThemeEdits.withShape(spec) { it.copy(keyGapXDp = v) } }
            ThemeItem.KEY_GAP_Y -> addSlider(
                R.string.theme_key_gap_y,
                0,
                ThemeShape.MAX_GAP_DP,
                if (shape.keyGapYDp < 0) KeyLook.DEFAULT_GAP_DP else shape.keyGapYDp,
                " dp",
            ) { spec, v -> ThemeEdits.withShape(spec) { it.copy(keyGapYDp = v) } }
            ThemeItem.TONE_PILL -> {
                list.addView(ThemeViews.heading(activity, s(R.string.theme_tone_key)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(s(R.string.theme_tone_same), s(R.string.theme_tone_round)),
                        if (shape.tonePill) 1 else 0,
                    ) { index -> edit { ThemeEdits.withShape(it) { sh -> sh.copy(tonePill = index == 1) } } },
                )
            }
            ThemeItem.CAP_DEPTH -> addSlider(R.string.theme_cap_depth, 2, 9, shape.capDepthDp, " dp") { spec, v ->
                ThemeEdits.withShape(spec) { it.copy(capDepthDp = v) }
            }
            ThemeItem.KEY_SHADOW -> addSlider(R.string.theme_key_shadow, 0, 100, shape.keyShadowPercent, "%") { spec, v ->
                ThemeEdits.withShape(spec) { it.copy(keyShadowPercent = v) }
            }
            ThemeItem.KEY_GLOSS -> addSlider(R.string.theme_key_gloss, 0, 100, shape.keyGlossPercent, "%") { spec, v ->
                ThemeEdits.withShape(spec) { it.copy(keyGlossPercent = v) }
            }
            ThemeItem.KEY_BORDER_STYLE -> {
                val styles = listOf(KeyBorderStyle.NONE, KeyBorderStyle.FULL, KeyBorderStyle.BOTTOM)
                list.addView(ThemeViews.heading(activity, s(R.string.theme_key_border)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(s(R.string.theme_border_none), s(R.string.theme_border_full), s(R.string.theme_border_bottom)),
                        styles.indexOf(shape.keyBorderStyle),
                    ) { index -> edit { ThemeEdits.withShape(it) { sh -> sh.copy(keyBorderStyle = styles[index]) } } },
                )
            }
            ThemeItem.KEY_BORDER_THICKNESS -> addHalfDpSlider(R.string.theme_key_border_thickness, 1, 8, shape.keyBorderDp) { spec, dp ->
                ThemeEdits.withShape(spec) { it.copy(keyBorderDp = dp) }
            }
            ThemeItem.KEY_CORNER -> addSlider(R.string.theme_key_corner, 0, 20, shape.keyCornerDp, " dp") { spec, v ->
                ThemeEdits.withShape(spec) { it.copy(keyCornerDp = v) }
            }
            ThemeItem.KEY_BORDER_COLOR -> addColor(R.string.theme_key_border_color, side().keyBorder) { spec, c ->
                ThemeEdits.keyBorderColor(spec, night, c)
            }
            ThemeItem.KEY_COLOR -> addColor(R.string.theme_key_color, side().key) { spec, c ->
                ThemeEdits.keyColor(spec, night, c)
            }
            ThemeItem.ACTION_KEY_COLOR -> addColor(R.string.theme_action_key_color, side().keyAction) { spec, c ->
                ThemeEdits.actionKeyColor(spec, night, c)
            }
            ThemeItem.KEY_TEXT_COLOR -> addColor(R.string.theme_key_text_color, side().label) { spec, c ->
                ThemeEdits.keyTextColor(spec, night, c)
            }
            ThemeItem.KEY_GROUP -> {
                val groups = listOf(KeyGroup.LETTER, KeyGroup.TONE, KeyGroup.ACTION, KeyGroup.SPACE, KeyGroup.ENTER)
                list.addView(ThemeViews.heading(activity, s(R.string.theme_key_group)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(
                            s(R.string.theme_group_letter),
                            s(R.string.theme_group_tone),
                            s(R.string.theme_group_action),
                            s(R.string.theme_group_space),
                            s(R.string.theme_group_enter),
                        ),
                        groups.indexOf(nav.keyGroup),
                    ) { index ->
                        nav.keyGroup = groups[index]
                        rebuildList()
                    },
                )
            }
            ThemeItem.ACTION_LABEL_OWN -> list.addView(
                ThemeViews.switchRow(activity, s(R.string.theme_action_label_own), shape.actionLabelOwn) { on ->
                    edit { ThemeEdits.actionLabelOwn(it, on) }
                },
            )
            ThemeItem.ACTION_LABEL_COLOR -> addColor(R.string.theme_key_text_color, side().actionLabel) { spec, c ->
                ThemeEdits.actionLabelColor(spec, night, c)
            }
            ThemeItem.TONE_OWN -> list.addView(
                ThemeViews.switchRow(activity, s(R.string.theme_tone_own), shape.toneOwn) { on ->
                    edit { ThemeEdits.toneOwn(it, on) }
                },
            )
            ThemeItem.TONE_KEY_COLOR -> addColor(R.string.theme_key_color, side().toneKey) { spec, c ->
                ThemeEdits.toneKeyColor(spec, night, c)
            }
            ThemeItem.TONE_TEXT_COLOR -> addColor(R.string.theme_icon_text_color, side().toneLabel) { spec, c ->
                ThemeEdits.toneTextColor(spec, night, c)
            }
            ThemeItem.SPACE_OWN -> list.addView(
                ThemeViews.switchRow(activity, s(R.string.theme_space_own), shape.spaceOwn) { on ->
                    edit { ThemeEdits.spaceOwn(it, on) }
                },
            )
            ThemeItem.SPACE_KEY_COLOR -> addColor(R.string.theme_key_color, side().spaceKey) { spec, c ->
                ThemeEdits.spaceKeyColor(spec, night, c)
            }
            ThemeItem.SPACE_TEXT_COLOR -> addColor(R.string.theme_icon_text_color, side().spaceLabel) { spec, c ->
                ThemeEdits.spaceTextColor(spec, night, c)
            }
            ThemeItem.ENTER_OWN -> list.addView(
                ThemeViews.switchRow(activity, s(R.string.theme_enter_own), shape.enterOwn) { on ->
                    edit { ThemeEdits.enterOwn(it, on) }
                },
            )
            ThemeItem.ENTER_KEY_COLOR -> addColor(R.string.theme_key_color, side().enterKey) { spec, c ->
                ThemeEdits.enterKeyColor(spec, night, c)
            }
            ThemeItem.ENTER_TEXT_COLOR -> addColor(R.string.theme_icon_text_color, side().enterLabel) { spec, c ->
                ThemeEdits.enterTextColor(spec, night, c)
            }
            ThemeItem.ZONE_MODE -> {
                val modes = listOf(ZoneMode.OFF, ZoneMode.LABEL, ZoneMode.KEY)
                list.addView(ThemeViews.heading(activity, s(R.string.theme_zone_mode)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(s(R.string.theme_zone_off), s(R.string.theme_zone_label), s(R.string.theme_zone_key)),
                        modes.indexOf(shape.zoneMode),
                    ) { index -> edit { ThemeEdits.zoneMode(it, modes[index]) } },
                )
            }
            ThemeItem.ZONE_INITIAL -> addColor(R.string.theme_zone_initial, side().zoneInitial) { spec, c ->
                ThemeEdits.zoneColor(spec, night, 0, c)
            }
            ThemeItem.ZONE_MEDIAL -> addColor(R.string.theme_zone_medial, side().zoneMedial) { spec, c ->
                ThemeEdits.zoneColor(spec, night, 1, c)
            }
            ThemeItem.ZONE_FINAL -> addColor(R.string.theme_zone_final, side().zoneFinal) { spec, c ->
                ThemeEdits.zoneColor(spec, night, 2, c)
            }
            ThemeItem.ZONE_TONE -> addColor(R.string.theme_zone_tone, side().zoneTone) { spec, c ->
                ThemeEdits.zoneColor(spec, night, 3, c)
            }
            ThemeItem.LABEL_FONT -> {
                val fonts = LabelFont.values().toList()
                val names = fontNames()
                list.addView(ThemeViews.heading(activity, s(R.string.theme_label_font)))
                list.addView(
                    ThemeViews.fontRow(
                        activity,
                        names,
                        "ㄅㄆ",
                        fonts.map { KeyFonts.of(activity, KeyText.pick(it, shape.labelWeight)) },
                        fonts.indexOf(shape.labelFont),
                    ) { index -> edit { ThemeEdits.labelFont(it, fonts[index]) } },
                )
            }
            ThemeItem.LABEL_WEIGHT -> {
                list.addView(ThemeViews.heading(activity, s(R.string.theme_label_weight)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(s(R.string.theme_weight_regular), s(R.string.theme_weight_medium), s(R.string.theme_weight_bold)),
                        KeyText.WEIGHTS.indexOf(shape.labelWeight),
                    ) { index -> edit { ThemeEdits.labelWeight(it, KeyText.WEIGHTS[index]) } },
                )
            }
            ThemeItem.LABEL_BACKING -> {
                val backings = LabelBacking.values().toList()
                list.addView(ThemeViews.heading(activity, s(R.string.theme_label_backing)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(s(R.string.theme_backing_none), s(R.string.theme_backing_shadow), s(R.string.theme_backing_outline)),
                        backings.indexOf(shape.labelBacking),
                    ) { index -> edit { ThemeEdits.labelBacking(it, backings[index]) } },
                )
            }
            ThemeItem.LABEL_SP -> addSlider(R.string.theme_label_sp, KeyText.LABEL_SP_MIN, KeyText.LABEL_SP_MAX, shape.labelSp, " sp") { spec, v ->
                ThemeEdits.withShape(spec) { it.copy(labelSp = v) }
            }
            ThemeItem.TONE_SP -> addSlider(
                R.string.theme_tone_sp,
                KeyText.TONE_SP_MIN,
                KeyText.TONE_SP_MAX,
                if (shape.toneSp == KeyText.TONE_UNSET) KeyText.TONE_SP_SHOWN else shape.toneSp,
                " sp",
            ) { spec, v -> ThemeEdits.withShape(spec) { it.copy(toneSp = v) } }
            ThemeItem.ICON_DP -> addSlider(
                R.string.theme_icon_dp,
                KeyText.ICON_DP_MIN,
                KeyText.ICON_DP_MAX,
                if (shape.iconDp == KeyText.ICON_UNSET) KeyText.ICON_DP_SHOWN else shape.iconDp,
                " dp",
            ) { spec, v -> ThemeEdits.withShape(spec) { it.copy(iconDp = v) } }
            ThemeItem.LABEL_ALIGN -> {
                val aligns = LabelAlign.values().toList()
                list.addView(ThemeViews.heading(activity, s(R.string.theme_label_align)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(s(R.string.theme_align_center), s(R.string.theme_align_top), s(R.string.theme_align_top_left)),
                        aligns.indexOf(shape.labelAlign),
                    ) { index -> edit { ThemeEdits.labelAlign(it, aligns[index]) } },
                )
            }
            ThemeItem.CORNER_HINT -> {
                val hints = CornerHint.values().toList()
                list.addView(ThemeViews.heading(activity, s(R.string.theme_corner_hint)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(s(R.string.theme_hint_none), s(R.string.theme_hint_qwerty)),
                        hints.indexOf(shape.cornerHint),
                    ) { index -> edit { ThemeEdits.cornerHint(it, hints[index]) } },
                )
            }
            ThemeItem.SPACE_TEXT -> {
                val own = shape.spaceText
                list.addView(ThemeViews.heading(activity, s(R.string.theme_space_shows)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(s(R.string.theme_space_icon), s(R.string.theme_space_words), s(R.string.theme_space_blank)),
                        when {
                            own == null -> 0
                            own.isEmpty() -> 2
                            else -> 1
                        },
                    ) { index ->
                        edit { ThemeEdits.spaceText(it, listOf(null, s(R.string.theme_space_first_words), "")[index]) }
                    },
                )
                if (!own.isNullOrEmpty()) {
                    list.addView(
                        ThemeViews.textRow(
                            activity,
                            s(R.string.theme_space_text),
                            own,
                            KeyText.SPACE_TEXT_MAX,
                            s(R.string.theme_space_text_reset),
                            // Leaving the box can happen while the list is being rebuilt, so this must not rebuild it.
                            onCommit = { text ->
                                edit(rebuildList = false) { ThemeEdits.spaceText(it, KeyText.cleanSpaceText(text)) }
                            },
                            onReset = { edit { ThemeEdits.spaceText(it, null) } },
                        ),
                    )
                }
            }
            ThemeItem.KEY_ANIMATION -> {
                addAnimations(
                    R.string.appearance_animation_label,
                    listOf(
                        KeyAnimation.NONE to R.string.appearance_animation_none,
                        KeyAnimation.POP to R.string.appearance_animation_pop,
                        KeyAnimation.RIPPLE to R.string.appearance_animation_ripple,
                        KeyAnimation.FLASH to R.string.appearance_animation_flash,
                        KeyAnimation.SINK to R.string.appearance_animation_sink,
                        KeyAnimation.GLOW to R.string.appearance_animation_glow,
                    ),
                )
                addAnimations(
                    R.string.appearance_animation_flying,
                    listOf(
                        KeyAnimation.SNOW to R.string.appearance_animation_snow,
                        KeyAnimation.PETAL to R.string.appearance_animation_petal,
                        KeyAnimation.LEAF to R.string.appearance_animation_leaf,
                        KeyAnimation.DANDELION to R.string.appearance_animation_dandelion,
                        KeyAnimation.BUBBLE to R.string.appearance_animation_bubble,
                        KeyAnimation.SPLASH to R.string.appearance_animation_splash,
                        KeyAnimation.STAR to R.string.appearance_animation_star,
                        KeyAnimation.FIREWORK to R.string.appearance_animation_firework,
                        KeyAnimation.CONFETTI to R.string.appearance_animation_confetti,
                    ),
                )
                if (!ValueAnimator.areAnimatorsEnabled()) {
                    list.addView(ThemeViews.note(activity, s(R.string.appearance_animation_system_off)))
                }
            }
            ThemeItem.EFFECT_COLOR -> {
                val name = s(R.string.theme_effect_color)
                val color = side().effectColor
                list.addView(
                    ThemeViews.colorRow(activity, name, color) {
                        ThemeColorPicker.show(activity, name, color, themeColors()) { picked ->
                            edit { ThemeEdits.effectColor(it, night, picked) }
                            preview.post { preview.playAnimationSample() }
                        }
                    },
                )
            }
            ThemeItem.EFFECT_SPEED -> addSlider(
                R.string.theme_effect_speed,
                KeyEffects.SPEED_MIN,
                KeyEffects.SPEED_MAX,
                shape.effectSpeedPercent,
                "%",
                onDone = { preview.post { preview.playAnimationSample() } },
            ) { spec, v -> ThemeEdits.effectSpeed(spec, v) }
            ThemeItem.KEY_SOUND -> {
                val sounds = KeySound.values().toList()
                list.addView(ThemeViews.heading(activity, s(R.string.theme_key_sound)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(
                            s(R.string.theme_sound_none),
                            s(R.string.theme_sound_wood),
                            s(R.string.theme_sound_drop),
                            s(R.string.theme_sound_typewriter),
                        ),
                        sounds.indexOf(shape.keySound),
                    ) { index ->
                        edit { ThemeEdits.keySound(it, sounds[index]) }
                        preview.post { preview.playSoundSample() }
                    },
                )
            }
            ThemeItem.KEY_SOUND_VOLUME -> addSlider(
                R.string.theme_key_sound_volume,
                KeyEffects.VOLUME_MIN,
                KeyEffects.VOLUME_MAX,
                shape.keySoundVolume,
                "%",
                onDone = { preview.post { preview.playSoundSample() } },
            ) { spec, v -> ThemeEdits.keySoundVolume(spec, v) }

            ThemeItem.CANDIDATE_BAR_MODE -> {
                list.addView(ThemeViews.heading(activity, s(R.string.theme_cand_bar)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(s(R.string.theme_cand_follow), s(R.string.theme_cand_own)),
                        if (shape.candidateBarOwn) 1 else 0,
                    ) { index -> edit { ThemeEdits.candidateBarOwn(it, index == 1) } },
                )
            }
            ThemeItem.CANDIDATE_BAR_COLOR -> addColor(R.string.theme_cand_bar_color, side().candidateBar) { spec, c ->
                ThemeEdits.candidateBarColor(spec, night, c)
            }
            ThemeItem.CANDIDATE_SELECTED -> addColor(R.string.theme_cand_selected, side().candidateSelected) { spec, c ->
                ThemeEdits.candidateSelected(spec, night, c)
            }
            ThemeItem.CANDIDATE_UNSELECTED -> addColor(R.string.theme_cand_unselected, side().candidateUnselected) { spec, c ->
                ThemeEdits.candidateUnselected(spec, night, c)
            }
            ThemeItem.CANDIDATE_TEXT -> addColor(R.string.theme_cand_text, side().candidateText) { spec, c ->
                ThemeEdits.candidateText(spec, night, c)
            }
            ThemeItem.CANDIDATE_STYLE -> {
                val styles = CandidateStyle.values().toList()
                list.addView(ThemeViews.heading(activity, s(R.string.theme_cand_style)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        candidateNames(),
                        styles.indexOf(shape.candidateStyle),
                    ) { index -> edit { ThemeEdits.candidateStyle(it, styles[index]) } },
                )
            }
            ThemeItem.CANDIDATE_BAR_DP -> addSlider(
                R.string.theme_cand_bar_dp,
                CandidateLook.BAR_MIN_DP,
                CandidateLook.BAR_MAX_DP,
                if (shape.candidateBarDp == CandidateLook.BAR_UNSET) CandidateRules.STOCK_BAR_DP else shape.candidateBarDp,
                " dp",
            ) { spec, v -> ThemeEdits.candidateBarDp(spec, v) }
            ThemeItem.CANDIDATE_SP -> addSlider(
                R.string.theme_cand_sp,
                CandidateLook.SP_MIN,
                CandidateLook.SP_MAX,
                shape.candidateSp,
                " sp",
            ) { spec, v -> ThemeEdits.candidateSp(spec, v) }
            ThemeItem.CANDIDATE_FIRST_BIG -> list.addView(
                ThemeViews.switchRow(activity, s(R.string.theme_cand_first_big), shape.candidateFirstBig) { on ->
                    edit { ThemeEdits.candidateFirstBig(it, on) }
                },
            )
            ThemeItem.CANDIDATE_CORNER -> addSlider(
                R.string.theme_cand_corner,
                0,
                CandidateLook.CORNER_MAX_DP,
                shape.candidateCornerDp,
                " dp",
            ) { spec, v -> ThemeEdits.candidateCorner(spec, v) }
            ThemeItem.READING_PLACE -> {
                val places = ReadingPlace.values().toList()
                list.addView(ThemeViews.heading(activity, s(R.string.theme_reading_place)))
                list.addView(
                    ThemeViews.chipRow(
                        activity,
                        listOf(
                            s(R.string.theme_reading_bubble),
                            s(R.string.theme_reading_bar),
                            s(R.string.theme_reading_off),
                        ),
                        places.indexOf(shape.readingPlace),
                    ) { index -> edit { ThemeEdits.readingPlace(it, places[index]) } },
                )
            }
            ThemeItem.BUBBLE_OWN -> list.addView(
                ThemeViews.switchRow(activity, s(R.string.theme_bubble_own), shape.bubbleOwn) { on ->
                    edit { ThemeEdits.bubbleOwn(it, on) }
                },
            )
            ThemeItem.BUBBLE_FILL -> addColor(R.string.theme_bubble_fill, side().bubbleFill) { spec, c ->
                ThemeEdits.bubbleFill(spec, night, c)
            }
            ThemeItem.BUBBLE_TEXT -> addColor(R.string.theme_bubble_text, side().bubbleText) { spec, c ->
                ThemeEdits.bubbleText(spec, night, c)
            }
            ThemeItem.IDLE_TOOLS -> addIdleTools(shape.idleTools)
            ThemeItem.SHELF -> shelf.addShelf(list)
            ThemeItem.QUICK_COLOR -> shelf.addColor(list)
            ThemeItem.QUICK_PICTURE -> shelf.addPicture(list)
            ThemeItem.QUICK_RANDOM -> shelf.addRandom(list)
            ThemeItem.QUICK_MIRROR -> shelf.addMirror(list)
            ThemeItem.SHARE_COPY -> shelf.addCopy(list)
            ThemeItem.SHARE_PASTE -> shelf.addPaste(list)
            ThemeItem.CANDIDATE_THROUGH -> addSlider(R.string.theme_cand_through, 0, 80, shape.candidateThroughPercent, "%") { spec, v ->
                ThemeEdits.withShape(spec) { it.copy(candidateThroughPercent = v) }
            }
        }
    }

    private fun addColor(label: Int, color: Int, apply: (ThemeSpec, Int) -> ThemeSpec) {
        val name = s(label)
        list.addView(
            ThemeViews.colorRow(activity, name, color) {
                ThemeColorPicker.show(activity, name, color, themeColors()) { picked ->
                    edit { apply(it, picked) }
                }
            },
        )
    }

    /** The colors this side uses now, for the swatches in the color dialog. */
    private fun themeColors(): List<Int> {
        val side = side()
        return listOf(
            side.background,
            side.backgroundEnd,
            side.key,
            side.keyAction,
            side.label,
            side.hint,
            side.keyBorder,
            side.frame,
            side.candidateBar,
            side.candidateSelected,
            side.candidateUnselected,
            side.candidateText,
        )
    }

    /** One group of animations under its own [title]. The chosen one is marked in the group that has it. */
    private fun addAnimations(title: Int, choices: List<Pair<KeyAnimation, Int>>) {
        list.addView(ThemeViews.heading(activity, activity.getString(title)))
        list.addView(
            ThemeViews.chipRow(
                activity,
                choices.map { activity.getString(it.second) },
                choices.indexOfFirst { it.first == current.shape.animation },
            ) { index ->
                edit { ThemeEdits.animation(it, choices[index].first) }
                preview.post { preview.playAnimationSample() }
            },
        )
    }

    private fun addSlider(
        label: Int,
        min: Int,
        max: Int,
        value: Int,
        unit: String,
        onDone: (() -> Unit)? = null,
        apply: (ThemeSpec, Int) -> ThemeSpec,
    ) {
        list.addView(
            ThemeViews.slider(
                activity,
                s(label),
                min,
                max,
                value,
                describe = { "$it$unit" },
                begin = { undo.begin(current) },
                change = { v ->
                    current = apply(current, v)
                    persist(flush = false)
                    refreshPreview()
                    refreshLegibility()
                },
                end = {
                    undo.end(current)
                    persist(flush = true)
                    updateUndo()
                    onDone?.invoke()
                },
            ),
        )
    }

    /**
     * Every tool as a row that is tapped to add or take away. The number says the place in the bar.
     * The theme switch moves to the next saved theme, or the next built-in one when none is saved.
     */
    private fun addIdleTools(chosen: List<IdleTool>) {
        list.addView(ThemeViews.heading(activity, s(R.string.theme_idle_tools)))
        list.addView(ThemeViews.note(activity, s(R.string.theme_idle_tools_note)).apply { setPadding(paddingLeft, 0, paddingRight, 0) })
        val names = IdleTool.values().map { s(idleToolName(it)) }
        val labels = IdleTool.values().mapIndexed { i, tool ->
            val place = chosen.indexOf(tool)
            if (place >= 0) "${place + 1}. ${names[i]}" else names[i]
        }
        val row = FlowRow(activity)
        IdleTool.values().forEachIndexed { index, tool ->
            // Chosen tools are selected chips, so a screen reader says so.
            row.addView(ThemeViews.chip(activity, labels[index], tool in chosen) { edit { ThemeEdits.toggleIdleTool(it, tool) } })
        }
        list.addView(row, ThemeViews.inset(activity, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun idleToolName(tool: IdleTool): Int = when (tool) {
        IdleTool.EMOJI -> R.string.idle_tool_emoji
        IdleTool.HANDWRITING -> R.string.idle_tool_handwriting
        IdleTool.VOICE -> R.string.idle_tool_voice
        IdleTool.CLIPBOARD -> R.string.idle_tool_clipboard
        IdleTool.SETTINGS -> R.string.idle_tool_settings
        IdleTool.HIDE -> R.string.idle_tool_hide
        IdleTool.SWITCH_THEME -> R.string.idle_tool_switch_theme
    }

    /** One click, so the strength can be felt while the slider moves. */
    private fun feel(percent: Int) {
        felt = percent
        preview.playVibrationSample(percent)
    }

    /** Thickness in steps of half a dp. The slider counts the steps. */
    private fun addHalfDpSlider(label: Int, min: Int, max: Int, dp: Float, apply: (ThemeSpec, Float) -> ThemeSpec) {
        list.addView(
            ThemeViews.slider(
                activity,
                s(label),
                min,
                max,
                (dp * 2f).toInt().coerceIn(min, max),
                describe = { "${it / 2f} dp" },
                begin = { undo.begin(current) },
                change = { v ->
                    current = apply(current, v / 2f)
                    persist(flush = false)
                    refreshPreview()
                },
                end = {
                    undo.end(current)
                    persist(flush = true)
                    updateUndo()
                },
            ),
        )
    }

    // ---------------------------------------------------------------
    // Pictures
    // ---------------------------------------------------------------

    private fun addThumbnails() {
        list.addView(ThemeViews.heading(activity, s(R.string.theme_bg_photos)))
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(activity.dp(SettingsKit.ROW_PAD_DP), activity.dp(10), activity.dp(8), activity.dp(14))
        }
        val chosen = current.image(night).presetId
        val names = mapOf(
            "snow" to s(R.string.theme_preset_snow),
            "coast" to s(R.string.theme_preset_coast),
            "cloudsea" to s(R.string.theme_preset_cloudsea),
            "tea" to s(R.string.theme_preset_tea),
            "bokeh" to s(R.string.theme_preset_bokeh),
        )
        for (id in PRESET_IMAGE_IDS) {
            val name = names[id] ?: id
            row.addView(thumbnailTile(id, name, selected = chosen == id), tileParams())
        }
        val own = TextView(activity).apply {
            text = s(R.string.theme_preset_own)
            textSize = 14f
            gravity = Gravity.CENTER
            toned(TonePart.TEXT) { setTextColor(it.text) }
            background = ThemeViews.selectedFill(activity, chosen == null)
            ThemeViews.markSelected(this, chosen == null)
            isClickable = true
            isFocusable = true
            isEnabled = AppearancePipeline.isIdle()
            contentDescription = s(R.string.theme_preset_own)
            setOnClickListener { pickPhoto() }
        }
        pickTile = own
        row.addView(own, tileParams())
        list.addView(ChipScroller(activity, "pictures").apply { addView(row) })
    }

    private fun tileParams() = LinearLayout.LayoutParams(activity.dp(TILE_DP), activity.dp(TILE_DP)).apply {
        setMargins(0, 0, activity.dp(8), 0)
    }

    private fun thumbnailTile(id: String, name: String, selected: Boolean): View {
        val frame = FrameLayout(activity).apply {
            background = ThemeViews.selectedFill(activity, selected)
            clipToOutline = true
            foreground = if (selected) ThemeViews.ring(activity) else null
            ThemeViews.markSelected(this, selected)
            isClickable = true
            isFocusable = true
            contentDescription = name
            setOnClickListener { edit { ThemePresets.apply(it, id) } }
        }
        val image = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        frame.addView(image, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val path = presetAssetPath(id, night)
        val cached = thumbs[path]
        if (cached != null) {
            image.setImageBitmap(cached)
        } else {
            image.tag = path
            ThemeImageInfo.loadThumbnail(activity, BackdropSource.Asset(path), THUMB_EDGE) { bitmap ->
                if (bitmap == null || released) return@loadThumbnail
                thumbs[path] = bitmap
                if (image.tag == path) image.setImageBitmap(bitmap)
            }
        }
        return frame
    }

    private fun openPosition() {
        if (positionScreen != null || released) return
        val screen = ThemeImagePositionScreen(activity, this) { closePosition() }
        positionScreen = screen
        rebuildTools()
        editorRoot.visibility = View.GONE
        preview.setActive(false)
        content.addView(screen.view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        screen.open()
    }

    private fun closePosition() {
        val screen = positionScreen ?: return
        positionScreen = null
        screen.setActive(false)
        screen.release()
        content.removeView(screen.view)
        editorRoot.visibility = View.VISIBLE
        if (!released) {
            refreshAll()
            if (active) preview.setActive(true)
        }
    }

    // Own photo import

    @Suppress("DEPRECATION")
    private fun pickPhoto() {
        if (!AppearancePipeline.isIdle()) return
        val intent = if (Build.VERSION.SDK_INT >= 33) {
            Intent(MediaStore.ACTION_PICK_IMAGES)
        } else {
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        activity.startActivityForResult(intent, photoRequestCode)
    }

    /** The system picker returned [uri]. The photo is for the side being edited. */
    fun onPhotoPicked(uri: android.net.Uri) {
        if (!AppearancePipeline.isIdle() || activity.isFinishing || released) return
        val forNight = night
        val gen = System.currentTimeMillis()
        copyCancelled.set(false)
        AppearancePipeline.beginGeneration(gen)
        val dir = appearanceDir(activity)
        val incoming = File(dir, "incoming-$gen")
        val ok = File(dir, "incoming-$gen.ok")
        showProgress()
        Thread({
            val result = try {
                activity.contentResolver.openInputStream(uri)?.use { input ->
                    copyAppearanceStream(input, incoming, ok, copyCancelled)
                } ?: CopyResult.CANCELLED
            } catch (_: Throwable) {
                CopyResult.CANCELLED
            }
            if (result == CopyResult.COPIED) {
                // The marker says which side the photo is for, in case the app is restarted midway.
                try {
                    ok.writeText(if (forNight) PHOTO_SIDE_DARK else PHOTO_SIDE_LIGHT)
                } catch (_: Exception) {
                    // Without it the photo goes to the day side.
                }
            } else {
                incoming.delete()
                ok.delete()
                File(dir, "abandoned-$gen").apply {
                    parentFile?.mkdirs()
                    if (!exists()) createNewFile()
                }
            }
            activity.runOnUiThread {
                if (result == CopyResult.COPIED) {
                    dismissProgress()
                    AppearancePipeline.finish(gen, activity.applicationContext)
                } else {
                    if (result == CopyResult.TOO_LARGE && !activity.isDestroyed) {
                        Toast.makeText(activity, R.string.appearance_image_too_large, Toast.LENGTH_SHORT).show()
                    }
                    dismissProgress()
                    AppearancePipeline.dropGeneration(gen, dir)
                }
            }
        }, "fskeyboard-appearance-copy").start()
    }

    /** The pipeline saved the photo and pointed the stored theme at it. Take that in, then place it. */
    private fun photoApplied(appliedNight: Boolean) {
        if (released) return
        val before = current
        val after = prefs.themeSpec()
        undo.record(before, after)
        current = after
        night = appliedNight
        onStored()
        refreshAll()
        if (active) openPosition()
    }

    private fun showProgress() {
        if (progressDialog?.isShowing == true) return
        val dialog = AlertDialog.Builder(activity)
            .setMessage(R.string.appearance_image_reading)
            .setCancelable(false)
            .create()
        progressDialog = dialog
        dialog.show()
    }

    private fun dismissProgress() {
        val dialog = progressDialog ?: return
        progressDialog = null
        if (dialog.isShowing) dialog.dismiss()
    }

    // ---------------------------------------------------------------
    // Clarity
    // ---------------------------------------------------------------

    /**
     * The colors behind the keyboard on one side. A picture is read once on a worker thread; until
     * it is ready the plain color stands in, and the row is refreshed when the thumbnail arrives.
     */
    private fun samplesFor(side: Boolean): List<Int> = samplesFor(current, side)

    private fun samplesFor(spec: ThemeSpec, side: Boolean): List<Int> {
        val source = themeBackdropSource(spec, side, dir())
        var image: List<Int>? = null
        if (source != null) {
            image = ThemeImageInfo.cachedSamples(source)
            if (image == null) {
                ThemeImageInfo.requestSamples(activity, source) { if (!released) refreshLegibility() }
            }
        }
        return ThemeSamples.of(spec, side, image)
    }

    /** [spec] repaired on both sides, with the colors of the picture behind the keys taken into account. */
    private fun legibleBoth(spec: ThemeSpec): ThemeSpec {
        val light = ThemeLegibilityCheck.fix(spec, false, samplesFor(spec, false), samplesFor(spec, true))
        return ThemeLegibilityCheck.fix(light, true, samplesFor(light, true), samplesFor(light, false))
    }

    private fun refreshLegibility() {
        if (released) return
        val issue = ThemeLegibilityCheck.issue(current, night, samplesFor(night))
        legibilityText.text = when (issue) {
            LegibilityIssue.NONE -> s(R.string.theme_legibility_ok)
            LegibilityIssue.KEYS -> s(R.string.theme_legibility_bad_keys)
            LegibilityIssue.CANDIDATES -> s(R.string.theme_legibility_bad_candidates)
            LegibilityIssue.BOTH -> s(R.string.theme_legibility_bad_both)
        }
        legibilityFix.visibility = if (issue.ok) View.GONE else View.VISIBLE
        // The row only takes room when there is something to say.
        legibilityBox.visibility = if (issue.ok) View.GONE else View.VISIBLE
    }

    private fun fixLegibility() {
        val mine = samplesFor(night)
        val other = samplesFor(!night)
        edit { ThemeLegibilityCheck.fix(it, night, mine, other) }
    }

    private companion object {
        const val TILE_DP = 76
        const val SIDES_DP = 104
        const val LARGE_TEXT = 1.15f
        const val PREVIEW_SHARE = 0.3f
        const val THUMB_EDGE = 160

        /** How far the vibration slider moves between two clicks. */
        const val VIBRATION_STEP = 8

    }
}
