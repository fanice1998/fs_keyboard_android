package com.fskeyboard.ime.trade

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.decoder.AddedWord
import com.fskeyboard.ime.decoder.DecoderData
import com.fskeyboard.ime.decoder.DecoderLoader
import com.fskeyboard.ime.decoder.FeixueDecoder
import com.fskeyboard.ime.decoder.SentenceEngine
import com.fskeyboard.ime.decoder.TradeList
import com.fskeyboard.ime.decoder.TradeWords
import com.fskeyboard.ime.decoder.WordPack
import com.fskeyboard.ime.selection.DecodeQuery
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Tells which of the trades that are off would put another word first. It has a decoder of its own on a thread of its
 * own and asks it everything the keyboard's would be asked, so it takes a moment but says what would really happen.
 * It knows nothing of the user's own picks, which come before any trade. [post] runs a job on the main thread.
 */
internal class TradeHints(
    private val data: DecoderData,
    private val words: (Trade) -> TradeList,
    /** The user's own words, which count whatever trades are on. */
    private val own: () -> List<TradeList>,
    private val post: (Runnable) -> Unit,
) {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "fs-trade-hints").apply { isDaemon = true } }
    private val engines = HashMap<Set<Trade>, SentenceEngine>()
    private val lists = HashMap<Trade, TradeList>()
    private var decoder: FeixueDecoder? = null

    @Volatile
    private var asked = 0

    /** Tells [found] of each trade beside [on] that changes the first word for [reading], as it is found. Only the newest question is answered. */
    fun ask(reading: List<SyllableReading>, on: Set<Trade>, found: (Trade) -> Unit) {
        val mine = ++asked
        worker.execute {
            // Keys come faster than this answers, so only a reading that stays is looked at.
            Thread.sleep(PAUSE_MS)
            if (mine != asked) return@execute
            runCatching {
                val now = first(reading, on)
                for (trade in Trade.entries) {
                    if (trade in on || mine != asked || first(reading, on + trade) == now) continue
                    post(Runnable { if (mine == asked) found(trade) })
                }
            }
        }
    }

    private fun first(reading: List<SyllableReading>, trades: Set<Trade>): String? {
        val decoder = decoder ?: open().also { decoder = it }
        decoder.open(engines.getOrPut(trades) { engine(trades) })
        // Waits for every model, which only this thread may do.
        return decoder.decode(DecodeQuery(reading, "", deadlineNs = Long.MAX_VALUE)) {}.sentences.firstOrNull()?.text
    }

    private fun engine(trades: Set<Trade>): SentenceEngine {
        val raised = TradeWords.of(WordPack(data.pack()), trades.map { trade -> lists.getOrPut(trade) { words(trade) } } + own())
        return SentenceEngine(WordPack(data.pack(), data.addedWords(), raised), data.boosts())
    }

    /** With whatever opens in time. Without the models the tables answer alone. */
    private fun open(): FeixueDecoder {
        val jobs = LinkedBlockingQueue<Runnable>()
        val plain = object : DecoderData by data {
            override fun trades(): List<TradeList> = emptyList()

            override fun addedWords(): List<AddedWord> = emptyList()
        }
        val opened = FeixueDecoder()
        DecoderLoader(plain, { jobs += it }).load(opened)
        repeat(LOADER_STEPS) { jobs.poll(OPENING_MS, TimeUnit.MILLISECONDS)?.run() ?: return opened }
        return opened
    }

    /** Nothing asked so far counts any more. */
    fun forget() {
        asked++
    }

    fun close() {
        forget()
        worker.execute {
            decoder?.close()
            engines.clear()
        }
        worker.shutdown()
    }

    private companion object {
        const val PAUSE_MS = 200L

        /** The loader hands over the tables, the reranker and 會意, one after the other. */
        const val LOADER_STEPS = 3
        const val OPENING_MS = 4000L
    }
}
