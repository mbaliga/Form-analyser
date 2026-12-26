package xyz.mdhv.formanalyser.app.ui

import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * One silent video that can be stopped on an exact picture. VideoView only finds the nearest key
 * picture, up to a second away, which is too far off to line two clips up.
 */
class ClipPlayer(private val path: String, startMs: Int = 0) : TextureView.SurfaceTextureListener {
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var ended = false

    var ready by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var lengthMs by mutableIntStateOf(0)
        private set
    /** Width over height. */
    var shape by mutableFloatStateOf(9f / 16f)
        private set
    var positionMs by mutableIntStateOf(startMs)
        private set
    val isPlaying: Boolean get() = runCatching { player?.isPlaying == true }.getOrDefault(false)

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        val made = Surface(texture)
        surface = made
        player = MediaPlayer().apply {
            setSurface(made)
            setOnVideoSizeChangedListener { _, w, h -> if (w > 0 && h > 0) shape = w.toFloat() / h }
            setOnPreparedListener {
                lengthMs = it.duration
                ready = true
                seek(positionMs)
            }
            setOnCompletionListener { ended = true }
            setOnErrorListener { _, _, _ ->
                ready = false
                failed = true
                true
            }
            runCatching {
                setDataSource(path)
                prepareAsync()
            }.onFailure { failed = true }
        }
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        release()
        return true
    }

    fun seek(ms: Int) {
        positionMs = ms.coerceIn(0, lengthMs)
        ended = false
        if (ready) runCatching { player?.seekTo(positionMs.toLong(), MediaPlayer.SEEK_CLOSEST) }
    }

    fun play(speed: Float) {
        // Setting a speed starts the player too.
        if (ready && positionMs < lengthMs) runCatching { player?.run { playbackParams = playbackParams.setSpeed(speed) } }
    }

    fun pause() {
        if (isPlaying) runCatching { player?.pause() }
        follow()
    }

    /** Reads where the video is now. */
    fun follow() {
        if (ended) positionMs = lengthMs
        else if (ready) runCatching { player?.currentPosition }.getOrNull()?.let { positionMs = it.coerceIn(0, lengthMs) }
    }

    fun release() {
        ready = false
        runCatching { player?.release() }
        player = null
        surface?.release()
        surface = null
    }
}
