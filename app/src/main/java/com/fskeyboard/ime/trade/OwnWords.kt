package com.fskeyboard.ime.trade

import android.content.Context
import com.fskeyboard.ime.candidate.EnglishLexicon
import com.fskeyboard.ime.decoder.ReadingTrie
import com.fskeyboard.ime.decoder.TradeWord
import com.fskeyboard.ime.decoder.WordPack
import com.fskeyboard.ime.settings.KeyboardPreferences
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import kotlin.math.ln

/**
 * A list of words from a file of the user's own, like the terms of a company. It has a word per line, and behind it,
 * if one wants, its reading. A line in Latin letters holds English words. The words count like those of a trade.
 */
internal class OwnWordFile private constructor(
    val words: List<TradeWord>,
    /** For the English keyboard, written as in the file. */
    val english: List<String>,
    /** Lines with something else than a word of two to eight characters or an English one. */
    val left: Int,
) {
    val size: Int get() = words.size + english.size

    companion object {
        const val MOST_WORDS = 20_000
        const val MOST_BYTES = 2_000_000
        private val BETWEEN = Regex("""[\t,，;； 　]+""")
        private val SYLLABLE_ENDS = Regex("""[-‐　\s]+""")

        /** UTF-8, UTF-16 with its mark, or what Windows calls ANSI in Taiwan. */
        fun text(bytes: ByteArray): String {
            if (bytes.size >= 2 && (bytes[0].toInt() and 0xFF) + (bytes[1].toInt() and 0xFF) == 0xFF + 0xFE) return String(bytes, Charsets.UTF_16)
            return try {
                Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
            } catch (_: CharacterCodingException) {
                String(bytes, Charset.forName("Big5"))
            }
        }

        fun read(text: String, readings: Readings): OwnWordFile {
            val words = LinkedHashMap<String, TradeWord>()
            val english = LinkedHashSet<String>()
            var left = 0
            for (line in text.lineSequence()) {
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                if (trimmed.all { it.code < 0x80 }) {
                    val found = trimmed.split(BETWEEN).filter(EnglishLexicon::isValidWord)
                    if (found.isEmpty() || words.size + english.size >= MOST_WORDS) left++ else english += found
                    continue
                }
                val word = trimmed.split(BETWEEN, 2)
                val reading = readings.given(word.getOrNull(1).orEmpty(), word[0].length) ?: readings.of(word[0])
                if (reading == null || words.size + english.size >= MOST_WORDS) left++ else words.putIfAbsent(word[0], TradeWord(word[0], reading, TradeWord.UNRATED))
            }
            return OwnWordFile(words.values.toList(), english.toList(), left)
        }

        private fun syllables(text: String): List<String> = text.trim().split(SYLLABLE_ENDS).map { syllable ->
            // Some lists write the light tone in front.
            if (syllable.startsWith('˙')) syllable.drop(1) + '˙' else syllable
        }
    }

    /** Works out how a word is read from the words of the lexicon. */
    class Readings(private val pack: WordPack) {
        /** The reading somebody wrote down, if it is one for [length] characters. */
        fun given(text: String, length: Int): List<String>? =
            syllables(text).takeIf { found -> found.size == length && length in LENGTHS && found.all { pack.syllables.find(it) >= 0 } }

        /** Null for something that is not a word one can type. */
        fun of(word: String): List<String>? {
            if (word.length !in LENGTHS) return null
            // The likeliest way to put it together from known words, by its last part.
            val scores = FloatArray(word.length + 1) { if (it == 0) 0f else Float.NEGATIVE_INFINITY }
            val parts = arrayOfNulls<IntArray>(word.length + 1)
            for (end in 1..word.length) {
                for (start in 0 until end) {
                    val (reading, score) = likeliest(word.substring(start, end)) ?: continue
                    if (scores[start] + score > scores[end]) {
                        scores[end] = scores[start] + score
                        parts[end] = reading
                    }
                }
            }
            val reading = ArrayDeque<String>()
            var end = word.length
            while (end > 0) {
                val part = parts[end] ?: return null
                for (syllable in part.reversed()) reading.addFirst(pack.syllables.marked(syllable))
                end -= part.size
            }
            return reading.toList()
        }

        private fun likeliest(word: String): Pair<IntArray, Float>? {
            val id = pack.words.find(word)
            if (id < 0) return null
            val chance = ln(pack.words.chance(id).coerceAtLeast(LEAST))
            return pack.words.readings(id).filter { it.size == word.length }.map { reading ->
                val entry = pack.readings.entry(id, reading)
                reading to chance + if (entry < 0) UNHEARD else pack.readings.readingScore(entry)
            }.maxByOrNull { it.second }
        }

        private companion object {
            val LENGTHS = 2..ReadingTrie.MAX_DEPTH
            const val LEAST = 1e-9f
            const val UNHEARD = -10f
        }
    }
}

/** The [OwnWordFile] the user took in. It stays on the phone and out of the backup. Reads files, so not on the main thread. */
internal class OwnWords(context: Context) {
    private val prefs = KeyboardPreferences(context)
    private val file = File(context.filesDir, FILE)

    fun words(): List<TradeWord> =
        if (file.isFile) file.bufferedReader().useLines { TradeWord.parse(it) } else emptyList()

    fun english(): List<String> =
        if (file.isFile) file.bufferedReader().useLines { it.filter(EnglishLexicon::isValidWord).toList() } else emptyList()

    /** Replaces the list by [list] from the file [name] and turns it on. */
    fun take(name: String, list: OwnWordFile) {
        val partial = File(file.path + ".partial")
        val rows = list.words.map { "${it.text}\t${it.reading.joinToString(" ")}" } + list.english
        partial.writeText(rows.joinToString("") { it + "\n" })
        check(partial.renameTo(file)) { "could not save the words" }
        prefs.setOwnWords(name, list.size)
    }

    fun remove() {
        file.delete()
        prefs.setOwnWords(null, 0)
    }

    companion object {
        const val FILE = "own-words.tsv"

        /** As common as the technical words that tools/build-english.py raises. */
        const val ENGLISH_CHANCE = 2e-5
    }
}
