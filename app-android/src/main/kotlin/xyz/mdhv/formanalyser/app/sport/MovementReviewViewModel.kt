package xyz.mdhv.formanalyser.app.sport

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.mdhv.crocodyl.movement.MovementKind
import xyz.mdhv.crocodyl.movement.MovementReading
import xyz.mdhv.crocodyl.session.MovementReview
import xyz.mdhv.formanalyser.app.capture.ClipFile
import xyz.mdhv.formanalyser.app.capture.ClipTakes
import xyz.mdhv.formanalyser.app.capture.PoseRecorder
import xyz.mdhv.formanalyser.app.data.CaptureMediaEntity
import xyz.mdhv.formanalyser.app.data.Repository

sealed interface FilmState {
    data object Idle : FilmState
    /** Time to walk into the picture. */
    data class GetReady(val secondsLeft: Int) : FilmState
    data class Filming(val startedAtMs: Long, val takeId: String) : FilmState
    data object Reading : FilmState
    data class Done(val reading: MovementReading) : FilmState
}

/**
 * Films one stretch and measures it. The landmarks are dropped as soon as they are read. The video
 * is only there when the athlete keeps raw video, and goes with the numbers when they are discarded.
 */
class MovementReviewViewModel(app: Application) : AndroidViewModel(app) {
    val recorder: PoseRecorder by lazy { PoseRecorder(app) }

    private val stateHolder = MutableStateFlow<FilmState>(FilmState.Idle)
    val state: StateFlow<FilmState> = stateHolder
    private var running: Job? = null

    private val takes = ClipTakes()

    private val videoHolder = MutableStateFlow<Boolean?>(null)
    /** Whether the video of the last take was saved. Null while that is not known. */
    val videoSaved: StateFlow<Boolean?> = videoHolder

    private val keepingHolder = MutableStateFlow(false)
    val keeping: StateFlow<Boolean> = keepingHolder

    private val interruptedHolder = MutableStateFlow(false)
    /** True when the last take ended because the app left the screen. */
    val interrupted: StateFlow<Boolean> = interruptedHolder

    fun clipDone(takeId: String, clip: ClipFile?) {
        takes.arrived(takeId, clip)?.let { videoHolder.value = it }
    }

    /** Lists the video with [sessionId] and hands back [review], which then knows its video if there is one. */
    fun keep(sessionId: String, review: MovementReview, onKept: (MovementReview) -> Unit) {
        if (keepingHolder.value) return
        keepingHolder.value = true
        viewModelScope.launch {
            val clip = takes.keep(CLIP_WAIT_MS)
            if (clip != null) withContext(Dispatchers.IO) {
                val (id, film) = clip
                Repository(getApplication()).saveCaptureMedia(
                    CaptureMediaEntity(
                        id, sessionId, film.file.absolutePath, film.startedAtMs, film.startedAtMs,
                        film.durationMs, film.file.length(), System.currentTimeMillis(),
                    )
                )
            }
            keepingHolder.value = false
            onKept(review.copy(clipId = clip?.first))
        }
    }

    fun start(kind: MovementKind, keepVideo: Boolean) {
        if (running?.isActive == true) return
        takes.drop()
        videoHolder.value = null
        interruptedHolder.value = false
        running = viewModelScope.launch {
            for (s in LEAD_IN_S downTo 1) {
                stateHolder.value = FilmState.GetReady(s)
                delay(1_000)
            }
            recorder.start()
            val id = UUID.randomUUID().toString()
            if (keepVideo) takes.begin(id)
            stateHolder.value = FilmState.Filming(System.currentTimeMillis(), id)
            delay(MAX_S * 1_000L)
            read(kind)
        }
    }

    fun stop(kind: MovementKind) {
        val filming = stateHolder.value is FilmState.Filming
        running?.cancel()
        if (filming) running = viewModelScope.launch { read(kind) } else stateHolder.value = FilmState.Idle
    }

    /** The camera is gone while the app is off the screen, so what was filmed until then is measured. */
    fun leftScreen(kind: MovementKind) {
        interruptedHolder.value = stateHolder.value is FilmState.Filming
        if (stateHolder.value is FilmState.Filming || stateHolder.value is FilmState.GetReady) stop(kind)
    }

    private suspend fun read(kind: MovementKind) {
        val filmed = (stateHolder.value as? FilmState.Filming)?.let { ((System.currentTimeMillis() - it.startedAtMs) / 1_000).toInt() } ?: 0
        stateHolder.value = FilmState.Reading
        val frames = recorder.stop()?.frames.orEmpty()
        stateHolder.value = FilmState.Done(withContext(Dispatchers.Default) { kind.read(frames, filmed) })
    }

    fun reset() {
        takes.drop()
        running?.cancel()
        recorder.stop()
        stateHolder.value = FilmState.Idle
    }

    override fun onCleared() {
        takes.drop()
        recorder.close()
    }

    companion object {
        const val LEAD_IN_S = 10
        const val MAX_S = 300
        private const val CLIP_WAIT_MS = 10_000L
    }
}
