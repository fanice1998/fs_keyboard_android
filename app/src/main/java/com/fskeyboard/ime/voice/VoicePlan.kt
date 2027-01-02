package com.fskeyboard.ime.voice

import com.fskeyboard.ime.R

/**
 * One way to start the recognizer. [service] is a flattened component name, or null for the
 * phone's own default. The component is only tried online, where no language pack is needed.
 */
internal data class VoicePlan(val service: String?, val offline: Boolean) {

    fun encode(): String = (if (offline) "offline|" else "online|") + service.orEmpty()

    companion object {
        /** [OwnSpeech], which is not a service. It is never tried together with the others: who picked it wants no sound to leave the phone. */
        val OWN = VoicePlan("own", offline = true)

        fun decode(raw: String?): VoicePlan? {
            val mark = raw?.indexOf('|') ?: return null
            if (mark < 0) return null
            val offline = when (raw.substring(0, mark)) {
                "offline" -> true
                "online" -> false
                else -> return null
            }
            return VoicePlan(raw.substring(mark + 1).ifEmpty { null }, offline)
        }

        private const val GOOGLE_APP = "com.google.android.googlequicksearchbox"
        private const val GOOGLE_SPEECH = "com.google.android.tts"

        /** Services worth trying when the default one cannot do it, best first. */
        private val KNOWN = listOf(GOOGLE_SPEECH, GOOGLE_APP)

        /**
         * The default service offline, then online, then Google's own services online.
         * [installed] are the flattened components on the phone. [default] is the phone's choice,
         * or null when it cannot be read.
         */
        fun all(installed: List<String>, default: String?): List<VoicePlan> {
            val plans = arrayListOf(VoicePlan(null, offline = true), VoicePlan(null, offline = false))
            for (name in KNOWN) {
                if (default != null && packageOf(default) == name) continue
                val component = installed.firstOrNull { packageOf(it) == name } ?: continue
                plans += VoicePlan(component, offline = false)
            }
            return plans
        }

        fun packageOf(component: String): String = component.substringBefore('/')

        /** Short name for the small print of a failure, as a string resource. 0 has only its package name. */
        fun label(plan: VoicePlan): Int = when {
            plan == OWN -> R.string.voice_way_own
            plan.service == null -> if (plan.offline) R.string.voice_way_offline else R.string.voice_way_online
            packageOf(plan.service) == GOOGLE_APP -> R.string.voice_way_google
            packageOf(plan.service) == GOOGLE_SPEECH -> R.string.voice_way_google_speech
            else -> 0
        }
    }
}

/** Error codes of the recognizer as plain numbers, plus some of our own. No Android classes. */
internal object VoiceCode {
    /** It could not be created or started. */
    const val NOT_STARTED = 0

    /** It said nothing at all. */
    const val NO_ANSWER = -1

    /** The offline model could not be read, or broke. */
    const val MODEL = -2

    const val NETWORK_TIMEOUT = 1
    const val NETWORK = 2
    const val AUDIO = 3
    const val SERVER = 4
    const val CLIENT = 5
    const val SPEECH_TIMEOUT = 6
    const val NO_MATCH = 7
    const val BUSY = 8
    const val PERMISSION = 9
    const val TOO_MANY = 10
    const val DISCONNECTED = 11
    const val LANGUAGE_NOT_SUPPORTED = 12
    const val LANGUAGE_UNAVAILABLE = 13

    fun nothingHeard(code: Int): Boolean = code == SPEECH_TIMEOUT || code == NO_MATCH

    fun language(code: Int): Boolean = code == LANGUAGE_NOT_SUPPORTED || code == LANGUAGE_UNAVAILABLE

    /** True when the same way may well work a moment later. The rest go on to the next way. */
    fun passing(code: Int): Boolean = when (code) {
        AUDIO, SERVER, CLIENT, BUSY, TOO_MANY, DISCONNECTED, SPEECH_TIMEOUT, NO_MATCH -> true
        else -> false
    }
}

/** Why no way worked, in the words the screen uses. */
internal enum class VoiceReason { NETWORK, PERMISSION, AUDIO, BUSY, SERVER, LANGUAGE, MODEL, OTHER }

/** Every try of a failed round, in order. */
internal data class VoiceFailure(val tries: List<Pair<VoicePlan, Int>>) {

    val reason: VoiceReason
        get() {
            val codes = tries.map { it.second }
            fun any(vararg wanted: Int) = codes.any { it in wanted }
            return when {
                any(VoiceCode.MODEL) -> VoiceReason.MODEL
                any(VoiceCode.NETWORK, VoiceCode.NETWORK_TIMEOUT) -> VoiceReason.NETWORK
                any(VoiceCode.PERMISSION) -> VoiceReason.PERMISSION
                any(VoiceCode.AUDIO) -> VoiceReason.AUDIO
                any(VoiceCode.BUSY, VoiceCode.TOO_MANY) -> VoiceReason.BUSY
                any(VoiceCode.SERVER, VoiceCode.DISCONNECTED, VoiceCode.NO_ANSWER) -> VoiceReason.SERVER
                codes.any { VoiceCode.language(it) } &&
                    codes.all { VoiceCode.language(it) || it == VoiceCode.NOT_STARTED } -> VoiceReason.LANGUAGE
                else -> VoiceReason.OTHER
            }
        }
}
