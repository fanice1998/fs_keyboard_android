package com.fskeyboard.ime.ink

/** A sampled point of a stroke. [t] is milliseconds, only the order and spacing matter. */
internal data class InkPoint(val x: Float, val y: Float, val t: Long)

internal class InkStroke(val points: List<InkPoint>)

/** Which ML Kit model a recognizer uses. [tag] is the BCP-47 tag ML Kit knows it by. */
internal enum class InkLanguage(val tag: String, val approxMegabytes: Int) {
    CHINESE("zh-Hani-TW", 20),
    ENGLISH("en-US", 20),
}

/** Everything a recognizer needs besides the strokes. [preContext] is up to [PRE_CONTEXT_MAX] characters before the caret. */
internal data class InkRequest(
    val strokes: List<InkStroke>,
    val preContext: String,
    val width: Float,
    val height: Float,
) {
    companion object {
        const val PRE_CONTEXT_MAX = 20

        fun trimContext(before: CharSequence?): String {
            val text = before?.toString().orEmpty()
            return if (text.length <= PRE_CONTEXT_MAX) text else text.takeLast(PRE_CONTEXT_MAX)
        }
    }
}

/**
 * One handwriting model. Candidates are best first and carry no score.
 * [callback] runs on the main thread, exactly once. A failure is a [Result.failure].
 */
internal interface InkRecognizer {
    val language: InkLanguage
    fun recognize(request: InkRequest, callback: (Result<List<String>>) -> Unit)
    fun close()
}
