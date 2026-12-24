package com.fskeyboard.ime.feixue

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.res.AssetManager
import com.fskeyboard.ime.decoder.DecoderData
import com.fskeyboard.ime.decoder.RerankVocabulary
import com.fskeyboard.ime.decoder.WordRule
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * The files of 飛雪 inside the APK. The big ones are stored there uncompressed, so they are mapped where
 * they are and nothing is copied to the phone's storage. The build puts them in, see docs/feixue.md.
 */
internal class FeixueAssets(private val assets: AssetManager) : DecoderData {
    override fun pack(): ByteBuffer = mapped("$FOLDER/words.pack")

    override fun boosts(): List<WordRule> = rules("word-boost.tsv")

    override fun protections(): List<WordRule> = rules("rerank-protect.tsv")

    override fun vocabulary(): RerankVocabulary =
        RerankVocabulary.parse(assets.open("$FOLDER/vocab.json").use { it.readText() })

    override fun model(environment: OrtEnvironment, options: OrtSession.SessionOptions): OrtSession =
        environment.createSession(mapped("$FOLDER/model.onnx"), options)

    private fun rules(name: String): List<WordRule> =
        assets.open("lingxi-rules/$name").bufferedReader().useLines { WordRule.parse(it) }

    private fun mapped(name: String): ByteBuffer = assets.openFd(name).use { file ->
        file.createInputStream().channel.use { it.map(FileChannel.MapMode.READ_ONLY, file.startOffset, file.length) }
    }

    private fun InputStream.readText(): String = readBytes().toString(Charsets.UTF_8)

    private companion object {
        const val FOLDER = "feixue"
    }
}
