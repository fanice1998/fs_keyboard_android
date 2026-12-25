package com.fskeyboard.ime.language

import com.fskeyboard.ime.projectFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** Every language has every text, with the same places for numbers and names. See docs/translation.md. */
class TranslationTest {
    private class Text(val fixed: Boolean, val forms: Map<String, String>)

    private val res = projectFile("src/main/res/values/strings.xml").parentFile!!.parentFile!!

    private fun read(folder: String): Map<String, Text> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(res, "$folder/strings.xml"))
        val all = document.documentElement.childNodes
        val out = LinkedHashMap<String, Text>()
        for (at in 0 until all.length) {
            val node = all.item(at) as? Element ?: continue
            val forms = if (node.tagName == "plurals") {
                val items = node.getElementsByTagName("item")
                (0 until items.length).associate { items.item(it).let { form -> (form as Element).getAttribute("quantity") to form.textContent } }
            } else {
                mapOf("" to node.textContent)
            }
            val name = node.getAttribute("name")
            assertTrue("$folder has $name twice", out.put(name, Text(node.getAttribute("translatable") == "false", forms)) == null)
        }
        return out
    }

    private val english = read("values")
    private val folders = res.listFiles()!!.map { it.name }.filter { it.startsWith("values-") && File(res, "$it/strings.xml").isFile }

    /** values-zh-rTW is zh-TW, and values-b+sr+Latn is sr-Latn. */
    private fun tag(folder: String): String = when {
        folder == "values" -> "en"
        folder.startsWith("values-b+") -> folder.removePrefix("values-b+").replace('+', '-')
        else -> folder.removePrefix("values-").replace("-r", "-")
    }

    private fun arguments(text: String): List<String> = ARGUMENT.findAll(text).map { it.value }.toSortedSet().toList()

    @Test
    fun everyLanguageHasEveryTextAndNothingElse() {
        val wanted = english.filterValues { !it.fixed }.keys
        assertTrue(folders.isNotEmpty())
        for (folder in folders) {
            val there = read(folder).keys
            assertEquals("$folder lacks", emptySet<String>(), wanted - there)
            assertEquals("$folder has too much. A text that stays the same in every language is only in values", emptySet<String>(), there - wanted)
        }
    }

    @Test
    fun numbersAndNamesHaveTheSamePlaces() {
        for (folder in folders) for ((name, text) in read(folder)) {
            val wanted = english.getValue(name).forms
            assertEquals("$folder $name", wanted.keys == setOf(""), text.forms.keys == setOf(""))
            // "one" may leave the number out, so the form for "other" counts.
            assertEquals("$folder $name", arguments(wanted[""] ?: wanted.getValue("other")), arguments(text.forms[""] ?: text.forms.getValue("other")))
        }
        // Without a number, two of them could not change places in another language.
        for ((name, text) in english) for (form in text.forms.values) {
            assertEquals(name, emptyList<String>(), Regex("""%[^%\d]""").findAll(form.replace("%%", "")).map { it.value }.toList())
        }
    }

    /** English is what everyone without a translation reads. */
    @Test
    fun theEnglishTextIsEnglish() {
        val han = Regex("""\p{IsHan}""")
        // The gesture page speaks about the character 一, and the licence page gives the names of its sources.
        val found = english.filter { (name, text) -> !text.fixed && name != "gesture_strike_desc" && !name.startsWith("licence_") && text.forms.values.any(han::containsMatchIn) }
        assertEquals(emptySet<String>(), found.keys)
    }

    @Test
    fun theLanguagePageAndTheSystemOfferWhatIsTranslated() {
        val tags = (folders + "values").map(::tag).toSet()
        assertEquals(tags, AppLanguage.values().map { it.tag }.toSet())
        val offered = Regex("""<locale android:name="([^"]+)"""").findAll(projectFile("src/main/res/xml/locales_config.xml").readText())
        assertEquals(tags, offered.map { it.groupValues[1] }.toSet())
        for (folder in folders + "values") assertEquals(folder, tag(folder), read(folder).getValue("language_tag").forms[""])
    }

    @Test
    fun aTagFindsItsLanguage() {
        for (language in AppLanguage.values()) assertEquals(language, AppLanguage.of(language.tag))
        assertEquals(AppLanguage.CHINESE, AppLanguage.of("zh-Hant-HK"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.of(Locale.UK.toLanguageTag()))
        assertEquals(null, AppLanguage.of("xx"))
        assertEquals(null, AppLanguage.of(null))
    }

    private companion object {
        val ARGUMENT = Regex("""%\d+\$[-,.\d]*[a-zA-Z]""")
    }
}
