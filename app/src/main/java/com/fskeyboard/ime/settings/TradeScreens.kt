package com.fskeyboard.ime.settings

import android.app.Activity
import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Switch
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.feixue.Feixue
import com.fskeyboard.ime.trade.Trade
import com.fskeyboard.ime.trade.TradeLists
import com.fskeyboard.ime.trade.TradeStrength
import com.fskeyboard.ime.trade.TradeUpdates
import com.fskeyboard.ime.ui.dp
import java.text.NumberFormat
import kotlin.concurrent.thread

/** The trades' names one after the other, as a sentence has them. */
internal fun tradeNames(context: Context, trades: Collection<Trade>): String =
    trades.joinToString(context.getString(R.string.list_separator)) { context.getString(it.short) }

/** The kinds of work, each with its switch, and what there is to know about their words. */
internal class TradesScreen(
    activity: Activity,
    prefs: KeyboardPreferences,
    onBack: () -> Unit,
    openTrade: (Trade) -> Unit,
    open: (SettingsPage) -> Unit,
) : SettingsScreen(activity, prefs) {
    override val view = SettingsPageView(activity, R.id.page_trades, s(R.string.trades_title), onBack)
    private val switches = LinkedHashMap<Trade, Switch>()
    private val updates = TradeUpdates(activity)
    private lateinit var update: Switch
    private lateinit var own: SettingsLink

    init {
        view.section(0) {
            card { for (trade in Trade.entries) addView(row(trade) { openTrade(trade) }, SettingsKit.fullWidth()) }
            note(R.string.trades_note)
        }
        view.section(R.string.trades_group_try) {
            card {
                link(R.id.trades_try_row, 0, R.string.trades_try_title) { open(SettingsPage.TRY_TRADES) }.summary = s(R.string.trades_try_row)
                switch(R.id.trades_ask_switch, R.string.trades_ask_switch, R.string.trades_ask_summary, prefs.asksAboutTrades()) {
                    prefs.setAsksAboutTrades(it)
                }
            }
        }
        view.section(R.string.trades_group_lists) {
            card {
                update = switch(R.id.trades_update_switch, R.string.trades_update_switch, R.string.trades_update_summary, prefs.updatesTrades()) {
                    prefs.setUpdatesTrades(it)
                    if (it) updates.maybeUpdate(::updated)
                }
                link(R.id.trades_sources_row, 0, R.string.trades_sources_title) { open(SettingsPage.TRADE_SOURCES) }.summary =
                    s(R.string.trades_sources_row)
                own = link(R.id.own_words_row, 0, R.string.own_words_title) { open(SettingsPage.OWN_WORDS) }
            }
        }
        onShown()
    }

    /** Opens the trade's own page from anywhere but the switch. */
    private fun row(trade: Trade, onClick: () -> Unit): View {
        val row = SettingsKit.line(activity)
        val link = SettingsLink(activity, View.NO_ID, trade.icon, s(trade.title), onClick).apply {
            summary = s(R.string.trade_words, NumberFormat.getIntegerInstance().format(trade.words))
            setPadding(paddingLeft, paddingTop, 0, paddingBottom)
        }
        val switch = Switch(activity).apply {
            id = SWITCHES.getValue(trade)
            contentDescription = s(trade.title)
            isSaveEnabled = false
            minHeight = activity.dp(SettingsKit.ROW_DP)
            setPadding(activity.dp(10), 0, activity.dp(SettingsKit.ROW_PAD_DP), 0)
            SettingsKit.dressSwitch(this)
            switchPadding = 0
            setOnCheckedChangeListener { _, on -> if (on != trade in prefs.trades()) prefs.setTrade(trade, on) }
        }
        switches[trade] = switch
        row.addView(link, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(switch, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        return row
    }

    override fun onShown() {
        val on = prefs.trades()
        for ((trade, switch) in switches) switch.isChecked = trade in on
        own.summary = ownWordsSummary(activity, prefs)
        showUpdate()
    }

    private fun updated() {
        Feixue.newWordsChanged()
        showUpdate()
    }

    private fun showUpdate() {
        val note = updates.date()?.let { s(R.string.trades_updated, SettingsKit.day(activity, it)) } ?: s(R.string.trades_update_summary)
        update.text = SettingsKit.nameAndNote(activity, s(R.string.trades_update_switch), note)
    }

    private companion object {
        val SWITCHES = mapOf(
            Trade.IT to R.id.trade_switch_it,
            Trade.FINANCE to R.id.trade_switch_fin,
            Trade.SALES to R.id.trade_switch_biz,
            Trade.COMPANIES to R.id.trade_switch_co,
            Trade.MEDICINE to R.id.trade_switch_med,
            Trade.LAW to R.id.trade_switch_law,
            Trade.DESIGN to R.id.trade_switch_des,
            Trade.ENGINEERING to R.id.trade_switch_eng,
            Trade.GAMES to R.id.trade_switch_game,
        )
    }
}

/** One kind of work: its switch, how far its words come forward, and all of them to look through. */
internal class TradeScreen(activity: Activity, prefs: KeyboardPreferences, onBack: () -> Unit) : SettingsScreen(activity, prefs) {
    override val view = SettingsPageView(activity, R.id.page_trade, s(R.string.trades_title), onBack)

    private val words = WordGrid()
    private val count = SettingsKit.note(activity).apply {
        id = R.id.trade_count
        setPadding(activity.dp(SettingsKit.ROW_PAD_DP), activity.dp(SettingsKit.SECTION_GAP_DP), activity.dp(SettingsKit.ROW_PAD_DP), activity.dp(8))
        SettingsKit.markHeading(this)
    }
    private val find = EditText(activity).apply {
        id = R.id.trade_find
        ThemeViews.dressBox(this)
        hint = s(R.string.trade_find)
        toned(TonePart.TEXT) {
            setTextColor(it.text)
            setHintTextColor(it.soft)
        }
        minimumHeight = activity.dp(SettingsKit.TARGET_DP)
        inputType = InputType.TYPE_CLASS_TEXT
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        isSaveEnabled = false
        onChange { show(it.trim()) }
    }
    private lateinit var on: Switch
    private lateinit var strength: ViewGroup

    /** Every word of [trade], common ones first. Empty until they are read. */
    private var all: List<String> = emptyList()

    var trade = Trade.IT
        set(value) {
            if (field == value && all.isNotEmpty()) return
            field = value
            all = emptyList()
            find.setText("")
            show("")
            val lists = TradeLists(activity.applicationContext)
            thread(name = "fs-trade-list", isDaemon = true) {
                val read = runCatching { lists.read(value).map { it.text } + lists.english(listOf(value)).getValue(value).map { it.text } }.getOrDefault(emptyList())
                activity.runOnUiThread {
                    if (trade != value) return@runOnUiThread
                    all = read
                    show(find.text.toString().trim())
                }
            }
        }

    init {
        val top = SettingsKit.column(activity)
        val card = SettingsCard(activity).apply {
            on = switch(R.id.trade_on_switch, R.string.trade_on, 0, false) { if (it != trade in prefs.trades()) prefs.setTrade(trade, it) }
            strength = choice(
                R.id.trade_strength_choice, R.string.trade_strength, R.string.trade_strength_note,
                TradeStrength.entries.map { s(it.title) }, 0,
            ) { prefs.setTradeStrength(trade, TradeStrength.entries[it]) }
        }
        top.addView(card, SettingsKit.fullWidth())
        top.addView(find, SettingsKit.fullWidth().apply { topMargin = activity.dp(SettingsKit.SECTION_GAP_DP) })
        top.addView(count, SettingsKit.fullWidth())
        val list = ListView(activity).apply {
            id = R.id.trade_words
            divider = null
            selector = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            clipToPadding = false
            val edge = activity.dp(SettingsKit.EDGE_DP)
            setPadding(edge, activity.dp(4), edge, activity.dp(32))
            // The box above the words keeps the keyboard while the list under it changes.
            itemsCanFocus = true
            addHeaderView(top, null, false)
            adapter = words
        }
        view.fill(list)
    }

    override fun onShown() {
        view.title = s(trade.title)
        on.isChecked = trade in prefs.trades()
        ThemeViews.markChosen(strength, prefs.tradeStrength(trade).ordinal)
    }

    override fun onHidden() = hideKeyboard(find)

    private fun show(looked: String) {
        words.shown = if (looked.isEmpty()) all else all.filter { looked in it }
        val number = NumberFormat.getIntegerInstance().format(words.shown.size)
        count.text = when {
            all.isEmpty() -> ""
            looked.isEmpty() -> s(R.string.trade_words_all, number)
            words.shown.isEmpty() -> s(R.string.trade_found_none)
            else -> s(R.string.trade_found, number)
        }
    }

    /** The words in columns. There are thousands, so a row is made only when it comes into view. */
    private inner class WordGrid : BaseAdapter() {
        var shown: List<String> = emptyList()
            set(value) {
                field = value
                notifyDataSetChanged()
            }

        private val columns = (activity.resources.configuration.screenWidthDp / COLUMN_DP / activity.resources.configuration.fontScale).toInt().coerceIn(2, 6)

        override fun getCount(): Int = (shown.size + columns - 1) / columns

        override fun getItem(position: Int): List<String> = shown.subList(position * columns, minOf(shown.size, (position + 1) * columns))

        override fun getItemId(position: Int): Long = position.toLong()

        override fun areAllItemsEnabled() = false

        override fun isEnabled(position: Int) = false

        override fun getView(position: Int, old: View?, parent: ViewGroup): View {
            val row = old as? LinearLayout ?: SettingsKit.line(activity).apply {
                repeat(columns) {
                    addView(
                        TextView(activity).apply {
                            textSize = 16f
                            toned(TonePart.TEXT) { tone -> setTextColor(tone.text) }
                            setPadding(activity.dp(SettingsKit.ROW_PAD_DP), activity.dp(9), 0, activity.dp(9))
                        },
                        LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
                    )
                }
            }
            val words = getItem(position)
            for (at in 0 until columns) (row.getChildAt(at) as TextView).text = words.getOrNull(at).orEmpty()
            return row
        }
    }

    private companion object {
        /** Room for six characters. */
        const val COLUMN_DP = 125
    }
}

/** Where the lists come from, under which licence, and what was done with them. */
internal class TradeSourcesScreen(activity: Activity, prefs: KeyboardPreferences, onBack: () -> Unit) : SettingsScreen(activity, prefs) {
    override val view = SettingsPageView(activity, R.id.page_trade_sources, s(R.string.trades_sources_title), onBack).apply {
        asks = s(R.string.trades_sources_asks)
    }

    init {
        view.section(0) {
            card {
                text(R.string.trades_source_naer, R.string.trades_source_naer_note)
                text(R.string.trades_source_wiki, R.string.trades_source_wiki_note)
                text(R.string.trades_source_apps, R.string.trades_source_apps_note)
                text(R.string.trades_source_companies, R.string.trades_source_companies_note)
            }
        }
        view.section(R.string.trades_group_ours) { card { text(R.string.trades_ours, R.string.trades_ours_note) } }
    }
}

internal fun hideKeyboard(view: View) {
    val manager = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
    manager?.hideSoftInputFromWindow(view.windowToken, 0)
}

/** Runs [act] with the text after every change. */
internal fun EditText.onChange(act: (String) -> Unit) = addTextChangedListener(object : TextWatcher {
    override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit

    override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) = Unit

    override fun afterTextChanged(text: Editable) = act(text.toString())
})
