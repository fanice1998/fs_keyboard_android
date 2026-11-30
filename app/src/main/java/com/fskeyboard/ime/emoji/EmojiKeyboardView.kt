package com.fskeyboard.ime.emoji

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.fskeyboard.ime.keyboard.KeyboardHeight
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.isNightMode

/**
 * The emoji keyboard: a scrollable grid of emoji cells plus a bottom category
 * bar. Height follows [rowHeightDp] like the zhuyin keyboard. The first
 * category is always the LRU history page.
 */
internal class EmojiKeyboardView(context: Context) : LinearLayout(context) {

    var rowHeightDp: Int = KeyboardHeight.DEFAULT_ROW_DP
        set(value) {
            field = KeyboardHeight.clamp(value)
            rebuild()
        }

    var onPick: ((String) -> Unit)? = null
    var onLongPressRemove: ((String) -> Unit)? = null
    var onExit: (() -> Unit)? = null

    private val catalog: List<EmojiCategory>
    private var history: List<String>
    private var currentCategory = 0

    private val grid: GridLayout
    private val catBar: LinearLayout
    private val catScroll: HorizontalScrollView
    private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cellText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var cellSize = 0

    init {
        orientation = VERTICAL
        val night = isNightMode()
        val bg = if (night) 0xFF1C1C1E.toInt() else 0xFFF2F2F2.toInt()
        setBackgroundColor(bg)

        catalog = EmojiCatalog.load(context)
        history = emptyList()

        grid = GridLayout(context).apply {
            columnCount = 8
            useDefaultMargins = false
        }
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        catScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        catBar = LinearLayout(context).apply { orientation = HORIZONTAL }
        catScroll.addView(catBar)
        addView(catScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        rebuild()
    }

    fun setHistory(items: List<String>) {
        history = items
        rebuild()
    }

    private fun rebuild() {
        val cats = listOf(EmojiCategory(EmojiCatalog.HISTORY_ID, EmojiCatalog.HISTORY_LABEL, history)) + catalog
        buildCategoryBar(cats)
        showCategory(currentCategory.coerceIn(0, cats.lastIndex), cats)
    }

    private fun buildCategoryBar(cats: List<EmojiCategory>) {
        catBar.removeAllViews()
        val night = isNightMode()
        cats.forEachIndexed { index, cat ->
            val tv = TextView(context).apply {
                text = cat.label
                textSize = 13f
                gravity = Gravity.CENTER
                val pad = dp(10)
                setPadding(pad, pad / 2, pad, pad / 2)
                setTextColor(if (index == currentCategory) 0xFF1A73E8.toInt() else if (night) 0xFFCCCCCC.toInt() else 0xFF555555.toInt())
                setOnClickListener {
                    currentCategory = index
                    buildCategoryBar(cats)
                    showCategory(index, cats)
                }
            }
            catBar.addView(tv)
        }
        // Exit button at the end of the bar.
        val exit = TextView(context).apply {
            text = "⌫"
            textSize = 16f
            gravity = Gravity.CENTER
            val pad = dp(12)
            setPadding(pad, pad / 2, pad, pad / 2)
            setOnClickListener { onExit?.invoke() }
        }
        catBar.addView(exit)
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
                    postDelayed({ if (!longPressFired && System.currentTimeMillis() - downTime >= longPressThreshold) { longPressFired = true; onLongPress?.invoke() } }, longPressThreshold)
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (!longPressFired && System.currentTimeMillis() - downTime < longPressThreshold &&
                        kotlin.math.abs(event.x - downX) < 20 && kotlin.math.abs(event.y - downY) < 20) {
                        onTap?.invoke()
                    }
                    return true
                }
            }
            return true
        }
    }
}
