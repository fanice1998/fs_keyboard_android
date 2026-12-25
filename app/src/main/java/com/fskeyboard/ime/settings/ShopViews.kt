package com.fskeyboard.ime.settings

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.shop.Goods
import com.fskeyboard.ime.shop.Paid
import com.fskeyboard.ime.shop.PaidNews
import com.fskeyboard.ime.shop.Standing
import com.fskeyboard.ime.shop.TrialState
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.isNightMode
import java.io.IOException
import java.util.concurrent.Executors

/**
 * The pictures of the things in the shop. They are in the app as pictures, because what is not unlocked cannot be
 * drawn. Read off the main thread, at the size they are shown.
 */
internal class ShopPictures(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var released = false
    private val kept = object : LruCache<String, Bitmap>(KEPT_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    /** Puts the picture in the asset [name] into [view], at about [widthDp]. */
    fun show(view: ImageView, name: String, widthDp: Int) {
        val wide = context.dp(widthDp)
        val key = "$name|$wide"
        view.setTag(R.id.shop_picture, key)
        kept.get(key)?.let {
            view.setImageBitmap(it)
            return
        }
        val assets = context.applicationContext.assets
        READER.execute {
            val made = read(name, wide) { assets.open(it) }
            main.post {
                if (released || made == null) return@post
                kept.put(key, made)
                if (view.getTag(R.id.shop_picture) == key) view.setImageBitmap(made)
            }
        }
    }

    private fun read(name: String, wide: Int, open: (String) -> java.io.InputStream): Bitmap? = try {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(name).use { BitmapFactory.decodeStream(it, null, size) }
        val options = BitmapFactory.Options()
        while (size.outWidth / (options.inSampleSize.coerceAtLeast(1) * 2) >= wide) options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        open(name).use { BitmapFactory.decodeStream(it, null, options) }
    } catch (e: IOException) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    fun release() {
        released = true
        kept.evictAll()
    }

    companion object {
        private const val KEPT_KB = 24 * 1024
        private val READER = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "fskeyboard-shop").apply { isDaemon = true } }

        /** Waits until everything asked for so far was read. For tests. */
        fun waitForTests() {
            READER.submit {}.get()
        }
    }
}

/** A picture that keeps its shape at any width, with round corners. */
internal class ShapedImage(context: Context, private val shape: Float, radiusDp: Int) : ImageView(context) {
    init {
        scaleType = ScaleType.CENTER_CROP
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        val radius = context.dp(radiusDp).toFloat()
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
        clipToOutline = true
        toned(TonePart.BACK) { setBackgroundColor(it.fill) }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, (width * shape).toInt())
    }
}

/** Two buttons beside each other, or one above the other when their words need the room. The last is the main one, and comes first when they stack. */
internal class ButtonPair(context: Context) : ViewGroup(context) {
    private val gap = context.dp(10)
    private var stacked = false

    private fun shares(width: Int): List<Int> {
        if (childCount < 2) return listOf(width)
        val other = ((width - gap) / (1f + MAIN_SHARE)).toInt()
        return listOf(other, width - gap - other)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val shares = shares(width)
        stacked = childCount > 1 && (0 until childCount).any { i ->
            getChildAt(i).measure(free, free)
            getChildAt(i).measuredWidth > shares[i]
        }
        var tallest = 0
        var sum = 0
        for (i in 0 until childCount) {
            val wide = if (stacked) width else shares[i]
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(wide, MeasureSpec.EXACTLY), free)
            tallest = maxOf(tallest, getChildAt(i).measuredHeight)
            sum += getChildAt(i).measuredHeight
        }
        if (!stacked) {
            for (i in 0 until childCount) {
                getChildAt(i).measure(MeasureSpec.makeMeasureSpec(shares[i], MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(tallest, MeasureSpec.EXACTLY))
            }
        }
        setMeasuredDimension(width, if (stacked) sum + gap * (childCount - 1) else tallest)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (stacked) {
            var y = 0
            for (i in childCount - 1 downTo 0) {
                val child = getChildAt(i)
                child.layout(0, y, child.measuredWidth, y + child.measuredHeight)
                y += child.measuredHeight + gap
            }
            return
        }
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        var x = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val left = if (rtl) width - x - child.measuredWidth else x
            child.layout(left, 0, left + child.measuredWidth, child.measuredHeight)
            x += child.measuredWidth + gap
        }
    }

    private companion object {
        const val MAIN_SHARE = 1.5f
    }
}

/** The parts that the pages of the shop share. */
internal class ShopViews(private val activity: Activity, private val pictures: ShopPictures) {
    private fun s(id: Int, vararg args: Any): String = activity.getString(id, *args)
    private val night get() = activity.isNightMode()

    /** How [goods] stands, in a word: an icon or none, the word, and whether it is on the keyboard. */
    class Tag(val icon: Int, val text: String, val said: String, val on: Boolean)

    fun tag(goods: Goods): Tag {
        val worn = Paid.isWorn(activity, goods.id)
        fun plain(icon: Int, text: Int, on: Boolean = false) = Tag(icon, s(text), s(text), on)
        return when (Paid.standing(goods.id)) {
            Standing.OWNED -> if (worn) plain(R.drawable.settings_ic_check, R.string.shop_tag_worn, true) else plain(R.drawable.settings_ic_check, R.string.shop_tag_owned)
            Standing.UNLOCKING -> plain(R.drawable.settings_ic_clock, R.string.shop_tag_unlocking)
            Standing.WAITING -> plain(R.drawable.settings_ic_clock, R.string.shop_tag_waiting)
            Standing.TRIAL -> when {
                Paid.isWaiting(goods.id) -> plain(R.drawable.settings_ic_clock, R.string.shop_tag_waiting)
                worn -> plain(R.drawable.settings_ic_clock, R.string.shop_tag_trial, true)
                else -> price(goods)
            }
            Standing.LOCKED -> price(goods)
        }
    }

    private fun price(goods: Goods): Tag {
        val price = Paid.prices?.get(goods.id)?.takeIf { Paid.online } ?: s(R.string.shop_tag_offline)
        return Tag(0, price, said(price, s(R.string.shop_not_bought)), false)
    }

    /** Read out one after the other, for what is shown as two separate things. */
    fun said(vararg parts: String): String = parts.joinToString(s(R.string.summary_separator))

    fun name(goods: Goods): String = s(Paid.nameOf(goods))

    fun picture(goods: Goods, widthDp: Int, radiusDp: Int = 14): ShapedImage =
        ShapedImage(activity, if (goods.isPet) PET_SHAPE else THEME_SHAPE, radiusDp).also { pictures.show(it, goods.picture(night), widthDp) }

    /** One thing in the shop: its picture, its name and how it stands. */
    fun tile(goods: Goods, widthDp: Int, onTap: () -> Unit): View {
        val tag = tag(goods)
        val column = SettingsKit.column(activity)
        column.addView(picture(goods, widthDp).apply { if (tag.on) foreground = ThemeViews.ring(activity) })
        column.addView(
            TextView(activity).apply {
                text = name(goods)
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                toned(TonePart.TEXT) { setTextColor(it.text) }
                setPadding(activity.dp(2), activity.dp(8), activity.dp(2), 0)
            },
        )
        column.addView(words(tag.icon, tag.text, 14f, strong = tag.on).apply { setPadding(activity.dp(2), activity.dp(2), activity.dp(2), activity.dp(8)) })
        column.isClickable = true
        column.isFocusable = true
        column.contentDescription = said(name(goods), tag.said)
        column.setOnClickListener { onTap() }
        return column
    }

    /** A line with a small icon before it. */
    fun words(icon: Int, text: String, sp: Float = SettingsKit.NOTE_SP, strong: Boolean = false): LinearLayout = SettingsKit.line(activity).apply {
        if (icon != 0) {
            addView(
                icon(icon) { if (strong) it.accent else it.soft },
                LinearLayout.LayoutParams(activity.dp(16), activity.dp(16)).apply { marginEnd = activity.dp(5) },
            )
        }
        addView(
            TextView(activity).apply {
                this.text = text
                textSize = sp
                if (strong) typeface = Typeface.DEFAULT_BOLD
                toned(TonePart.TEXT) { setTextColor(if (strong) it.accent else it.soft) }
            },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
        )
    }

    fun icon(id: Int, color: (SettingsTone) -> Int): ImageView = ImageView(activity).apply {
        setImageResource(id)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        toned(TonePart.TEXT) { imageTintList = ColorStateList.valueOf(color(it)) }
    }

    /** The button a page is for, with a price after the words. */
    fun main(text: String, price: String? = null, onTap: () -> Unit): TextView = button(R.id.shop_main_button, if (price == null) text else "$text  $price", onTap).apply {
        toned(TonePart.TEXT) { setTextColor(it.onAccent) }
        toned(TonePart.BACK) { background = context.shapes(it).mainButton() }
    }

    fun other(text: String, onTap: () -> Unit): TextView = button(R.id.shop_other_button, text, onTap).apply {
        toned(TonePart.TEXT) { setTextColor(it.onTonal) }
        toned(TonePart.BACK) { background = context.shapes(it).otherButton() }
    }

    private fun button(id: Int, text: String, onTap: () -> Unit): TextView = android.widget.Button(activity).apply {
        this.id = id
        this.text = text
        textSize = 16f
        typeface = Typeface.DEFAULT_BOLD
        isAllCaps = false
        stateListAnimator = null
        gravity = Gravity.CENTER
        minHeight = activity.dp(BUTTON_DP)
        minimumHeight = activity.dp(BUTTON_DP)
        minWidth = 0
        minimumWidth = 0
        setPadding(activity.dp(14), activity.dp(8), activity.dp(14), activity.dp(8))
        setOnClickListener { onTap() }
    }

    /** Something to tell on a pane of glass, with a button for what to do about it, or one that closes it. */
    fun message(icon: Int, text: String, action: String?, onAction: () -> Unit): View {
        // Large words need the whole width, so the button goes under them.
        val under = action != null && activity.resources.configuration.fontScale > LARGE_TEXT
        val line = messageLine(icon, text, action.takeIf { !under }, closes = action == null, onAction)
        if (!under) return line.apply { SettingsGlass.pane(this) }
        return SettingsKit.column(activity).apply {
            SettingsGlass.pane(this)
            addView(line, SettingsKit.fullWidth())
            addView(SettingsKit.textButton(activity, View.NO_ID, action.orEmpty()).apply { setOnClickListener { onAction() } }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.END })
        }
    }

    private fun messageLine(icon: Int, text: String, action: String?, closes: Boolean, onAction: () -> Unit): LinearLayout = SettingsKit.line(activity).apply {
        minimumHeight = activity.dp(56)
        setPadding(activity.dp(SettingsKit.ROW_PAD_DP), activity.dp(8), activity.dp(8), activity.dp(8))
        addView(icon(icon) { it.accent }, LinearLayout.LayoutParams(activity.dp(22), activity.dp(22)).apply { marginEnd = activity.dp(10) })
        addView(
            TextView(activity).apply {
                this.text = text
                textSize = 15f
                setLineSpacing(0f, 1.1f)
                toned(TonePart.TEXT) { setTextColor(it.text) }
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
        )
        if (action != null) {
            addView(SettingsKit.textButton(activity, View.NO_ID, action).apply { setOnClickListener { onAction() } })
        } else if (closes) {
            addView(
                SettingsKit.iconButton(activity, View.NO_ID, R.drawable.settings_ic_close, s(R.string.shop_close)).apply { setOnClickListener { onAction() } },
                LinearLayout.LayoutParams(activity.dp(SettingsKit.TARGET_DP), activity.dp(SettingsKit.TARGET_DP)),
            )
        }
    }

    /** Small pictures of [goods] side by side, [columns] on a line. */
    fun mosaic(goods: List<Goods>, columns: Int, widthDp: Int): View = FlowRow(activity, columns, gapDp = 4).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        for (one in goods) addView(picture(one, widthDp, radiusDp = 6))
    }

    /** What to put in front of the shop: one of each kind before a second. */
    fun samples(count: Int): List<Goods> {
        val themes = Paid.goods.filter { !it.isPet }.groupBy { it.kind }.values.toList()
        return (0 until (themes.maxOfOrNull { it.size } ?: 0)).flatMap { i -> themes.mapNotNull { it.getOrNull(i) } }.take(count)
    }

    /** The way into the shop, on the page of the look. */
    fun door(onTap: () -> Unit): View = SettingsKit.line(activity).apply {
        id = R.id.shop_door
        SettingsGlass.pane(this)
        clipToOutline = true
        minimumHeight = activity.dp(84)
        setPadding(activity.dp(12), activity.dp(12), activity.dp(12), activity.dp(12))
        addView(mosaic(samples(6), 3, 40), LinearLayout.LayoutParams(activity.dp(128), WRAP_CONTENT).apply { marginEnd = activity.dp(14) })
        val note = if (Paid.trial == TrialState.ON) trialLine() else s(R.string.shop_door_note, Paid.goods.count { !it.isPet }, Paid.goods.count { it.isPet })
        addView(
            SettingsKit.name(activity, "").apply {
                text = SettingsKit.nameAndNote(activity, s(R.string.shop_title), note)
                typeface = Typeface.DEFAULT
                setLineSpacing(0f, 1.12f)
            },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
        )
        addView(SettingsKit.chevron(activity), LinearLayout.LayoutParams(activity.dp(20), activity.dp(20)).apply { marginStart = activity.dp(8) })
        foreground = activity.shapes().row()
        isClickable = true
        isFocusable = true
        setOnClickListener { onTap() }
    }

    /** That the trial is on, and how many days and hours are left of it. */
    fun trialLine(): String {
        val hours = (Paid.trialLeft() / HOUR).toInt()
        val days = hours / 24
        val left = when {
            hours < 1 -> return s(R.string.shop_trial_soon)
            days == 0 -> s(R.string.shop_left_hours, hours)
            hours % 24 == 0 -> activity.resources.getQuantityString(R.plurals.shop_left_full_days, days, days)
            else -> s(R.string.shop_left_days, days, hours % 24)
        }
        return s(R.string.shop_trial_left, left)
    }

    /** What happened while nobody was looking, or null. */
    fun news(onShop: (() -> Unit)?, onRead: () -> Unit): View? {
        val text = when (Paid.news ?: return null) {
            PaidNews.TRIAL_OVER -> R.string.shop_trial_over
            PaidNews.TRIAL_OVER_BACK -> R.string.shop_trial_over_back
            PaidNews.TAKEN_BACK -> R.string.shop_taken_back
            PaidNews.TAKEN_BACK_OFF -> R.string.shop_taken_back_off
        }
        return message(R.drawable.settings_ic_clock, s(text), onShop?.let { s(R.string.shop_open) }) {
            Paid.newsRead()
            if (onShop != null) onShop() else onRead()
        }
    }

    companion object {
        const val THEME_SHAPE = 532f / 768f
        const val PET_SHAPE = 84f / 132f
        const val BUTTON_DP = 50
        private const val LARGE_TEXT = 1.3f
        private const val HOUR = 3_600_000L

        fun full() = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    }
}
