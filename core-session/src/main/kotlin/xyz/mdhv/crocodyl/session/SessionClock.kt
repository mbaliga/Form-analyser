package xyz.mdhv.crocodyl.session

import kotlinx.serialization.Serializable

/** A finished part of a session. Pauses are not counted in [durationS]. */
@Serializable
data class SessionSegment(val kind: String, val durationS: Int) {
    val segmentKind: SegmentKind? get() = SegmentKind.fromId(kind)
}

/** The running session: which part is under way, and the parts already done, in order. */
@Serializable
data class SessionClock(
    val startedAtMs: Long,
    val current: SegmentKind,
    val watch: Stopwatch,
    val done: List<SessionSegment> = emptyList(),
) {
    val isPaused: Boolean get() = !watch.isRunning

    fun segmentMs(nowMs: Long): Long = watch.elapsedMs(nowMs)

    fun totalMs(nowMs: Long): Long = done.sumOf { it.durationS * 1000L } + segmentMs(nowMs)

    /** Moves on to [kind]. Going back to an earlier part starts it again as a new segment. */
    fun switchTo(kind: SegmentKind, nowMs: Long): SessionClock =
        if (kind == current) this
        else copy(current = kind, watch = Stopwatch().start(nowMs), done = close(nowMs))

    fun pause(nowMs: Long): SessionClock = copy(watch = watch.stop(nowMs))

    fun resume(nowMs: Long): SessionClock = copy(watch = watch.start(nowMs))

    /** Every segment including the one under way. */
    fun finish(nowMs: Long): List<SessionSegment> = close(nowMs)

    private fun close(nowMs: Long): List<SessionSegment> {
        val seconds = (watch.elapsedMs(nowMs) / 1000).toInt()
        // A part passed over on the way to another one was not trained.
        if (seconds < MIN_SEGMENT_S) return done
        val last = done.lastOrNull()
        return if (last?.kind == current.id) done.dropLast(1) + last.copy(durationS = last.durationS + seconds)
        else done + SessionSegment(current.id, seconds)
    }

    companion object {
        const val MIN_SEGMENT_S = 5

        fun begin(kind: SegmentKind, nowMs: Long): SessionClock =
            SessionClock(startedAtMs = nowMs, current = kind, watch = Stopwatch().start(nowMs))
    }
}
