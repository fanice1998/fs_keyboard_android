package com.fskeyboard.ime.decoder

import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlin.concurrent.thread

/** Where the decoder's files come from. Called on a background thread; each may throw. */
internal interface DecoderData {
    /** The word pack, best mapped. */
    fun pack(): ByteBuffer

    /** Rows of the boosted words, see [WordBoosts]. */
    fun boosts(): List<WordRule>

    /** Rows of the protected words, see [WordProtection]. */
    fun protections(): List<WordRule>

    fun vocabulary(): RerankVocabulary

    /** The network of [Reranker], mapped. */
    fun readingNetwork(): ByteBuffer

    /** The characters of 會意. */
    fun textVocabulary(): TextVocabulary

    /** 會意 itself, mapped. */
    fun textNetwork(): ByteBuffer

    /** What watches over the opening of the network called [name]. */
    fun guard(name: String): OpeningGuard = OpeningGuard(null)

    /** Words to fill short rows with that are not in the pack. */
    fun extraWords(): List<ExtraWord> = emptyList()

    /** The word lists of the trades in use. */
    fun trades(): List<TradeList> = emptyList()

    /** Words that came after the pack was made. They take part in everything. */
    fun addedWords(): List<AddedWord> = emptyList()
}

/** The files in one [folder], under the names the tools give them. [rules] has the two rule tables. */
internal class DecoderFolder(private val folder: File, private val rules: File = folder) : DecoderData {
    override fun pack() = mapped("words.pack")

    override fun boosts() = rows("word-boost.tsv")

    override fun protections() = rows("rerank-protect.tsv")

    override fun vocabulary() = RerankVocabulary.parse(folder.resolve("vocab.json").readText())

    override fun readingNetwork() = mapped("reading.net")

    override fun textVocabulary() =
        TextVocabulary.parse(folder.resolve("tinylm-chars.txt").readText(), folder.resolve("tinylm.json").readText())

    override fun textNetwork() = mapped("text.net")

    private fun mapped(name: String): ByteBuffer = FileInputStream(folder.resolve(name)).channel.use {
        // The mapping outlives the channel.
        it.map(FileChannel.MapMode.READ_ONLY, 0, it.size())
    }

    private fun rows(name: String) = rules.resolve(name).useLines { WordRule.parse(it) }
}

/**
 * Opens a [DecoderData] in the background and hands it to a [FeixueDecoder] on the editor's thread, one after
 * the other: the word tables, the words to add, the reranker, 會意. What does not open is left out with what needs it, so
 * without a pack the decoder stays not ready and without 會意 the reranker has the last word.
 */
internal class DecoderLoader(
    private val data: DecoderData,
    /** Runs a job later on the editor's thread. */
    private val post: (Runnable) -> Unit,
    /** Something did not open. From a background thread. */
    private val onFailure: (Throwable) -> Unit = {},
    /** How long 會意 took for a row, in nanoseconds. From its thread. */
    private val onTextRun: (Long) -> Unit = {},
) {
    /** Counts the times the words were asked to open. For the editor's thread. */
    private var asked = 0

    /** [onReady] runs on the editor's thread once words can be asked for. Call it there too. */
    fun load(decoder: FeixueDecoder, onReady: () -> Unit = {}) {
        val turn = ++asked
        thread(name = "fs-decoder-load", isDaemon = true) {
            try {
                val tables = tables()
                val pack = tables.pack
                open(decoder, turn, onReady, tables, pack)
                // They take a moment more, and nobody should wait for them to type.
                addWords(decoder, turn, onReady)
                val reranker = Reranker(data.vocabulary(), WordProtection(pack, data.protections()))
                post(Runnable { decoder.rankWith(SentenceRanking(reranker, readingRunner())) })
                val characters = data.textVocabulary()
                val following = NextWords(characters, pack.words, ::continuing, post, data.guard("next"))
                post(
                    Runnable {
                        decoder.rankAlsoWith(TextJudge(characters, textRunner(characters)))
                        decoder.followWith(following)
                    },
                )
            } catch (error: Throwable) {
                onFailure(error)
            }
        }
    }

    /**
     * Opens the words of [decoder] again, because the trades in use or the new words have changed. The models stay.
     * [onReady] runs once they count. For the editor's thread.
     */
    fun reloadWords(decoder: FeixueDecoder, onReady: () -> Unit = {}) {
        val turn = ++asked
        thread(name = "fs-words-reload", isDaemon = true) {
            try {
                addWords(decoder, turn, onReady)
            } catch (error: Throwable) {
                onFailure(error)
            }
        }
    }

    /** One thread at a time, so what is read is never older than what the one before found. */
    @Synchronized
    private fun addWords(decoder: FeixueDecoder, turn: Int, onReady: () -> Unit) {
        val tables = tables()
        val new = data.addedWords()
        val trades = TradeWords.of(tables.pack, data.trades())
        val pack = if (new.isEmpty() && trades === TradeWords.NONE) tables.pack else WordPack(data.pack(), new, trades)
        val changed = pack !== tables.pack
        if (!changed && !tables.changed) return
        tables.changed = changed
        open(decoder, turn, onReady, tables, pack)
    }

    private fun open(decoder: FeixueDecoder, turn: Int, onReady: () -> Unit, tables: Tables, words: WordPack) {
        val another = { SentenceEngine(words.again(data.pack()), tables.boosts, tables.extra) }
        val engine = another()
        post(Runnable {
            // Of two that were opened at the same time the one asked for last counts, whichever is through first.
            if (turn == asked || !decoder.ready) decoder.open(engine, another)
            if (decoder.ready) onReady()
        })
    }

    /** What stays the same whatever words are added. */
    private inner class Tables {
        val pack = WordPack(data.pack())
        val boosts = data.boosts()
        val extra = data.extraWords()

        /** Whether the decoder has more than the [pack] now. */
        var changed = false
    }

    private var tables: Tables? = null

    @Synchronized
    private fun tables(): Tables = tables ?: Tables().also { tables = it }

    private fun readingRunner() = ModelRunner(
        "fs-rerank",
        { SeveralInputs(FeixueNetwork(data.readingNetwork(), RerankInput::numbers, RerankInput::perQuestion)) },
        listOf(RerankInput.WARM_UP),
        post,
        guard = data.guard("reading"),
        onFailure = onFailure,
    )

    private fun continuing(): ContinuingModel = FeixueContinuing(FeixueNetwork(data.textNetwork(), TextInput::numbers))

    private fun textRunner(characters: TextVocabulary) = ModelRunner(
        "fs-text",
        { SeveralInputs(FeixueNetwork(data.textNetwork(), TextInput::numbers)) },
        listOf(characters.input("", listOf("一二三四五六七八"))),
        post,
        priority = TextJudge.PRIORITY,
        guard = data.guard("text"),
        onFailure = onFailure,
        onRun = onTextRun,
    )
}
