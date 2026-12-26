package xyz.mdhv.crocodyl.movement

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import xyz.mdhv.formanalyser.archery.pose.Landmark
import xyz.mdhv.formanalyser.archery.pose.PoseFrame
import xyz.mdhv.formanalyser.archery.pose.PoseLandmarks as L

/** A stick figure moved by plain formulas, so each number below is known before it is measured. */
class MovementTest {
    private val fps = 20

    private fun film(seconds: Int, noise: Double = 0.0, seen: (Double) -> Double = { 1.0 }, pose: (Double) -> Map<Int, Pair<Double, Double>>): List<PoseFrame> {
        val random = Random(7)
        fun jitter() = if (noise == 0.0) 0.0 else random.nextDouble(-noise, noise)
        return (0 until seconds * fps).map { i ->
            val t = i.toDouble() / fps
            val points = pose(t)
            PoseFrame(
                (t * 1e9).toLong(),
                (0 until L.COUNT).map { k ->
                    points[k]?.let { (x, y) -> Landmark(x + jitter(), y + jitter(), 0.0, seen(t)) } ?: Landmark(0.0, 0.0, 0.0, 0.0)
                },
            )
        }
    }

    /** Hips above the middle of the feet; legs 0.4 long in all. [facing] is +1 for right. */
    private fun fencer(width: Double, facing: Int): Map<Int, Pair<Double, Double>> {
        val front = .5 + facing * width / 2
        val back = .5 - facing * width / 2
        val hipY = .55
        fun kneeOf(foot: Double) = (.5 + foot) / 2 + facing * .05 to .72
        return mapOf(
            L.LEFT_HIP to (.5 to hipY), L.RIGHT_HIP to (.5 to hipY),
            L.LEFT_SHOULDER to (.5 to .3), L.RIGHT_SHOULDER to (.5 to .3),
            L.NOSE to (.5 + facing * .04 to .2), L.LEFT_EAR to (.5 to .2), L.RIGHT_EAR to (.5 to .2),
            L.LEFT_KNEE to kneeOf(back), L.RIGHT_KNEE to kneeOf(front),
            L.LEFT_ANKLE to (back to .9), L.RIGHT_ANKLE to (front to .9),
        )
    }

    /** Guard for two seconds, then out and back within one, five times. */
    private fun lungeWidth(t: Double): Double {
        val into = t % 3.0
        return if (into < 2.0) .2 else .2 + .3 * sin((into - 2.0) * PI)
    }

    @Test
    fun `lunges are counted once each, facing either way and with shaky landmarks`() {
        for (facing in listOf(1, -1)) for (noise in listOf(0.0, .006)) {
            val reading = MovementKind.FOOTWORK.read(film(16, noise) { fencer(lungeWidth(it), facing) })
            assertEquals(5.0, reading.metrics["lunges"], "facing $facing noise $noise")
            assertEquals(.5, reading.metrics.getValue("recovery_s"), .3)
            assertTrue(reading.metrics.getValue("lunge_width") > 2 * reading.metrics.getValue("guard_width"))
        }
    }

    @Test
    fun `lunges of the same length show little spread, and uneven ones more`() {
        val even = MovementKind.FOOTWORK.read(film(16) { fencer(lungeWidth(it), 1) }).metrics
        val uneven = MovementKind.FOOTWORK.read(
            film(16) { t -> fencer(if ((t / 3).toInt() % 2 == 0) lungeWidth(t) else .2 + (lungeWidth(t) - .2) * 1.6, 1) }
        ).metrics
        assertEquals(0.0, even.getValue("lunge_spread_pct"), 3.0)
        assertTrue(uneven.getValue("lunge_spread_pct") > 10)
        assertNull(spreadPct(listOf(1.0, 2.0)), "two lunges are too few")
    }

    @Test
    fun `the front knee is the one towards the opponent`() {
        val right = MovementKind.FOOTWORK.read(film(10) { fencer(.2, 1) }).metrics
        val left = MovementKind.FOOTWORK.read(film(10) { fencer(.2, -1) }).metrics
        assertEquals(right.getValue("guard_front_knee_deg"), left.getValue("guard_front_knee_deg"), .01)
    }

    @Test
    fun `standing in guard is no lunge, and neither is stepping`() {
        assertEquals(0.0, MovementKind.FOOTWORK.read(film(10) { fencer(.2, 1) }).metrics["lunges"])
        val steps = film(10) { fencer(.2 + .06 * sin(it * 2 * PI), 1) }
        assertEquals(0.0, MovementKind.FOOTWORK.read(steps).metrics["lunges"])
    }

    @Test
    fun `without a clear head direction no knee is named as the front one`() {
        val pose = fencer(.2, 1) + (L.NOSE to (.5 to .2))
        assertNull(MovementKind.FOOTWORK.read(film(10) { pose }).metrics["guard_front_knee_deg"])
    }

    @Test
    fun `too little of the body gives no numbers at all`() {
        val hidden = MovementKind.FOOTWORK.read(film(10, seen = { t -> if (t < 5) 1.0 else .2 }) { fencer(.2, 1) })
        assertFalse(hidden.usable)
        assertEquals(.5, hidden.coverage, .05)
        assertFalse(MovementKind.FOOTWORK.read(film(3) { fencer(.2, 1) }).usable)
        assertFalse(MovementKind.CLIMB.read(emptyList()).usable)
    }

    private fun boxer(leftHandY: Double, rightHandY: Double, rightFootY: Double) = mapOf(
        L.NOSE to (.5 to .15), L.LEFT_SHOULDER to (.55 to .25), L.RIGHT_SHOULDER to (.45 to .25),
        L.LEFT_WRIST to (.55 to leftHandY), L.RIGHT_WRIST to (.45 to rightHandY),
        L.LEFT_HIP to (.53 to .5), L.RIGHT_HIP to (.47 to .5),
        L.LEFT_ANKLE to (.55 to .9), L.RIGHT_ANKLE to (.45 to rightFootY),
    )

    @Test
    fun `hands up is a share of the time and kicks are counted by leg`() {
        // Right hand drops for one second in four; right foot reaches the shoulders every four seconds.
        val reading = MovementKind.SHADOWBOXING.read(
            film(20) { t ->
                val into = t % 4
                val kick = if (into in 2.0..3.0) sin((into - 2) * PI) else 0.0
                boxer(.18, if (into < 1) .5 else .18, .9 - .65 * kick)
            }
        ).metrics
        assertEquals(100.0, reading["left_hand_up_pct"])
        assertEquals(75.0, reading.getValue("right_hand_up_pct"), 3.0)
        assertEquals(.28, reading.getValue("right_hand_rest"), .02)
        assertEquals(0.0, reading["left_leg_lifts"])
        assertEquals(5.0, reading["right_leg_lifts"])
        assertEquals(1.0, reading.getValue("highest_lift"), .1)
    }

    @Test
    fun `a knee raise below the hips is not a leg lift`() {
        val reading = MovementKind.SHADOWBOXING.read(film(8) { t -> boxer(.18, .18, .9 - .3 * (1 - cos(t * PI)) / 2) })
        assertEquals(0.0, reading.metrics["right_leg_lifts"])
    }

    private fun climber(x: Double, y: Double) = mapOf(
        L.LEFT_SHOULDER to (x - .03 to y - .1), L.RIGHT_SHOULDER to (x + .03 to y - .1),
        L.LEFT_HIP to (x - .02 to y), L.RIGHT_HIP to (x + .02 to y),
    )

    @Test
    fun `a climb straight up with rests has a direct line and the rests show`() {
        // Moves for two seconds, rests for two, five times, rising 0.1 (one torso) each move.
        val reading = MovementKind.CLIMB.read(
            film(20, noise = .001) { t -> climber(.5, .9 - .1 * ((t / 4).toInt() + (t % 4 / 2).coerceAtMost(1.0))) }
        ).metrics
        assertEquals(50.0, reading.getValue("still_pct"), 8.0)
        assertEquals(2.0, reading.getValue("longest_still_s"), .6)
        assertEquals(1.0, reading.getValue("path_ratio"), .1)
    }

    @Test
    fun `wandering makes the path longer, and hanging in one place has no path`() {
        val wander = MovementKind.CLIMB.read(film(20) { t -> climber(.5 + .15 * sin(t * PI / 4), .9 - .02 * t) }).metrics
        assertTrue(wander.getValue("path_ratio") > 1.8, wander.toString())
        val hang = MovementKind.CLIMB.read(film(10, noise = .001) { climber(.5, .5) }).metrics
        assertNull(hang["path_ratio"])
        assertEquals(100.0, hang.getValue("still_pct"), 1.0)
    }

    @Test
    fun `filming alone does not count the floor, the way down or the walk back`() {
        fun height(t: Double) = .9 - .1 * ((t / 4).toInt() + (t % 4 / 2).coerceAtMost(1.0))
        val alone = MovementKind.CLIMB.read(
            film(48, noise = .001) { t ->
                when {
                    t < 10 -> climber(.5, .9) // chalking up
                    t < 30 -> climber(.5, height(t - 10))
                    t < 38 -> climber(.5, .4 + .5 * (t - 30) / 8) // down again
                    else -> climber(.5 + .04 * (t - 38), .9) // to the phone
                }
            }
        ).metrics
        assertEquals(50.0, alone.getValue("still_pct"), 8.0)
        assertEquals(2.0, alone.getValue("longest_still_s"), .6)
        assertEquals(1.0, alone.getValue("path_ratio"), .1)
    }

    @Test fun aFilmWithNobodyInItKeepsItsLength() {
        val nobody = MovementKind.CLIMB.read(emptyList(), 180)
        assertEquals(180 to 0.0, nobody.seconds to nobody.coverage)
        assertEquals(false, nobody.usable)
        val brief = MovementKind.FOOTWORK.read(film(3) { fencer(.2, 1) }, 60)
        assertEquals(60, brief.seconds)
        assertEquals(true, brief.coverage < 0.1)
    }
}
