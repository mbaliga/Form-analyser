package xyz.mdhv.crocodyl.session

import kotlinx.serialization.Serializable

/**
 * A stopwatch that is only data: the time already counted, plus when it was last started. It keeps
 * counting while the app is closed, and the caller supplies the clock.
 */
@Serializable
data class Stopwatch(val countedMs: Long = 0, val runningSinceMs: Long? = null) {
    val isRunning: Boolean get() = runningSinceMs != null

    /** A clock set backwards must not take away time already counted. */
    fun elapsedMs(nowMs: Long): Long = countedMs + (runningSinceMs?.let { (nowMs - it).coerceAtLeast(0) } ?: 0)

    fun start(nowMs: Long): Stopwatch = if (isRunning) this else copy(runningSinceMs = nowMs)

    fun stop(nowMs: Long): Stopwatch = if (isRunning) Stopwatch(elapsedMs(nowMs)) else this
}
