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
 * the other: the word tables, the reranker, 會意. What does not open is left out with what needs it, so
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
                val pack = openWords(decoder, turn, onReady)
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

    /** Opens the words of [decoder] again, because the added ones have changed. The models stay. For the editor's thread. */
    fun reloadWords(decoder: FeixueDecoder) {
        val turn = ++asked
        thread(name = "fs-words-reload", isDaemon = true) {
            try {
                openWords(decoder, turn) {}
            } catch (error: Throwable) {
                onFailure(error)
            }
        }
    }

    private fun openWords(decoder: FeixueDecoder, turn: Int, onReady: () -> Unit): WordPack {
        val added = data.addedWords()
        val pack = WordPack(data.pack(), added)
        val engine = SentenceEngine(pack, data.boosts(), data.extraWords())
        post(Runnable {
            // Of two that were opened at the same time the one asked for last counts, whichever is through first.
            if (turn == asked || !decoder.ready) {
                decoder.open(engine) { SentenceEngine(WordPack(data.pack(), added), data.boosts(), data.extraWords()) }
            }
            if (decoder.ready) onReady()
        })
        return pack
    }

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
