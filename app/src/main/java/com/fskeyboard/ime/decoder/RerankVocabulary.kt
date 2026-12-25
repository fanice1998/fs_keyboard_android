package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.keyboard.ZhuyinTone
import org.json.JSONArray
import org.json.JSONObject

/** The numbers the rerank model knows characters and syllables by. */
internal class RerankVocabulary(characters: List<String>, bases: List<String>) {
    private val characterIds = HashMap<Int, Int>(characters.size * 2).also { ids ->
        characters.forEachIndexed { at, character -> if (character.isNotEmpty()) ids[character.codePointAt(0)] = at + FIRST_CHARACTER }
    }
    private val baseIds = bases.withIndex().associate { it.value to it.index + FIRST_BASE }

    /** The id of a character given as a code point, or null. */
    fun character(codePoint: Int): Int? = characterIds[codePoint]

    /** The id of a syllable without its tone, 0 when the model does not know it. */
    fun base(body: String): Int = baseIds[body] ?: 0

    companion object {
        const val BOS = 1
        const val SEP = 2
        const val OUT = 3
        const val UNKNOWN = 4

        private const val FIRST_CHARACTER = 8
        private const val FIRST_BASE = 2

        /** 0 for a tone nobody typed, then 1 to 5. */
        fun tone(tone: ZhuyinTone): Int = tone.ordinal

        fun parse(json: String): RerankVocabulary {
            val root = JSONObject(json)
            return RerankVocabulary(root.getJSONArray("characters").strings(), root.getJSONArray("bases").strings())
        }

        private fun JSONArray.strings() = List(length()) { getString(it) }
    }
}
