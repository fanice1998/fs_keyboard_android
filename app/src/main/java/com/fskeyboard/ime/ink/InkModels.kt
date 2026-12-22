package com.fskeyboard.ime.ink

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager

/** Download state of the ML Kit ink models. Every call answers on the main thread and never throws. */
internal object InkModels {
    /**
     * Last known state of the Chinese model, kept in memory because the system handwriting entry
     * point must answer synchronously. Updated by [isDownloaded], [download] and [delete]; false
     * until the first check answers.
     */
    @Volatile
    var chineseReady: Boolean = false
        private set

    private fun record(language: InkLanguage, ready: Boolean) {
        if (language == InkLanguage.CHINESE) chineseReady = ready
    }

    fun isDownloaded(language: InkLanguage, callback: (Boolean) -> Unit) {
        val model = inkModel(language)
        if (model == null) {
            callback(false)
            return
        }
        try {
            RemoteModelManager.getInstance().isModelDownloaded(model)
                .addOnSuccessListener { record(language, it == true); callback(it == true) }
                .addOnFailureListener { record(language, false); callback(false) }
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
                .addOnSuccessListener { record(language, true); callback(Result.success(Unit)) }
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
                .addOnSuccessListener { record(language, false); callback(Result.success(Unit)) }
                .addOnFailureListener { callback(Result.failure(it)) }
        } catch (error: RuntimeException) {
            callback(Result.failure(error))
        }
    }
}
