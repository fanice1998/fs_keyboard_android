package com.fskeyboard.ime.trade

import com.fskeyboard.ime.feixue.ListDownload
import com.fskeyboard.ime.settings.KeyboardPreferences
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.InetSocketAddress
import java.time.LocalDate

/** What is the same for every downloaded list is in NewWordsTest. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TradeUpdatesTest {
    private val context = RuntimeEnvironment.getApplication()
    private val prefs = KeyboardPreferences(context)
    private var body = file()
    private var asked = 0
    private var time = 1_000_000L

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/words.tsv") { exchange ->
            asked++
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val updates = TradeUpdates(context, "http://127.0.0.1:${server.address.port}/words.tsv", { time }, Runnable::run)

    @After
    fun stop() = server.stop(0)

    @Test
    fun eachTradeHasItsOwnPartOfTheFile() {
        val lists = TradeFile.parse(file().lineSequence(), listOf(Trade.SALES))
        assertEquals(setOf(Trade.SALES), lists.keys)
        assertEquals("biz", 120, lists.getValue(Trade.SALES).size)
        assertEquals(listOf("ㄧ", "ㄦˋ"), lists.getValue(Trade.SALES).first().reading)
        assertEquals(LocalDate.of(2027, 1, 7), TradeFile.date(file().lineSequence().first()))
    }

    @Test
    fun aFileThatLacksSomethingIsNotTaken() {
        for (broken in listOf("<html>", file().replace("words 1", "words 2"), file().replace("## co", "## law"), file().lines().take(200).joinToString("\n"))) {
            assertThrows(IOException::class.java) { TradeFile.parse(broken.lineSequence(), Trade.entries) }
        }
    }

    @Test
    fun theDownloadedWordsTakeThePlaceOfThePackagedOnes() {
        assertNull(updates.date())
        assertNull(updates.words(Trade.entries))
        val packaged = TradeLists(context).read(Trade.FINANCE)
        assertTrue(packaged.size > 1000)
        assertTrue(updates.update())
        assertEquals(LocalDate.of(2027, 1, 7), updates.date())
        assertEquals(120, TradeLists(context).read(Trade.FINANCE).size)
        prefs.setTrade(Trade.FINANCE, true)
        assertEquals(listOf(120), TradesInUse(context).lists().map { it.words.size })
        body = "<html>Please sign in</html>"
        assertFalse(updates.update())
        assertEquals("the old one stays", 120, TradeLists(context).read(Trade.FINANCE).size)
        context.noBackupFilesDir.resolve(TradeUpdates.FILE).writeText("broken")
        assertEquals(packaged.size, TradeLists(context).read(Trade.FINANCE).size)
    }

    @Test
    fun itAsksOnceAWeekAndOnlyWhileATradeIsOn() {
        updates.waitUntil(0)
        ask()
        assertEquals("nothing is on", 0, asked)
        prefs.setTrade(Trade.IT, true)
        ask()
        ask()
        assertEquals(1, asked)
        time += TradeUpdates.CHECK_INTERVAL_MS
        prefs.setUpdatesTrades(false)
        ask()
        assertEquals("switched off", 1, asked)
        prefs.setUpdatesTrades(true)
        body = "broken"
        ask()
        time += ListDownload.AFTER_FAILURE_MS
        ask()
        assertEquals(3, asked)
    }

    private fun ask() {
        updates.maybeUpdate {}
        Thread.getAllStackTraces().keys.filter { it.name == "fs-trade-words" }.forEach { it.join(5000) }
    }

    private companion object {
        fun file(): String = "# fs-trade-words 1 2027-01-07\n# comment\n" + Trade.entries.joinToString("") { trade ->
            "## ${trade.id}\n" + (0 until 120).joinToString("") { "${'一' + it}二\tㄧ ㄦˋ\t1e-06\n" }
        }
    }
}
