package com.fskeyboard.ime.trade

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.fskeyboard.ime.candidate.LearnedPart
import com.fskeyboard.ime.decoder.WordPack
import com.fskeyboard.ime.feixue.Feixue
import com.fskeyboard.ime.settings.KeyboardPreferences
import java.io.File
import java.time.LocalDate
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Notices that the user often types words of a trade that is off, and says when to ask about it. Each trade is asked
 * about once, and not more than one in [DAYS_BETWEEN] days. For the main thread; the counting is done on another one
 * once the keyboard closes.
 */
internal class TradeAsking(
    context: Context,
    private val signs: () -> TradeSigns = { packaged(context.applicationContext) },
    private val today: () -> Long = { LocalDate.now().toEpochDay() },
    private val worker: Executor = Executors.newSingleThreadExecutor { Thread(it, "fs-trade-habits").apply { isDaemon = true } },
    private val post: (Runnable) -> Unit = { Handler(Looper.getMainLooper()).post(it) },
) {
    private val app = context.applicationContext
    private val prefs = KeyboardPreferences(app)
    private val file = File(app.filesDir, FILE)
    private val typed = StringBuilder()
    private var clears = prefs.learnedClearCount(LearnedPart.TYPING)

    /** Only the worker uses these. */
    private var habits: TradeHabits? = null
    private var telling: TradeSigns? = null

    /** The trade to ask about when the keyboard opens next. */
    var due: Trade? = null
        get() = field?.takeIf { it in open() && prefs.learnedClearCount(LearnedPart.TYPING) == clears }
        private set

    /** The trades it could still ask about. */
    private fun open(): Set<Trade> {
        if (!prefs.asksAboutTrades()) return emptySet()
        return Trade.entries.toSet() - prefs.trades() - prefs.tradesAskedAbout()
    }

    /** [text] went into a field where the keyboard may learn. */
    fun typed(text: String) {
        // What is typed to try the trades says nothing about the user.
        if (TryOut.page != null || typed.length + text.length > MOST_CHARS || open().isEmpty()) return
        typed.append(text)
    }

    /** The keyboard closed: counts what was typed, and tells [due] a moment later. */
    fun count() {
        val open = open()
        val text = typed.toString()
        typed.setLength(0)
        val cleared = prefs.learnedClearCount(LearnedPart.TYPING)
        val forget = cleared != clears
        clears = cleared
        if (open.isEmpty()) return forget()
        if (!forget && text.codePoints().noneMatch(Character::isIdeographic)) return
        val day = today()
        val mayAsk = day - prefs.tradesAskedOn() !in 0 until DAYS_BETWEEN
        worker.execute {
            runCatching {
                if (forget) habits = null
                val habits = habits ?: TradeHabits(file).also { habits = it }
                val telling = telling ?: signs().also { telling = it }
                habits.add(telling.find(text), day, but = Trade.entries.toSet() - open)
                habits.save()
                val often = if (mayAsk) habits.often() else null
                post(Runnable { due = often })
            }.onFailure { Log.w("FsKeyboard", "trades were not counted", it) }
        }
    }

    /** Nothing is left to ask, so nothing is kept. */
    private fun forget() {
        due = null
        worker.execute {
            habits = null
            telling = null
            file.delete()
        }
    }

    /** The question about [trade] was on the screen, so it does not come again. */
    fun asked(trade: Trade) {
        due = null
        prefs.noteTradeAskedAbout(trade, today())
    }

    companion object {
        const val FILE = "trade-habits.tsv"
        const val DAYS_BETWEEN = 30L
        private const val MOST_CHARS = 5000

        private fun packaged(app: Context) = TradeSigns(
            TradeLists(app).read(Trade.entries).mapValues { (_, words) -> words.map { it.text } },
            WordPack(Feixue.data(app).pack()).words,
        )
    }
}
