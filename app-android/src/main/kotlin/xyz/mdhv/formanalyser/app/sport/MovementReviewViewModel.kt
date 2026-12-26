package xyz.mdhv.formanalyser.app.sport

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import xyz.mdhv.crocodyl.movement.MovementKind
import xyz.mdhv.crocodyl.movement.MovementReading
import xyz.mdhv.crocodyl.session.MovementReview
import xyz.mdhv.formanalyser.app.capture.ClipFile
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

    private class Take(val id: String) { val clip = CompletableDeferred<ClipFile?>() }
    private var take: Take? = null

    private val videoHolder = MutableStateFlow<Boolean?>(null)
    /** Whether the video of the last take was saved. Null while that is not known. */
    val videoSaved: StateFlow<Boolean?> = videoHolder

    private val keepingHolder = MutableStateFlow(false)
    val keeping: StateFlow<Boolean> = keepingHolder

    /** The camera's answer for a take: its file, or null when there is none. */
    fun clipDone(takeId: String, clip: ClipFile?) {
        val mine = take?.takeIf { it.id == takeId }
        if (mine == null) {
            clip?.file?.delete()
            return
        }
        if (mine.clip.complete(clip)) videoHolder.value = clip != null
    }

    /** Lists the video with [sessionId] and hands back [review], which then knows its video. */
    fun keep(sessionId: String, review: MovementReview, onKept: (MovementReview) -> Unit) {
        if (keepingHolder.value) return
        keepingHolder.value = true
        viewModelScope.launch {
            // Taken out first, so that leaving the screen now can't delete the video.
            val mine = take
            take = null
            val clip = mine?.let { withTimeoutOrNull(CLIP_WAIT_MS) { it.clip.await() } }
            if (mine != null && clip != null) withContext(Dispatchers.IO) {
                Repository(getApplication()).saveCaptureMedia(
                    CaptureMediaEntity(
                        mine.id, sessionId, clip.file.absolutePath, clip.startedAtMs, clip.startedAtMs,
                        clip.durationMs, clip.file.length(), System.currentTimeMillis(),
                    )
                )
            }
            keepingHolder.value = false
            onKept(review.copy(clipId = mine?.id.takeIf { clip != null }))
        }
    }

    private fun dropTake() {
        val old = take ?: return
        take = null
        // Once it has arrived, or by clipDone if it comes later.
        if (old.clip.isCompleted) viewModelScope.launch { old.clip.await()?.file?.delete() }
    }

    fun start(kind: MovementKind, keepVideo: Boolean) {
        if (running?.isActive == true) return
        dropTake()
        videoHolder.value = null
        running = viewModelScope.launch {
            for (s in LEAD_IN_S downTo 1) {
                stateHolder.value = FilmState.GetReady(s)
                delay(1_000)
            }
            recorder.start()
            val id = UUID.randomUUID().toString()
            if (keepVideo) take = Take(id)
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

    private suspend fun read(kind: MovementKind) {
        stateHolder.value = FilmState.Reading
        val frames = recorder.stop()?.frames.orEmpty()
        stateHolder.value = FilmState.Done(withContext(Dispatchers.Default) { kind.read(frames) })
    }

    fun reset() {
        dropTake()
        running?.cancel()
        recorder.stop()
        stateHolder.value = FilmState.Idle
    }

    override fun onCleared() {
        recorder.close()
    }

    companion object {
        const val LEAD_IN_S = 10
        const val MAX_S = 300
        private const val CLIP_WAIT_MS = 10_000L
    }
}
