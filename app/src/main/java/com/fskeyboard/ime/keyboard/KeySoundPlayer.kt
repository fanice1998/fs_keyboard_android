package com.fskeyboard.ime.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import com.fskeyboard.ime.ui.KeyEffects
import com.fskeyboard.ime.ui.KeySound

/**
 * Plays the generated key sounds. The wave is made and loaded only when a sound is chosen, and
 * it plays from a static AudioTrack buffer, so there is no file and no audio focus request.
 * Any failure turns the sound off for this player and never reaches typing.
 */
internal class KeySoundPlayer(private val context: Context) {
    private var track: AudioTrack? = null
    private var loaded = KeySound.NONE
    private var broken = false

    /** Plays [sound] once at [volumePercent]. [force] ignores the ringer mode (editor preview). */
    fun play(sound: KeySound, volumePercent: Int, force: Boolean = false) {
        if (broken || sound == KeySound.NONE) return
        try {
            if (!force && !KeyEffects.audible(sound, ringerMode())) return
            val t = prepare(sound) ?: return
            t.setVolume(KeyEffects.gain(volumePercent))
            t.stop()
            t.reloadStaticData()
            t.play()
        } catch (error: RuntimeException) {
            broken = true
            Log.i(TAG, error.javaClass.simpleName)
            release()
        }
    }

    fun release() {
        try {
            track?.release()
        } catch (error: RuntimeException) {
            Log.i(TAG, error.javaClass.simpleName)
        }
        track = null
        loaded = KeySound.NONE
    }

    private fun ringerMode(): Int {
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return KeyEffects.RINGER_SILENT
        return manager.ringerMode
    }

    private fun prepare(sound: KeySound): AudioTrack? {
        val current = track
        if (current != null && loaded == sound) return current
        release()
        val wave = KeyEffects.wave(sound)
        if (wave.isEmpty()) return null
        val made = track(wave)
        track = made
        loaded = sound
        return made
    }

    companion object {
        private const val TAG = "KeySoundPlayer"

        /** A track that holds the whole of [wave] and can play it again and again. */
        fun track(wave: ShortArray): AudioTrack {
            val made = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(KeyEffects.SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(wave.size * 2)
                .build()
            made.write(wave, 0, wave.size)
            return made
        }
    }
}
