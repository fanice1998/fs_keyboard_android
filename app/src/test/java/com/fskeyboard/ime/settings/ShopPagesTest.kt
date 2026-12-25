package com.fskeyboard.ime.settings

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.shop.FakeShelf
import com.fskeyboard.ime.shop.Paid
import com.fskeyboard.ime.shop.PayResult
import com.fskeyboard.ime.shop.Standing
import com.fskeyboard.ime.shop.TrialState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The way through the shop, and what each page offers in each state. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
class ShopPagesTest {
    private var shelf: FakeShelf? = null
    private lateinit var activity: ImeSettingsActivity

    @After
    fun tearDown() {
        shelf?.close()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun open(sells: Boolean = true) {
        if (sells) shelf = FakeShelf()
        activity = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().get()
        idle()
        tap(R.id.menu_appearance)
    }

    private fun tap(id: Int) {
        activity.findViewById<View>(id).performClick()
        idle()
    }

    private fun all(view: View): List<View> = if (view.visibility != View.VISIBLE) emptyList() else listOf(view) + ((view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { all(g.getChildAt(it)) } }.orEmpty())
    private val seen get() = all(activity.findViewById(R.id.settings_root))
    private val words get() = seen.filterIsInstance<TextView>().map { it.text.toString() }
    private fun s(id: Int) = activity.getString(id)
    private fun tile(index: Int) = seen.filter { it.isClickable && it.contentDescription?.contains(s(R.string.shop_not_bought)) == true }[index]

    private fun button(id: Int): TextView? = seen.firstOrNull { it.id == id } as TextView?

    @Test
    fun withoutThingsToSellThereIsNoShop() {
        assumeTrue("this build has some", Paid.shelf == null)
        open(sells = false)
        assertNull(activity.findViewById<View>(R.id.shop_door))
        assertNull(activity.findViewById<View>(R.id.page_shop))
    }

    @Test
    fun fromTheLookIntoTheShopToOneThemeAndBack() {
        open()
        tap(R.id.shop_door)
        assertTrue(s(R.string.shop_trial_title) in words.joinToString("\n"))
        tile(0).performClick()
        idle()
        assertEquals(s(R.string.shop_buy_theme) + "  $1", button(R.id.shop_main_button)!!.text)
        assertEquals(s(R.string.shop_try_all), button(R.id.shop_item_trial_button)!!.text)
        for (page in listOf(R.id.page_shop, R.id.page_appearance, R.id.settings_menu)) {
            @Suppress("DEPRECATION")
            activity.onBackPressed()
            idle()
            assertEquals(View.VISIBLE, activity.findViewById<View>(page).visibility)
        }
    }

    private fun openFirst() {
        open()
        tap(R.id.shop_door)
        tile(0).performClick()
        idle()
    }

    @Test
    fun buyingPutsItOnAndTakingItOffIsOneTapAway() {
        openFirst()
        button(R.id.shop_main_button)!!.performClick()
        idle()
        assertTrue(Paid.isWorn(activity, "sea"))
        assertNotNull(button(R.id.shop_try_box))
        assertNull(button(R.id.shop_main_button))
        button(R.id.shop_other_button)!!.performClick()
        idle()
        assertTrue(!Paid.isWorn(activity, "sea"))
        assertEquals(s(R.string.shop_wear_theme), button(R.id.shop_main_button)!!.text)
    }

    @Test
    fun aFailedPaymentSaysSoAndCanBeTriedAgain() {
        openFirst()
        shelf!!.next = PayResult.FAILED
        button(R.id.shop_main_button)!!.performClick()
        idle()
        assertTrue(s(R.string.shop_failed) in words)
        assertEquals(s(R.string.shop_again) + "  $1", button(R.id.shop_main_button)!!.text)
        shelf!!.next = PayResult.CANCELLED
        button(R.id.shop_main_button)!!.performClick()
        idle()
        assertTrue("after a cancel there is nothing to say", s(R.string.shop_failed) !in words)
    }

    @Test
    fun aWaitingPaymentHasNoButtons() {
        openFirst()
        shelf!!.next = PayResult.WAITING
        button(R.id.shop_main_button)!!.performClick()
        idle()
        assertTrue(s(R.string.shop_waiting_title) in words)
        assertNull(button(R.id.shop_main_button))
        assertNull(button(R.id.shop_other_button))
    }

    @Test
    fun theTrialStartsOnTheThemeThatIsShown() {
        openFirst()
        button(R.id.shop_item_trial_button)!!.performClick()
        idle()
        assertEquals(TrialState.ON, Paid.trial)
        assertTrue(Paid.isWorn(activity, "sea"))
        assertEquals(s(R.string.shop_off_theme), button(R.id.shop_other_button)!!.text)
        assertNotNull(button(R.id.shop_main_button))
    }

    @Test
    fun withoutAConnectionItSaysWhatStillWorks() {
        shelf = FakeShelf().apply { reachable = false }
        activity = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().get()
        idle()
        tap(R.id.menu_appearance)
        tap(R.id.shop_door)
        assertTrue(s(R.string.shop_offline_note) in words)
        assertNull(button(R.id.shop_trial_button))
        tile(0).performClick()
        idle()
        assertNull(button(R.id.shop_main_button))
        shelf!!.reachable = true
        button(R.id.shop_other_button)!!.performClick()
        idle()
        assertNotNull(button(R.id.shop_main_button))
    }

    @Test
    fun aRefreshThatChangesNothingLeavesThePageAlone() {
        openFirst()
        val box = seen.first { it is FilmView }
        Paid.refresh()
        idle()
        assertTrue(seen.any { it === box })
    }

    @Test
    fun whatWasBoughtIsListedAndLeadsBackToWhereItWasOpened() {
        open()
        shelf!!.paid += "wood"
        Paid.refresh()
        tap(R.id.shop_door)
        tap(R.id.shop_mine_row)
        assertEquals(Standing.OWNED, Paid.standing("wood"))
        assertEquals(1, words.count { it.startsWith(s(R.string.theme_home_scenes)) })
        @Suppress("DEPRECATION")
        activity.onBackPressed()
        idle()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.page_shop).visibility)
        @Suppress("DEPRECATION")
        activity.onBackPressed()
        idle()
        tap(R.id.look_mine_row)
        @Suppress("DEPRECATION")
        activity.onBackPressed()
        idle()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.page_appearance).visibility)
    }

    /** Every button is large enough for a finger, and says what it is. */
    @Test
    fun everyButtonCanBeHitAndHasAName() {
        open()
        for (step in listOf<() -> Unit>({ tap(R.id.shop_door) }, { tile(0).performClick() })) {
            step()
            idle()
            val least = 44 * activity.resources.displayMetrics.density
            for (view in seen.filter { it.isClickable && it.isShown }) {
                assertTrue("$view ${view.height}", view.height >= least && view.width >= least)
                val said = view.contentDescription ?: (view as? TextView)?.text ?: all(view).filterIsInstance<TextView>().joinToString { it.text }
                assertTrue("$view", said.isNotBlank())
            }
        }
    }
}
