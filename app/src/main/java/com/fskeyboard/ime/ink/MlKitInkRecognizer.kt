package com.fskeyboard.ime.ink

import com.google.mlkit.vision.digitalink.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.Ink
import com.google.mlkit.vision.digitalink.RecognitionContext
import com.google.mlkit.vision.digitalink.WritingArea

internal fun inkModel(language: InkLanguage): DigitalInkRecognitionModel? {
    val id = DigitalInkRecognitionModelIdentifier.fromLanguageTag(language.tag) ?: return null
    return DigitalInkRecognitionModel.builder(id).build()
}

/** ML Kit Digital Ink Recognition for one language. The model must be downloaded first. */
internal class MlKitInkRecognizer(override val language: InkLanguage) : InkRecognizer {
    private val client: DigitalInkRecognizer? = inkModel(language)?.let {
        DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(it).build())
    }

    override fun recognize(request: InkRequest, callback: (Result<List<String>>) -> Unit) {
        val recognizer = client
        if (recognizer == null) {
            callback(Result.failure(IllegalStateException("no ${language.tag} model")))
            return
        }
        try {
            val ink = Ink.builder().apply {
                for (stroke in request.strokes) {
                    if (stroke.points.isEmpty()) continue
                    addStroke(
                        Ink.Stroke.builder().apply {
                            stroke.points.forEach { addPoint(Ink.Point.create(it.x, it.y, it.t)) }
                        }.build(),
                    )
                }
            }.build()
            val context = RecognitionContext.builder()
                .setPreContext(request.preContext)
                .setWritingArea(WritingArea(request.width, request.height))
                .build()
            recognizer.recognize(ink, context)
                .addOnSuccessListener { result -> callback(Result.success(result.candidates.map { it.text })) }
                .addOnFailureListener { callback(Result.failure(it)) }
        } catch (error: RuntimeException) {
            callback(Result.failure(error))
        }
    }

    override fun close() {
        try {
            client?.close()
        } catch (_: RuntimeException) {
        }
    }
}
