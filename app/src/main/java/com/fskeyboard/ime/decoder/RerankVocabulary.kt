package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.keyboard.ZhuyinTone
import org.json.JSONArray
import org.json.JSONObject

/** The numbers the rerank model knows characters and syllables by. */
internal class RerankVocabulary(characters: List<String>, bases: List<String>) {
    private val characterIds = HashMap<Int, Long>(characters.size * 2).also { ids ->
        characters.forEachIndexed { at, character -> if (character.isNotEmpty()) ids[character.codePointAt(0)] = at + FIRST_CHARACTER }
    }
    private val baseIds = bases.withIndex().associate { it.value to it.index + FIRST_BASE }

    /** The id of a character given as a code point, or null. */
    fun character(codePoint: Int): Long? = characterIds[codePoint]

    /** The id of a syllable without its tone, 0 when the model does not know it. */
    fun base(body: String): Long = baseIds[body] ?: 0

    companion object {
        const val BOS = 1L
        const val SEP = 2L
        const val OUT = 3L
        const val UNKNOWN = 4L

        /** Ids of the characters the model can answer with start here in the output layer. */
        const val FIRST_TARGET = 6L
        private const val FIRST_CHARACTER = 8L
        private const val FIRST_BASE = 2L

        /** 0 for a tone nobody typed, then 1 to 5. */
        fun tone(tone: ZhuyinTone): Long = tone.ordinal.toLong()

        fun parse(json: String): RerankVocabulary {
            val root = JSONObject(json)
            return RerankVocabulary(root.getJSONArray("characters").strings(), root.getJSONArray("bases").strings())
        }

        private fun JSONArray.strings() = List(length()) { getString(it) }
    }
}
