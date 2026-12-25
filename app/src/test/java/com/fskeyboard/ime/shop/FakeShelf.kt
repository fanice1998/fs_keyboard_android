package com.fskeyboard.ime.shop

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import com.fskeyboard.ime.R
import com.fskeyboard.ime.scene.KeyboardScene
import com.fskeyboard.ime.scene.SceneChip
import com.fskeyboard.ime.scene.SceneColors
import com.fskeyboard.ime.scene.SceneKey
import com.fskeyboard.ime.scene.ScenePainter
import com.fskeyboard.ime.scene.SceneStage
import com.fskeyboard.ime.scene.Scenes
import com.fskeyboard.ime.scene.sceneSpec
import com.fskeyboard.ime.ui.ThemeSpec

/** Two themes to sell and one that is not for sale, with a store and a server that answer what the test says. */
internal class FakeShelf(pet: String? = null) : ShopShelf, KeyRing, ShopCounter, PayStore, KeyServer {
    class Plain(override val id: String) : KeyboardScene {
        override val title = R.string.theme_home_scenes
        override fun apply(current: ThemeSpec): ThemeSpec {
            val colors = SceneColors(-1, -1, -1, 0xFF10243B.toInt(), 0xFF45607A.toInt(), 0xFFA5243A.toInt(), -1)
            return sceneSpec(current, id, colors, colors, cornerDp = 9)
        }

        override fun painter(stage: SceneStage) = object : ScenePainter(stage) {
            override fun drawBack(canvas: Canvas) = Unit
            override fun drawKey(canvas: Canvas, key: SceneKey) = Unit
            override fun hintInk(key: SceneKey) = 0
            override fun drawChip(canvas: Canvas, chip: SceneChip) = Unit
        }
    }

    class Time(override var wall: Long = 1_800_000_000_000L, override var running: Long = 5_000_000L, override var boot: Int = 3) : PhoneTime {
        fun pass(millis: Long) {
            wall += millis
            running += millis
        }
    }

    val time = Time()

    init {
        Scenes.forTests = listOf(Plain("sea"), Plain("wood"), Plain("own"))
        Paid.forTests = this
        Paid.timeForTests = time
    }

    fun close() {
        Scenes.forTests = null
        Paid.forTests = null
        Paid.timeForTests = null
        Paid.stopForTests()
    }

    override val goods = listOfNotNull(goods("sea", GoodsKind.ANIMAL), goods("wood", GoodsKind.VIEW), pet?.let { goods(it, GoodsKind.PET) })
    override val bundles = listOf(Bundle("all", R.string.shop_buy_all, setOf("sea", "wood")))
    override val keys: KeyRing get() = this
    override val counter: ShopCounter get() = this
    override val store: PayStore get() = this
    override val server: KeyServer get() = this
    override val tester: ShopTester? = null

    private fun goods(id: String, kind: GoodsKind) = Goods(id, kind, R.string.shop_buy_theme, listOf(R.string.shop_pet_grow to R.string.shop_pet_grow_note), "$id.webp", "$id.webp")

    // ---- The keys ----

    val held = HashSet<String>()
    override fun start(context: Context, free: Boolean) = Unit
    override fun opens(id: String) = id in held
    override fun take(keys: Map<String, ByteArray>) {
        held += keys.keys
    }

    override fun drop(ids: Set<String>) {
        held -= ids
    }

    // ---- The store and the server ----

    var reachable = true
    var serverUp = true
    var next = PayResult.PAID
    var trialUsed = false
    val paid = LinkedHashSet<String>()
    val pending = LinkedHashSet<String>()
    val arrived = HashSet<String>()

    override fun prices(ids: List<String>, done: (Map<String, String>?) -> Unit) = done(if (reachable) ids.associateWith { "$1" } else null)

    override fun buy(activity: Activity, id: String, done: (PayResult) -> Unit) {
        if (next == PayResult.PAID) paid += id
        if (next == PayResult.WAITING) pending += id
        done(if (reachable) next else PayResult.OFFLINE)
    }

    override fun owned(done: (List<Purchase>?) -> Unit) = done(
        if (reachable) paid.map { Purchase(it, "t", true, it in arrived) } + (pending - paid).map { Purchase(it, "t", false, false) } else null,
    )

    override fun arrived(purchase: Purchase) {
        arrived += purchase.id
    }

    override fun openOrders(activity: Activity) = Unit

    override fun unlock(purchases: List<Purchase>, done: (Map<String, ByteArray>?) -> Unit) =
        done(if (serverUp) purchases.flatMap { one -> bundles.firstOrNull { it.id == one.id }?.goods ?: setOf(one.id) }.associateWith { ByteArray(32) } else null)

    override fun startTrial(done: (TrialAnswer) -> Unit) = done(
        when {
            !serverUp -> TrialAnswer.Offline
            trialUsed -> TrialAnswer.Used
            else -> TrialAnswer.Granted(THREE_DAYS, goods.associate { it.id to ByteArray(32) }).also { trialUsed = true }
        },
    )

    companion object {
        const val HOUR = 3_600_000L
        const val THREE_DAYS = 72 * HOUR
    }
}
