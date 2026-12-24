package com.fskeyboard.ime.decoder

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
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

    fun model(environment: OrtEnvironment, options: OrtSession.SessionOptions): OrtSession
}

/** The files in one [folder], under the names the tools give them. [rules] has the two rule tables. */
internal class DecoderFolder(private val folder: File, private val rules: File = folder) : DecoderData {
    override fun pack(): ByteBuffer = FileInputStream(folder.resolve("words.pack")).channel.use {
        // The mapping outlives the channel.
        it.map(FileChannel.MapMode.READ_ONLY, 0, it.size())
    }

    override fun boosts() = rows("word-boost.tsv")

    override fun protections() = rows("rerank-protect.tsv")

    override fun vocabulary() = RerankVocabulary.parse(folder.resolve("vocab.json").readText())

    override fun model(environment: OrtEnvironment, options: OrtSession.SessionOptions): OrtSession =
        environment.createSession(folder.resolve("model.onnx").path, options)

    private fun rows(name: String) = rules.resolve(name).useLines { WordRule.parse(it) }
}

/**
 * Opens a [DecoderData] in the background and hands it to a [FeixueDecoder] on the editor's thread: first the
 * word tables, then the model. Whatever does not open is left out, so without a pack the decoder
 * stays not ready and without a model the tables decide alone.
 */
internal class DecoderLoader(
    private val data: DecoderData,
    /** Runs a job later on the editor's thread. */
    private val post: (Runnable) -> Unit,
    /** Something did not open. From the background thread. */
    private val onFailure: (Throwable) -> Unit = {},
) {
    /** [onReady] runs on the editor's thread once words can be asked for. */
    fun load(decoder: FeixueDecoder, onReady: () -> Unit = {}) {
        thread(name = "fs-decoder-load", isDaemon = true) {
            try {
                val pack = WordPack(data.pack())
                val engine = SentenceEngine(pack, data.boosts())
                post(Runnable {
                    decoder.open(engine)
                    if (decoder.ready) onReady()
                })
                val reranker = Reranker(data.vocabulary(), WordProtection(pack, data.protections()))
                post(Runnable { decoder.rerankWith(reranker, ModelRunner({ OnnxSentenceModel(data::model) }, post, onFailure)) })
            } catch (error: Throwable) {
                onFailure(error)
            }
        }
    }
}
