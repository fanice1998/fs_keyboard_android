package com.fskeyboard.ime.settings

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.util.Log
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import java.io.IOException

/**
 * A picture that turns into a short film without sound, once, and then stands still again. It shows what a theme does
 * that is not unlocked. A phone that cannot play the film keeps the picture.
 */
internal class FilmView(context: Context, val still: ShapedImage) : FrameLayout(context), TextureView.SurfaceTextureListener {
    private val screen = TextureView(context).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        surfaceTextureListener = this@FilmView
        alpha = 0f
    }
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var wanted: String? = null

    init {
        addView(still, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(screen, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        outlineProvider = still.outlineProvider
        clipToOutline = true
    }

    /** Plays the asset [film] once. [asked] is true when someone tapped for it: by itself it only moves on a phone with animations on. */
    fun play(film: String, asked: Boolean) {
        if (!asked && !ValueAnimator.areAnimatorsEnabled()) return
        wanted = film
        begin()
    }

    private fun begin() {
        val film = wanted ?: return
        val on = surface ?: return
        stop()
        wanted = null
        try {
            val made = MediaPlayer()
            player = made
            context.assets.openFd(film).use { made.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            made.setSurface(on)
            made.setVolume(0f, 0f)
            made.setOnPreparedListener { it.start() }
            // The first frame is there, so the picture under it can go without a flash.
            made.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) screen.alpha = 1f
                false
            }
            made.setOnCompletionListener { rest() }
            made.setOnErrorListener { _, _, _ ->
                rest()
                true
            }
            made.prepareAsync()
        } catch (e: IOException) {
            Log.w("Shop", "no film", e)
            rest()
        } catch (e: IllegalStateException) {
            Log.w("Shop", "no film", e)
            rest()
        }
    }

    private fun rest() {
        screen.animate().alpha(0f).setDuration(REST_MS)
        stop()
    }

    private fun stop() {
        player?.release()
        player = null
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        surface = Surface(texture)
        begin()
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        stop()
        surface?.release()
        surface = null
        screen.alpha = 0f
        return true
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val REST_MS = 200L
    }
}
