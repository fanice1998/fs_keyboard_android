package com.fskeyboard.ime.settings

import android.content.Context
import androidx.work.Configuration
import androidx.work.WorkManager

/**
 * The system page watches the lexicon download, and unit tests have no startup provider to set
 * WorkManager up. This one never runs anything.
 */
internal fun setUpQuietWorkManager(context: Context) {
    val quiet = Configuration.Builder().setExecutor { }.setTaskExecutor { }.build()
    try {
        WorkManager.initialize(context, quiet)
    } catch (_: IllegalStateException) {
        // Another test in this run has done it.
    }
}
