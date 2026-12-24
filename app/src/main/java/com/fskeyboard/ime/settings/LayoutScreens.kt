package com.fskeyboard.ime.settings

import android.app.Activity
import android.app.AlertDialog
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.fskeyboard.ime.R
import com.fskeyboard.ime.keyboard.ComputerKey
import com.fskeyboard.ime.keyboard.ComputerKeyMap
import com.fskeyboard.ime.keyboard.KeyboardHeight
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.KeyboardView
import com.fskeyboard.ime.keyboard.SwipeDirection
import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.appearanceDir
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.isNightMode
import com.fskeyboard.ime.ui.loadThemeSpec

/** How tall the keyboard is and which keys it has. The preview above shows each change at once. */
internal class LayoutScreen(
    activity: Activity,
    prefs: KeyboardPreferences,
    onBack: () -> Unit,
    openDirections: () -> Unit,
) : SettingsScreen(activity, prefs) {
    private val landscape = SettingsKit.isLandscape(activity)
    private var panel = PreviewPanel.ZHUYIN
    private val preview = ThemePreview(activity).apply {
        id = R.id.keyboard_preview
        virtualWidthPx = activity.resources.displayMetrics.widthPixels
        if (!landscape) maxHeightPx = (activity.resources.displayMetrics.heightPixels * PREVIEW_SHARE).toInt()
        setActive(false)
    }
    private lateinit var tall: SettingsSlider
    private lateinit var wide: SettingsSlider
    private lateinit var directions: SettingsLink

    override val view = SettingsPageView(activity, R.id.page_keyboard, s(R.string.menu_keyboard), onBack)

    init {
        view.aside(
            FrameLayout(activity).apply {
                setBackgroundResource(R.drawable.settings_card)
                clipToOutline = true
                addView(preview)
            },
        )
        view.section(R.string.settings_group_size) {
            card {
                tall = slider(
                    R.id.keyboard_height, R.string.keyboard_height_label, 0,
                    KeyboardHeight.MIN_ROW_DP..KeyboardHeight.MAX_ROW_DP, KeyboardHeight.DEFAULT_ROW_DP, prefs.rowHeightDp(),
                    describe = { s(R.string.keyboard_height_value, KeyboardHeight.percentOfDefault(it)) },
                    onMove = {
                        prefs.setRowHeightDp(it)
                        refresh()
                    },
                    onDone = { prefs.setRowHeightDp(it, flush = true) },
                )
                wide = slider(
                    R.id.keyboard_landscape_height, R.string.keyboard_landscape_height_label, R.string.keyboard_landscape_height_summary,
                    KeyboardHeight.MIN_LANDSCAPE_ROW_DP..KeyboardHeight.MAX_LANDSCAPE_ROW_DP,
                    KeyboardHeight.DEFAULT_LANDSCAPE_ROW_DP, prefs.landscapeRowHeightDp(),
                    describe = { s(R.string.keyboard_landscape_height_value, KeyboardHeight.landscapePercent(it)) },
                    onMove = {
                        prefs.setLandscapeRowHeightDp(it)
                        refresh()
                    },
                    onDone = { prefs.setLandscapeRowHeightDp(it, flush = true) },
                )
            }
        }
        view.section(R.string.settings_group_layout) {
            card {
                switch(
                    R.id.zhuyin_computer_layout_switch, R.string.zhuyin_computer_layout_switch,
                    R.string.zhuyin_computer_layout_summary, prefs.zhuyinComputerLayout(),
                ) {
                    prefs.setZhuyinComputerLayout(it)
                    refresh(PreviewPanel.ZHUYIN)
                }
                switch(
                    R.id.latin_top_number_row_switch, R.string.latin_top_number_row_switch,
                    R.string.latin_top_number_row_summary, prefs.latinTopNumberRow(),
                ) {
                    prefs.setLatinTopNumberRow(it)
                    refresh(PreviewPanel.ENGLISH)
                }
                switch(R.id.full_width_switch, R.string.full_width_switch, R.string.full_width_summary, prefs.fullWidthSymbols()) {
                    prefs.setFullWidthSymbols(it)
                }
            }
        }
        view.section(R.string.settings_group_shortcuts) {
            card {
                switch(
                    R.id.latin_computer_keys_switch, R.string.latin_computer_keys_switch,
                    R.string.latin_computer_keys_summary, prefs.computerKeys(),
                ) {
                    prefs.setComputerKeys(it)
                    refresh(PreviewPanel.ENGLISH)
                }
                directions = link(R.id.computer_keys_row, 0, R.string.computer_keys_row) { openDirections() }
            }
        }
    }

    override fun onShown() {
        tall.value = prefs.rowHeightDp()
        wide.value = prefs.landscapeRowHeightDp()
        directions.summary = s(
            if (prefs.computerKeyMap().encode() == ComputerKeyMap.DEFAULT.encode()) R.string.computer_keys_row_default else R.string.computer_keys_row_own,
        )
        refresh(PreviewPanel.ZHUYIN)
    }

    private fun refresh(show: PreviewPanel = panel) {
        panel = show
        directions.visibility = if (prefs.computerKeys()) View.VISIBLE else View.GONE
        preview.rowDp = prefs.rowHeightDp()
        preview.landscapeRowDp = prefs.landscapeRowHeightDp()
        preview.applyRows(prefs)
        preview.bind(loadThemeSpec(activity), activity.isNightMode(), landscape, show, false, appearanceDir(activity))
    }

    override fun release() = preview.release()

    private companion object {
        /** The tallest keyboard still leaves the slider that made it so in view. */
        const val PREVIEW_SHARE = 0.45f
    }
}

/** What a slide from an English key sends: pick a key, then a direction. */
internal class DirectionsScreen(activity: Activity, prefs: KeyboardPreferences, onBack: () -> Unit) : SettingsScreen(activity, prefs) {
    private var map = prefs.computerKeyMap()
    private var letter: Char? = null
    private val pads = linkedMapOf<SwipeDirection, Button>()
    private val center: TextView = SettingsKit.name(activity, "").apply {
        gravity = Gravity.CENTER
        textSize = 24f
        minHeight = activity.dp(PAD_DP)
    }
    private val keyboard = KeyboardView(activity).apply {
        vibrationEnabled = false
        keyPreviewEnabled = false
        computerMap = map
        computerKeys = true
        setMode(KeyboardMode.LATIN)
    }

    override val view = SettingsPageView(activity, R.id.page_directions, s(R.string.computer_keys_title), onBack)

    init {
        keyboard.onLetterPick = { picked ->
            letter = picked
            keyboard.markedLetter = picked
            refresh()
        }
        val board = ScrollThroughLayout(activity).apply {
            setBackgroundResource(R.drawable.settings_card)
            clipToOutline = true
            addView(keyboard, SettingsKit.fullWidth())
        }
        view.aside(board, scrolls = true)
        val pad = GridLayout(activity).apply {
            id = R.id.computer_key_pad
            columnCount = 3
        }
        DIRECTIONS.forEachIndexed { index, direction ->
            val cell: View = if (direction == null) center else padButton(direction)
            val params = GridLayout.LayoutParams(GridLayout.spec(index / 3, 1, GridLayout.FILL), GridLayout.spec(index % 3, 1, 1f))
            params.width = 0
            params.height = GridLayout.LayoutParams.WRAP_CONTENT
            val gap = activity.dp(4)
            params.setMargins(gap, gap, gap, gap)
            pad.addView(cell, params)
        }
        view.section(R.string.computer_keys_group) {
            addView(pad, SettingsKit.fullWidth())
            note(R.string.computer_key_editor_hint)
            addView(
                SettingsKit.tonalButton(activity, R.id.computer_key_reset, s(R.string.computer_key_reset)).apply {
                    setOnClickListener { askReset() }
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = activity.dp(14)
                },
            )
        }
        view.section(R.string.computer_keys_how_title) { note(R.string.computer_keys_how) }
    }

    private fun padButton(direction: SwipeDirection): Button =
        SettingsKit.tonalButton(activity, View.NO_ID, "").apply {
            setBackgroundResource(R.drawable.settings_button_card)
            setTextColor(activity.getColor(R.color.settings_text))
            minHeight = activity.dp(PAD_DP)
            setPadding(activity.dp(4), activity.dp(4), activity.dp(4), activity.dp(4))
            setOnClickListener { choose(direction) }
            pads[direction] = this
        }

    override fun onShown() {
        map = prefs.computerKeyMap()
        keyboard.computerMap = map
        keyboard.rowHeightDp = prefs.rowHeightDp()
        keyboard.latinTopNumberRow = prefs.latinTopNumberRow()
        val spec = loadThemeSpec(activity)
        // Only the keys take the theme here. The picture and see-through keys belong to the previews.
        val plain = spec.copy(
            shape = spec.shape.copy(backgroundKind = BackgroundKind.SOLID, windowAlphaPercent = 100, keyThroughPercent = 0),
        )
        val night = activity.isNightMode()
        keyboard.applyAppearance(plain.resolved(night, null), night)
        refresh()
    }

    private fun face(token: Char): String = if (token == ComputerKeyMap.DELETE) "⌫" else token.uppercaseChar().toString()

    private fun refresh() {
        val picked = letter
        center.text = picked?.let { face(it) } ?: "?"
        center.contentDescription = if (picked == null) s(R.string.computer_key_pick_letter) else s(R.string.computer_key_letter, face(picked))
        val swipes = picked?.let { map.swipes(it) }.orEmpty()
        for ((direction, button) in pads) button.text = "${direction.arrow}\n${swipes[direction]?.label ?: "—"}"
    }

    private fun choose(direction: SwipeDirection) {
        val picked = letter
        if (picked == null) {
            Toast.makeText(activity, R.string.computer_key_pick_letter, Toast.LENGTH_SHORT).show()
            return
        }
        val keys = ComputerKey.values()
        val items = ArrayList<String>(keys.size + 1)
        items += s(R.string.computer_key_clear)
        for (key in keys) {
            val owner = map.owner(key)
            items += if (owner == null || owner.letter == picked) {
                key.label
            } else {
                s(R.string.computer_key_used, key.label, face(owner.letter), owner.direction.arrow)
            }
        }
        AlertDialog.Builder(activity)
            .setTitle(s(R.string.computer_key_assign_title, face(picked), direction.arrow))
            .setItems(items.toTypedArray()) { _, which ->
                if (which == 0) {
                    update(map.clear(picked, direction))
                    return@setItems
                }
                val key = keys[which - 1]
                val owner = map.owner(key)
                if (owner != null && owner.letter != picked) {
                    val taken = s(R.string.computer_key_taken, key.label, face(owner.letter), owner.direction.arrow)
                    Toast.makeText(activity, taken, Toast.LENGTH_SHORT).show()
                    return@setItems
                }
                map.assign(picked, direction, key)?.let { update(it) }
            }
            .show()
    }

    private fun askReset() {
        AlertDialog.Builder(activity)
            .setMessage(R.string.computer_key_reset_ask)
            .setPositiveButton(R.string.computer_key_reset) { _, _ -> update(ComputerKeyMap.DEFAULT) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun update(next: ComputerKeyMap) {
        map = next
        prefs.setComputerKeyMap(next)
        keyboard.computerMap = next
        refresh()
    }

    private companion object {
        const val PAD_DP = 64
        val DIRECTIONS: List<SwipeDirection?> = listOf(
            SwipeDirection.UP_LEFT, SwipeDirection.UP, SwipeDirection.UP_RIGHT,
            SwipeDirection.LEFT, null, SwipeDirection.RIGHT,
            SwipeDirection.DOWN_LEFT, SwipeDirection.DOWN, SwipeDirection.DOWN_RIGHT,
        )
    }
}
