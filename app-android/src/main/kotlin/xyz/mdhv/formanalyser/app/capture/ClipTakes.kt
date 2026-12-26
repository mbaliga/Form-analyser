package xyz.mdhv.formanalyser.app.capture

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Holds the video of a take until the athlete keeps or drops it. The camera writes the end of a file
 * a moment after filming stops, so the file can arrive before or after that choice.
 */
class ClipTakes(private val delete: (ClipFile) -> Unit = { it.file.delete() }) {
    private class Take(val id: String) {
        val clip = CompletableDeferred<ClipFile?>()
    }

    private var open: Take? = null
    private var kept: Take? = null

    fun begin(id: String) {
        drop()
        open = Take(id)
    }

    /** The camera's answer for a take: its file, or null when there is none. True or false says whether that take has a video. */
    fun arrived(id: String, clip: ClipFile?): Boolean? {
        val take = listOfNotNull(open, kept).firstOrNull { it.id == id }
        if (take == null) {
            clip?.let(delete)
            return null
        }
        return if (take.clip.complete(clip)) clip != null else null
    }

    /** The take's id and file once it has arrived, or null when there is none. Dropping no longer touches it. */
    suspend fun keep(waitMs: Long): Pair<String, ClipFile>? {
        val take = open ?: return null
        open = null
        kept = take
        val clip = withTimeoutOrNull(waitMs) { take.clip.await() }
        kept = null
        return clip?.let { take.id to it }
    }

    /** Deletes the video that nobody kept, now or when it arrives. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun drop() {
        val take = open ?: return
        open = null
        if (take.clip.isCompleted) take.clip.getCompleted()?.let(delete)
    }
}
