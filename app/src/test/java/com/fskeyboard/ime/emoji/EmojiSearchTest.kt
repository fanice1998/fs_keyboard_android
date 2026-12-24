package com.fskeyboard.ime.emoji

import com.fskeyboard.ime.readProjectFile
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiSearchTest {
    private fun find(query: String, history: List<String> = emptyList()): List<String> =
        search.find(query, history).map { it.emoji }

    private fun assertFinds(query: String, vararg wanted: String, within: Int = 8) {
        val found = find(query).take(within)
        for (emoji in wanted) assertTrue("$query should find $emoji, found $found", emoji in found)
    }

    @Test
    fun everydayChineseWords() {
        assertFinds("開心", "😀", "😄", "🥳")
        assertFinds("哭", "😭", "😢")
        assertFinds("生日", "🎂", "🎉", "🎁")
        assertFinds("讚", "👍")
        assertFinds("貓", "🐱", "🐈")
        assertFinds("咖啡", "☕")
    }

    @Test
    fun everydayEnglishWords() {
        assertFinds("happy", "😀", "😄", "🥳")
        assertFinds("cat", "🐱", "🐈")
        assertFinds("Birthday", "🎂", "🎉")
        assertFinds("thanks", "🙏")
        assertFinds("lol", "😂", "🤣")
        assertFinds("#", "#️⃣")
    }

    @Test
    fun bopomofoFindsTheWordWithAndWithoutTones() {
        assertEquals(find("開心"), find("ㄎㄞㄒㄧㄣ").take(find("開心").size))
        assertFinds("ㄎㄞ ㄒㄧㄣ ", "😀", "🥳")
        assertFinds("ㄎㄨ", "😭")
        assertFinds("ㄕㄥㄖˋ", "🎂")
        assertFinds("ㄕㄥㄖ", "🎂")
        assertFinds("ㄗㄢˋ", "👍")
        assertFinds("ㄗㄢ", "👍")
        assertFinds("ㄇㄠ", "🐱")
        assertFinds("ㄎㄚㄈㄟ", "☕")
    }

    @Test
    fun aToneThatWasTypedHasToFit() {
        // The space is the first tone, 貓. ㄇㄠˋ is 帽.
        assertFinds("ㄇㄠ ", "🐱")
        assertFalse("🐱" in find("ㄇㄠˋ"))
        assertFinds("ㄇㄠˋ", "🧢")
    }

    @Test
    fun aHalfTypedWordIsEnough() {
        assertFinds("hap", "😀", "😄")
        assertFinds("birth", "🎂")
        assertFinds("coff", "☕")
        assertFinds("ㄎㄞㄒ", "😀")
        assertFinds("ㄎㄚㄈ", "☕")
        assertFinds("開", "😀", within = 12)
        for (length in 1.."ㄎㄚㄈㄟ".length) assertTrue(find("ㄎㄚㄈㄟ".take(length)).isNotEmpty())
        for (length in 1.."coffee".length) assertTrue(find("coffee".take(length)).isNotEmpty())
    }

    @Test
    fun firstGlyphsOfEachSyllableAreEnough() {
        assertFinds("ㄎㄒ", "😀")
        assertFinds("ㄕㄖ", "🎂")
        assertFinds("ㄓㄓㄋㄔ", "🧋")
    }

    @Test
    fun aWholeWordComesBeforeALongerOne() {
        assertEquals("🐱", find("cat").first())
        assertEquals("👑", find("crown").first())
        assertEquals("🇹🇼", find("taiwan").first())
        assertEquals("🇹🇼", find("ㄊㄞˊㄨㄢ").first())
    }

    @Test
    fun historyDecidesBetweenEmojiThatFitEquallyWell() {
        assertEquals("🥳", find("開心", listOf("👍", "🥳")).first())
        assertEquals("🥳", find("ㄎㄞㄒㄧㄣ", listOf("🥳")).first())
        // It does not bring up what does not fit, or push a loose match before a close one.
        assertFalse("👍" in find("貓", listOf("👍")))
        assertEquals("🐱", find("cat", listOf("🐛")).first())
    }

    @Test
    fun englishPluralsAndWordsInAnyOrder() {
        assertFinds("cats", "🐱")
        assertFinds("heart red", "❤️")
        assertFinds("red heart", "❤️")
    }

    @Test
    fun aWordWithoutEmojiFindsNothing() {
        assertEquals(emptyList<String>(), find(""))
        assertEquals(emptyList<String>(), find("   "))
        assertEquals(emptyList<String>(), find("qqxz"))
        assertEquals(emptyList<String>(), find("ㄅㄅㄅㄅㄅ"))
        assertEquals(emptyList<String>(), find("ˋ"))
    }

    @Test
    fun namesTheWordThatWasFound() {
        assertEquals("開心", search.find("ㄎㄞㄒㄧㄣ").first().word)
        assertEquals("happy", search.find("hap").first().word)
    }

    @Test
    fun leavesOutWhatThePhoneCannotDraw() {
        val found = search.find("開心", canShow = { it != "😀" }).map { it.emoji }
        assertFalse("😀" in found)
        assertTrue("😄" in found)
    }

    @Test
    fun theOppositeIsNoAnswer() {
        assertFinds("不開心", "🙁")
        assertFalse("🙁" in find("開心"))
        assertFalse("🙁" in find("ㄎㄞㄒㄧㄣ"))
    }

    @Test
    fun wordsCutIntoSingleCharactersDoNotCount() {
        assertFalse("🤠" in find("牛").take(6))
        assertFalse("😂" in find("感動").take(3))
        assertFalse("🤼‍♂️" in find("比賽"))
    }

    @Test
    fun everyEmojiOfTheKeyboardIsFoundInBothLanguages() {
        val rows = readProjectFile("src/main/assets/emoji_words.tsv").lines().filter { !it.startsWith("# ") && it.isNotEmpty() }
        val emoji = rows.first().split('\t')[1].split(' ')
        val chinese = HashSet<String>()
        val english = HashSet<String>()
        for (row in rows.drop(1)) {
            val cells = row.split('\t')
            val into = if (cells[1].isNotEmpty()) chinese else english
            for (cell in cells.subList(2, 5)) cell.split(' ').filter { it.isNotEmpty() }.forEach { into += emoji[it.toInt()] }
        }
        val categories = JSONObject(readProjectFile("src/main/assets/emoji.json")).getJSONArray("categories")
        val onKeyboard = (0 until categories.length()).flatMap { at ->
            val items = categories.getJSONObject(at).getJSONArray("items")
            List(items.length()) { items.getString(it) }
        }
        assertEquals("no bopomofo word", emptyList<String>(), onKeyboard.filter { it !in chinese })
        assertEquals("no English word", emptyList<String>(), onKeyboard.filter { it !in english })
    }

    private companion object {
        val search = EmojiSearch.read(readProjectFile("src/main/assets/emoji_words.tsv").reader())
    }
}
