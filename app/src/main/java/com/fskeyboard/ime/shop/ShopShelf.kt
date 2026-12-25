package com.fskeyboard.ime.shop

import android.app.Activity
import android.content.Context
import com.fskeyboard.ime.settings.SettingsCard

/**
 * Themes and pets that are sold, from outside this project. A build that has them has an object of the name in
 * [Paid]. The project itself sells nothing: without one there is no shop and nothing is locked. See docs/shop.md.
 */
internal interface ShopShelf {
    /** In the order the shop shows them. */
    val goods: List<Goods>

    /** The offers of several at once, the smallest first. */
    val bundles: List<Bundle>

    val keys: KeyRing

    /** Where the money and the keys come from. Null in a build that has neither: then nothing can be bought in it. */
    val counter: ShopCounter?
}

internal enum class GoodsKind { ANIMAL, VIEW, FUN, PET }

/** One theme or pet. [id] is that of its scene or pet, and of what is bought. */
internal class Goods(
    val id: String,
    val kind: GoodsKind,
    /** What it does, in one sentence. */
    val line: Int,
    /** What there is to know, a name and a line each. */
    val facts: List<Pair<Int, Int>>,
    /** The assets with its picture by day and by night. The real thing cannot be drawn before it is unlocked. */
    val day: String,
    val dark: String,
    /** The same, moving, for a few seconds. Null where there is none. */
    val dayFilm: String? = null,
    val darkFilm: String? = null,
) {
    val isPet: Boolean get() = kind == GoodsKind.PET
    fun picture(night: Boolean): String = if (night) dark else day

    /** The asset with a pet at [stage]. Only pets have them. */
    fun stage(stage: Int, night: Boolean): String = picture(night).replace(".webp", "-${stage + 1}.webp")
    fun film(night: Boolean): String? = if (night) darkFilm else dayFilm
}

internal class Bundle(val id: String, val title: Int, val goods: Set<String>)

/** Holds the keys of what is unlocked on this phone. */
internal interface KeyRing {
    /** Called before anything else. [free] opens everything, which only a test build can do. */
    fun start(context: Context, free: Boolean)

    /** Whether [id] can be drawn: its key is here, or it was never locked. */
    fun opens(id: String): Boolean
    fun take(keys: Map<String, ByteArray>)
    fun drop(ids: Set<String>)
}

/** Every answer comes on the main thread. */
internal interface ShopCounter {
    val store: PayStore
    val server: KeyServer

    /** What a test build has to try the shop with. Null in a build that is sold. */
    val tester: ShopTester?
}

/** Where things are paid for, which is Google Play in the end. */
internal interface PayStore {
    /** The price of each thing, as the store writes it. Null when it cannot be reached. */
    fun prices(ids: List<String>, done: (Map<String, String>?) -> Unit)

    fun buy(activity: Activity, id: String, done: (PayResult) -> Unit)

    /** What the account of this phone has bought, and what is still being paid. Null when it cannot be reached. */
    fun owned(done: (List<Purchase>?) -> Unit)

    /** Tells the store that [purchase] arrived. Without it the money goes back after three days. */
    fun arrived(purchase: Purchase)

    /** The page with receipts and refunds. */
    fun openOrders(activity: Activity)
}

internal enum class PayResult { PAID, WAITING, CANCELLED, FAILED, OFFLINE }

/** [token] is the proof of the store. It is only ever sent to the [KeyServer]. */
internal class Purchase(val id: String, val token: String, val paid: Boolean, val arrived: Boolean)

/** Gives out the keys, after it asked the store itself. */
internal interface KeyServer {
    /** The keys of everything in [purchases]. Null when it cannot be reached or does not agree. */
    fun unlock(purchases: List<Purchase>, done: (Map<String, ByteArray>?) -> Unit)

    fun startTrial(done: (TrialAnswer) -> Unit)
}

internal sealed interface TrialAnswer {
    class Granted(val millis: Long, val keys: Map<String, ByteArray>) : TrialAnswer

    /** This phone had its trial, maybe before the app was installed again. */
    data object Used : TrialAnswer

    /** Not on this phone. Buying still works. */
    data object Refused : TrialAnswer
    data object Offline : TrialAnswer
}

/** The switches of a test build. */
internal interface ShopTester {
    /** Called before anything else. */
    fun start(context: Context)

    /** False opens everything, as in a build for oneself. True shows the app as someone sees it who bought nothing yet. */
    var buyerView: Boolean

    /** Puts the other switches on [card]. [changed] is called after each change. */
    fun fill(activity: Activity, card: SettingsCard, changed: () -> Unit)
}
