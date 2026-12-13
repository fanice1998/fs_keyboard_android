package com.fskeyboard.ime.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Key-tap vibration sent from its own thread, so the touch handler never waits on it.
 *
 * [Vibrator.vibrate] is a binder call into system_server. On the main thread it either
 * holds back the pressed-key frame, or, deferred until that frame is committed, arrives a
 * frame or more after the finger landed, which reads as lag. Here the call is handed to an
 * urgent-display thread the moment the finger lands, and the main thread goes straight on.
 *
 * The effect is built once per strength, not per tap.
 */
internal class TapHaptics(context: Context) {
    private val vibrator: Vibrator? = findVibrator(context.applicationContext)
    private val kind: Int = detectKind(vibrator)

    @Volatile private var cachedScale = Float.NaN
    @Volatile private var cachedEffect: VibrationEffect? = null

    /** False when this device cannot scale a click. The caller keeps the system tap. */
    val available: Boolean get() = vibrator != null && kind != KIND_NONE

    /**
     * Queues one click at [scale] on the haptics thread and returns at once.
     * False when nothing was queued, so the caller can fall back.
     */
    fun tap(scale: Float): Boolean {
        val target = vibrator ?: return false
        if (scale <= 0f) return true
        val effect = effectFor(scale) ?: return false
        handler.post {
            try {
                vibrate(target, effect)
            } catch (_: RuntimeException) {
                // A dropped click is better than a crash in the haptics thread.
            }
        }
        return true
    }

    private fun effectFor(scale: Float): VibrationEffect? {
        if (scale == cachedScale) return cachedEffect
        val effect = createEffect(kind, scale)
        cachedEffect = effect
        cachedScale = scale
        return effect
    }

    companion object {
        private const val KIND_NONE = 0
        private const val KIND_PRIMITIVE = 1
        private const val KIND_ONESHOT = 2
        private const val ONESHOT_MS = 12L

        /** One thread for the process. Keyboard views come and go; the thread does not. */
        private val handler: Handler by lazy {
            val thread = HandlerThread("fs-haptics", Process.THREAD_PRIORITY_URGENT_DISPLAY)
            thread.start()
            Handler(thread.looper)
        }

        private fun findVibrator(context: Context): Vibrator? {
            val vibrator = if (Build.VERSION.SDK_INT >= 31) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                context.getSystemService(Vibrator::class.java)
            }
            return vibrator?.takeIf { it.hasVibrator() }
        }

        private fun detectKind(vibrator: Vibrator?): Int {
            vibrator ?: return KIND_NONE
            if (Build.VERSION.SDK_INT >= 30) {
                val click = VibrationEffect.Composition.PRIMITIVE_CLICK
                if (vibrator.arePrimitivesSupported(click).firstOrNull() == true) return KIND_PRIMITIVE
            }
            if (vibrator.hasAmplitudeControl()) return KIND_ONESHOT
            return KIND_NONE
        }

        private fun createEffect(kind: Int, scale: Float): VibrationEffect? {
            if (kind == KIND_PRIMITIVE && Build.VERSION.SDK_INT >= 30) {
                return VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, scale.coerceIn(0f, 1f))
                    .compose()
            }
            if (kind == KIND_ONESHOT) {
                val amplitude = (scale * 255f).toInt().coerceIn(1, 255)
                return VibrationEffect.createOneShot(ONESHOT_MS, amplitude)
            }
            return null
        }

        private fun vibrate(vibrator: Vibrator, effect: VibrationEffect) {
            if (Build.VERSION.SDK_INT >= 33) {
                vibrateTouch(vibrator, effect)
            } else {
                vibrateLegacy(vibrator, effect)
            }
        }

        @SuppressLint("MissingPermission")
        private fun vibrateTouch(vibrator: Vibrator, effect: VibrationEffect) {
            vibrator.vibrate(
                effect,
                VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_TOUCH).build(),
            )
        }

        @SuppressLint("MissingPermission")
        @Suppress("DEPRECATION")
        private fun vibrateLegacy(vibrator: Vibrator, effect: VibrationEffect) {
            vibrator.vibrate(
                effect,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .build(),
            )
        }
    }
}
