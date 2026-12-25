package com.fskeyboard.ime.candidate

/** Prefix hits from [EnglishLexicon.complete]. [words] is most frequent first. */
internal data class EnglishHits(
    val exact: Boolean,
    val words: List<String>,
)

/**
 * A frequency-sorted English word list. [load] keeps words most frequent first,
 * so a prefix scan can stop collecting once it has enough.
 */
internal class EnglishLexicon {
    private val words = ArrayList<String>()
    private val userWords = LinkedHashMap<String, Int>()

    /** Lowercase key to the user's own casing, only for words with an inner capital. */
    private val userForms = HashMap<String, String>()

    val size: Int
        get() = words.size + userWords.size

    fun load(lines: Iterable<String>) {
        val parsed = ArrayList<Pair<String, Int>>()
        lines.mapNotNullTo(parsed, ::countedWord)
        parsed.sortWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
        words.clear()
        words.addAll(parsed.map { it.first })
    }

    fun loadUser(lines: Iterable<String>) {
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val tab = trimmed.indexOf('\t')
            val raw = if (tab > 0) trimmed.substring(0, tab) else trimmed
            val word = raw.lowercase()
            val count = if (tab > 0) trimmed.substring(tab + 1).trim().toIntOrNull() ?: 1 else 1
            if (isValidWord(word) && count > 0) {
                userWords[word] = (userWords[word] ?: 0) + count
                if (hasInnerUpper(raw)) userForms[word] = raw
            }
        }
    }

    /**
     * Records [word] into the dynamic user dictionary.
     * Returns true if the word was valid and recorded.
     */
    fun learn(word: String, weight: Int = 1): Boolean {
        val raw = word.trim()
        val key = raw.lowercase()
        if (!isValidWord(key) || weight <= 0) return false
        if (hasInnerUpper(raw)) userForms[key] = raw
        val next = (userWords[key] ?: 0) + weight
        userWords[key] = next.coerceAtMost(MAX_COUNT)
        return true
    }

    /** Lowers a learned word by one. A count of one removes it. False when it was not learned. */
    fun demote(word: String): Boolean {
        val key = word.trim().lowercase()
        val count = userWords[key] ?: return false
        val next = count - 1
        if (next <= 0) {
            userWords.remove(key)
            userForms.remove(key)
        } else {
            userWords[key] = next
        }
        return true
    }

    /** Removes a learned word. The built-in list is unchanged. */
    fun forget(word: String): Boolean {
        val key = word.trim().lowercase()
        userForms.remove(key)
        return userWords.remove(key) != null
    }

    /** Removes every learned word. */
    fun forgetUser() {
        userWords.clear()
        userForms.clear()
    }

    fun userEntries(): List<Pair<String, Int>> =
        userWords.entries
            .sortedByDescending { it.value }
            .map { (userForms[it.key] ?: it.key) to it.value }

    /** [prefix] is lowercase. [exact] is set even when the word itself is rarer than [limit] hits. */
    fun complete(prefix: String, limit: Int): EnglishHits {
        if (prefix.isEmpty() || limit <= 0) return EnglishHits(exact = false, words = emptyList())
        var exact = false
        val found = ArrayList<String>(limit)
        val seen = HashSet<String>()

        val userMatches = userWords.entries
            .filter { it.value >= USER_MIN_COUNT && it.key.startsWith(prefix) }
            .sortedByDescending { it.value }

        for ((word, _) in userMatches) {
            if (word == prefix) exact = true
            if (seen.add(word) && found.size < limit) {
                found.add(userForms[word] ?: word)
            }
        }

        for (word in words) {
            if (!word.startsWith(prefix)) continue
            if (word == prefix) exact = true
            if (seen.add(word) && found.size < limit) {
                found.add(word)
            }
            if (found.size >= limit && exact) break
        }
        return EnglishHits(exact, found)
    }

    companion object {
        const val MAX_COUNT = 100_000

        /** A learned word shows in [complete] only from this count, so one typo does not rank first. */
        const val USER_MIN_COUNT = 2

        /** A line of the packaged list: the word and how often it was seen. Null for anything else. */
        fun countedWord(line: String): Pair<String, Int>? {
            val trimmed = line.trim()
            val tab = trimmed.indexOf('\t')
            if (tab <= 0 || trimmed.startsWith("#")) return null
            val count = trimmed.substring(tab + 1).trim().toIntOrNull() ?: return null
            return if (count > 0) trimmed.substring(0, tab) to count else null
        }

        /** A capital after the first letter, and not all caps (so not "OK"). */
        fun hasInnerUpper(word: String): Boolean {
            val letters = word.filter { it.isLetter() }
            if (letters.length < 2 || letters.all { it.isUpperCase() }) return false
            return letters.drop(1).any { it.isUpperCase() }
        }

        fun isValidWord(word: String): Boolean {
            if (word.length < 2 || word.length > 40) return false
            var hasLetter = false
            for (ch in word) {
                if (ch.isLetter()) {
                    hasLetter = true
                } else if (!ch.isDigit() && ch != '\'' && ch != '-') {
                    return false
                }
            }
            return hasLetter
        }
    }
}

/** What the candidate bar shows. Space and Enter commit the first prediction. */
internal object EnglishSuggest {
    fun candidates(typed: String, hits: EnglishHits, limit: Int): List<String> {
        if (typed.isEmpty() || limit <= 0) return emptyList()
        val cased = hits.words.map { applyCase(typed, it) }
        if (hits.exact) {
            return buildList {
                add(typed)
                for (word in cased) if (isNewForm(typed, word) && word !in this) add(word)
            }.take(limit)
        }
        if (cased.isEmpty()) return listOf(typed)
        return buildList {
            add(cased.first())
            add(typed)
            for (word in cased.drop(1)) if (isNewForm(typed, word) && word !in this) add(word)
        }.take(limit)
    }

    /** Same letters as [typed] is a duplicate, unless it is a learned casing that differs. */
    private fun isNewForm(typed: String, word: String): Boolean =
        !word.equals(typed, ignoreCase = true) ||
            (word != typed && EnglishLexicon.hasInnerUpper(word))

    /** All caps stays all caps. A single leading capital capitalizes the suggestion. */
    fun applyCase(typed: String, word: String): String {
        val letters = typed.filter { it.isLetter() }
        if (letters.isEmpty()) return word
        if (letters.all { it.isUpperCase() }) return word.uppercase()
        if (EnglishLexicon.hasInnerUpper(word)) return word
        val lead = typed.first()
        if (lead.isLetter() && lead.isUpperCase() && letters.drop(1).all { it.isLowerCase() }) {
            return word.replaceFirstChar { if (it.isLowerCase()) it.uppercaseChar() else it }
        }
        return word
    }

    /**
     * Space and Enter take [prediction] when there is one.
     * Every other key keeps [typed], the letters actually pressed.
     */
    fun commit(typed: String, prediction: String?, takePrediction: Boolean): String {
        if (!takePrediction) return typed
        return prediction?.takeIf { it.isNotEmpty() } ?: typed
    }
}
