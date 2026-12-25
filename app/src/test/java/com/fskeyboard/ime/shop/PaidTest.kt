package com.fskeyboard.ime.shop

import android.app.Activity
import android.content.Context
import com.fskeyboard.ime.scene.Scenes
import com.fskeyboard.ime.settings.KeyboardPreferences
import com.fskeyboard.ime.shop.FakeShelf.Companion.HOUR
import com.fskeyboard.ime.shop.FakeShelf.Companion.THREE_DAYS
import com.fskeyboard.ime.ui.BuiltinTheme
import com.fskeyboard.ime.ui.ThemeShelfActions
import com.fskeyboard.ime.ui.ThemeSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What is open and when, from the first look into the shop to a refund. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PaidTest {
    private lateinit var shelf: FakeShelf
    private lateinit var app: Context
    private val activity get() = Robolectric.buildActivity(Activity::class.java).get()

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        shelf = FakeShelf()
        Paid.start(app)
    }

    @After
    fun tearDown() = shelf.close()

    /** The app was closed and is opened again. */
    private fun again() {
        Paid.stopForTests()
        Paid.start(app)
    }

    private val theme: ThemeSpec get() = KeyboardPreferences(app).themeSpec()
    private fun put(spec: ThemeSpec) = KeyboardPreferences(app).setThemeSpec(spec, flush = true)
    private fun scene(id: String) = Scenes.baseOf(id)!!.apply(BuiltinTheme.PAPER.spec())

    @Test
    fun withoutThingsToSellNothingIsLocked() {
        shelf.close()
        Scenes.forTests = listOf(FakeShelf.Plain("sea"))
        assertNotNull(Scenes.of("sea"))
        assertFalse(Paid.hasShop)
        assertFalse(Paid.settle(app))
        Scenes.forTests = null
    }

    @Test
    fun whatIsNotBoughtCannotBeUsed() {
        assertNull(Scenes.of("sea"))
        assertTrue(Paid.isLocked("sea"))
        // One that is not for sale is not in the app either, as far as a buyer can see.
        assertNull(Scenes.of("own"))
        assertTrue(Paid.isLocked("own"))
        assertFalse(Paid.isLocked(null))
        assertFalse(Paid.isLocked("from another app"))
        Paid.wear(app, "sea")
        assertNull(theme.scene)
    }

    @Test
    fun aPurchaseOpensOneAndIsConfirmed() {
        Paid.buy(activity, "sea") { assertEquals(PayResult.PAID, it) }
        assertEquals(Standing.OWNED, Paid.standing("sea"))
        assertEquals(Standing.LOCKED, Paid.standing("wood"))
        assertEquals(setOf("sea"), shelf.arrived)
        Paid.wear(app, "sea")
        assertEquals("sea", theme.scene)
        again()
        shelf.reachable = false
        Paid.refresh()
        assertNotNull("bought things work without a connection", Scenes.of("sea"))
    }

    @Test
    fun aBundleOpensAllOfIt() {
        Paid.buy(activity, "all") {}
        assertEquals(listOf(Standing.OWNED, Standing.OWNED), shelf.goods.map { Paid.standing(it.id) })
        assertTrue(Paid.bundles.isEmpty())
        assertNull("what is not in it stays closed", Scenes.of("own"))
    }

    @Test
    fun aPaymentThatIsStillWaitingOpensNothing() {
        shelf.next = PayResult.WAITING
        Paid.buy(activity, "sea") {}
        assertEquals(Standing.WAITING, Paid.standing("sea"))
        assertNull(Scenes.of("sea"))
        assertTrue(shelf.arrived.isEmpty())
        again()
        assertEquals(Standing.WAITING, Paid.standing("sea"))
        shelf.paid += "sea"
        Paid.refresh()
        assertEquals(Standing.OWNED, Paid.standing("sea"))
    }

    @Test
    fun cancelledAndFailedPaymentsChangeNothing() {
        for (result in listOf(PayResult.CANCELLED, PayResult.FAILED)) {
            shelf.next = result
            Paid.buy(activity, "sea") { assertEquals(result, it) }
            assertEquals(Standing.LOCKED, Paid.standing("sea"))
        }
    }

    @Test
    fun paidButWithoutItsKeyItWaitsAndIsNotConfirmed() {
        shelf.serverUp = false
        Paid.buy(activity, "sea") {}
        assertEquals(Standing.UNLOCKING, Paid.standing("sea"))
        assertNull(Scenes.of("sea"))
        assertTrue("the money goes back by itself when the key never comes", shelf.arrived.isEmpty())
        shelf.serverUp = true
        Paid.refresh()
        assertEquals(Standing.OWNED, Paid.standing("sea"))
        assertEquals(setOf("sea"), shelf.arrived)
    }

    /** Someone writes into the file that everything is bought. */
    @Test
    fun aForgedRecordOpensNothingWithoutAKey() {
        app.getSharedPreferences("shop", Context.MODE_PRIVATE).edit().putStringSet("owned", setOf("sea", "wood")).putString("trial", "ON").putLong("trial_left", 1L shl 50).commit()
        again()
        assertNull(Scenes.of("sea"))
        assertNull(Scenes.of("wood"))
    }

    @Test
    fun aRefundLocksItAndPutsTheOldThemeBack() {
        val mine = BuiltinTheme.MATCHA.spec()
        put(mine)
        Paid.buy(activity, "sea") {}
        Paid.wear(app, "sea")
        shelf.paid.clear()
        Paid.refresh()
        assertEquals(Standing.LOCKED, Paid.standing("sea"))
        assertEquals(mine, theme)
        assertEquals(PaidNews.TAKEN_BACK_OFF, Paid.news)
        assertFalse("sea" in shelf.held)
    }

    @Test
    fun nothingIsTakenAwayWhileTheStoreCannotBeReached() {
        Paid.buy(activity, "sea") {}
        shelf.paid.clear()
        shelf.reachable = false
        Paid.refresh { assertFalse(it) }
        assertEquals(Standing.OWNED, Paid.standing("sea"))
    }

    @Test
    fun theTrialOpensEverythingForThreeDaysOnce() {
        Paid.startTrial { assertEquals(Paid.TrialResult.STARTED, it) }
        assertEquals(listOf(Standing.TRIAL, Standing.TRIAL), shelf.goods.map { Paid.standing(it.id) })
        assertNull(Scenes.of("own"))
        shelf.time.pass(THREE_DAYS - HOUR)
        assertFalse(Paid.settle(app))
        assertEquals(HOUR, Paid.trialLeft())
        shelf.time.pass(HOUR)
        Paid.settle(app)
        assertEquals(TrialState.OVER, Paid.trial)
        assertNull(Scenes.of("sea"))
        assertTrue(shelf.held.isEmpty())
        Paid.startTrial { assertEquals(Paid.TrialResult.USED, it) }
        assertEquals(TrialState.OVER, Paid.trial)
    }

    /** Taking the app off the phone forgets everything here, but not on the server. */
    @Test
    fun anotherInstallGetsNoSecondTrial() {
        Paid.startTrial {}
        app.getSharedPreferences("shop", Context.MODE_PRIVATE).edit().clear().commit()
        shelf.held.clear()
        again()
        assertEquals(TrialState.NEW, Paid.trial)
        Paid.startTrial { assertEquals(Paid.TrialResult.USED, it) }
        assertNull(Scenes.of("sea"))
    }

    @Test
    fun theThemeChangesOnlyWhenTheKeyboardOpensNext() {
        val mine = BuiltinTheme.MATCHA.spec()
        put(mine)
        Paid.startTrial {}
        Paid.wear(app, "sea")
        Paid.wear(app, "wood")
        shelf.time.pass(THREE_DAYS * 2)
        assertNotNull("it stays while someone types", Scenes.of("wood"))
        assertTrue(Paid.settle(app))
        assertEquals("back to what was there before both", mine, theme)
        assertEquals(PaidNews.TRIAL_OVER_BACK, Paid.news)
        assertFalse(Paid.settle(app))
    }

    @Test
    fun theEndLeavesAThemeOfOnesOwnAlone() {
        Paid.startTrial {}
        Paid.wear(app, "sea")
        val mine = BuiltinTheme.INK.spec()
        put(mine)
        shelf.time.pass(THREE_DAYS)
        assertFalse(Paid.settle(app))
        assertEquals(mine, theme)
        assertEquals(PaidNews.TRIAL_OVER, Paid.news)
        Paid.newsRead()
        assertNull(Paid.news)
    }

    @Test
    fun whatIsBoughtDuringTheTrialStays() {
        Paid.startTrial {}
        Paid.wear(app, "sea")
        Paid.buy(activity, "sea") {}
        shelf.time.pass(THREE_DAYS)
        assertFalse(Paid.settle(app))
        assertEquals("sea", theme.scene)
        assertEquals(Standing.OWNED, Paid.standing("sea"))
        assertEquals(setOf("sea"), shelf.held)
    }

    @Test
    fun aClockSetBackDoesNotMakeTheTrialLonger() {
        Paid.startTrial {}
        shelf.time.wall -= 1000 * HOUR
        shelf.time.running += 71 * HOUR
        assertEquals(HOUR, Paid.trialLeft())
        // Set back again over a restart: the time in between is not known, but what was gone stays gone.
        shelf.time.boot++
        shelf.time.running = HOUR / 2
        shelf.time.wall -= 1000 * HOUR
        assertEquals(HOUR, Paid.trialLeft())
        shelf.time.pass(HOUR)
        assertEquals(0L, Paid.trialLeft())
    }

    /** A phone whose clock was wrong for a moment does not lose the trial over it. */
    @Test
    fun aClockThatJumpsAheadTakesNothingAwayWhileThePhoneIsOn() {
        Paid.startTrial {}
        shelf.time.wall += 5000 * HOUR
        shelf.time.running += HOUR
        assertEquals(THREE_DAYS - HOUR, Paid.trialLeft())
    }

    @Test
    fun aRestartGoesOnWithTheClockOnTheScreen() {
        Paid.startTrial {}
        shelf.time.boot++
        shelf.time.running = 60_000L
        shelf.time.wall += 10 * HOUR
        again()
        assertEquals(THREE_DAYS - 10 * HOUR, Paid.trialLeft())
    }

    @Test
    fun takingAThemeOffGoesBackToTheOneBefore() {
        val mine = BuiltinTheme.MATCHA.spec()
        put(mine)
        Paid.buy(activity, "sea") {}
        Paid.wear(app, "sea")
        Paid.takeOff(app, "sea")
        assertEquals(mine, theme)
    }

    /** The button on the keyboard has no place to say what something costs, so it passes over it. */
    @Test
    fun theThemeButtonOnlyGoesToWhatIsOpen() {
        val store = ThemeShelfActions.store(app)
        val first = BuiltinTheme.MATCHA.spec()
        put(first)
        store.save(first, "one", emptyList(), 1L, "x")
        store.save(scene("sea"), "two", emptyList(), 2L, "x")
        store.save(BuiltinTheme.INK.spec(), "three", emptyList(), 3L, "x")
        repeat(4) {
            assertTrue(ThemeShelfActions.switchToNext(app) is ThemeShelfActions.Switch.To)
            assertNull(theme.scene)
        }
        Paid.buy(activity, "sea") {}
        val seen = (0..3).map {
            ThemeShelfActions.switchToNext(app)
            theme.scene
        }
        assertTrue("sea" in seen)
    }
}
