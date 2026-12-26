package com.fskeyboard.ime.trade

import com.fskeyboard.ime.candidate.LearnedPart
import com.fskeyboard.ime.candidate.clearLearned
import com.fskeyboard.ime.decoder.TradeWord
import com.fskeyboard.ime.decoder.WordPack
import com.fskeyboard.ime.decoder.packOf
import com.fskeyboard.ime.selection.DecoderContract.Word
import com.fskeyboard.ime.selection.DecoderContract.Words
import com.fskeyboard.ime.settings.KeyboardPreferences
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TradeAskingTest {
    private val context = RuntimeEnvironment.getApplication()
    private val prefs = KeyboardPreferences(context)
    private val file = context.filesDir.resolve(TradeAsking.FILE)
    private val letters = "甲乙丙丁戊己庚辛壬癸子丑"
    private val signs = TradeSigns(
        mapOf(
            Trade.IT to letters.map { TradeWord("資$it", listOf("ㄗ", "ㄚ"), 1e-4f) },
            Trade.FINANCE to letters.map { TradeWord("金$it", listOf("ㄐㄧㄣ", "ㄚ"), 1e-4f) },
        ),
        WordPack(packOf(Words(listOf(Word("一", "ㄧ")), mapOf("一" to 1e-3)))).words,
    )
    private var today = 20_000L
    private val asking = TradeAsking(context, { signs }, { today }, Executor(Runnable::run), Runnable::run)

    @After
    fun leave() {
        TryOut.page = null
    }

    /** Types [start] with ten letters on three days. */
    private fun work(start: String) = repeat(3) {
        today++
        letters.take(10).forEach { asking.typed("$start$it，") }
        asking.count()
    }

    @Test
    fun itAsksAfterThreeDaysAndOnlyOnce() {
        work("資")
        assertEquals(Trade.IT, asking.due)
        asking.asked(Trade.IT)
        assertNull(asking.due)
        today += 60
        work("資")
        assertNull(asking.due)
    }

    @Test
    fun theNextTradeWaitsAMonth() {
        work("資")
        asking.asked(Trade.IT)
        work("金")
        assertNull(asking.due)
        today += TradeAsking.DAYS_BETWEEN - 4
        work("金")
        assertEquals(Trade.FINANCE, asking.due)
    }

    @Test
    fun aTradeThatIsOnIsNotAskedAbout() {
        work("資")
        prefs.setTrade(Trade.IT, true)
        assertNull(asking.due)
        assertFalse(Trade.IT in prefs.tradesAskedAbout())
    }

    @Test
    fun switchedOffItCountsNothingAndKeepsNothing() {
        work("資")
        assertTrue(file.isFile)
        prefs.setAsksAboutTrades(false)
        assertNull(asking.due)
        work("資")
        assertFalse(file.exists())
        prefs.setAsksAboutTrades(true)
        assertNull(asking.due)
    }

    @Test
    fun clearingWhatWasTypedClearsTheCountToo() {
        work("資")
        clearLearned(context, setOf(LearnedPart.TYPING))
        assertFalse(file.exists())
        assertNull(asking.due)
        asking.typed("資甲")
        asking.count()
        assertNull(asking.due)
        assertEquals(1, file.readLines().size)
    }

    @Test
    fun tryingTheTradesOnDoesNotCount() {
        TryOut.page = TryOut.Page { _, _ -> }
        work("資")
        assertNull(asking.due)
        assertFalse(file.exists())
    }
}
