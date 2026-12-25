package xyz.mdhv.formanalyser.archery

import kotlin.math.abs
import kotlin.math.hypot
import xyz.mdhv.crocodyl.engine.sport.RepSegmenter
import xyz.mdhv.formanalyser.archery.pose.ArmLandmarks
import xyz.mdhv.formanalyser.archery.pose.Handedness
import xyz.mdhv.formanalyser.archery.pose.PoseLandmarks
import xyz.mdhv.formanalyser.archery.pose.PoseSequence
import xyz.mdhv.formanalyser.archery.pose.PoseShot

/**
 * What counts as a hold and as a release. Lengths are in torsos (shoulders to hips, about half a
 * metre), so they mean the same however far away the camera stands. Times are in seconds by the
 * frames' own clock, so they mean the same on a slow phone.
 *
 * These come from how a shot is shot and from simulated camera noise. They have not been checked
 * against footage of real archers yet.
 */
data class PoseSegmenterConfig(
    /** The hand is still while it moves less than this over [stillSeconds]. */
    val stillMove: Double = 0.10,
    val stillSeconds: Double = 0.4,
    /** A hold only counts with the hand this close to the nose... */
    val anchorRadius: Double = 0.75,
    /** ...for at least this long... */
    val minHoldSeconds: Double = 0.5,
    /** ...after it came from at least this much nearer the bow, within [maxDrawSeconds]. */
    val drawLength: Double = 0.5,
    val maxDrawSeconds: Double = 4.0,
    /** The string leaves the hand, which jumps back by at least this. */
    val releaseMove: Double = 0.10,
    /** Going this far towards the bow instead is letting the string down. */
    val letDownMove: Double = 0.15,
    /** Dropping this far away in any other direction means the string is gone too. */
    val dropMove: Double = 0.30,
    /** How long after the hold the hand may take to show which of these it was. */
    val decideSeconds: Double = 1.5,
    val followThroughSeconds: Double = 0.4,
    val handedness: Handedness = Handedness.RIGHT,
)

/**
 * Finds shots by where the draw hand goes: it comes back from the bow, stays still near the face,
 * and then jumps back or drops away. A hand that goes back towards the bow is a let-down.
 *
 * It reads distance moved rather than speed, because the speed between two frames is mostly camera
 * noise and depends on how many frames the phone manages.
 */
class PoseShotSegmenter(
    private val config: PoseSegmenterConfig = PoseSegmenterConfig(),
) : RepSegmenter<PoseSequence, PoseShot> {

    private class P(val x: Double, val y: Double) {
        operator fun minus(o: P) = P(x - o.x, y - o.y)
        val length get() = hypot(x, y)
        infix fun along(o: P) = x * o.x + y * o.y
    }

    override fun segment(input: PoseSequence): List<PoseShot> {
        val n = input.size
        if (n < 6) return emptyList()
        val c = config
        val arms = ArmLandmarks(c.handedness)
        val torso = torsoLength(input)
        val time = DoubleArray(n) { (input.frames[it].tNanos - input.frames[0].tNanos) / 1e9 }
        fun track(landmark: Int): List<P> {
            val raw = input.frames.map { P(it[landmark].x / torso, it[landmark].y / torso) }
            return raw.indices.map { i -> middle(raw, near(time, i, SMOOTH_S)) }
        }
        val hand = track(arms.drawWrist)
        val nose = track(PoseLandmarks.NOSE)
        val bow = track(arms.bowWrist)

        val still = BooleanArray(n) { i ->
            val around = near(time, i, c.stillSeconds / 2)
            (hand[around.last] - hand[around.first]).length <= c.stillMove && (hand[i] - nose[i]).length <= c.anchorRadius
        }

        val shots = ArrayList<PoseShot>()
        var free = 0 // the first frame that no earlier shot uses
        var i = 0
        while (i < n) {
            if (!still[i]) { i++; continue }
            var holdStart = i
            var last = i
            while (last + 1 < n && still[last + 1]) last++
            // Where the hand is at the end of the hold; it creeps a little while aiming.
            fun anchorAt(end: Int) = middle(hand, maxOf(holdStart, near(time, end, c.stillSeconds).first)..end)
            var anchor = anchorAt(last)
            while (holdStart > free && (hand[holdStart - 1] - anchor).length <= SETTLED) holdStart--

            val back = (anchor - bow[last]).let { d -> P(d.x / maxOf(d.length, 1e-6), d.y / maxOf(d.length, 1e-6)) }
            val drawFrom = near(time, holdStart, c.maxDrawSeconds).first.coerceAtLeast(free)
            val drawn = (drawFrom until holdStart).any { (hand[it] - anchor along back) <= -c.drawLength }

            var shot = -1
            var k = last + 1
            while (k < n && time[k] - time[last] <= c.decideSeconds) {
                val moved = hand[k] - anchor
                val away = moved along back
                if (still[k] && moved.length < c.dropMove) {
                    // Only settled again, a little further on: the same hold.
                    if (away < c.releaseMove || time[k] - time[last] > RELEASE_S) {
                        while (k + 1 < n && still[k + 1]) k++
                        last = k
                        anchor = anchorAt(last)
                        k++
                        continue
                    }
                }
                if (away <= -c.letDownMove) break
                if (away >= c.releaseMove && time[k] - time[last] <= RELEASE_S || moved.length >= c.dropMove && abs(away) < moved.length * .9 ||
                    away >= c.dropMove
                ) { shot = k; break }
                k++
            }

            // The hold ends where the hand last was in its place.
            val end = if (shot < 0) k else (shot downTo last + 1 - (last - holdStart)).firstOrNull { (hand[it] - anchor).length <= SETTLED }?.plus(1) ?: shot
            if (shot >= 0 && drawn && end > holdStart && time[end.coerceAtMost(n - 1)] - time[holdStart] >= c.minHoldSeconds) {
                var drawStart = holdStart
                while (drawStart > drawFrom && !still[drawStart - 1] && (hand[drawStart - 1] - anchor along back) >= -MAX_DRAW) drawStart--
                val releaseEnd = near(time, end.coerceAtMost(n - 1), c.followThroughSeconds).last + 1
                shots.add(PoseShot(input, c.handedness, drawStart, holdStart, end, maxOf(releaseEnd, end + 1).coerceAtMost(n)))
                free = shot
            }
            i = maxOf(k, last + 1)
        }
        return shots
    }

    /** The middle length over the recording, so a few bad frames don't change the scale. */
    private fun torsoLength(input: PoseSequence): Double {
        val lengths = input.frames.map {
            hypot(
                (it[PoseLandmarks.LEFT_SHOULDER].x + it[PoseLandmarks.RIGHT_SHOULDER].x - it[PoseLandmarks.LEFT_HIP].x - it[PoseLandmarks.RIGHT_HIP].x) / 2,
                (it[PoseLandmarks.LEFT_SHOULDER].y + it[PoseLandmarks.RIGHT_SHOULDER].y - it[PoseLandmarks.LEFT_HIP].y - it[PoseLandmarks.RIGHT_HIP].y) / 2,
            )
        }.sorted()
        return lengths[lengths.size / 2].takeIf { it > 0.02 } ?: 0.25
    }

    /** The frames within [seconds] of frame [i], itself included. */
    private fun near(time: DoubleArray, i: Int, seconds: Double): IntRange {
        var a = i
        var b = i
        while (a > 0 && time[i] - time[a - 1] <= seconds + 1e-6) a--
        while (b < time.size - 1 && time[b + 1] - time[i] <= seconds + 1e-6) b++
        return a..b
    }

    /** The middle position, which one badly read frame can't move. */
    private fun middle(p: List<P>, range: IntRange): P {
        val x = range.map { p[it].x }.sorted()
        val y = range.map { p[it].y }.sorted()
        return P((x[(x.size - 1) / 2] + x[x.size / 2]) / 2, (y[(y.size - 1) / 2] + y[y.size / 2]) / 2)
    }

    private companion object {
        /** Positions are the middle of the frames this close, which takes the camera's jitter out. */
        const val SMOOTH_S = 0.1
        /** Close enough to the anchor to still be there. */
        const val SETTLED = 0.06
        /** A release is quick; a hand that takes longer to move back is only settling. */
        const val RELEASE_S = 0.6
        const val MAX_DRAW = 1.6
    }
}
