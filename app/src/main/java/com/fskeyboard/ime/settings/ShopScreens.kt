package com.fskeyboard.ime.settings

import android.app.Activity
import android.app.Dialog
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.pet.PetGrowth
import com.fskeyboard.ime.pet.Pets
import com.fskeyboard.ime.scene.Scenes
import com.fskeyboard.ime.shop.Bundle
import com.fskeyboard.ime.shop.Goods
import com.fskeyboard.ime.shop.GoodsKind
import com.fskeyboard.ime.shop.Paid
import com.fskeyboard.ime.shop.PayResult
import com.fskeyboard.ime.shop.Standing
import com.fskeyboard.ime.shop.TrialState
import com.fskeyboard.ime.ui.appearanceDir
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.isNightMode
import com.fskeyboard.ime.ui.loadThemeSpec

/** A page of the shop. It is built again whenever something was bought, opened or put on. */
internal abstract class ShopPage(activity: Activity, prefs: KeyboardPreferences, protected val pictures: ShopPictures) : SettingsScreen(activity, prefs) {
    protected val views = ShopViews(activity, pictures)
    protected var shown = false

    /** What to tell on top of the page: an icon and the words. It goes when the page is left. */
    protected var message: Pair<Int, String>? = null

    abstract fun rebuild()

    override fun onShown() {
        shown = true
        message = null
        Paid.settle(activity)
        rebuild()
        Paid.refresh()
        view.post { if (shown) view.readTitle() }
    }

    override fun onHidden() {
        shown = false
    }

    override fun onResumed() {
        if (Paid.settle(activity)) worn()
        // Coming back from the store: the answer may be there by now.
        Paid.refresh()
    }

    /** Something in the shop changed while this page shows. Most answers of the store change nothing, and then the page stays as it is. */
    fun changed() {
        if (shown && look() != drawn) rebuild()
    }

    /** What the page was last built from. */
    protected var drawn: Any? = null

    protected open fun look(): Any = listOf(
        Paid.online, Paid.prices, Paid.trial, Paid.news, message, if (Paid.trial == TrialState.ON) views.trialLine() else "",
        Paid.goods.map { Paid.standing(it.id) to Paid.isWaiting(it.id) }, Paid.goods.filter { Paid.isWorn(activity, it.id) }.map { it.id },
    )

    protected fun worn() {
        (activity as? ImeSettingsActivity)?.wearTheme()
    }

    protected fun tell(icon: Int, text: String) {
        message = icon to text
        rebuild()
    }

    protected fun messageView(): View? = message?.let { (icon, text) ->
        views.message(icon, text, null) {
            message = null
            rebuild()
        }
    }

    protected fun offlineView(): View? = if (Paid.online) null else views.message(R.drawable.settings_ic_offline, s(R.string.shop_offline_note), s(R.string.shop_again)) { Paid.refresh() }

    /** Starts the trial, and puts [wear] on when there is something to put on. */
    protected fun tryAll(wear: String?) = Paid.startTrial { result ->
        when (result) {
            Paid.TrialResult.STARTED -> {
                if (wear != null) Paid.wear(activity, wear)
                worn()
                tell(R.drawable.settings_ic_clock, s(R.string.shop_trial_on))
                if (wear != null) onNew()
            }
            Paid.TrialResult.USED -> tell(R.drawable.settings_ic_info, s(R.string.shop_trial_used))
            Paid.TrialResult.REFUSED -> tell(R.drawable.settings_ic_info, s(R.string.shop_trial_refused))
            Paid.TrialResult.OFFLINE -> rebuild()
        }
    }

    /** What is on the page was just put on the keyboard. */
    protected open fun onNew() = Unit

    protected fun buyAll(bundle: Bundle) = Paid.buy(activity, bundle.id) { result ->
        when (result) {
            PayResult.PAID -> tell(R.drawable.settings_ic_check, s(R.string.shop_bought_all))
            PayResult.WAITING -> tell(R.drawable.settings_ic_clock, s(R.string.shop_waiting_note))
            PayResult.FAILED -> tell(R.drawable.settings_ic_info, s(R.string.shop_failed))
            PayResult.CANCELLED, PayResult.OFFLINE -> rebuild()
        }
    }

    /** How many tiles of at least [least] dp fit beside each other. One when the text is so large that a price would not fit. */
    protected fun columns(least: Int, few: Int): Int {
        val configuration = activity.resources.configuration
        if (configuration.fontScale >= LARGE_TEXT) return (few - 1).coerceAtLeast(1)
        return (configuration.screenWidthDp / least).coerceIn(few, few + 3)
    }

    protected fun tileWidth(columns: Int): Int = activity.resources.configuration.screenWidthDp / columns

    private companion object {
        const val LARGE_TEXT = 1.6f
    }
}

/** Everything there is: what can be tried and bought, with the pets at the end. */
internal class ShopScreen(
    activity: Activity,
    prefs: KeyboardPreferences,
    onBack: () -> Unit,
    pictures: ShopPictures,
    private val open: (Goods) -> Unit,
    private val openMine: () -> Unit,
) : ShopPage(activity, prefs, pictures) {
    override val view = SettingsPageView(activity, R.id.page_shop, s(R.string.shop_title), onBack).apply { asks = s(R.string.shop_asks) }
    private var kind: GoodsKind? = null

    override fun rebuild() {
        drawn = look()
        val place = view.scroll.scrollY
        val list = view.list
        list.removeAllViews()
        fun put(part: View?, top: Int = 12) {
            if (part != null) list.addView(part, SettingsKit.fullWidth().apply { topMargin = if (list.childCount == 0) 0 else activity.dp(top) })
        }
        put(messageView())
        put(views.news(null) { rebuild() })
        put(offlineView())
        when (Paid.trial) {
            TrialState.NEW -> if (Paid.online && Paid.goods.any { Paid.standing(it.id) == Standing.LOCKED }) put(trialOffer())
            TrialState.ON -> put(views.words(R.drawable.settings_ic_clock, views.trialLine(), 15f, strong = true))
            TrialState.OVER -> Unit
        }
        Paid.bundles.firstOrNull()?.let { put(bundleOffer(it)) }
        val kinds = listOf(null, GoodsKind.ANIMAL, GoodsKind.VIEW, GoodsKind.FUN)
        val names = listOf(R.string.shop_kind_all, R.string.shop_kind_animal, R.string.shop_kind_view, R.string.shop_kind_fun)
        put(
            FlowRow(activity).apply {
                contentDescription = s(R.string.shop_kinds)
                kinds.forEachIndexed { i, one -> addView(ThemeViews.chip(activity, s(names[i]), one == kind, onPhoto = true) { choose(one) }) }
            },
            16,
        )
        put(grid(Paid.goods.filter { !it.isPet && (kind == null || it.kind == kind) }, columns(200, 2)), 14)
        val pets = Paid.goods.filter { it.isPet }
        if (pets.isNotEmpty()) {
            put(SettingsSection(activity, R.string.pet_home).apply { note(R.string.shop_pets_note).setPadding(activity.dp(SettingsKit.ROW_PAD_DP), 0, 0, activity.dp(10)) }, 16)
            put(grid(pets, columns(130, 3)), 0)
        }
        put(
            SettingsSection(activity, R.string.shop_mine_section).apply {
                card { link(R.id.shop_mine_row, 0, R.string.shop_mine) { openMine() }.summary = s(R.string.shop_mine_note) }
            },
            16,
        )
        view.scroll.post { view.scroll.scrollTo(0, place) }
    }

    private fun choose(next: GoodsKind?) {
        kind = next
        rebuild()
    }

    private fun grid(goods: List<Goods>, columns: Int): View = FlowRow(activity, columns, gapDp = 14).apply {
        for (one in goods) addView(views.tile(one, tileWidth(columns)) { open(one) })
    }

    private fun trialOffer(): View = SettingsCard(activity).apply {
        val start = views.main(s(R.string.shop_trial_start)) { tryAll(null) }.apply {
            id = R.id.shop_trial_button
            minimumWidth = activity.dp(ShopViews.BUTTON_DP)
            minWidth = activity.dp(ShopViews.BUTTON_DP)
        }
        val words = SettingsKit.name(activity, "").apply {
            text = SettingsKit.nameAndNote(activity, s(R.string.shop_trial_title), s(R.string.shop_trial_note))
            typeface = Typeface.DEFAULT
            setLineSpacing(0f, 1.12f)
        }
        // Beside each other the words get the room, so the button goes under them when the text is large.
        val under = resources.configuration.fontScale > 1.3f
        val line = if (under) SettingsKit.column(activity) else SettingsKit.line(activity)
        val pad = activity.dp(SettingsKit.ROW_PAD_DP)
        line.setPadding(pad, activity.dp(14), activity.dp(12), activity.dp(14))
        if (under) {
            line.addView(words, SettingsKit.fullWidth())
            line.addView(start, SettingsKit.fullWidth().apply { topMargin = activity.dp(10) })
        } else {
            line.addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            line.addView(start, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = activity.dp(12) })
        }
        addView(line, SettingsKit.fullWidth())
    }

    private fun bundleOffer(bundle: Bundle): View = SettingsKit.column(activity).apply {
        id = R.id.shop_bundle_button
        SettingsGlass.pane(this)
        clipToOutline = true
        addView(views.mosaic(views.samples(6), 6, 60), SettingsKit.fullWidth())
        val price = Paid.prices?.get(bundle.id)?.takeIf { Paid.online }
        val line = SettingsKit.line(activity).apply { setPadding(activity.dp(SettingsKit.ROW_PAD_DP), activity.dp(12), activity.dp(12), activity.dp(14)) }
        line.addView(
            SettingsKit.name(activity, "").apply {
                text = SettingsKit.nameAndNote(activity, s(R.string.shop_bundle_title, bundle.goods.size), if (price == null) s(R.string.shop_bundle_note) else s(R.string.shop_bundle_price, price))
                typeface = Typeface.DEFAULT
            },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
        )
        line.addView(SettingsKit.chevron(activity), LinearLayout.LayoutParams(activity.dp(20), activity.dp(20)))
        addView(line, SettingsKit.fullWidth())
        foreground = activity.shapes().row()
        isClickable = true
        isFocusable = true
        setOnClickListener { BundleSheet(activity, views) { buyAll(it) }.show() }
    }
}

/** One theme or pet: what it does, its keyboard to try or to look at, and one or two buttons that stay in place. */
internal class ShopItemScreen(activity: Activity, prefs: KeyboardPreferences, onBack: () -> Unit, pictures: ShopPictures) : ShopPage(activity, prefs, pictures) {
    override val view = SettingsPageView(activity, R.id.page_shop_item, s(R.string.shop_title), onBack)

    /** Set before the page is shown. */
    var goods: Goods? = null
        set(value) {
            if (field !== value) {
                failed = false
                played = false
            }
            field = value
        }

    private var failed = false
    private var played = false
    private val page = SettingsKit.column(activity)
    private val scroll = ScrollView(activity)
    private val foot = SettingsKit.column(activity)
    private val landscape = SettingsKit.isLandscape(activity)

    /** Where the keyboard stands in landscape: beside the words. In portrait it is part of the page. */
    private val side = SettingsKit.column(activity)
    private var preview: ThemePreview? = null
    private var film: FilmView? = null

    init {
        val size = activity.dp(SettingsKit.TARGET_DP)
        fun step(id: Int, name: Int, by: Int) = SettingsKit.iconButton(activity, id, R.drawable.settings_ic_chevron, s(name)).apply {
            if (by < 0) rotation = 180f
            setOnClickListener { move(by) }
        }
        view.header.addView(step(R.id.shop_previous_button, R.string.shop_previous, -1), LinearLayout.LayoutParams(size, size))
        view.header.addView(step(R.id.shop_next_button, R.string.shop_next, 1), LinearLayout.LayoutParams(size, size))
        val edge = activity.dp(SettingsKit.EDGE_DP)
        page.setPadding(edge, activity.dp(4), edge, activity.dp(20))
        scroll.addView(page, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        SettingsGlass.pane(foot)
        foot.setPadding(edge, activity.dp(12), edge, activity.dp(14))
        val words = SettingsKit.column(activity)
        words.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        words.addView(foot, SettingsKit.fullWidth())
        if (landscape) {
            side.setPadding(edge, activity.dp(4), 0, activity.dp(12))
            val both = LinearLayout(activity)
            both.addView(ScrollView(activity).apply { addView(side) }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            both.addView(words, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            view.fill(both)
        } else {
            view.fill(words)
        }
    }

    /** The one before or after this, among the themes or among the pets. */
    private fun move(by: Int) {
        val now = goods ?: return
        val row = Paid.goods.filter { it.isPet == now.isPet }
        goods = row[(row.indexOf(now) + by + row.size) % row.size]
        message = null
        rebuild()
        scroll.scrollTo(0, 0)
        view.readTitle()
    }

    /** What the page above the buttons was last built from. */
    private var stage: Any? = null

    override fun rebuild() {
        val goods = goods ?: return
        drawn = look()
        val worn = Paid.isWorn(activity, goods.id)
        val open = Paid.isOpen(goods.id)
        fillFoot(goods, worn)
        // A price that came in must not stop the film, or close the keyboard over the box to type in.
        val now = listOf(goods.id, open, worn, message, canTry(goods))
        if (now == stage && page.childCount > 0) return
        stage = now
        view.title = views.name(goods)
        view.asks = s(if (goods.isPet) R.string.pet_home else R.string.theme_home_scenes)
        letGo()
        page.removeAllViews()
        side.removeAllViews()
        fun put(part: View?, top: Int = 12, on: LinearLayout = page) {
            if (part != null) on.addView(part, SettingsKit.fullWidth().apply { topMargin = if (on.childCount == 0) 0 else activity.dp(top) })
        }
        put(messageView())
        put(
            TextView(activity).apply {
                text = s(goods.line)
                textSize = 17f
                setLineSpacing(0f, 1.15f)
                toned(TonePart.TEXT) { setTextColor(it.text) }
                setPadding(activity.dp(4), 0, activity.dp(4), 0)
            },
        )
        val stage = if (landscape) side else page
        if (open && worn) put(typeBox())
        if (open && (!goods.isPet || worn)) {
            put(live(goods), on = stage)
            put(SettingsKit.note(activity, s(R.string.shop_live_note)).apply { setPadding(activity.dp(4), 0, 0, 0) }, 8, stage)
        } else {
            put(demo(goods), on = stage)
            if (!open && goods.film(activity.isNightMode()) != null) put(demoLine(goods), 4, stage)
        }
        if (goods.isPet) put(stages(goods), 14)
        put(facts(goods), 14)
    }

    /** Whether the trial is still to be had, and would open this. */
    private fun canTry(goods: Goods): Boolean = Paid.online && Paid.trial == TrialState.NEW && Paid.standing(goods.id) == Standing.LOCKED

    private fun typeBox(): View = EditText(activity).apply {
        id = R.id.shop_try_box
        ThemeViews.dressBox(this)
        hint = s(R.string.shop_type_here)
        toned(TonePart.TEXT) {
            setTextColor(it.text)
            setHintTextColor(it.soft)
        }
        minimumHeight = activity.dp(SettingsKit.TARGET_DP)
    }

    /** The real keyboard, drawn with the theme. The keys answer, but type nothing. */
    private fun live(goods: Goods): View {
        val spec = loadThemeSpec(activity).let { if (goods.isPet) it else Scenes.of(goods.id)?.apply(it) ?: it }
        val made = ThemePreview(activity).apply {
            withPet = goods.isPet
            keysAnswer = true
            virtualWidthPx = activity.resources.displayMetrics.widthPixels
            rowDp = prefs.rowHeightDp()
            landscapeRowDp = prefs.landscapeRowHeightDp()
            setActive(false)
            applyRows(prefs)
            bind(spec, activity.isNightMode(), landscape, PreviewPanel.ZHUYIN, false, appearanceDir(activity))
        }
        preview = made
        return FrameLayout(activity).apply {
            SettingsGlass.pane(this, 14)
            clipToOutline = true
            contentDescription = s(R.string.shop_live_said, views.name(goods))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            addView(made, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    /** What is not unlocked cannot be drawn: a picture of it, and a film where there is one. */
    private fun demo(goods: Goods): View {
        val width = activity.resources.configuration.screenWidthDp / if (landscape) 2 else 1
        val made = FilmView(activity, views.picture(goods, width))
        made.contentDescription = s(R.string.shop_demo_said, views.name(goods))
        made.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        film = made
        val name = goods.film(activity.isNightMode())
        if (name != null && !played) {
            played = true
            made.play(name, asked = false)
        }
        return made
    }

    private fun demoLine(goods: Goods): View = SettingsKit.line(activity).apply {
        addView(SettingsKit.note(activity, s(if (canTry(goods)) R.string.shop_demo_trial else R.string.shop_demo_buy)).apply { setPadding(activity.dp(4), 0, 0, 0) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(
            SettingsKit.textButton(activity, R.id.shop_demo_button, s(R.string.shop_demo_again)).apply {
                setOnClickListener { goods.film(activity.isNightMode())?.let { film?.play(it, asked = true) } }
            },
        )
    }

    /** The five stages a pet grows through, as pictures. */
    private fun stages(goods: Goods): View? {
        val pet = Pets.all.firstOrNull { it.id == goods.id } ?: return null
        return FlowRow(activity, PetGrowth.STAGES, gapDp = 6).apply {
            for (stage in 0 until PetGrowth.STAGES) {
                addView(
                    SettingsKit.column(activity).apply {
                        addView(ShapedImage(activity, STAGE_SHAPE, 10).also { pictures.show(it, goods.stage(stage, activity.isNightMode()), STAGE_DP) })
                        addView(
                            SettingsKit.note(activity, s(pet.stages[stage])).apply {
                                textSize = 13f
                                gravity = Gravity.CENTER_HORIZONTAL
                                setPadding(0, activity.dp(4), 0, 0)
                            },
                        )
                    },
                )
            }
        }
    }

    private fun facts(goods: Goods): View = SettingsCard(activity).apply {
        val rows = if (goods.isPet) PET_FACTS else goods.facts
        for ((name, note) in rows) text(name, note)
    }

    // ---- The buttons ----

    private fun fillFoot(goods: Goods, worn: Boolean) {
        foot.removeAllViews()
        val pet = goods.isPet
        fun status(icon: Int, title: Int, note: Int) {
            foot.addView(views.words(icon, s(title), 16f, strong = true))
            foot.addView(SettingsKit.note(activity, s(note)).apply { setPadding(0, activity.dp(4), 0, 0) })
        }
        fun buttons(other: TextView?, main: TextView?) = foot.addView(
            ButtonPair(activity).apply {
                if (other != null) addView(other)
                if (main != null) addView(main)
            },
            SettingsKit.fullWidth().apply { topMargin = if (foot.childCount == 0) 0 else activity.dp(10) },
        )
        val off = { views.other(s(if (pet) R.string.shop_off_pet else R.string.shop_off_theme)) { takeOff(goods) } }
        val wearWords = s(if (pet) R.string.shop_wear_pet else R.string.shop_wear_theme)
        when (Paid.standing(goods.id)) {
            Standing.OWNED -> {
                if (worn) foot.addView(views.words(R.drawable.settings_ic_check, s(R.string.shop_tag_worn), 16f, strong = true))
                if (worn) buttons(off(), null) else buttons(null, views.main(wearWords) { wear(goods) })
            }
            Standing.UNLOCKING -> status(R.drawable.settings_ic_clock, R.string.shop_unlocking_title, R.string.shop_unlocking_note)
            Standing.WAITING -> status(R.drawable.settings_ic_clock, R.string.shop_waiting_title, R.string.shop_waiting_note)
            Standing.TRIAL -> {
                foot.addView(views.words(R.drawable.settings_ic_clock, views.trialLine(), 15f, strong = true))
                failure()
                val use = if (worn) off() else views.other(wearWords) { wear(goods) }
                buttons(use, buyButton(goods).takeIf { !Paid.isWaiting(goods.id) })
            }
            Standing.LOCKED -> {
                if (!Paid.online) {
                    status(R.drawable.settings_ic_offline, R.string.shop_offline_title, R.string.shop_offline_note)
                    buttons(views.other(s(R.string.shop_again)) { Paid.refresh() }, null)
                    return
                }
                failure()
                val first = if (Paid.trial == TrialState.NEW) views.other(s(R.string.shop_try_all)) { tryAll(goods.id) }.apply { id = R.id.shop_item_trial_button } else null
                buttons(first, buyButton(goods))
            }
        }
    }

    private fun failure() {
        if (!failed) return
        foot.addView(
            views.words(R.drawable.settings_ic_info, s(R.string.shop_failed), 14f).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE },
            SettingsKit.fullWidth().apply { topMargin = if (foot.childCount == 0) 0 else activity.dp(6) },
        )
    }

    private fun buyButton(goods: Goods): TextView {
        val words = if (failed) R.string.shop_again else if (goods.isPet) R.string.shop_buy_pet else R.string.shop_buy_theme
        // Offline the button is there during the trial too, and says why it cannot go on when it is tapped.
        return views.main(s(words), Paid.prices?.get(goods.id)?.takeIf { Paid.online }) { buy(goods) }
    }

    private fun buy(goods: Goods) {
        failed = false
        Paid.buy(activity, goods.id) { result ->
            when (result) {
                PayResult.PAID -> bought(goods)
                PayResult.FAILED -> {
                    failed = true
                    rebuild()
                }
                PayResult.OFFLINE -> tell(R.drawable.settings_ic_offline, s(R.string.shop_offline_title))
                PayResult.WAITING, PayResult.CANCELLED -> rebuild()
            }
        }
    }

    private fun bought(goods: Goods) {
        if (!Paid.isOpen(goods.id)) {
            rebuild()
            return
        }
        Paid.wear(activity, goods.id)
        worn()
        tell(R.drawable.settings_ic_check, s(if (goods.isPet) R.string.shop_bought_pet else R.string.shop_bought_theme, views.name(goods)))
        onNew()
    }

    private fun wear(goods: Goods) {
        Paid.wear(activity, goods.id)
        worn()
        message = null
        rebuild()
        onNew()
    }

    private fun takeOff(goods: Goods) {
        Paid.takeOff(activity, goods.id)
        worn()
        message = null
        rebuild()
    }

    /** It arrived: the theme does what it does when something is sent, and a pet jumps. */
    override fun onNew() {
        val made = preview ?: return
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return
        made.postDelayed({ if (goods?.isPet == true) made.greetPet() else made.showEnter() }, ARRIVE_MS)
    }

    private fun letGo() {
        preview?.release()
        preview = null
        film = null
    }

    override fun onHidden() {
        super.onHidden()
        activity.currentFocus?.clearFocus()
        played = false
        letGo()
        page.removeAllViews()
        side.removeAllViews()
    }

    override fun release() = letGo()

    private companion object {
        const val STAGE_DP = 72
        const val STAGE_SHAPE = 58f / 72f
        const val ARRIVE_MS = 350L
        val PET_FACTS = listOf(
            R.string.shop_pet_grow to R.string.shop_pet_grow_note,
            R.string.shop_pet_coats to R.string.shop_pet_coats_note,
            R.string.shop_pet_trial to R.string.shop_pet_trial_note,
        )
    }
}

/** What was bought, and the way to find it again. */
internal class ShopMineScreen(
    activity: Activity,
    prefs: KeyboardPreferences,
    onBack: () -> Unit,
    pictures: ShopPictures,
    private val open: (Goods) -> Unit,
) : ShopPage(activity, prefs, pictures) {
    override val view = SettingsPageView(activity, R.id.page_shop_mine, s(R.string.shop_mine), onBack)

    override fun rebuild() {
        drawn = look()
        val list = view.list
        list.removeAllViews()
        messageView()?.let { list.addView(it, SettingsKit.fullWidth().apply { bottomMargin = activity.dp(12) }) }
        list.addView(
            SettingsCard(activity).apply {
                val mine = Paid.mine
                for (goods in mine) addView(row(goods), SettingsKit.fullWidth())
                if (mine.isEmpty()) {
                    val pad = activity.dp(SettingsKit.ROW_PAD_DP)
                    addView(SettingsKit.note(activity, s(R.string.shop_mine_empty)).apply { setPadding(pad, pad, pad, pad) }, SettingsKit.fullWidth())
                }
            },
            SettingsKit.fullWidth(),
        )
        view.section(R.string.shop_restore_title) {
            card {
                val look = SettingsKit.textButton(activity, R.id.shop_restore_row, s(R.string.shop_restore_button)).apply { setOnClickListener { restore() } }
                action(R.string.shop_restore, View.NO_ID, look).setText(R.string.shop_restore_note)
                link(View.NO_ID, 0, R.string.shop_orders) { Paid.shelf?.counter?.store?.openOrders(activity) }.summary = s(R.string.shop_orders_note)
            }
        }
    }

    private fun row(goods: Goods): View = SettingsKit.line(activity).apply {
        minimumHeight = activity.dp(72)
        setPadding(activity.dp(SettingsKit.ROW_PAD_DP), activity.dp(10), activity.dp(6), activity.dp(10))
        addView(views.picture(goods, 76, radiusDp = 8), LinearLayout.LayoutParams(activity.dp(76), WRAP_CONTENT).apply { marginEnd = activity.dp(14) })
        val tag = views.tag(goods)
        val kind = s(if (goods.isPet) R.string.shop_kind_pet else R.string.shop_kind_theme)
        addView(
            SettingsKit.name(activity, "").apply {
                text = SettingsKit.nameAndNote(activity, views.name(goods), if (Paid.standing(goods.id) == Standing.OWNED && !tag.on) kind else tag.text)
                typeface = Typeface.DEFAULT
            },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
        )
        if (Paid.isOpen(goods.id) && !tag.on) {
            addView(
                SettingsKit.textButton(activity, View.NO_ID, s(if (goods.isPet) R.string.shop_wear_pet else R.string.shop_wear_short)).apply {
                    contentDescription = views.said(text.toString(), views.name(goods))
                    setOnClickListener {
                        Paid.wear(activity, goods.id)
                        worn()
                    }
                },
            )
        }
        SettingsKit.rowBack(this)
        isClickable = true
        isFocusable = true
        setOnClickListener { open(goods) }
    }

    private fun restore() = Paid.refresh { reached ->
        val found = Paid.mine.size
        when {
            !reached -> tell(R.drawable.settings_ic_offline, s(R.string.shop_offline_title))
            found == 0 -> tell(R.drawable.settings_ic_info, s(R.string.shop_restored_none))
            else -> tell(R.drawable.settings_ic_check, activity.resources.getQuantityString(R.plurals.shop_restored, found, found))
        }
    }
}

/** The offers of several at once. It comes from below, over the page. */
internal class BundleSheet(private val activity: Activity, private val views: ShopViews, private val buy: (Bundle) -> Unit) {
    private fun s(id: Int, vararg args: Any): String = activity.getString(id, *args)
    private val dialog = Dialog(activity, android.R.style.Theme_DeviceDefault_Light_NoActionBar)
    private var chosen = 0

    /** What the dialog shows. */
    val content: View = build()

    private fun build(): View {
        val bundles = Paid.bundles
        val tone = SettingsTone.of(activity)
        val sheet = SettingsKit.column(activity)
        val edge = activity.dp(18)
        sheet.setPadding(edge, activity.dp(10), edge, activity.dp(22))
        val radius = activity.dp(26).toFloat()
        sheet.background = android.graphics.drawable.GradientDrawable().apply {
            // The page is glass on a photo. A sheet over it has to be solid to be read.
            setColor(SettingsTone.over(tone.glass, tone.page) or 0xFF000000.toInt())
            cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
        }
        val head = SettingsKit.line(activity)
        head.addView(SettingsKit.title(activity, s(R.string.shop_bundle_all), 20f), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val size = activity.dp(SettingsKit.TARGET_DP)
        head.addView(SettingsKit.iconButton(activity, View.NO_ID, R.drawable.settings_ic_close, s(R.string.shop_close)).apply { setOnClickListener { dialog.dismiss() } }, LinearLayout.LayoutParams(size, size))
        sheet.addView(head, SettingsKit.fullWidth())
        sheet.addView(views.mosaic(views.samples(9), 9, 40), SettingsKit.fullWidth().apply { topMargin = activity.dp(8) })
        val place = SettingsKit.column(activity)
        val pay = FrameLayout(activity)
        fun prices(bundle: Bundle) = Paid.prices?.get(bundle.id)?.takeIf { Paid.online }
        fun fill() {
            pay.removeAllViews()
            val bundle = bundles[chosen]
            pay.addView(
                views.main(s(R.string.shop_buy_all), prices(bundle)) {
                    dialog.dismiss()
                    buy(bundle)
                },
                FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT),
            )
        }
        val picks = ArrayList<SettingsPick>()
        bundles.forEachIndexed { i, bundle ->
            val have = bundle.goods.count { Paid.standing(it).let { how -> how == Standing.OWNED || how == Standing.UNLOCKING } }
            val note = listOfNotNull(prices(bundle), if (have > 0) s(R.string.shop_bundle_have, have) else s(R.string.shop_bundle_new)).joinToString("\n")
            val pick = SettingsPick(activity, View.NO_ID, s(bundle.title), note) {
                chosen = i
                picks.forEachIndexed { k, one -> one.chosen = k == i }
                fill()
            }
            pick.chosen = i == chosen
            picks += pick
            place.addView(pick, SettingsKit.fullWidth())
        }
        sheet.addView(place, SettingsKit.fullWidth().apply { topMargin = activity.dp(10) })
        sheet.addView(SettingsKit.note(activity, s(R.string.shop_bundle_once)), SettingsKit.fullWidth().apply { setMargins(activity.dp(4), activity.dp(10), activity.dp(4), activity.dp(14)) })
        fill()
        sheet.addView(pay, SettingsKit.fullWidth())
        return ScrollView(activity).apply { addView(sheet) }
    }

    fun show() {
        dialog.setContentView(content)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(0))
            setLayout(MATCH_PARENT, WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setDimAmount(0.45f)
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setWindowAnimations(android.R.style.Animation_InputMethod)
        }
        dialog.setTitle(s(R.string.shop_bundle_all))
        dialog.setCanceledOnTouchOutside(true)
        dialog.show()
    }
}
