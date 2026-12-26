package xyz.mdhv.crocodyl.movement

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt
import xyz.mdhv.formanalyser.archery.pose.Geometry
import xyz.mdhv.formanalyser.archery.pose.Landmark
import xyz.mdhv.formanalyser.archery.pose.PoseFrame
import xyz.mdhv.formanalyser.archery.pose.PoseLandmarks

/** What one filmed stretch showed. [metrics] is empty when too little of the body was visible. */
data class MovementReading(val seconds: Int, val coverage: Double, val metrics: Map<String, Double>) {
    val usable: Boolean get() = metrics.isNotEmpty()
}

/**
 * The movement reviews. One ordinary camera sees large, slow body positions well enough to count and
 * measure in proportion to the body. It does not see blades, contact, force, or fast hands, so
 * nothing here reports them, and nothing rates how good the movement was.
 *
 * Lengths are in leg or torso lengths of the person filmed, never centimetres.
 */
enum class MovementKind(val id: String, private val needed: List<Int>) {
    /** Fencing footwork, filmed from the side with the whole body in view. */
    FOOTWORK("footwork", BODY.hips + BODY.knees + BODY.ankles),

    /** Shadowboxing with the whole body in view. */
    SHADOWBOXING("shadowboxing", listOf(PoseLandmarks.NOSE) + BODY.shoulders + BODY.wrists + BODY.hips),

    /** One climb, filmed from behind with a camera that does not move. */
    CLIMB("climb", BODY.shoulders + BODY.hips),
    ;

    /** Whether everything this review needs can be seen in [frame]. */
    fun sees(frame: PoseFrame): Boolean = needed.all { frame[it].visibility >= MIN_VISIBILITY }

    /** [filmedSeconds] is how long the camera ran, which a film without a body in it still has. */
    fun read(frames: List<PoseFrame>, filmedSeconds: Int = 0): MovementReading {
        if (frames.size < 2) return MovementReading(filmedSeconds, 0.0, emptyMap())
        val seconds = seconds(frames.first(), frames.last())
        val seen = frames.filter(::sees)
        // Time counts, not frames: the analyser drops frames when it finds nobody.
        val coverage = seenSeconds(frames, seen) / seconds
        val metrics =
            if (coverage < MIN_COVERAGE || seconds < MIN_SECONDS) emptyMap()
            else when (this) {
                FOOTWORK -> Footwork.metrics(seen)
                SHADOWBOXING -> Shadowboxing.metrics(seen)
                CLIMB -> Climb.metrics(seen)
            }
        if (metrics.isEmpty()) return MovementReading(
            maxOf(seconds.toInt(), filmedSeconds),
            (seenSeconds(frames, seen) / maxOf(seconds, filmedSeconds.toDouble())).coerceIn(0.0, 1.0),
            metrics,
        )
        return MovementReading(seconds.toInt(), coverage.coerceIn(0.0, 1.0), metrics)
    }

    companion object {
        const val MIN_VISIBILITY = 0.5
        const val MIN_COVERAGE = 0.6
        const val MIN_SECONDS = 5.0
        /** A longer hole than this is time nobody was tracked. */
        const val MAX_GAP_S = 0.5

        fun fromId(id: String?): MovementKind? = entries.firstOrNull { it.id == id }

        private fun seenSeconds(all: List<PoseFrame>, seen: List<PoseFrame>): Double {
            val usual = median(all.zipWithNext { a, b -> seconds(a, b) }) ?: return 0.0
            return seen.zipWithNext { a, b -> seconds(a, b).let { if (it <= MAX_GAP_S) it else 0.0 } }.sum() + usual
        }
    }
}

private object BODY {
    val shoulders = listOf(PoseLandmarks.LEFT_SHOULDER, PoseLandmarks.RIGHT_SHOULDER)
    val wrists = listOf(PoseLandmarks.LEFT_WRIST, PoseLandmarks.RIGHT_WRIST)
    val hips = listOf(PoseLandmarks.LEFT_HIP, PoseLandmarks.RIGHT_HIP)
    val knees = listOf(PoseLandmarks.LEFT_KNEE, PoseLandmarks.RIGHT_KNEE)
    val ankles = listOf(PoseLandmarks.LEFT_ANKLE, PoseLandmarks.RIGHT_ANKLE)
}

internal fun seconds(a: PoseFrame, b: PoseFrame): Double = (b.tNanos - a.tNanos) / 1e9

internal fun median(values: List<Double>): Double? =
    values.sorted().let { if (it.isEmpty()) null else (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }

private fun mid(f: PoseFrame, a: Int, b: Int): Landmark = Geometry.midpoint(f[a], f[b])

/** Replaces each value by the median of its neighbours, which removes single-frame jumps. */
internal fun steady(values: List<Double>, reach: Int = 2): List<Double> =
    values.indices.map { i -> median(values.subList(maxOf(0, i - reach), minOf(values.size, i + reach + 1)))!! }

/** A stretch of frames in which something stayed true. */
private class Episode(val start: Int, var peak: Int, var end: Int)

/**
 * Episodes in which [values] rises above [high] and lasts until it falls below [low]. The gap between
 * the two stops one movement from being counted several times. An episode cut off by the end of the
 * film, or by a hole in tracking, has no end and is dropped.
 */
private fun episodes(frames: List<PoseFrame>, values: List<Double>, high: Double, low: Double): List<Episode> {
    val found = mutableListOf<Episode>()
    var open: Episode? = null
    for (i in values.indices) {
        if (i > 0 && seconds(frames[i - 1], frames[i]) > MovementKind.MAX_GAP_S) open = null
        val e = open
        if (e == null) {
            if (values[i] > high && i > 0 && values[i - 1] <= high) open = Episode(i, i, i)
        } else {
            if (values[i] > values[e.peak]) e.peak = i
            if (values[i] < low) {
                e.end = i
                found += e
                open = null
            }
        }
    }
    return found
}

object Footwork {
    /** A lunge opens the feet at least this much wider than the guard, and past this many legs. */
    private const val LUNGE_OVER_GUARD = 1.5
    private const val LUNGE_MIN_WIDTH = 1.0
    private const val BACK_IN_GUARD = 1.2

    fun metrics(frames: List<PoseFrame>): Map<String, Double> {
        val leg = median(
            frames.map { f ->
                maxOf(
                    Geometry.dist(f[PoseLandmarks.LEFT_HIP], f[PoseLandmarks.LEFT_KNEE]) +
                        Geometry.dist(f[PoseLandmarks.LEFT_KNEE], f[PoseLandmarks.LEFT_ANKLE]),
                    Geometry.dist(f[PoseLandmarks.RIGHT_HIP], f[PoseLandmarks.RIGHT_KNEE]) +
                        Geometry.dist(f[PoseLandmarks.RIGHT_KNEE], f[PoseLandmarks.RIGHT_ANKLE]),
                )
            }
        )?.takeIf { it > 0 } ?: return emptyMap()
        val width = steady(frames.map { abs(it[PoseLandmarks.LEFT_ANKLE].x - it[PoseLandmarks.RIGHT_ANKLE].x) / leg })
        // The lower half of the film is mostly guard and steps, so lunges do not widen it.
        val guard = median(width.sorted().take((width.size + 1) / 2)) ?: return emptyMap()
        val high = maxOf(guard * LUNGE_OVER_GUARD, LUNGE_MIN_WIDTH)
        val lunges = episodes(frames, width, high, maxOf(guard * BACK_IN_GUARD, high * .75))

        return buildMap {
            put("guard_width", guard)
            put("lunges", lunges.size.toDouble())
            if (lunges.isNotEmpty()) {
                val reach = lunges.map { width[it.peak] }
                put("lunge_width", reach.average())
                spreadPct(reach)?.let { put("lunge_spread_pct", it) }
                put("recovery_s", lunges.map { seconds(frames[it.peak], frames[it.end]) }.average())
            }
            val facing = facing(frames) ?: return@buildMap
            fun frontKnee(f: PoseFrame): Double {
                val leftFront = (f[PoseLandmarks.LEFT_ANKLE].x - f[PoseLandmarks.RIGHT_ANKLE].x) * facing > 0
                return if (leftFront) knee(f, PoseLandmarks.LEFT_HIP, PoseLandmarks.LEFT_KNEE, PoseLandmarks.LEFT_ANKLE)
                else knee(f, PoseLandmarks.RIGHT_HIP, PoseLandmarks.RIGHT_KNEE, PoseLandmarks.RIGHT_ANKLE)
            }
            val inGuard = frames.indices.filter { width[it] <= guard * BACK_IN_GUARD && width[it] >= guard * .7 }
            median(inGuard.map { frontKnee(frames[it]) })?.let { put("guard_front_knee_deg", it) }
            if (lunges.isNotEmpty()) put("lunge_front_knee_deg", lunges.map { frontKnee(frames[it.peak]) }.average())
        }
    }

    private fun knee(f: PoseFrame, hip: Int, knee: Int, ankle: Int) = Geometry.angleDeg(f[hip], f[knee], f[ankle])

    /** +1 when facing right in the picture, -1 for left, null when the head does not say. */
    private fun facing(frames: List<PoseFrame>): Int? {
        val offsets = frames.mapNotNull { f ->
            val ears = listOf(PoseLandmarks.LEFT_EAR, PoseLandmarks.RIGHT_EAR).map { f[it] }
                .filter { it.visibility >= MovementKind.MIN_VISIBILITY }
            if (ears.isEmpty() || f[PoseLandmarks.NOSE].visibility < MovementKind.MIN_VISIBILITY) null
            else f[PoseLandmarks.NOSE].x - ears.map { it.x }.average()
        }
        val torso = median(frames.map { torso(it) }) ?: return null
        val offset = median(offsets) ?: return null
        return if (abs(offset) < torso * .05) null else if (offset > 0) 1 else -1
    }
}

/** How far repeats stray from their own average, in percent of it. Null for too few to say. */
internal fun spreadPct(values: List<Double>): Double? {
    if (values.size < 3) return null
    val mean = values.average()
    return if (mean <= 0) null else 100 * sqrt(values.sumOf { (it - mean) * (it - mean) } / (values.size - 1)) / mean
}

internal fun torso(f: PoseFrame): Double =
    Geometry.dist(
        mid(f, PoseLandmarks.LEFT_SHOULDER, PoseLandmarks.RIGHT_SHOULDER),
        mid(f, PoseLandmarks.LEFT_HIP, PoseLandmarks.RIGHT_HIP),
    )

object Shadowboxing {
    /** Allowance for a wrist sitting at the shoulder line, in torso lengths. */
    private const val SLACK = .05

    fun metrics(frames: List<PoseFrame>): Map<String, Double> {
        val torso = median(frames.map { torso(it) })?.takeIf { it > 0 } ?: return emptyMap()
        fun shareUp(wrist: Int, shoulder: Int): Double =
            100.0 * frames.count { it[wrist].y <= it[shoulder].y + SLACK * torso } / frames.size
        // Punches are over in a few frames, so the middle value is where the hand rests between them.
        fun restsAt(wrist: Int, shoulder: Int): Double =
            median(frames.map { (it[shoulder].y - it[wrist].y) / torso })!!
        return buildMap {
            put("left_hand_up_pct", shareUp(PoseLandmarks.LEFT_WRIST, PoseLandmarks.LEFT_SHOULDER))
            put("right_hand_up_pct", shareUp(PoseLandmarks.RIGHT_WRIST, PoseLandmarks.RIGHT_SHOULDER))
            put("left_hand_rest", restsAt(PoseLandmarks.LEFT_WRIST, PoseLandmarks.LEFT_SHOULDER))
            put("right_hand_rest", restsAt(PoseLandmarks.RIGHT_WRIST, PoseLandmarks.RIGHT_SHOULDER))
            val left = lifts(frames, PoseLandmarks.LEFT_ANKLE, torso)
            val right = lifts(frames, PoseLandmarks.RIGHT_ANKLE, torso)
            if (left != null && right != null) {
                put("left_leg_lifts", left.size.toDouble())
                put("right_leg_lifts", right.size.toDouble())
                (left + right).maxOrNull()?.let { put("highest_lift", it) }
            }
        }
    }

    /**
     * Times the foot rose above the hips, each as the height it reached: 0 at the hips, 1 at the
     * shoulders. Null when that foot was mostly out of the picture.
     */
    private fun lifts(all: List<PoseFrame>, ankle: Int, torso: Double): List<Double>? {
        val frames = all.filter { it[ankle].visibility >= MovementKind.MIN_VISIBILITY }
        if (frames.size < all.size * MovementKind.MIN_COVERAGE) return null
        // Kicks last a few frames, so a light filter only.
        val height = steady(
            frames.map { (mid(it, PoseLandmarks.LEFT_HIP, PoseLandmarks.RIGHT_HIP).y - it[ankle].y) / torso }, reach = 1,
        )
        return episodes(frames, height, 0.0, -.4).map { height[it.peak] }
    }
}

object Climb {
    private const val WINDOW_S = 0.5
    /** Slower than this, in torso lengths a second, the hips count as still. */
    private const val STILL = .15

    /** How far the hips may move near the ground or the top, in torso lengths, and still be there. */
    private const val NEAR = .25

    /**
     * The climb itself: from the last moment near the ground to the last one near the highest point.
     * Someone filming alone also films the walk from the phone, the way down and the walk back. A
     * traverse gains no height, so there is nothing to tell its ends by and all of it is kept.
     */
    private fun climbOnly(frames: List<PoseFrame>, torso: Double): List<PoseFrame> {
        // Image heights grow downwards.
        val y = steady(frames.map { mid(it, PoseLandmarks.LEFT_HIP, PoseLandmarks.RIGHT_HIP).y / torso })
        val top = y.indices.minByOrNull { y[it] } ?: return frames
        val ground = (0..top).maxOf { y[it] }
        if (ground - y[top] < 1.0) return frames
        val start = (0..top).last { y[it] >= ground - NEAR }
        var end = top
        while (end + 1 < y.size && y[end + 1] <= y[top] + NEAR) end++
        return frames.subList(start, end + 1)
    }

    fun metrics(filmed: List<PoseFrame>): Map<String, Double> {
        val torso = median(filmed.map { torso(it) })?.takeIf { it > 0 } ?: return emptyMap()
        val frames = climbOnly(filmed, torso)
        val x = steady(frames.map { mid(it, PoseLandmarks.LEFT_HIP, PoseLandmarks.RIGHT_HIP).x / torso })
        val y = steady(frames.map { mid(it, PoseLandmarks.LEFT_HIP, PoseLandmarks.RIGHT_HIP).y / torso })

        // Distance is taken between points half a second apart: summing every frame would mostly
        // measure the jitter of the landmarks.
        val stops = mutableListOf(0)
        for (i in frames.indices) if (seconds(frames[stops.last()], frames[i]) >= WINDOW_S) stops += i
        var path = 0.0
        var still = 0.0
        var run = 0.0
        var longest = 0.0
        var watched = 0.0
        stops.zipWithNext { a, b ->
            val dt = seconds(frames[a], frames[b])
            if (dt > WINDOW_S * 3) {
                run = 0.0
                return@zipWithNext
            }
            val moved = hypot(x[b] - x[a], y[b] - y[a])
            watched += dt
            if (moved / dt < STILL) {
                still += dt
                run += dt
                longest = maxOf(longest, run)
            } else {
                path += moved
                run = 0.0
            }
        }
        if (watched <= 0) return emptyMap()
        val direct = hypot(x.last() - x.first(), y.last() - y.first())
        return buildMap {
            put("still_pct", 100.0 * still / watched)
            put("longest_still_s", longest)
            // Only a climb that went somewhere has a line to compare with.
            if (direct >= 1.0 && path > 0) put("path_ratio", maxOf(1.0, path / direct))
        }
    }
}
