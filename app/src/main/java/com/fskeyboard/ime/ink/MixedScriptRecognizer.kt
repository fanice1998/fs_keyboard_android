package com.fskeyboard.ime.ink

/** What the panel shows, plus each model's own list for the debug strip. */
internal data class MixedResult(
    val merged: List<String>,
    val chinese: List<String>,
    val english: List<String>,
)

/**
 * Runs the Chinese and English models on the same strokes and merges their candidates.
 * Either model may be missing or fail; the other one still answers. If both are missing
 * or both fail, the result is a failure.
 */
internal class MixedScriptRecognizer(
    private val chinese: InkRecognizer?,
    private val english: InkRecognizer?,
) {
    fun recognize(request: InkRequest, callback: (Result<MixedResult>) -> Unit) {
        val models = listOfNotNull(chinese, english)
        if (models.isEmpty()) {
            callback(Result.failure(IllegalStateException("no handwriting model")))
            return
        }
        var zh: Result<List<String>>? = if (chinese == null) Result.success(emptyList()) else null
        var en: Result<List<String>>? = if (english == null) Result.success(emptyList()) else null
        fun finish() {
            val a = zh ?: return
            val b = en ?: return
            if (a.isFailure && b.isFailure) {
                callback(Result.failure(a.exceptionOrNull() ?: IllegalStateException()))
                return
            }
            val zhList = a.getOrDefault(emptyList())
            val enList = b.getOrDefault(emptyList())
            callback(Result.success(MixedResult(mergeCandidates(zhList, enList), zhList, enList)))
        }
        chinese?.recognize(request) { zh = it; finish() }
        english?.recognize(request) { en = it; finish() }
    }

    fun close() {
        chinese?.close()
        english?.close()
    }
}

/**
 * Chinese first, English first, the rest of Chinese, the rest of English, without repeats.
 * ML Kit gives no scores, so the order is the only signal. The English first place moves up when
 * the strokes are plainly English: every English candidate is ASCII and the Chinese first place
 * is one rare character.
 */
internal fun mergeCandidates(
    chinese: List<String>,
    english: List<String>,
    isRare: (String) -> Boolean = ::isRareHan,
): List<String> {
    val out = LinkedHashSet<String>()
    val zhFirst = chinese.firstOrNull()
    val enFirst = english.firstOrNull()
    val looksEnglish = enFirst != null && english.all { it.all { c -> c.code < 0x80 } } &&
        zhFirst != null && zhFirst.codePointCount(0, zhFirst.length) == 1 && isRare(zhFirst)
    if (looksEnglish) {
        enFirst?.let(out::add)
        zhFirst?.let(out::add)
    } else {
        zhFirst?.let(out::add)
        enFirst?.let(out::add)
    }
    chinese.drop(1).forEach(out::add)
    english.drop(1).forEach(out::add)
    return out.filter { it.isNotEmpty() }
}

/**
 * Stand-in for "a rarely used character": the CJK extension A block and the compatibility
 * ideographs, plus the supplementary planes. ML Kit has no frequency data.
 */
internal fun isRareHan(text: String): Boolean {
    if (text.isEmpty()) return false
    val cp = text.codePointAt(0)
    return cp in 0x3400..0x4DBF || cp in 0xF900..0xFAFF || cp >= 0x20000
}
