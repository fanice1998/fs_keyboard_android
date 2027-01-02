package com.fskeyboard.ime.voice

import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceModelTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val contents = mapOf("ear" to Random(1).nextBytes(400_000), "vad" to Random(2).nextBytes(20_000))
    private val packed = contents.mapValues { (_, bytes) -> ByteArrayOutputStream().also { GZIPOutputStream(it).use { out -> out.write(bytes) } }.toByteArray() }
    private val main = LinkedBlockingQueue<() -> Unit>()
    private val sent = HashMap(packed)
    private var agents = ArrayList<String?>()
    private var hold: CountDownLatch? = null
    private lateinit var server: HttpServer
    private lateinit var folder: File

    @Before
    fun start() {
        folder = temporary.newFolder()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { call ->
                agents += call.requestHeaders.getFirst("User-Agent")
                val bytes = sent[call.requestURI.path.drop(1)]
                hold?.await()
                if (bytes == null) call.sendResponseHeaders(404, -1) else {
                    call.sendResponseHeaders(200, bytes.size.toLong())
                    runCatching { call.responseBody.use { it.write(bytes) } }
                }
                call.close()
            }
            executor = java.util.concurrent.Executors.newCachedThreadPool()
            start()
        }
    }

    @After
    fun stop() = server.stop(0)

    private fun model() = VoiceModel(
        folder,
        packed.map { (name, bytes) ->
            val sum = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            VoiceFile(name, "http://127.0.0.1:${server.address.port}/$name", bytes.size.toLong(), sum)
        },
        { main.put(it) },
    )

    /** Runs what was posted until the download is over, and answers every state on the way. */
    private fun VoiceModel.follow(): List<VoiceModelState> {
        val seen = ArrayList<VoiceModelState>()
        watch { seen += state }
        while (state is VoiceModelState.Coming) (main.poll(10, TimeUnit.SECONDS) ?: error("the download never ended"))()
        return seen
    }

    @Test
    fun downloadsUnpacksAndStays() {
        val model = model()
        assertEquals(VoiceModelState.Missing, model.state)
        model.download()
        val seen = model.follow()
        assertEquals(VoiceModelState.Ready, model.state)
        val percents = seen.filterIsInstance<VoiceModelState.Coming>().map { it.percent }
        assertEquals(percents.sorted().distinct(), percents)
        assertEquals(100, percents.last())
        for ((path, bytes) in model.paths.zip(contents.values)) assertArrayEquals(bytes, File(path).readBytes())
        assertEquals(contents.keys, folder.list()!!.toSet())
        // The phone and its Android version are nobody's business.
        assertEquals(setOf<String?>("FsKeyboard"), agents.toSet())
        assertEquals(VoiceModelState.Ready, model().state)
    }

    @Test
    fun anotherFileIsNotTaken() {
        sent["ear"] = packed.getValue("ear").clone().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        val model = model()
        model.download()
        model.follow()
        assertEquals(VoiceModelState.Failed, model.state)
        assertEquals(emptyList<String>(), folder.list()!!.toList())
        sent["ear"] = packed.getValue("ear")
        model.download()
        model.follow()
        assertEquals(VoiceModelState.Ready, model.state)
    }

    @Test
    fun aMissingOrCutOffFileFails() {
        for (bytes in listOf(null, packed.getValue("vad").copyOf(1_000))) {
            if (bytes == null) sent.remove("vad") else sent["vad"] = bytes
            val model = model()
            model.download()
            model.follow()
            assertEquals(VoiceModelState.Failed, model.state)
            assertEquals(emptyList<String>(), folder.list()!!.toList())
        }
    }

    @Test
    fun calledOffLeavesNothingBehind() {
        hold = CountDownLatch(1)
        val model = model()
        model.download()
        model.cancel()
        assertEquals(VoiceModelState.Missing, model.state)
        hold!!.countDown()
        (main.poll(10, TimeUnit.SECONDS) ?: error("never ended"))()
        assertEquals(VoiceModelState.Missing, model.state)
        assertEquals(emptyList<String>(), folder.list()!!.toList())
    }

    @Test
    fun deletedIsGone() {
        val model = model()
        model.download()
        model.follow()
        model.delete()
        assertEquals(VoiceModelState.Missing, model.state)
        assertEquals(emptyList<String>(), folder.list()!!.toList())
    }

    @Test
    fun theRealFilesAreOfOneCommitAndChecked() {
        val version = File("../engine/voice_net/Cargo.toml").readText()
        assertTrue("the model belongs to this version, see docs/voice.md", "tinyasr = \"=0.2.0\"" in version)
        for (file in VoiceModel.FILES) {
            assertTrue(file.url, Regex("https://raw\\.githubusercontent\\.com/dkaraush/tinyasr/[0-9a-f]{40}/models/.+\\.gz").matches(file.url))
            assertEquals(64, file.sha256.length)
        }
    }
}
