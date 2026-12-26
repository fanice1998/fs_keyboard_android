package com.fskeyboard.ime.shop

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import com.fskeyboard.ime.pet.PetKeeper
import com.fskeyboard.ime.pet.Pets
import com.fskeyboard.ime.scene.Scenes
import com.fskeyboard.ime.settings.KeyboardPreferences
import com.fskeyboard.ime.ui.ThemeSpec

/** How one theme or pet stands. */
internal enum class Standing {
    /** Neither bought nor open for now. */
    LOCKED,

    /** Open for as long as the trial lasts. */
    TRIAL,

    /** The store is still waiting for the money. */
    WAITING,

    /** Bought, but its key is not on this phone yet. */
    UNLOCKING,
    OWNED,
}

internal enum class TrialState { NEW, ON, OVER }

/** Something that happened while nobody was looking, to be told once in the settings. */
internal enum class PaidNews {
    TRIAL_OVER,

    /** And what was on the keyboard went with it. */
    TRIAL_OVER_BACK,
    TAKEN_BACK,
    TAKEN_BACK_OFF,
}

/**
 * What of the sold themes and pets may be used on this phone, for the keyboard as well as the settings. The keyboard
 * only ever reads what is written down here: typing never waits for a store or a server.
 *
 * Changing these answers in a changed copy of the app opens nothing by itself, as a theme cannot be drawn without
 * its key. See docs/shop.md.
 */
internal object Paid {
    /** The object that a folder with things to sell has to have. The name is also in proguard-rules.pro. */
    private const val SHELF = "com.fskeyboard.ime.shop.ExtraShop"

    private val packed: ShopShelf? by lazy {
        try {
            Class.forName(SHELF).getField("INSTANCE").get(null) as ShopShelf
        } catch (e: ReflectiveOperationException) {
            null
        }
    }

    /** The shelf of a test, in place of the packed one. */
    var forTests: ShopShelf? = null
    var timeForTests: PhoneTime? = null

    val shelf: ShopShelf? get() = forTests ?: packed

    private var app: Context? = null
    private lateinit var prefs: SharedPreferences
    private lateinit var clock: TrialClock

    private var owned: Set<String> = emptySet()
    private var waiting: Set<String> = emptySet()

    var trial = TrialState.NEW
        private set

    /** The last prices the store gave, or null when it could not be reached. */
    var prices: Map<String, String>? = null
        private set

    /** False after the store could not be reached. */
    var online = true
        private set

    /** Called on the main thread after anything here changed. */
    var onChange: (() -> Unit)? = null

    /** Reads what is written down. The keyboard and the settings both call it first, and again does nothing. */
    fun start(context: Context) {
        val shelf = shelf ?: return
        val app = context.applicationContext ?: context
        if (this.app === app) return
        this.app = app
        prefs = app.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        clock = TrialClock(prefs, timeForTests ?: PhoneTime.Real(app))
        owned = prefs.getStringSet(OWNED, null).orEmpty().toSet()
        waiting = prefs.getStringSet(WAITING, null).orEmpty().toSet()
        trial = TrialState.values().firstOrNull { it.name == prefs.getString(TRIAL, null) } ?: TrialState.NEW
        shelf.counter?.tester?.start(app)
        shelf.keys.start(app, free = !buying)
    }

    fun stopForTests() {
        app = null
        prices = null
        online = true
        onChange = null
        owned = emptySet()
        waiting = emptySet()
        trial = TrialState.NEW
    }

    /** True when things have to be bought here. A test build is its maker's own and has everything, until it is told to act like a buyer's. */
    val buying: Boolean
        get() {
            val shelf = shelf ?: return false
            val tester = shelf.counter?.tester ?: return true
            return tester.buyerView
        }

    /** A test build outside of the buyer's view, where nothing has to be typed for either. */
    val testing: Boolean get() = shelf?.counter?.tester?.buyerView == false

    /** Whether the settings have the shop. */
    val hasShop: Boolean get() = buying && shelf?.goods?.isNotEmpty() == true

    val goods: List<Goods> get() = shelf?.goods.orEmpty()

    fun goods(id: String?): Goods? = goods.firstOrNull { it.id == id }

    fun nameOf(goods: Goods): Int = if (goods.isPet) Pets.all.first { it.id == goods.id }.title else Scenes.all.first { it.id == goods.id }.title

    // ---- What may be used ----

    fun standing(id: String): Standing = when {
        id in owned -> if (shelf?.keys?.opens(id) == true) Standing.OWNED else Standing.UNLOCKING
        id in waiting && trial != TrialState.ON -> Standing.WAITING
        trial == TrialState.ON && goods(id) != null -> if (shelf?.keys?.opens(id) == true) Standing.TRIAL else Standing.LOCKED
        id in waiting -> Standing.WAITING
        else -> Standing.LOCKED
    }

    fun isWaiting(id: String): Boolean = id in waiting && id !in owned

    /** Whether the keyboard may draw the scene or pet [id]. Asked for every time one is looked up, so it only looks into memory. */
    fun isOpen(id: String): Boolean = !buying || standing(id).let { it == Standing.OWNED || it == Standing.TRIAL }

    /** Everything that was bought, in the order of the shop. */
    val mine: List<Goods> get() = goods.filter { it.id in owned || isWaiting(it.id) }

    fun trialLeft(): Long = if (trial == TrialState.ON) clock.left() else 0L

    /** The bundles that would still bring something new. */
    val bundles: List<Bundle> get() = shelf?.bundles.orEmpty().filter { bundle -> bundle.goods.any { it !in owned } }

    // ---- The store and the server ----

    /** Asks the store for prices and for what was bought, and the server for keys that are missing. [done] gets false when the store cannot be reached. */
    fun refresh(done: (Boolean) -> Unit = {}) {
        val counter = shelf?.counter
        if (app == null || counter == null) {
            online = false
            changed()
            done(false)
            return
        }
        counter.store.prices(goods.map { it.id } + shelf?.bundles.orEmpty().map { it.id }) { found ->
            prices = found
            counter.store.owned { purchases ->
                online = found != null && purchases != null
                // What cannot be read is not taken away: without a connection everything goes on as before.
                if (purchases != null) book(purchases)
                changed()
                done(online)
            }
        }
    }

    private fun goodsOf(purchase: Purchase): Set<String> =
        shelf?.bundles.orEmpty().firstOrNull { it.id == purchase.id }?.goods ?: setOf(purchase.id)

    private fun book(purchases: List<Purchase>) {
        val paid = purchases.filter { it.paid }
        val before = owned
        owned = paid.flatMapTo(LinkedHashSet()) { goodsOf(it) }
        waiting = purchases.filter { !it.paid }.flatMapTo(LinkedHashSet()) { goodsOf(it) } - owned
        prefs.edit().putStringSet(OWNED, owned).putStringSet(WAITING, waiting).apply()
        val back = before - owned
        if (back.isNotEmpty()) takeBack(back)
        val keys = shelf?.keys ?: return
        val counter = shelf?.counter ?: return
        if (owned.all { keys.opens(it) }) {
            for (purchase in paid) if (!purchase.arrived) counter.store.arrived(purchase)
            return
        }
        counter.server.unlock(paid) { found ->
            if (found != null) {
                keys.take(found)
                for (purchase in paid) if (!purchase.arrived) counter.store.arrived(purchase)
            }
            changed()
        }
    }

    /** The money for these went back to the buyer. */
    private fun takeBack(ids: Set<String>) {
        if (trial != TrialState.ON) shelf?.keys?.drop(ids)
        prefs.edit().putBoolean(PUT_BACK, true).putString(NEWS, PaidNews.TAKEN_BACK.name).apply()
        app?.let { settle(it) }
    }

    /** Buys one thing or a bundle. After [PayResult.PAID] it is written down, and its key is asked for. */
    fun buy(activity: Activity, id: String, done: (PayResult) -> Unit) {
        val counter = shelf?.counter
        if (counter == null) {
            done(PayResult.OFFLINE)
            return
        }
        counter.store.buy(activity, id) { result ->
            when (result) {
                PayResult.PAID, PayResult.WAITING -> refresh { done(result) }
                PayResult.OFFLINE -> {
                    online = false
                    changed()
                    done(result)
                }
                else -> done(result)
            }
        }
    }

    enum class TrialResult { STARTED, USED, REFUSED, OFFLINE }

    /** Opens everything for a few days, once for each phone. */
    fun startTrial(done: (TrialResult) -> Unit) {
        val counter = shelf?.counter
        val app = app
        if (counter == null || app == null) {
            done(TrialResult.OFFLINE)
            return
        }
        counter.server.startTrial { answer ->
            val result = when (answer) {
                is TrialAnswer.Granted -> {
                    remember(app)
                    shelf?.keys?.take(answer.keys)
                    clock.start(answer.millis)
                    setTrial(TrialState.ON)
                    TrialResult.STARTED
                }
                TrialAnswer.Used -> {
                    setTrial(TrialState.OVER)
                    TrialResult.USED
                }
                TrialAnswer.Refused -> TrialResult.REFUSED
                TrialAnswer.Offline -> TrialResult.OFFLINE
            }
            online = answer != TrialAnswer.Offline
            changed()
            done(result)
        }
    }

    private fun setTrial(state: TrialState) {
        trial = state
        prefs.edit().putString(TRIAL, state.name).apply()
    }

    // ---- What is on the keyboard ----

    /** Whether [id] is on the keyboard now. */
    fun isWorn(context: Context, id: String): Boolean {
        val goods = goods(id) ?: return false
        return if (goods.isPet) PetKeeper(context).pet?.id == id else KeyboardPreferences(context).themeSpec().scene == id
    }

    /** Puts [id] on the keyboard. */
    fun wear(context: Context, id: String) {
        val goods = goods(id) ?: return
        if (!isOpen(id)) return
        remember(context)
        if (goods.isPet) {
            PetKeeper(context).choose(Pets.of(id))
        } else {
            val prefs = KeyboardPreferences(context)
            Scenes.of(id)?.let { prefs.setThemeSpec(it.apply(prefs.themeSpec()), flush = true) }
        }
        changed()
    }

    /** Takes [id] off the keyboard again: back to the theme before it, or no pet. */
    fun takeOff(context: Context, id: String) {
        val goods = goods(id) ?: return
        if (goods.isPet) {
            PetKeeper(context).choose(null)
        } else {
            val prefs = KeyboardPreferences(context)
            prefs.setThemeSpec(before(prefs.themeSpec()), flush = true)
        }
        changed()
    }

    /**
     * Keeps the theme and the pet that are on now, to go back to when what comes next has to go. What is only there
     * for the trial is not worth keeping, as it would have to go as well.
     */
    fun remember(context: Context) {
        if (!buying || app == null) return
        val spec = KeyboardPreferences(context).themeSpec()
        if (stays(spec.scene)) prefs.edit().putString(THEME_BEFORE, spec.encode()).apply()
        val pet = PetKeeper(context).pet?.id
        if (stays(pet)) prefs.edit().putString(PET_BEFORE, pet.orEmpty()).apply()
    }

    private fun stays(id: String?): Boolean = id == null || goods(id) == null || id in owned

    private fun before(now: ThemeSpec): ThemeSpec =
        ThemeSpec.decode(prefs.getString(THEME_BEFORE, null))?.takeIf { it.scene != now.scene && (it.scene == null || Scenes.of(it.scene) != null) } ?: now.copy(scene = null)

    /**
     * The end of the trial, and of what was given back. The keyboard calls it when it opens and never while someone
     * types, so that a theme does not change under the fingers. True when the theme or the pet is another now.
     */
    fun settle(context: Context): Boolean {
        if (!buying || app == null) return false
        if (trial == TrialState.ON && clock.left() == 0L) {
            setTrial(TrialState.OVER)
            shelf?.keys?.drop(goods.map { it.id }.toSet() - owned)
            prefs.edit().putBoolean(PUT_BACK, true).putString(NEWS, PaidNews.TRIAL_OVER.name).apply()
        }
        if (!prefs.getBoolean(PUT_BACK, false)) return false
        prefs.edit().putBoolean(PUT_BACK, false).apply()
        var changed = false
        val theme = KeyboardPreferences(context)
        val spec = theme.themeSpec()
        if (isLocked(spec.scene)) {
            theme.setThemeSpec(before(spec), flush = true)
            changed = true
        }
        val pets = PetKeeper(context)
        if (isLocked(pets.chosenId)) {
            pets.choose(Pets.of(prefs.getString(PET_BEFORE, null)))
            changed = true
        }
        if (changed) {
            val off = if (news == PaidNews.TAKEN_BACK) PaidNews.TAKEN_BACK_OFF else PaidNews.TRIAL_OVER_BACK
            prefs.edit().putString(NEWS, off.name).apply()
        }
        return changed
    }

    /** Whether [id] is something that has to be bought first. A scene in one of its colors counts as the scene. */
    fun isLocked(id: String?): Boolean {
        if (id == null || !buying) return false
        val base = Scenes.baseOf(id)?.id ?: id
        return (goods(base) != null || Scenes.baseOf(id) != null || Pets.all.any { it.id == id }) && !isOpen(base)
    }

    // ---- News ----

    val news: PaidNews? get() = if (app == null) null else PaidNews.values().firstOrNull { it.name == prefs.getString(NEWS, null) }

    fun newsRead() {
        if (app != null) prefs.edit().remove(NEWS).apply()
    }

    private fun changed() {
        onChange?.invoke()
    }

    /** For a test build: everything as on a phone that never saw the shop, with [free] as it is now. */
    fun startOver(context: Context) {
        if (app == null) start(context)
        val shelf = shelf ?: return
        shelf.keys.drop(goods.map { it.id }.toSet())
        prefs.edit().clear().apply()
        owned = emptySet()
        waiting = emptySet()
        trial = TrialState.NEW
        prices = null
        online = true
        shelf.keys.start(app ?: context, free = !buying)
        changed()
    }

    /** For a test build: the trial ends the next time the keyboard or the settings open. */
    fun endTrialSoon() {
        if (trial == TrialState.ON) clock.start(1L)
    }

    /** For a test build: the buyer's view was switched. */
    fun viewChanged(context: Context) {
        if (app == null) start(context)
        shelf?.keys?.start(app ?: context, free = !buying)
        changed()
    }

    private const val NAME = "shop"
    private const val OWNED = "owned"
    private const val WAITING = "waiting"
    private const val TRIAL = "trial"
    private const val THEME_BEFORE = "theme_before"
    private const val PET_BEFORE = "pet_before"
    private const val PUT_BACK = "put_back"
    private const val NEWS = "news"
}
