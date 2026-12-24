package com.fskeyboard.ime.feixue

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.res.AssetManager
import com.fskeyboard.ime.decoder.DecoderData
import com.fskeyboard.ime.decoder.ExtraWord
import com.fskeyboard.ime.decoder.RerankVocabulary
import com.fskeyboard.ime.decoder.TextVocabulary
import com.fskeyboard.ime.decoder.WordRule
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * The files of 飛雪 inside the APK. The big ones are stored there uncompressed, so they are mapped where
 * they are and nothing is copied to the phone's storage. The build puts them in, see docs/feixue.md.
 */
internal class FeixueAssets(
    private val assets: AssetManager,
    /** Words the user taught an earlier version. */
    private val taught: () -> List<ExtraWord>,
) : DecoderData {
    override fun pack(): ByteBuffer = mapped("$FOLDER/words.pack")

    override fun boosts(): List<WordRule> = rules("word-boost.tsv")

    override fun protections(): List<WordRule> = rules("rerank-protect.tsv")

    override fun vocabulary(): RerankVocabulary = RerankVocabulary.parse(text("vocab.json"))

    override fun model(environment: OrtEnvironment, options: OrtSession.SessionOptions): OrtSession =
        environment.createSession(mapped("$FOLDER/model.onnx"), options)

    override fun textVocabulary(): TextVocabulary = TextVocabulary.parse(text("tinylm-chars.txt"), text("tinylm.json"))

    override fun textModel(environment: OrtEnvironment, options: OrtSession.SessionOptions): OrtSession =
        environment.createSession(mapped("$FOLDER/tinylm.onnx"), options)

    override fun extraWords(): List<ExtraWord> = taught()

    private fun rules(name: String): List<WordRule> =
        assets.open("lingxi-rules/$name").bufferedReader().useLines { WordRule.parse(it) }

    private fun mapped(name: String): ByteBuffer = assets.openFd(name).use { file ->
        file.createInputStream().channel.use { it.map(FileChannel.MapMode.READ_ONLY, file.startOffset, file.length) }
    }

    private fun text(name: String): String = assets.open("$FOLDER/$name").bufferedReader().use { it.readText() }

    private companion object {
        const val FOLDER = "feixue"
    }
}
