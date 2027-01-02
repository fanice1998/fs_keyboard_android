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
        VoiceReason.MODEL -> R.string.voice_failed_model
        VoiceReason.OTHER, null -> R.string.voice_failed
    },
)

/** Small print with every try, so a screenshot tells which one it was. */
internal fun voiceFailureDetail(context: Context, failure: VoiceFailure?): String {
    val tries = failure?.tries ?: return ""
    val said = tries.joinToString(context.getString(R.string.list_separator)) { (plan, code) ->
        val name = VoicePlan.label(plan)
        "${if (name == 0) VoicePlan.packageOf(plan.service.orEmpty()) else context.getString(name)} $code"
    }
    return context.getString(R.string.voice_failed_codes, said)
}
