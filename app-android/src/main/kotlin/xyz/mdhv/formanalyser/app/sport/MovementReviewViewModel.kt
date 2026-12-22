package xyz.mdhv.formanalyser.app.sport

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.mdhv.crocodyl.movement.MovementKind
import xyz.mdhv.crocodyl.movement.MovementReading
import xyz.mdhv.formanalyser.app.capture.PoseRecorder

sealed interface FilmState {
    data object Idle : FilmState
    /** Time to walk into the picture. */
    data class GetReady(val secondsLeft: Int) : FilmState
    data class Filming(val startedAtMs: Long) : FilmState
    data object Reading : FilmState
    data class Done(val reading: MovementReading) : FilmState
}

/** Films one stretch and keeps only its numbers. The landmarks are dropped as soon as they are read. */
class MovementReviewViewModel(app: Application) : AndroidViewModel(app) {
    val recorder: PoseRecorder by lazy { PoseRecorder(app) }

    private val stateHolder = MutableStateFlow<FilmState>(FilmState.Idle)
    val state: StateFlow<FilmState> = stateHolder
    private var running: Job? = null

    fun start(kind: MovementKind) {
        if (running?.isActive == true) return
        running = viewModelScope.launch {
            for (s in LEAD_IN_S downTo 1) {
                stateHolder.value = FilmState.GetReady(s)
                delay(1_000)
            }
            recorder.start()
            stateHolder.value = FilmState.Filming(System.currentTimeMillis())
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
    }
}
