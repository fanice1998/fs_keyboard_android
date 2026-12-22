package com.fskeyboard.ime.ink

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager

/** Download state of the ML Kit ink models. Every call answers on the main thread and never throws. */
internal object InkModels {
    fun isDownloaded(language: InkLanguage, callback: (Boolean) -> Unit) {
        val model = inkModel(language)
        if (model == null) {
            callback(false)
            return
        }
        try {
            RemoteModelManager.getInstance().isModelDownloaded(model)
                .addOnSuccessListener { callback(it == true) }
                .addOnFailureListener { callback(false) }
        } catch (_: RuntimeException) {
            callback(false)
        }
    }

    /** ML Kit reports no byte progress, so the caller shows an indeterminate bar. */
    fun download(language: InkLanguage, callback: (Result<Unit>) -> Unit) {
        val model = inkModel(language)
        if (model == null) {
            callback(Result.failure(IllegalStateException("unknown model ${language.tag}")))
            return
        }
        try {
            RemoteModelManager.getInstance().download(model, DownloadConditions.Builder().build())
                .addOnSuccessListener { callback(Result.success(Unit)) }
                .addOnFailureListener { callback(Result.failure(it)) }
        } catch (error: RuntimeException) {
            callback(Result.failure(error))
        }
    }

    fun delete(language: InkLanguage, callback: (Result<Unit>) -> Unit) {
        val model = inkModel(language)
        if (model == null) {
            callback(Result.failure(IllegalStateException("unknown model ${language.tag}")))
            return
        }
        try {
            RemoteModelManager.getInstance().deleteDownloadedModel(model)
                .addOnSuccessListener { callback(Result.success(Unit)) }
                .addOnFailureListener { callback(Result.failure(it)) }
        } catch (error: RuntimeException) {
            callback(Result.failure(error))
        }
    }
}
