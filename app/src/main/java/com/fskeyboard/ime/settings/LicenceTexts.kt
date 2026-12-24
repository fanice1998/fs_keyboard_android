package com.fskeyboard.ime.settings

import android.content.res.AssetManager
import com.fskeyboard.ime.R
import java.io.IOException

/** The full texts that ship in the APK. A build without the word engine has no [WORDS]. */
internal enum class LicenceText(val row: Int, val title: Int, val asset: String) {
    APP(R.id.licence_app_row, R.string.licence_text_app, "licences/NOTICE.md"),
    APACHE(R.id.licence_apache_row, R.string.licence_text_apache, "licences/apache-2.0.txt"),
    WORDS(R.id.licence_words_row, R.string.licence_text_words, "feixue/NOTICE.txt"),
    FONTS(R.id.licence_fonts_row, R.string.licence_text_fonts, "fonts/OFL.txt"),
    ONNX(R.id.licence_onnx_row, R.string.licence_text_onnx, "licences/onnxruntime.txt"),
    GOOGLE(R.id.licence_google_row, R.string.licence_text_google, "licences/google.txt"),
    ;

    fun isIn(assets: AssetManager): Boolean = try {
        assets.open(asset).close()
        true
    } catch (_: IOException) {
        false
    }

    /** The text in paragraphs, ready for a screen. Not for the main thread: the longest has 9,000 lines. */
    fun read(assets: AssetManager): List<String> =
        paragraphs(assets.open(asset).bufferedReader(Charsets.UTF_8).use { it.readText() })
}

/**
 * The paragraphs of a text file. Such files break their lines at about 75 characters, which on a phone
 * leaves every other line half empty, so the lines of a paragraph are joined again. Lines that are short
 * on purpose, as in a list of names or too long to have been broken, and rules drawn
 * with dashes stay apart. No word is left out or changed.
 */
internal fun paragraphs(text: String): List<String> {
    val found = ArrayList<String>()
    val open = StringBuilder()
    var before = ""
    fun close() {
        if (open.isNotEmpty()) found += open.toString()
        open.setLength(0)
    }
    for (raw in text.lineSequence()) {
        val line = raw.trim()
        if (line.isEmpty()) {
            close()
        } else if (open.isEmpty()) {
            open.append(line)
        } else {
            val goesOn = before.length in FULL_LINE && before.any { it.isLetterOrDigit() } && line.first().let { it.isLetterOrDigit() || it in "\"'(“" }
            open.append(if (goesOn) ' ' else '\n').append(line)
        }
        before = line
        // One row of the list is one view, and a view with thousands of lines would hold up the page.
        if (open.length > LONGEST) close()
    }
    close()
    return found
}

private val FULL_LINE = 56..99
private const val LONGEST = 3_000
