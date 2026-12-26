package com.fskeyboard.ime.settings

import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.decoder.WordPack
import com.fskeyboard.ime.decoder.packOf
import com.fskeyboard.ime.selection.DecoderContract.Word
import com.fskeyboard.ime.selection.DecoderContract.Words
import com.fskeyboard.ime.trade.OwnWordFile
import com.fskeyboard.ime.trade.OwnWords
import com.fskeyboard.ime.trade.Trade
import com.fskeyboard.ime.trade.TradesInUse
import com.fskeyboard.ime.trade.TradeStrength
import com.fskeyboard.ime.trade.TradeUpdates
import com.fskeyboard.ime.trade.TryOut
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 選字 > 行業用詞, its pages, and the page that lets the user try the trades. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w384dp-h820dp-xhdpi")
class TradePagesTest {
    private val app = RuntimeEnvironment.getApplication()
    private val prefs = KeyboardPreferences(app)

    private fun keyboard(name: String) = Settings.Secure.putString(app.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD, name)

    private fun open(): ImeSettingsActivity = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().visible().get()

    private fun ImeSettingsActivity.shows(page: Int) = findViewById<View>(page).visibility == View.VISIBLE

    private fun ImeSettingsActivity.tap(id: Int) = assertTrue(findViewById<View>(id).performClick())

    private fun ImeSettingsActivity.said() = findViewById<TextView>(R.id.trades_try_said).text.toString()

    private fun views(view: View): List<View> =
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    private fun ImeSettingsActivity.toggle(trade: Trade) =
        views(findViewById(R.id.page_try_trades)).filterIsInstance<TradeToggle>()[trade.ordinal]

    private fun waitFor(what: String, done: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(25)
        }
        throw AssertionError("never happened: $what")
    }

    @After
    fun end() {
        TryOut.page = null
        TryOut.keyboard = null
    }

    @Test
    fun nothingIsOnUntilTheUserTurnsItOn() {
        assertEquals(emptySet<Trade>(), prefs.trades())
        for (trade in Trade.entries) assertEquals(TradeStrength.NORMAL, prefs.tradeStrength(trade))
    }

    @Test
    fun thePageToTryOpensByItselfOnce() {
        keyboard(app.packageName + "/.FsKeyboardService")
        val first = open()
        assertTrue(first.shows(R.id.page_try_trades))
        @Suppress("DEPRECATION")
        first.onBackPressed()
        assertTrue("back leads to the menu", first.shows(R.id.settings_menu))
        assertTrue(open().shows(R.id.settings_menu))
    }

    @Test
    fun withAnotherKeyboardItWaits() {
        keyboard("com.example.other/.Keyboard")
        assertTrue(open().shows(R.id.settings_menu))
        assertFalse(prefs.tradesShown())
        keyboard(app.packageName + "/.FsKeyboardService")
        assertTrue(open().shows(R.id.page_try_trades))
    }

    @Test
    fun aTradeIsTurnedOnFromItsRow() {
        val activity = open()
        activity.tap(R.id.menu_pick)
        val row = activity.findViewById<SettingsLink>(R.id.trades_row)
        assertEquals(activity.getString(R.string.trades_row_none), row.summary)
        activity.tap(R.id.trades_row)
        assertTrue(activity.shows(R.id.page_trades))
        activity.findViewById<Switch>(R.id.trade_switch_fin).toggle()
        activity.findViewById<Switch>(R.id.trade_switch_co).toggle()
        assertEquals(setOf(Trade.FINANCE, Trade.COMPANIES), prefs.trades())
        @Suppress("DEPRECATION")
        activity.onBackPressed()
        assertEquals("開了金融、公司", row.summary)
    }

    @Test
    fun theWordsOfATradeCanBeLookedThrough() {
        val activity = open()
        activity.tap(R.id.menu_pick)
        activity.tap(R.id.trades_row)
        val row = activity.findViewById<View>(R.id.trade_switch_fin).parent as ViewGroup
        row.getChildAt(0).performClick()
        assertTrue(activity.shows(R.id.page_trade))
        val count = activity.findViewById<TextView>(R.id.trade_count)
        waitFor("the list") { count.text.isNotEmpty() }
        assertTrue(count.text.toString(), count.text.endsWith("個詞，常見的在前面"))
        activity.findViewById<EditText>(R.id.trade_find).setText("攤銷")
        assertTrue(count.text.toString(), count.text.startsWith("找到"))
        activity.findViewById<EditText>(R.id.trade_find).setText("沒有這種東西")
        assertEquals("沒有找到", count.text.toString())

        activity.findViewById<Switch>(R.id.trade_on_switch).toggle()
        assertEquals(setOf(Trade.FINANCE), prefs.trades())
        activity.findViewById<ViewGroup>(R.id.trade_strength_choice).getChildAt(2).performClick()
        assertEquals(TradeStrength.MORE, prefs.tradeStrength(Trade.FINANCE))
        assertEquals(TradeStrength.NORMAL, prefs.tradeStrength(Trade.IT))
    }

    @Test
    fun thePageSaysWhenTheListsWereUpdated() {
        val activity = open()
        activity.tap(R.id.trades_row)
        val update = activity.findViewById<Switch>(R.id.trades_update_switch)
        assertTrue(update.isChecked)
        assertTrue(update.text.endsWith("每個月補上新的詞，有新的才下載。"))
        app.noBackupFilesDir.resolve(TradeUpdates.FILE).writeText("# fs-trade-words 1 2026-12-26\n")
        activity.onBackPressed()
        activity.tap(R.id.trades_row)
        assertTrue(update.text.toString(), update.text.endsWith("上次更新 12月26日"))
        update.performClick()
        assertFalse(prefs.updatesTrades())
    }

    @Test
    fun ownWordsCountUntilTheyAreRemoved() {
        val lexicon = Words(
            listOf(Word("鉑", "ㄅㄛˊ"), Word("金", "ㄐㄧㄣ"), Word("卡", "ㄎㄚˇ")), mapOf("鉑" to 1e-6, "金" to 1e-4, "卡" to 1e-4),
        )
        OwnWords(app).take("公司.txt", OwnWordFile.read("鉑金卡\nPlatinum", OwnWordFile.Readings(WordPack(packOf(lexicon)))))
        assertEquals(listOf("鉑金卡"), TradesInUse(app).lists().single().words.map { it.text })
        assertEquals(listOf("Platinum"), TradesInUse(app).english().map { it.text })
        val activity = open()
        activity.tap(R.id.trades_row)
        activity.tap(R.id.own_words_row)
        assertTrue(activity.shows(R.id.page_own_words))
        val list = activity.findViewById<TextView>(R.id.own_words_list)
        waitFor("the words") { list.text.isNotEmpty() }
        assertEquals("Platinum\n鉑金卡　ㄅㄛˊ ㄐㄧㄣ ㄎㄚˇ", list.text.toString().replace("\u2060", ""))
        activity.findViewById<Switch>(R.id.own_words_switch).performClick()
        assertEquals(0, TradesInUse(app).lists().size)
        assertEquals(0, TradesInUse(app).english().size)
        activity.tap(R.id.own_words_remove)
        waitFor("the file to go") { prefs.ownWordsName() == null }
        assertFalse(app.filesDir.resolve(OwnWords.FILE).exists())
    }

    @Test
    fun theTryPageSaysWhatTheKeyboardShows() {
        keyboard(app.packageName + "/.FsKeyboardService")
        val activity = open()
        val done = activity.findViewById<TextView>(R.id.trades_try_done)
        assertEquals("先不用", done.text.toString())
        assertEquals("還沒有開", activity.said())

        checkNotNull(TryOut.page).onRow(listOf(SyllableReading("ㄍㄨㄛ", ZhuyinTone.NONE), SyllableReading("ㄌㄩ", ZhuyinTone.NONE)), "國旅")
        assertEquals("第一個是「國旅」", activity.said())
        activity.toggle(Trade.IT).performClick()
        assertEquals(setOf(Trade.IT), prefs.trades())
        assertTrue(activity.toggle(Trade.IT).on)
        assertEquals("啟用 1 類", done.text.toString())
        checkNotNull(TryOut.page).onRow(emptyList(), null)
        assertEquals("開了資訊", activity.said())

        done.performClick()
        assertTrue(views(activity.findViewById(R.id.page_try_trades)).any { it is TextView && it.isShown && it.text.toString() == "資訊開好了" })
        activity.tap(R.id.trades_try_again)
        assertTrue(activity.findViewById<View>(R.id.trades_try_field).isShown)
        @Suppress("DEPRECATION")
        activity.onBackPressed()
        assertNull("the keyboard has nobody to tell any more", TryOut.page)
    }

    @Test
    fun anExampleIsPlayedOnTheKeyboard() {
        keyboard(app.packageName + "/.FsKeyboardService")
        val played = ArrayList<String>()
        TryOut.keyboard = TryOut.Keyboard { played += it }
        val activity = open()
        val field = activity.findViewById<EditText>(R.id.trades_try_field)
        field.setText("前面的字")
        views(activity.findViewById(R.id.page_try_trades)).first { it is TextView && it.text.toString() == "會計" }.performClick()
        assertEquals("", field.text.toString())
        assertEquals(listOf("ㄎㄨㄞㄐㄧ"), played)
        assertNotNull(TryOut.page)
    }

    @Test
    fun withAnotherKeyboardTheTryPageSaysSo() {
        keyboard("com.example.other/.Keyboard")
        val activity = open()
        activity.tap(R.id.menu_pick)
        activity.tap(R.id.trades_row)
        activity.tap(R.id.trades_try_row)
        assertEquals("換成飛雪鍵盤來打，才看得到差別。", activity.said())
    }
}
