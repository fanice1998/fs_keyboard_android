package com.fskeyboard.ime.feixue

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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NewWordsTest {
    private val context = RuntimeEnvironment.getApplication()
    private var body = LIST
    private var status = 200
    private val asked = ArrayList<Map<String, List<String>>>()
    private var time = 1_000_000L

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/words.tsv") { exchange ->
            asked += exchange.requestHeaders.toMap()
            val tag = "\"${body.hashCode()}\""
            exchange.responseHeaders.add("ETag", tag)
            val known = status == 200 && exchange.requestHeaders.getFirst("If-None-Match") == tag
            val bytes = if (known) ByteArray(0) else body.toByteArray()
            exchange.sendResponseHeaders(if (known) 304 else status, if (known) -1 else bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val words = NewWords(context, "http://127.0.0.1:${server.address.port}/words.tsv", { time }, Runnable::run)

    @After
    fun stop() = server.stop(0)

    @Test
    fun aListIsReadRowByRow() {
        val list = NewWordList.parse(LIST)
        assertEquals(LocalDate.of(2026, 12, 26), list.date)
        assertEquals(listOf("葉蒨文", "單立文", "單立文"), list.words.map { it.text })
        assertEquals(2, list.size)
        assertEquals(listOf("ㄧㄝˋ", "ㄑㄧㄢˋ", "ㄨㄣˊ"), list.words[0].reading)
    }

    @Test
    fun rowsThatSayNothingReadableAreLeftOut() {
        val rows = "一二\tㄧ\t1e-6\t1\n一\tㄧ\tmany\t1\nab\tㄧ ㄧ\t1e-6\t1\n一二\tㄧ ㄦˋ\t1e-6\t2\n一二\n"
        assertEquals(3, NewWordList.parse(LIST + rows).words.size)
    }

    @Test
    fun noNewWordIsTakenForAnEverydayOne() {
        val list = NewWordList.parse("# fs-new-words 1 2026-12-26\n一二\tㄧ ㄦˋ\t0.5\t1\n")
        assertEquals(NewWordList.MOST_CHANCE, list.words.single().chance)
    }

    @Test
    fun somethingElseIsNotAList() {
        assertThrows(IOException::class.java) { NewWordList.parse("<html>Please sign in</html>") }
        assertThrows(IOException::class.java) { NewWordList.parse(LIST.replace("words 1", "words 2")) }
        assertThrows(IOException::class.java) { NewWordList.parse("# fs-new-words 1 2026-12-26\n") }
    }

    @Test
    fun itDownloadsOnceAndThenOnlyWhatChanged() {
        assertTrue(words.update())
        assertEquals(2, words.list()?.size)
        assertFalse("nothing new", words.update())
        body = LIST.replace("葉蒨文", "葉倩文")
        assertTrue(words.update())
        assertEquals("葉倩文", words.words().first().text)
        assertEquals(3, asked.size)
    }

    @Test
    fun theRequestSaysNothingAboutThePhone() {
        words.update()
        val headers = asked.single()
        assertEquals(listOf("FsKeyboard"), headers["User-agent"])
        assertEquals(emptySet<String>(), headers.keys - setOf("User-agent", "Host", "Accept", "Accept-encoding", "Connection"))
    }

    @Test
    fun aBadAnswerLeavesTheOldList() {
        words.update()
        body = "<html>Please sign in</html>"
        assertFalse(words.update())
        status = 500
        assertFalse(words.update())
        assertEquals(2, words.list()?.size)
    }

    @Test
    fun itAsksOnceADayAndSoonerAfterAFailure() {
        words.waitUntil(0)
        ask()
        assertEquals(1, asked.size)
        time += NewWords.CHECK_INTERVAL_MS - 1
        ask()
        assertEquals("not yet", 1, asked.size)
        time += 1
        status = 500
        ask()
        time += NewWords.AFTER_FAILURE_MS
        ask()
        assertEquals(3, asked.size)
    }

    @Test
    fun switchedOffItNeitherAsksNorGivesWords() {
        words.update()
        KeyboardPreferences(context).setNewWordsEnabled(false)
        words.waitUntil(0)
        ask()
        assertEquals(1, asked.size)
        assertEquals(0, words.words().size)
        KeyboardPreferences(context).setNewWordsEnabled(true)
        assertEquals(3, words.words().size)
    }

    @Test
    fun withoutAListThereAreNoWords() {
        assertNull(words.list())
        assertEquals(0, words.words().size)
    }

    private fun ask() {
        words.maybeUpdate {}
        Thread.getAllStackTraces().keys.filter { it.name == "fskeyboard-new-words" }.forEach { it.join(5000) }
    }

    private companion object {
        const val LIST = "# fs-new-words 1 2026-12-26\n# comment\n" +
            "葉蒨文\tㄧㄝˋ ㄑㄧㄢˋ ㄨㄣˊ\t1.00e-06\t1.00\n" +
            "單立文\tㄕㄢˋ ㄌㄧˋ ㄨㄣˊ\t1.00e-06\t0.77\n" +
            "單立文\tㄉㄢ ㄌㄧˋ ㄨㄣˊ\t1.00e-06\t0.23\n"
    }
}
