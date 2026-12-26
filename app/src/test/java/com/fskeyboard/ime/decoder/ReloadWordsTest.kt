package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.selection.DecoderContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class ReloadWordsTest {
    private val words = DecoderContract.Words(
        words = listOf(DecoderContract.Word("黃", "ㄏㄨㄤˊ"), DecoderContract.Word("人", "ㄖㄣˊ"), DecoderContract.Word("訓", "ㄒㄩㄣˋ")),
        single = mapOf("黃" to 1e-4, "人" to 1e-3, "訓" to 1e-5),
    )
    private val name = AddedWord("黃仁勳", listOf("ㄏㄨㄤˊ", "ㄖㄣˊ", "ㄒㄩㄣˋ"), 1e-6f)
    private var added = emptyList<AddedWord>()

    /** Only the words open. The models are missing, which the loader leaves out. */
    private val data = object : DecoderData {
        override fun pack() = packOf(words)
        override fun boosts() = emptyList<WordRule>()
        override fun protections() = emptyList<WordRule>()
        override fun addedWords() = added
        override fun vocabulary() = error("no model")
        override fun readingNetwork() = error("no model")
        override fun textVocabulary() = error("no model")
        override fun textNetwork() = error("no model")
    }
    private val editor = LinkedBlockingQueue<Runnable>()
    private val decoder = FeixueDecoder()

    /** The missing models fail after everything else, so then the loader is through. */
    private val through = CountDownLatch(1)
    private val loader = DecoderLoader(data, { editor += it }, { through.countDown() })

    private fun load() {
        loader.load(decoder)
        assertTrue(through.await(10, TimeUnit.SECONDS))
        next().run()
    }

    private fun next(): Runnable = requireNotNull(editor.poll(10, TimeUnit.SECONDS))

    private fun found() = decoder.words(typed("ㄏㄨㄤˊ ㄖㄣˊ ㄒㄩㄣˋ"), "")

    @Test
    fun newWordsAreThereAfterAReload() {
        load()
        assertEquals(emptyList<String>(), found())
        added = listOf(name)
        loader.reloadWords(decoder)
        next().run()
        assertEquals(listOf("黃仁勳"), found())
    }

    @Test
    fun ofTwoReloadsTheOneAskedForLastCounts() {
        load()
        added = listOf(name.copy(text = "黃人勳"))
        loader.reloadWords(decoder)
        val first = next()
        added = listOf(name)
        loader.reloadWords(decoder)
        next().run()
        first.run()
        assertEquals(listOf("黃仁勳"), found())
    }
}
