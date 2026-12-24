package com.fskeyboard.ime.emoji

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.keyboard.EnterChoice
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyIcon
import com.fskeyboard.ime.keyboard.KeyIcons
import com.fskeyboard.ime.keyboard.KeyboardHeight
import com.fskeyboard.ime.keyboard.KeyboardLayouts
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.KeyboardView
import com.fskeyboard.ime.keyboard.PlacedKey
import com.fskeyboard.ime.ui.BackgroundSpacing
import com.fskeyboard.ime.ui.BuiltinTheme
import com.fskeyboard.ime.ui.PanelColors
import com.fskeyboard.ime.ui.PanelLook
import com.fskeyboard.ime.ui.ResolvedKeyboard
import com.fskeyboard.ime.ui.ThemedPanel
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.isNightMode

/**
 * Emoji keyboard, as tall as the letter keyboard's key area. From the top: the search and the
 * categories, the emoji, which scroll, and a row of real keys. History is category 0; an empty history opens on the
 * first catalog category. The first key leaves for the letter keyboard named by [returnBase].
 */
internal class EmojiKeyboardView(context: Context) : FrameLayout(context), ThemedPanel {

    var rowHeightDp: Int = KeyboardHeight.DEFAULT_ROW_DP
        set(value) {
            val next = KeyboardHeight.clamp(value)
            if (field == next) return
            field = next
            requestLayout()
        }

    var landscapeRowDp: Int = KeyboardHeight.DEFAULT_LANDSCAPE_ROW_DP
        set(value) {
            val next = KeyboardHeight.clampLandscape(value)
            if (field == next) return
            field = next
            requestLayout()
        }

    /**
     * Letter keyboard the first key returns to.
     * Zhuyin shows 注. English shows ABC.
     */
    var returnBase: KeyboardMode = KeyboardMode.ZHUYIN
        set(value) {
            if (field == value) return
            field = value
            placeKeys()
        }

    /** What Enter shows for the field that is open. */
    var enterChoice: EnterChoice = EnterChoice()
        set(value) {
            if (field == value) return
            field = value
            placeKeys()
        }

    var onPick: ((String) -> Unit)? = null
    var onLongPressRemove: ((String) -> Unit)? = null
    var onExit: (() -> Unit)? = null

    /** The magnifier before the categories. */
    var onSearch: () -> Unit = {}

    /** The next time this shows it is still on the page it was left on, as after a search. */
    var keepPage: Boolean = false

    /** Space, delete and Enter. They do to the text what the same keys do on every other keyboard. */
    var onKey: (KeyAction) -> Unit = {}

    /** Dims the emoji while the space bar moves the cursor, the way the candidates are. */
    var faded: Boolean = false
        set(value) {
            field = value
            column.alpha = if (value) FADED_ALPHA else 1f
        }

    /** Panel colors from the theme. Stock until the keyboard hands over the resolved ones. */
    var colors: PanelColors = PanelColors.stock(isNightMode())
        set(value) {
            if (field == value) return
            field = value
            applyColors()
        }

    private var keyLook: ResolvedKeyboard = stockLook(isNightMode())

    /**
     * Draws the bottom row and the effects over the emoji. What the keys do while they are held, like
     * delete and the cursor on the space bar, is wired by the keyboard, the same as on its own keys.
     */
    val keys = KeyboardView(context).apply {
        placed = emptyList()
        backdropOutside = true
        vibrationEnabled = false
        keyPreviewEnabled = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setMode(KeyboardMode.EMOJI)
        applyAppearance(keyLook, isNightMode())
        onKey = { action -> act(action) }
    }

    private val catalog: List<EmojiCategory> = EmojiCatalog.load(context)
    private var history: List<String> = emptyList()
    private var currentCategory = 0

    /** The width the emoji are laid out for. The screen's until this view is measured. */
    private var gridWidth = resources.displayMetrics.widthPixels

    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val tabScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        isFocusable = false
        isFocusableInTouchMode = false
    }
    private val searchTab = TabView(context, KeyIcon.SEARCH).apply {
        contentDescription = context.getString(R.string.emoji_search)
        setOnClickListener { onSearch() }
    }
    private val tabs = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val tabRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val grid = GridLayout(context).apply { useDefaultMargins = false }
    private val gridScroll = ScrollView(context).apply {
        isVerticalScrollBarEnabled = true
        isFillViewport = false
        isFocusable = false
        isFocusableInTouchMode = false
        overScrollMode = OVER_SCROLL_IF_CONTENT_SCROLLS
    }

    /** One empty view for each key. It holds the key's place, and a screen reader finds the key there. */
    private val keyRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }

    init {
        tabScroll.addView(tabs, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        tabRow.addView(searchTab, LinearLayout.LayoutParams(dp(SEARCH_TAB_DP), LayoutParams.MATCH_PARENT))
        tabRow.addView(tabScroll, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        gridScroll.addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        for (spec in rowSpecs()) {
            val place = View(context)
            place.setOnClickListener { press(keyRow.indexOfChild(place)) }
            keyRow.addView(place, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, spec.weight))
        }
        column.addView(tabRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(TAB_ROW_DP)))
        column.addView(gridScroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        column.addView(keyRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0))
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(keys, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        applyColors()
    }

    private fun rowSpecs() = KeyboardLayouts.emojiRow(returnBase, enterChoice)

    override fun applyLook(look: PanelLook) {
        // An unchanged theme sends no look of its own. The keys then look like the letter keyboard's do.
        val next = look.keys ?: stockLook(look.night)
        val changed = keyLook != next
        keyLook = next
        keys.applyAppearance(next, look.night)
        if (colors != look.colors) colors = look.colors else if (changed) applyColors()
    }

    private fun stockLook(night: Boolean): ResolvedKeyboard = BuiltinTheme.PAPER.spec().resolved(night, null)

    private fun applyColors() {
        setBackgroundColor(colors.surface)
        val side = sideSpace()
        tabRow.setPadding(side, 0, side, 0)
        gridScroll.setPadding(side, 0, side, 0)
        // The same margin the rows of the letter keyboard keep.
        keyRow.setPadding(side + dp(3), 0, side + dp(3), 0)
        rebuild()
        requestLayout()
    }

    private fun isLandscape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** The theme's space beside the keys, the same as on the letter keyboard. */
    private fun sideSpace(): Int = BackgroundSpacing.sidePx(
        keyLook.sidePaddingDp,
        resources.displayMetrics.density,
        landscape = isLandscape(),
    )

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Landscape has no space beside the keys.
        applyColors()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        placeKeys()
    }

    /** Hands the keys to [keys], where the row was laid out. The outer ones can be hit up to the edge. */
    private fun placeKeys() {
        val specs = rowSpecs()
        val names = listOf(R.string.emoji_key_back, R.string.emoji_key_space, R.string.emoji_key_delete, R.string.emoji_key_enter)
        for (index in specs.indices) keyRow.getChildAt(index).contentDescription = context.getString(names[index])
        if (width == 0 || keyRow.height == 0) return
        keys.placed = specs.mapIndexed { index, spec ->
            val place = keyRow.getChildAt(index)
            val cell = Rect(0, 0, place.width, place.height)
            offsetDescendantRectToMyCoords(place, cell)
            val hit = RectF(cell)
            if (index == 0) hit.left = 0f
            if (index == specs.lastIndex) hit.right = width.toFloat()
            PlacedKey(spec, RectF(cell), hit)
        }
    }

    private fun act(action: KeyAction) {
        if (action is KeyAction.SetMode) onExit?.invoke() else onKey(action)
    }

    /** A screen reader's click on a key. A finger never gets here, [keys] is over it. */
    private fun press(index: Int) {
        val action = rowSpecs()[index].action
        val delete = action == KeyAction.Backspace
        if (delete) keys.onDeletePress()
        act(action)
        if (delete) keys.onDeleteRelease()
    }

    /**
     * [items] are the used emoji, the last one first. Using one from the open history page only
     * changes the order, and the page keeps the order it has until it is opened again: an emoji must
     * not move away from the finger that is typing it several times.
     */
    fun setHistory(items: List<String>) {
        if (items == history) return
        val reordered = items.size == history.size && items.toSet() == history.toSet()
        history = items
        if (visibility == VISIBLE && currentCategory == 0 && reordered) return
        // Another category stays put, so a history update does not jump the scroll.
        if (visibility != VISIBLE || currentCategory == 0) {
            rebuild()
            if (visibility == VISIBLE) gridScroll.scrollTo(0, 0)
        }
    }

    override fun setVisibility(visibility: Int) {
        val becomingVisible = visibility == VISIBLE && this.visibility != VISIBLE
        super.setVisibility(visibility)
        if (becomingVisible && !keepPage) showOpeningCategory()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val metrics = resources.displayMetrics
        val landscape = isLandscape()
        val height = panelHeightPx(
            landscape = landscape,
            rowDp = rowHeightDp,
            landscapeRowDp = landscapeRowDp,
            screenHeightPx = metrics.heightPixels,
            density = metrics.density,
        )
        keyRow.layoutParams.height = emojiKeyRowPx(height, landscape)
        tabRow.layoutParams.height = dp(if (landscape) LANDSCAPE_TAB_ROW_DP else TAB_ROW_DP)
        if (width > 0 && width != gridWidth) {
            gridWidth = width
            rebuild()
        }
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(width, height)
    }

    private fun showOpeningCategory() {
        currentCategory = emojiOpeningCategory(history.isEmpty(), categories().size)
        rebuild()
        gridScroll.scrollTo(0, 0)
        tabScroll.scrollTo(0, 0)
    }

    private fun categories(): List<EmojiCategory> =
        listOf(EmojiCategory(EmojiCatalog.HISTORY_ID, history)) + catalog

    private fun rebuild() {
        val cats = categories()
        currentCategory = currentCategory.coerceIn(0, cats.lastIndex)
        buildTabs(cats)
        showCategory(currentCategory, cats)
    }

    private fun buildTabs(cats: List<EmojiCategory>) {
        if (tabs.childCount != cats.size) {
            tabs.removeAllViews()
            cats.forEachIndexed { index, cat ->
                val tab = TabView(context, emojiTabIcon(cat.id))
                tab.contentDescription = context.getString(emojiTabName(cat.id))
                tab.minimumWidth = dp(TAB_MIN_WIDTH_DP)
                tab.setOnClickListener {
                    if (currentCategory == index) return@setOnClickListener
                    currentCategory = index
                    rebuild()
                    gridScroll.scrollTo(0, 0)
                }
                tabs.addView(tab, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT, 1f))
            }
        }
        searchTab.show(open = false, colors)
        for (index in cats.indices) {
            (tabs.getChildAt(index) as TabView).show(index == currentCategory, colors)
        }
    }

    private fun showCategory(index: Int, cats: List<EmojiCategory>) {
        currentCategory = index
        val cat = cats[index]
        grid.removeAllViews()
        val space = gridWidth - 2 * sideSpace()
        val columns = emojiColumns(space, resources.displayMetrics.density)
        val margin = dp(1)
        val cellSize = space / columns - 2 * margin
        if (cellSize <= 0) return
        grid.columnCount = columns
        if (cat.items.isEmpty()) {
            val empty = TextView(context).apply {
                text = context.getString(R.string.emoji_no_history)
                textSize = 15f
                gravity = Gravity.CENTER
                setPadding(0, dp(40), 0, 0)
                setTextColor(colors.emojiTab)
            }
            val ep = GridLayout.LayoutParams()
            ep.width = 0
            ep.height = GridLayout.LayoutParams.WRAP_CONTENT
            ep.columnSpec = GridLayout.spec(0, columns, 1f)
            grid.addView(empty, ep)
            return
        }
        cat.items.forEach { emoji ->
            val cell = EmojiCell(context, emoji, cellSize).apply {
                setOnClickListener {
                    onPick?.invoke(emoji)
                    showPick(this)
                }
                // Elsewhere a long press has nothing to do, and the emoji is typed when the finger lifts.
                if (index == 0) {
                    setOnLongClickListener {
                        onLongPressRemove?.invoke(emoji)
                        true
                    }
                }
            }
            val col = grid.childCount % columns
            val row = grid.childCount / columns
            val params = GridLayout.LayoutParams(GridLayout.spec(row), GridLayout.spec(col))
            params.width = cellSize
            params.height = cellSize
            params.setMargins(margin, margin, margin, margin)
            grid.addView(cell, params)
        }
    }

    /** An emoji has no key face, so it gets the sound and what floats above the keys: snow and glow. */
    private fun showPick(cell: View) {
        keys.playKeySound()
        if (!cell.isAttachedToWindow || cell.width == 0) return
        val at = Rect(0, 0, cell.width, cell.height)
        offsetDescendantRectToMyCoords(cell, at)
        keys.playFloating(RectF(at))
    }

    private companion object {
        const val TAB_ROW_DP = 40
        const val LANDSCAPE_TAB_ROW_DP = 34

        /** Narrow enough for every category to be in sight on a phone, beside the magnifier. */
        const val TAB_MIN_WIDTH_DP = 29
        const val SEARCH_TAB_DP = 36
        const val FADED_ALPHA = 0.35f
    }

    /** One category: its line icon, on a soft plate of the same color while it is the open one. */
    private class TabView(context: Context, private val icon: KeyIcon) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val box = RectF()
        private var ink = 0

        fun show(open: Boolean, colors: PanelColors) {
            isSelected = open
            ink = if (open) colors.emojiTabSelected else colors.emojiTab
            invalidate()
        }

        /** Its smallest width, unless the row has room to share out. */
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val exact = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY
            val width = if (exact) MeasureSpec.getSize(widthMeasureSpec) else suggestedMinimumWidth
            setMeasuredDimension(width, MeasureSpec.getSize(heightMeasureSpec))
        }

        override fun onDraw(canvas: Canvas) {
            box.set(0f, 0f, width.toFloat(), height.toFloat())
            if (isSelected) {
                val halfWidth = minOf(dp(PLATE_DP), width) / 2f
                val halfHeight = minOf(dp(PLATE_DP), height) / 2f
                paint.style = Paint.Style.FILL
                paint.color = (ink and 0x00FFFFFF) or (PLATE_ALPHA shl 24)
                canvas.drawRoundRect(
                    box.centerX() - halfWidth, box.centerY() - halfHeight, box.centerX() + halfWidth, box.centerY() + halfHeight,
                    dp(10).toFloat(), dp(10).toFloat(), paint,
                )
            }
            KeyIcons.draw(canvas, icon, box, ink, paint, scale = dp(ICON_DP) / minOf(box.width(), box.height()))
        }

        private companion object {
            const val PLATE_DP = 34
            const val PLATE_ALPHA = 0x26
            const val ICON_DP = 22
        }
    }

    /**
     * One emoji. Taps and long presses are the ones of every Android view, so a hold only counts while
     * the finger is down on the cell, and a scroll takes both away.
     */
    private class EmojiCell(context: Context, val emoji: String, val cellSize: Int) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

        init {
            minimumWidth = cellSize
            minimumHeight = cellSize
            contentDescription = emoji
            // The theme decides what is heard, and the keyboard's own setting what is felt.
            isSoundEffectsEnabled = false
            isHapticFeedbackEnabled = false
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            paint.textSize = cellSize * 0.55f
            paint.color = 0xFF222222.toInt()
            val baseline = height / 2f - (paint.ascent() + paint.descent()) / 2f
            canvas.drawText(emoji, width / 2f, baseline, paint)
        }
    }
}
