package com.fskeyboard.ime.emoji

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.fskeyboard.ime.keyboard.KeyboardHeight
import com.fskeyboard.ime.keyboard.KeyboardMode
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
internal class EmojiKeyboardView(context: Context) : LinearLayout(context) {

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
            if (::returnKey.isInitialized) returnKey.text = emojiReturnLabel(value)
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

    private val catalog: List<EmojiCategory>
    private var history: List<String>
    private var currentCategory = 0

    private val gridScroll: ScrollView
    private lateinit var grid: GridLayout
    private val catBar: LinearLayout
    private lateinit var returnKey: TextView
    private var cellSize = 0

    init {
        orientation = VERTICAL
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
        addView(gridScroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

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
        catBar = LinearLayout(context).apply { orientation = HORIZONTAL }
        catScroll.addView(catBar)
        val bottom = LinearLayout(context).apply {
            orientation = HORIZONTAL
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
        addView(bottom, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        rebuild()
    }

    private fun applyColors() {
        setBackgroundColor(colors.emojiBackground)
        if (::returnKey.isInitialized) {
            returnKey.setTextColor(colors.text)
            returnKey.setPanelKeyFill(colors)
        }
        rebuild()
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
            landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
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
        cellSize = (resources.displayMetrics.widthPixels - dp(8)) / 8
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
                onTap = { onPick?.invoke(emoji) }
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
