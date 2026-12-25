package com.fskeyboard.ime.decoder

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The networks through the library, as the keyboard calls them. The files are not in git: without
 * `tools/fetch-feixue.sh` this is skipped. What the engine does with sizes and numbers that make no sense is
 * tested in engine/feixue_net.
 */
class FeixueNetworkTest {
    private val root = File(System.getProperty("user.dir").orEmpty()).let { if (it.name == "app") it.parentFile!! else it }
    private val data = root.resolve("data/feixue")

    private fun mapped(name: String): ByteBuffer {
        assumeTrue("no $name in $data", data.resolve(name).isFile)
        return RandomAccessFile(data.resolve(name), "r").channel.use { it.map(FileChannel.MapMode.READ_ONLY, 0, it.size()) }
    }

    private fun text() = FeixueNetwork(mapped("text.net"), TextInput::numbers)

    private fun characters() = DecoderFolder(data).textVocabulary()

    /** From the published networks with 32-bit floats, in ONNX Runtime. 8 bits are off by a little. */
    @Test
    fun theScoresAreThoseOfThePublishedNetworks() {
        val vocabulary by lazy { DecoderFolder(data).vocabulary() }
        FeixueNetwork(mapped("reading.net"), RerankInput::numbers, RerankInput::perQuestion).use { network ->
            val questions = listOf("今天", "金天", "驚天").map { RerankQuestion(typed("ㄐㄧㄣ ㄊㄧㄢ"), it) }
            val scores = network.score(RerankInput.of(vocabulary, "我們", questions))
            assertArrayEquals(READING, scores, 0.5f)
        }
        text().use { network ->
            val scores = network.score(characters().input("我們明天一起去", listOf("學校", "學笑", "雪校")))
            assertArrayEquals(TEXT, scores, 0.5f)
        }
    }

    @Test
    fun aFileThatIsNoNetworkDoesNotOpen() {
        mapped("text.net")
        for (file in listOf(ByteBuffer.allocateDirect(0), ByteBuffer.allocateDirect(4096), ByteBuffer.allocate(4096))) {
            assertThrows(IllegalStateException::class.java) { FeixueNetwork(file, TextInput::numbers) }
        }
    }

    @Test
    fun onlyTheRunGoingOnIsStopped() {
        val network = text()
        val long = characters().input("今天".repeat(20), List(200) { "一二三四五六七八九十" })
        val short = characters().input("", listOf("你好"))
        network.interrupt()
        val right = network.score(short)
        val other = Executors.newSingleThreadExecutor()
        try {
            val start = System.nanoTime()
            other.execute {
                Thread.sleep(30)
                network.interrupt()
            }
            assertThrows(IllegalStateException::class.java) { network.score(long) }
            assertTrue("soon", System.nanoTime() - start < TimeUnit.SECONDS.toNanos(3))
            assertArrayEquals("the next one is not", right, network.score(short), 0f)
        } finally {
            other.shutdownNow()
            network.close()
        }
        network.interrupt()
        assertThrows("closed", IllegalStateException::class.java) { network.score(short) }
        network.close()
    }

    @Test
    fun numbersTheNetworkDoesNotKnowAreRefused() {
        text().use { network ->
            assertThrows(IllegalStateException::class.java) { network.score(TextInput(intArrayOf(2), listOf(intArrayOf(1 shl 20)))) }
            assertEquals(2, network.score(characters().input("", listOf("你好", "妳好"))).size)
        }
    }

    private companion object {
        val READING = floatArrayOf(0f, -11.47f, -17.74f)
        val TEXT = floatArrayOf(-3.41f, -8.10f, -7.01f)
    }
}
