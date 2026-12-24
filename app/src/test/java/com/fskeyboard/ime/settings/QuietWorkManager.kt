package com.fskeyboard.ime.settings

import android.content.Context
import androidx.work.Configuration
import androidx.work.WorkManager
import java.util.concurrent.Executors

/**
 * The system page watches the lexicon download, and unit tests have no startup provider to set
 * WorkManager up. The page waits for an answer from it, so it needs a thread that really runs.
 */
internal fun setUpQuietWorkManager(context: Context) {
    val thread = Executors.newSingleThreadExecutor { task ->
        Thread(task, "test-work-manager").apply { isDaemon = true }
    }
    try {
        WorkManager.initialize(context, Configuration.Builder().setExecutor(thread).setTaskExecutor(thread).build())
    } catch (_: IllegalStateException) {
        // Another test in this run has done it.
    }
}
