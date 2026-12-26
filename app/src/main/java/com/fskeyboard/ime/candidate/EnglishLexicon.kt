package com.fskeyboard.ime.candidate

/**
 * A word of a trade or of the user's own list, written as it should be: "GitHub", "API". [chance] comes on top of its
 * everyday one.
 */
internal data class EnglishWord(val text: String, val chance: Double) {
    companion object {
        /** Rows of `word, chance` with a tab between. `#` starts a comment. */
        fun parse(lines: Sequence<String>): List<EnglishWord> = lines.mapNotNull { line ->
            val columns = line.split('\t')
            val chance = columns.getOrNull(1)?.toDoubleOrNull()?.takeIf { it > 0 && it < 1 }
            if (line.startsWith("#") || chance == null || !EnglishLexicon.isValidWord(columns[0])) null else EnglishWord(columns[0], chance)
        }.toList()
    }
}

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
    /** The packaged words with their counts, without what the trades add. */
    @Volatile
    private var counted: List<Pair<String, Int>> = emptyList()
    private var added: List<EnglishWord> = emptyList()

    private var words: List<String> = emptyList()

    /** Lowercase key to how an [added] word is written, only where that is another way. */
    private var forms: Map<String, String> = emptyMap()

    /** The words in order, with [added] counted in. Made by [ranked]. */
    internal class Ranking(val counted: List<Pair<String, Int>>, val added: List<EnglishWord>, val words: List<String>, val forms: Map<String, String>)

    private val userWords = LinkedHashMap<String, Int>()

    /** Lowercase key to the user's own casing, only for words with an inner capital. */
    private val userForms = HashMap<String, String>()

    val size: Int
        get() = words.size + userWords.size

    fun load(lines: Iterable<String>) {
        counted = lines.mapNotNull(::countedWord)
        take(ranked(added))
    }

    /** Counts [words] in, in place of the ones before. */
    fun use(words: List<EnglishWord>) = use(ranked(words))

    /** Takes a [ranked] order over, or makes it again when other packaged words were read meanwhile. */
    fun use(ranking: Ranking) {
        if (ranking.added == added) return
        take(if (ranking.counted === counted) ranking else ranked(ranking.added))
    }

    private fun take(ranking: Ranking) {
        added = ranking.added
        words = ranking.words
        forms = ranking.forms
    }

    /** The order with [added] counted in. Changes nothing here, so any thread may do this slow part. */
    fun ranked(added: List<EnglishWord>): Ranking {
        val counted = counted
        val total = counted.sumOf { it.second.toDouble() }.coerceAtLeast(1.0)
        val chances = HashMap<String, Double>(counted.size * 2)
        for ((word, count) in counted) chances[word] = count / total
        val more = HashMap<String, Double>()
        val written = HashMap<String, String>()
        for (word in added) {
            val key = word.text.lowercase()
            if (!isValidWord(key)) continue
            // In several lists it counts as much as in the one where it is most common.
            more.merge(key, word.chance, ::maxOf)
            if (word.text != key) written.putIfAbsent(key, word.text)
        }
        for ((word, chance) in more) chances.merge(word, chance, Double::plus)
        val words = chances.entries.sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key }).map { it.key }
        return Ranking(counted, added, words, written)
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
                found.add(userForms[word] ?: forms[word] ?: word)
            }
        }

        for (word in words) {
            if (!word.startsWith(prefix)) continue
            if (word == prefix) exact = true
            if (seen.add(word) && found.size < limit) {
                found.add(forms[word] ?: word)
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

    /** Same letters as [typed] is a duplicate, unless it is a learned or a trade's casing that differs. */
    private fun isNewForm(typed: String, word: String): Boolean =
        !word.equals(typed, ignoreCase = true) ||
            (word != typed && word.any { it.isUpperCase() })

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
