package com.fskeyboard.ime.voice

import android.content.Context
import com.fskeyboard.ime.R

/** The reason in plain words. The codes go in the small print below it. */
internal fun voiceFailureText(context: Context, failure: VoiceFailure?): String = context.getString(
    when (failure?.reason) {
        VoiceReason.NETWORK -> R.string.voice_failed_network
        VoiceReason.PERMISSION -> R.string.voice_failed_permission
        VoiceReason.AUDIO -> R.string.voice_failed_audio
        VoiceReason.BUSY -> R.string.voice_failed_busy
        VoiceReason.SERVER -> R.string.voice_failed_server
        VoiceReason.LANGUAGE -> R.string.voice_failed_language
        VoiceReason.OTHER, null -> R.string.voice_failed
    },
)
