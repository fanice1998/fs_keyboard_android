package com.fskeyboard.ime.trade

import android.content.res.AssetManager
import com.fskeyboard.ime.R
import com.fskeyboard.ime.decoder.TradeList
import com.fskeyboard.ime.decoder.TradeWord
import com.fskeyboard.ime.settings.KeyboardPreferences

/**
 * The kinds of work the keyboard has words for. Each is turned on by itself, on top of the everyday words, which
 * always count. [id] names its list, see docs/trade-words.md, and its settings.
 */
internal enum class Trade(val id: String, val title: Int, val short: Int, val icon: Int, val words: Int) {
    IT("it", R.string.trade_it, R.string.trade_it_short, R.drawable.trade_ic_it, 12_400),
    FINANCE("fin", R.string.trade_fin, R.string.trade_fin_short, R.drawable.trade_ic_fin, 3_400),
    SALES("biz", R.string.trade_biz, R.string.trade_biz_short, R.drawable.trade_ic_biz, 1_900),
    COMPANIES("co", R.string.trade_co, R.string.trade_co_short, R.drawable.trade_ic_co, 6_000),
    ;

    /** The packaged list. The most common words come first. */
    val asset: String get() = "trade-words/$id.tsv"

    fun read(assets: AssetManager): List<TradeWord> = assets.open(asset).bufferedReader().useLines { TradeWord.parse(it) }
}

/** How far a trade's words come forward. [factor] multiplies what was measured for them. */
internal enum class TradeStrength(val title: Int, val factor: Float) {
    LESS(R.string.trade_strength_less, 0.4f),
    NORMAL(R.string.trade_strength_normal, 1f),
    MORE(R.string.trade_strength_more, 2.5f),
}

/** The lists the user turned on, as the word engine takes them. */
internal class TradesInUse(private val assets: AssetManager, private val prefs: KeyboardPreferences) {
    fun lists(): List<TradeList> = prefs.trades().map(::list)

    /** The list of [trade] as it would count, on or off. */
    fun list(trade: Trade) = TradeList(trade.read(assets), prefs.tradeStrength(trade).factor)
}
