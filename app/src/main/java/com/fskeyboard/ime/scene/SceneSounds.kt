package com.fskeyboard.ime.scene

import android.content.Context
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import com.fskeyboard.ime.keyboard.KeySoundPlayer
import com.fskeyboard.ime.ui.KeyEffects
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Plays the sounds of a scene. The waves are worked out on another thread the first time one is
 * wanted, and until they are there the keys stay silent. Any failure only turns the sound off.
 */
internal class SceneSounds(private val context: Context, private val painter: ScenePainter) {
    @Volatile
    private var tracks: List<AudioTrack?>? = null

    @Volatile
    private var released = false
    private var asked = false
    private var worker: ExecutorService? = null

    /** [force] also plays while the phone is silent, for trying a sound in the settings. */
    fun play(sound: Int, volumePercent: Int, force: Boolean = false) {
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (!force && manager?.ringerMode != KeyEffects.RINGER_NORMAL) return
        val ready = tracks
        if (ready == null) {
            prepare { if (force) play(sound, volumePercent, force = true) }
            return
        }
        val track = ready.getOrNull(sound) ?: return
        try {
            track.setVolume(KeyEffects.gain(volumePercent))
            track.stop()
            track.reloadStaticData()
            track.play()
        } catch (error: RuntimeException) {
            Log.i(TAG, error.javaClass.simpleName)
        }
    }

    private fun prepare(then: () -> Unit) {
        if (asked) return
        asked = true
        val count = painter.sounds
        val thread = Executors.newSingleThreadExecutor { Thread(it, "fskeyboard-scene-sounds").apply { isDaemon = true } }
        worker = thread
        thread.execute {
            val made = List(count) { index ->
                try {
                    painter.wave(index).takeIf { it.isNotEmpty() }?.let { KeySoundPlayer.track(it) }
                } catch (error: RuntimeException) {
                    Log.i(TAG, error.javaClass.simpleName)
                    null
                }
            }
            if (released) {
                made.forEach { it?.release() }
            } else {
                tracks = made
                then()
            }
        }
        thread.shutdown()
    }

    fun release() {
        released = true
        tracks?.forEach { it?.release() }
        tracks = null
    }

    private companion object {
        const val TAG = "SceneSounds"
    }
}
