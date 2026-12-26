package com.fskeyboard.ime.feixue

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.fskeyboard.ime.decoder.DecoderData
import com.fskeyboard.ime.decoder.DecoderLoader
import com.fskeyboard.ime.decoder.FeixueDecoder
import com.fskeyboard.ime.decoder.OpeningGuard
import com.fskeyboard.ime.latency.TextModelLatency
import com.fskeyboard.ime.selection.Decoder
import com.fskeyboard.ime.settings.KeyboardPreferences
import com.fskeyboard.ime.trade.TradesInUse
import java.io.File
import kotlin.concurrent.thread

/** The word engine of this process, from the files in the APK. */
internal object Feixue {
    private const val TAG = "FsKeyboard"
    private var shared: SharedDecoder? = null

    /** Opens the words of the decoder that is open now again. What waits for them may ask again after a change of the trades. */
    private var reloadWords: (tell: Boolean) -> Unit = {}

    /** SharedPreferences holds its listeners weakly, so this one is kept here. */
    private val onTrades = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key.startsWith(KeyboardPreferences.KEY_TRADE)) reloadWords(true)
    }

    /** The decoder of one service. [onReady] runs once words can be asked for, each time they are opened. */
    fun attach(context: Context, onReady: () -> Unit): Decoder {
        val app = context.applicationContext
        val shared = shared ?: SharedDecoder { ready -> open(app, ready) }.also {
            this.shared = it
            KeyboardPreferences(app).watch(onTrades)
            thread(name = "fs-old-packs", isDaemon = true) { removeOldPacks(app.filesDir) }
        }
        return shared.attach(onReady)
    }

    fun load() {
        shared?.load()
    }

    fun release() {
        shared?.release()
        reloadWords = {}
    }

    /** The new words have changed: another list came, or they were switched on or off. For the main thread. */
    fun newWordsChanged() = reloadWords(false)

    private fun open(app: Context, onReady: () -> Unit): Decoder {
        val main = Handler(Looper.getMainLooper())
        val decoder = FeixueDecoder()
        // Not enough memory, or a build without the files: typing goes on without Hanzi, or without the models.
        val failed = { error: Throwable -> Log.w(TAG, "feixue did not open", error); Unit }
        val loader = DecoderLoader(data(app, failed), { main.post(it) }, failed, TextModelLatency.stats::add)
        reloadWords = { tell -> loader.reloadWords(decoder) { if (tell) onReady() } }
        loader.load(decoder, onReady)
        return decoder
    }

    /** The files of this app. A part that cannot be read goes to [failed] and is left out. */
    fun data(app: Context, failed: (Throwable) -> Unit = {}): DecoderData {
        val installed = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime }.getOrDefault(0)
        return FeixueAssets(
            app.assets,
            taught = { runCatching { TaughtWords.read(app.filesDir) }.onFailure(failed).getOrDefault(emptyList()) },
            added = { runCatching { NewWords(app).words() }.onFailure(failed).getOrDefault(emptyList()) },
            tradesInUse = { runCatching { TradesInUse(app.assets, KeyboardPreferences(app)).lists() }.onFailure(failed).getOrDefault(emptyList()) },
            guardOf = { name -> OpeningGuard(File(app.noBackupFilesDir, "$name-network-opening"), installed) },
        )
    }

    /** Earlier versions unpacked their dictionaries here, some 300 MB. What the user taught them stays. */
    internal fun removeOldPacks(files: File) {
        File(files, "lingxi").deleteRecursively()
        File(files, "chiakey/ChiaKeySource.db").delete()
    }
}
