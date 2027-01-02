package com.fskeyboard.ime.voice

import android.util.Log

/** The library from `engine/voice_net`, which hears offline. Its `jni.rs` says what each call does. */
internal object VoiceNet {
    /** False in a build without the library. Then only the phone's speech service is there. */
    val available: Boolean = try {
        System.loadLibrary("voice_net")
        true
    } catch (error: UnsatisfiedLinkError) {
        Log.i("FsKeyboard", "no offline voice: $error")
        false
    }

    external fun open(model: String, vad: String): Long

    external fun begin(voice: Long, language: String, hints: String): Long

    external fun hear(ear: Long, sound: ShortArray, size: Int): Int

    external fun finish(ear: Long): Boolean

    external fun text(ear: Long): String?

    external fun end(ear: Long)

    external fun close(voice: Long)
}
