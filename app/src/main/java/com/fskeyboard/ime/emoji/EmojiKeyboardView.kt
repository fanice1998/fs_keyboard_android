package com.fskeyboard.ime.emoji

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.fskeyboard.ime.keyboard.KeyboardHeight
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyRole
import com.fskeyboard.ime.keyboard.KeySpec
import com.fskeyboard.ime.keyboard.KeyboardView
import com.fskeyboard.ime.keyboard.PlacedKey
import com.fskeyboard.ime.ui.BackgroundSpacing
import com.fskeyboard.ime.ui.KeyFonts
import com.fskeyboard.ime.ui.PanelLook
import com.fskeyboard.ime.ui.ResolvedKeyboard
import com.fskeyboard.ime.ui.ThemedPanel
import com.fskeyboard.ime.ui.PanelColors
import com.fskeyboard.ime.ui.setPanelKeyFill
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.isNightMode

/**
 * Emoji keyboard. The grid scrolls inside the letter keyboard's key-area
 * height, and the category bar stays at the bottom. History is category 0;
 * an empty history opens on the first catalog category. The bottom-left key
 * leaves for the letter keyboard named by [returnBase].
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
     * Letter keyboard the bottom-left key returns to.
     * Zhuyin shows 注. English shows ABC.
     */
    var returnBase: KeyboardMode = KeyboardMode.ZHUYIN
        set(value) {
            field = value
            if (!::returnKey.isInitialized) return
            returnKey.text = emojiReturnLabel(value)
            if (keyLook != null && returnKey.width > 0) placeReturnKey()
        }

    var onPick: ((String) -> Unit)? = null
    var onLongPressRemove: ((String) -> Unit)? = null
    var onExit: (() -> Unit)? = null

    /** Panel colors from the theme. Stock until the keyboard hands over the resolved ones. */
    var colors: PanelColors = PanelColors.stock(isNightMode())
        set(value) {
            if (field == value) return
            field = value
            applyColors()
        }

    /** The look of the keys, for the return key. Null draws it the way it was before themes. */
    private var keyLook: ResolvedKeyboard? = null

    /** Draws the return key and the effects over the emoji once the theme was changed. */
    private val keys = KeyboardView(context).apply {
        placed = emptyList()
        backdropOutside = true
        vibrationEnabled = false
        keyPreviewEnabled = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = GONE
        onKey = { onExit?.invoke() }
    }

    private val catalog: List<EmojiCategory>
    private var history: List<String>
    private var currentCategory = 0

    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val gridScroll: ScrollView
    private lateinit var grid: GridLayout
    private val catBar: LinearLayout
    private val bottomBar: LinearLayout
    private lateinit var returnKey: TextView
    private var cellSize = 0

    init {
        setBackgroundColor(colors.emojiBackground)

        catalog = EmojiCatalog.load(context)
        history = emptyList()

        grid = GridLayout(context).apply {
            columnCount = 8
            useDefaultMargins = false
        }
        gridScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            isFillViewport = false
            isFocusable = false
            isFocusableInTouchMode = false
            overScrollMode = OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        gridScroll.addView(
            grid,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        column.addView(gridScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        returnKey = TextView(context).apply {
            text = emojiReturnLabel(returnBase)
            textSize = 16f
            gravity = Gravity.CENTER
            minWidth = dp(48)
            val padH = dp(12)
            val padV = dp(8)
            setPadding(padH, padV, padH, padV)
            setTextColor(colors.text)
            setPanelKeyFill(colors)
            setOnClickListener { onExit?.invoke() }
        }
        val catScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFocusable = false
            isFocusableInTouchMode = false
        }
        catBar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        catScroll.addView(catBar)
        val bottom = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
        }
        bottom.addView(
            returnKey,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(4) },
        )
        bottom.addView(
            catScroll,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        column.addView(
            bottom,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )
        bottomBar = bottom
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(keys, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        rebuild()
    }

    override fun applyLook(look: PanelLook) {
        val changed = keyLook != look.keys
        keyLook = look.keys
        look.keys?.let { keys.applyAppearance(it, look.night) }
        if (colors != look.colors) colors = look.colors else if (changed) applyColors()
    }

    private fun applyColors() {
        setBackgroundColor(colors.emojiBackground)
        if (!::returnKey.isInitialized) return
        val themed = keyLook != null
        keys.visibility = if (themed) VISIBLE else GONE
        // Themed, [keys] draws the key over this view, which stays for its place and for a screen reader.
        returnKey.setTextColor(if (themed) Color.TRANSPARENT else colors.text)
        if (themed) returnKey.background = null else returnKey.setPanelKeyFill(colors)
        returnKey.minimumHeight = if (themed) dp(THEMED_KEY_DP) else 0
        returnKey.minWidth = dp(if (themed) THEMED_KEY_WIDTH_DP else 48)
        val side = sideSpace()
        gridScroll.setPadding(side, 0, side, 0)
        val edge = if (themed) side + dp(3) else 0
        bottomBar.setPadding(edge, 0, edge, 0)
        rebuild()
        requestLayout()
    }

    private fun isLandscape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** The theme's space beside the keys, the same as on the letter keyboard. */
    private fun sideSpace(): Int = BackgroundSpacing.sidePx(
        keyLook?.sidePaddingDp ?: 0,
        resources.displayMetrics.density,
        landscape = isLandscape(),
    )

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Landscape has no space beside the keys.
        if (keyLook != null) applyColors()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (keyLook != null) placeReturnKey()
    }

    private fun placeReturnKey() {
        val cell = Rect(0, 0, returnKey.width, returnKey.height)
        offsetDescendantRectToMyCoords(returnKey, cell)
        val spec = KeySpec(returnKey.text.toString(), KeyAction.SetMode(returnBase), role = KeyRole.ACTION)
        keys.placed = listOf(PlacedKey(spec, RectF(cell)))
    }

    fun setHistory(items: List<String>) {
        if (items == history) return
        history = items
        // Another category stays put, so a history update does not jump the scroll.
        if (visibility != VISIBLE || currentCategory == 0) {
            rebuild()
            if (visibility == VISIBLE) gridScroll.scrollTo(0, 0)
        }
    }

    override fun setVisibility(visibility: Int) {
        val becomingVisible = visibility == VISIBLE && this.visibility != VISIBLE
        super.setVisibility(visibility)
        if (becomingVisible && ::grid.isInitialized) showOpeningCategory()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val metrics = resources.displayMetrics
        val height = panelHeightPx(
            landscape = isLandscape(),
            rowDp = rowHeightDp,
            landscapeRowDp = landscapeRowDp,
            screenHeightPx = metrics.heightPixels,
            density = metrics.density,
        )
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
    }

    private fun categories(): List<EmojiCategory> =
        listOf(EmojiCategory(EmojiCatalog.HISTORY_ID, EmojiCatalog.HISTORY_LABEL, history)) + catalog

    private fun rebuild() {
        if (!::grid.isInitialized) return
        val cats = categories()
        currentCategory = currentCategory.coerceIn(0, cats.lastIndex)
        buildCategoryBar(cats)
        showCategory(currentCategory, cats)
    }

    private fun buildCategoryBar(cats: List<EmojiCategory>) {
        catBar.removeAllViews()
        cats.forEachIndexed { index, cat ->
            val tv = TextView(context).apply {
                text = cat.label
                textSize = 13f
                keyLook?.text?.takeUnless { it.isStock }?.let { typeface = KeyFonts.forText(context, it, cat.label) }
                gravity = Gravity.CENTER
                val pad = dp(10)
                setPadding(pad, pad / 2, pad, pad / 2)
                setTextColor(if (index == currentCategory) colors.emojiTabSelected else colors.emojiTab)
                setOnClickListener {
                    if (currentCategory == index) return@setOnClickListener
                    currentCategory = index
                    rebuild()
                    gridScroll.scrollTo(0, 0)
                }
            }
            catBar.addView(tv)
        }
    }

    private fun showCategory(index: Int, cats: List<EmojiCategory>) {
        currentCategory = index
        val cat = cats[index]
        grid.removeAllViews()
        cellSize = (resources.displayMetrics.widthPixels - 2 * sideSpace() - dp(8)) / 8
        if (cellSize <= 0) return
        if (cat.items.isEmpty()) {
            val empty = TextView(context).apply {
                text = "尚無歷史紀錄"
                textSize = 15f
                gravity = Gravity.CENTER
                setPadding(0, dp(40), 0, 0)
                setTextColor(colors.emojiTab)
            }
            val ep = GridLayout.LayoutParams()
            ep.width = 0
            ep.height = GridLayout.LayoutParams.WRAP_CONTENT
            ep.columnSpec = GridLayout.spec(0, 8)
            grid.addView(empty, ep)
            return
        }
        cat.items.forEach { emoji ->
            val cell = EmojiCell(context, emoji, cellSize).apply {
                onTap = {
                    onPick?.invoke(emoji)
                    if (keyLook != null) showPick(this)
                }
                onLongPress = { onLongPressRemove?.invoke(emoji) }
            }
            val col = grid.childCount % 8
            val row = grid.childCount / 8
            val params = GridLayout.LayoutParams(GridLayout.spec(row), GridLayout.spec(col))
            params.width = cellSize
            params.height = cellSize
            params.setMargins(dp(1), dp(1), dp(1), dp(1))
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
        /** A themed key keeps the theme's gap inside this, so it needs more room than the bare label. */
        const val THEMED_KEY_DP = 44
        const val THEMED_KEY_WIDTH_DP = 56
    }

    private class EmojiCell(context: Context, val emoji: String, val cellSize: Int) : View(context) {
        var onTap: (() -> Unit)? = null
        var onLongPress: (() -> Unit)? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        private var longPressFired = false
        private val longPressThreshold = 500L
        private var downTime = 0L
        private var downX = 0f
        private var downY = 0f

        init {
            minimumWidth = cellSize
            minimumHeight = cellSize
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            paint.textSize = cellSize * 0.55f
            paint.color = 0xFF222222.toInt()
            val baseline = height / 2f - (paint.ascent() + paint.descent()) / 2f
            canvas.drawText(emoji, width / 2f, baseline, paint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downTime = System.currentTimeMillis()
                    downX = event.x
                    downY = event.y
                    longPressFired = false
                    postDelayed({
                        if (!longPressFired && System.currentTimeMillis() - downTime >= longPressThreshold) {
                            longPressFired = true
                            onLongPress?.invoke()
                        }
                    }, longPressThreshold)
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (!longPressFired && System.currentTimeMillis() - downTime < longPressThreshold &&
                        kotlin.math.abs(event.x - downX) < 20 && kotlin.math.abs(event.y - downY) < 20) {
                        onTap?.invoke()
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    // A scroll takes the gesture. Do not treat that as a long-press delete.
                    longPressFired = true
                    return true
                }
            }
            return true
        }
    }
}
