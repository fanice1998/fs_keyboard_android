package com.fskeyboard.ime.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

/** Sound from somewhere, 16,000 samples a second. */
internal interface Microphone {
    /** False when it cannot be opened, for example while a call has it. */
    fun open(): Boolean

    /** Waits for the next sound and answers how many samples it put into [sound], or a number below zero. */
    fun read(sound: ShortArray): Int

    fun close()

    companion object {
        const val RATE = 16_000
    }
}

/** The phone's own. The owner has made sure of the permission. */
internal class PhoneMicrophone : Microphone {
    private var record: AudioRecord? = null

    @SuppressLint("MissingPermission")
    override fun open(): Boolean {
        val made = try {
            val least = AudioRecord.getMinBufferSize(Microphone.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            // Room for a second, so a busy moment of the phone loses nothing.
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, Microphone.RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(least, Microphone.RATE * 2),
            )
        } catch (_: IllegalArgumentException) {
            return false
        } catch (_: SecurityException) {
            return false
        }
        record = made
        if (made.state != AudioRecord.STATE_INITIALIZED) return false
        return try {
            made.startRecording()
            made.recordingState == AudioRecord.RECORDSTATE_RECORDING
        } catch (_: IllegalStateException) {
            false
        }
    }

    override fun read(sound: ShortArray): Int = record?.read(sound, 0, sound.size) ?: -1

    override fun close() {
        val made = record ?: return
        record = null
        try {
            made.stop()
        } catch (_: IllegalStateException) {
        }
        made.release()
    }
}
