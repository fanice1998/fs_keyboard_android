package com.fskeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * What a person reads is in res/values/strings.xml and its translations, so a language is one more file. This fails when
 * new text is written in the code.
 */
class InterfaceTextTest {
    /** Han text in the code that is not interface text, by file, with the reason. */
    private val data = mapOf(
        "candidate/Particles.kt" to "words of the language model",
        "decoder/DecoderLoader.kt" to "a sentence that warms up the model",
        "otp/MailOtp.kt" to "words that a mail with a code has",
        "otp/OtpExtractor.kt" to "words that a message with a code has",
        "field/FieldLabel.kt" to "words that fields are labelled with",
        "settings/ThemePreview.kt" to "candidates in the preview",
        "voice/VoiceWords.kt" to "a spelling of the speech model that is put right",
        "handwriting/CharBoxProbe.kt" to PEN_RECORD,
        "handwriting/InkGestures.kt" to PEN_RECORD,
        "handwriting/InsertGestures.kt" to PEN_RECORD,
        "handwriting/JoinSplitGestures.kt" to PEN_RECORD,
        "handwriting/NewlineGestures.kt" to PEN_RECORD,
        "handwriting/SelectGestures.kt" to PEN_RECORD,
        "handwriting/StrikeGestures.kt" to PEN_RECORD,
        "handwriting/SystemHandwritingSession.kt" to PEN_RECORD,
    )

    /** Single literals in files that also have interface text. */
    private val signs = setOf(
        "keyboard/KeyAction.kt" to "注音",
        "keyboard/KeyAction.kt" to "注",
        "settings/GestureCatalog.kt" to "飛雪鍵盤好用",
    )

    private val sources = File(projectFile("src/main/java/com/fskeyboard/ime/FsKeyboardService.kt").parent!!)
    private val files = sources.walkTopDown().filter { it.extension == "kt" }.toList()

    private fun name(file: File) = file.relativeTo(sources).invariantSeparatorsPath

    @Test
    fun chineseTextIsNotWrittenInTheCode() {
        val found = ArrayList<String>()
        val used = HashSet<Any>()
        for (file in files) {
            for (literal in KotlinText.literals(file.readText())) {
                if (!HAN.containsMatchIn(literal.text)) continue
                val name = name(file)
                when {
                    name in data -> used += name
                    name to literal.text in signs -> used += name to literal.text
                    else -> found += "$name:${literal.line} \"${literal.text}\""
                }
            }
        }
        assertEquals("Put these in every res/values*/strings.xml, see docs/translation.md:\n${found.joinToString("\n")}\n", emptyList<String>(), found)
        assertEquals("No longer needed in the list above", emptySet<Any>(), data.keys + signs - used)
    }

    @Test
    fun wordsInAnyLanguageAreNotGivenToAViewDirectly() {
        val found = ArrayList<String>()
        for (file in files) {
            if (name(file) in data) continue
            val text = file.readText()
            for (literal in KotlinText.literals(text)) {
                if (!WORD.containsMatchIn(literal.text.replace(TEMPLATE, ""))) continue
                val before = text.substring(text.lastIndexOf('\n', literal.start - 1) + 1, literal.start)
                if (SHOWS.containsMatchIn(before)) found += "${name(file)}:${literal.line} \"${literal.text}\""
            }
        }
        // The hand-drawn sample on the pen help page, for a gesture that only works on Latin text.
        found.removeAll { it.startsWith("settings/GestureCatalog.kt:") && it.endsWith("\"Fly Snow\"") }
        assertEquals("Put these in every res/values*/strings.xml, see docs/translation.md:\n${found.joinToString("\n")}\n", emptyList<String>(), found)
    }

    /** "Delete" + "the model" is not a sentence in every language. One string with %1$s is. */
    @Test
    fun sentencesAreNotJoinedFromPieces() {
        val joined = Regex("""\b(s|getString)\(R\.string\.\w+\)\s*\+|\+\s*(\w+\.)?(s|getString)\(R\.string""")
        val found = files.flatMap { file ->
            file.readLines().mapIndexedNotNull { at, line -> if (joined.containsMatchIn(line)) "${name(file)}:${at + 1} ${line.trim()}" else null }
        }
        assertEquals(emptyList<String>(), found)
    }

    @Test
    fun theXmlFilesOnlyReferToText() {
        val shown = Regex("""android:(text|hint|title|label|summary|contentDescription|description)="([^"@?][^"]*)"""")
        val res = projectFile("src/main/res/values/strings.xml").parentFile!!.parentFile!!
        val xml = res.walkTopDown().filter { it.extension == "xml" } + projectFile("src/main/AndroidManifest.xml")
        val found = xml.flatMap { file -> shown.findAll(file.readText()).map { "${file.name} ${it.value}" } }.toList()
        assertEquals(emptyList<String>(), found)
    }

    @Test
    fun theReaderOfTheCodeSeesLiteralsOnly() {
        val code = """
            // "comment"
            /* "block /* "nested" */ */
            val a = "one" + '"' + "two \" ${'$'}{x("three")} four"
            val b = ${"\"\"\""}five "six"${"\"\"\""}
        """.trimIndent()
        val texts = KotlinText.literals(code).map { it.text }
        assertEquals(listOf("one", "two \\\" ${'$'}{x(\"three\")} four", "five \"six\""), texts)
        assertTrue(HAN.containsMatchIn("設定"))
        assertTrue(!HAN.containsMatchIn("ㄅ，。😀"))
    }

    private companion object {
        const val PEN_RECORD = "lines of the pen record, which is a file for finding faults"
        val HAN = Regex("""\p{IsHan}""")
        val WORD = Regex("""\p{L}{2,}""")
        val TEMPLATE = Regex("""\\.|\$\{[^}]*\}|\$\w+""")

        /** What stands before a literal that goes on the screen. */
        val SHOWS = Regex(
            """(\b(text|hint|contentDescription|stateDescription|tooltipText|title|summary|error)\s*=\s*(if\s*\(.*\)\s*)?|""" +
                """\b(setText|setHint|setTitle|setMessage|setPositiveButton|setNegativeButton|setNeutralButton|setContentTitle|setContentText|""" +
                """setItems|toast|showNotice)\(|makeText\([^"]*,\s*)$""",
        )
    }
}

/** Just enough of Kotlin to find its string literals. */
internal object KotlinText {
    class Literal(val start: Int, val line: Int, val text: String)

    fun literals(code: String): List<Literal> {
        val out = ArrayList<Literal>()
        var at = 0
        var line = 1
        fun skipTo(end: Int) {
            for (i in at until end.coerceAtMost(code.length)) if (code[i] == '\n') line++
            at = end
        }
        while (at < code.length) {
            when {
                code.startsWith("//", at) -> skipTo(code.indexOf('\n', at).let { if (it < 0) code.length else it })
                code.startsWith("/*", at) -> skipTo(commentEnd(code, at))
                code.startsWith("\"\"\"", at) -> {
                    var end = code.indexOf("\"\"\"", at + 3)
                    // Of more than three quotes in a row, the last three close.
                    while (code.getOrNull(end + 3) == '"') end++
                    out += Literal(at, line, code.substring(at + 3, end))
                    skipTo(end + 3)
                }
                code[at] == '"' -> {
                    val end = stringEnd(code, at)
                    out += Literal(at, line, code.substring(at + 1, end - 1))
                    skipTo(end)
                }
                code[at] == '\'' -> skipTo(if (code[at + 1] == '\\') code.indexOf('\'', at + 3) + 1 else at + 3)
                else -> skipTo(at + 1)
            }
        }
        return out
    }

    private fun commentEnd(code: String, start: Int): Int {
        var depth = 0
        var i = start
        while (i < code.length) {
            when {
                code.startsWith("/*", i) -> { depth++; i += 2 }
                code.startsWith("*/", i) -> { depth--; i += 2; if (depth == 0) return i }
                else -> i++
            }
        }
        return code.length
    }

    /** The index after the closing quote. A template in braces may hold strings of its own. */
    private fun stringEnd(code: String, start: Int): Int {
        var i = start + 1
        while (i < code.length) {
            when {
                code[i] == '\\' -> i += 2
                code.startsWith("\${", i) -> i = templateEnd(code, i + 2)
                code[i] == '"' -> return i + 1
                else -> i++
            }
        }
        return code.length
    }

    private fun templateEnd(code: String, start: Int): Int {
        var depth = 1
        var i = start
        while (i < code.length) {
            when (code[i]) {
                '{' -> { depth++; i++ }
                '}' -> { depth--; i++; if (depth == 0) return i }
                '"' -> i = stringEnd(code, i)
                else -> i++
            }
        }
        return code.length
    }
}
