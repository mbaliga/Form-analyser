package xyz.mdhv.formanalyser.archery

import xyz.mdhv.crocodyl.engine.baseline.BaselineBuilder
import xyz.mdhv.crocodyl.engine.deviation.DeviationScorer
import xyz.mdhv.formanalyser.archery.pose.Handedness
import xyz.mdhv.formanalyser.archery.pose.Landmark
import xyz.mdhv.formanalyser.archery.pose.PoseFrame
import xyz.mdhv.formanalyser.archery.pose.PoseLandmarks
import xyz.mdhv.formanalyser.archery.pose.PoseSequence
import xyz.mdhv.formanalyser.archery.pose.PoseShot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Builds synthetic right-handed-archer pose frames (normalised coords, y-down). */
internal object PoseSynth {
    const val FPS = 30.0

    // Static body landmarks for a clean "good form" hold.
    private val goodBody = mapOf(
        PoseLandmarks.NOSE to (0.50 to 0.20),
        PoseLandmarks.LEFT_SHOULDER to (0.45 to 0.30),   // bow shoulder (right-handed)
        PoseLandmarks.RIGHT_SHOULDER to (0.55 to 0.30),  // draw shoulder
        PoseLandmarks.LEFT_ELBOW to (0.30 to 0.30),      // bow elbow (straight arm)
        PoseLandmarks.LEFT_WRIST to (0.16 to 0.30),      // bow wrist
        PoseLandmarks.RIGHT_ELBOW to (0.62 to 0.27),     // draw elbow, near shoulder level
        PoseLandmarks.LEFT_HIP to (0.46 to 0.55),
        PoseLandmarks.RIGHT_HIP to (0.54 to 0.55),
        PoseLandmarks.LEFT_ANKLE to (0.44 to 0.85),
        PoseLandmarks.RIGHT_ANKLE to (0.56 to 0.85),
    )

    fun frame(t: Long, drawWrist: Pair<Double, Double>, body: Map<Int, Pair<Double, Double>> = goodBody): PoseFrame {
        val lms = (0 until PoseLandmarks.COUNT).map { i ->
            when (i) {
                PoseLandmarks.RIGHT_WRIST -> Landmark(drawWrist.first, drawWrist.second)
                else -> body[i]?.let { Landmark(it.first, it.second) } ?: Landmark(0.0, 0.0)
            }
        }
        return PoseFrame(t, lms)
    }

    /** A full draw → anchor/hold → release cycle for one shot. */
    fun shotSequence(body: Map<Int, Pair<Double, Double>> = goodBody): PoseSequence {
        val frames = ArrayList<PoseFrame>()
        var t = 0L
        val dtNanos = (1e9 / FPS).toLong()
        val anchor = 0.52 to 0.22
        // draw: 30 frames from beside the bow hand back to the anchor
        val start = 0.24 to 0.31
        val drawN = 30
        for (i in 0 until drawN) {
            val f = i.toDouble() / drawN
            frames.add(frame(t, lerp(start, anchor, f), body)); t += dtNanos
        }
        // hold: 20 frames at anchor with tiny jitter (~0.667 s)
        for (i in 0 until 20) {
            val jx = if (i % 2 == 0) 0.0005 else -0.0005
            frames.add(frame(t, anchor.first + jx to anchor.second, body)); t += dtNanos
        }
        // release: 6 frames snapping away fast (speed >> threshold)
        val relEnd = 0.70 to 0.40
        for (i in 0 until 6) {
            val f = (i + 1).toDouble() / 6
            frames.add(frame(t, lerp(anchor, relEnd, f), body)); t += dtNanos
        }
        return PoseSequence(frames, FPS)
    }

    /** A bare anchor/hold window (for testing the extractor directly). */
    fun holdShot(body: Map<Int, Pair<Double, Double>>): PoseShot {
        val anchor = 0.52 to 0.22
        val frames = (0 until 20).map { frame(it.toLong(), anchor, body) }
        val seq = PoseSequence(frames, FPS)
        return PoseShot(seq, Handedness.RIGHT, drawStart = 0, holdStart = 0, releaseStart = 20, releaseEnd = 20)
    }

    fun goodBodyPublic(): Map<Int, Pair<Double, Double>> = goodBody
    fun bentBowArm(): Map<Int, Pair<Double, Double>> = goodBody + mapOf(PoseLandmarks.LEFT_WRIST to (0.20 to 0.44))
    fun leaning(): Map<Int, Pair<Double, Double>> = goodBody + mapOf(
        PoseLandmarks.LEFT_SHOULDER to (0.40 to 0.30), PoseLandmarks.RIGHT_SHOULDER to (0.50 to 0.30),
    )

    private fun lerp(a: Pair<Double, Double>, b: Pair<Double, Double>, t: Double) =
        (a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t)
}

class PoseSegmenterTest {
    @Test fun findsOneShotWithOrderedPhases() {
        val shots = PoseShotSegmenter().segment(PoseSynth.shotSequence())
        assertEquals(1, shots.size)
        val s = shots[0]
        assertTrue(s.drawStart <= s.holdStart)
        assertTrue(s.holdStart < s.releaseStart)
        assertTrue(s.releaseStart < s.releaseEnd)
        assertEquals(0.667, s.holdDurationSeconds, 0.15)
    }
}

/**
 * Shots as a phone sees them: a hand that comes back from the bow, holds while it trembles, and
 * leaves, at the frame rates and with the noise a pose model on a phone has. Sizes are of an archer
 * of 1.75 m who fills the synthetic picture: half a metre is the length of the torso, .25 of it.
 */
class PhoneFootageTest {
    private val anchor = 0.52 to 0.22
    private val bowSide = 0.26 to 0.31
    private val cm = 0.25 / 50

    /** Moves the hand through [path], each entry a place and the seconds to get there. */
    private fun film(fps: Double, noise: Double, seed: Int, vararg path: Pair<Pair<Double, Double>, Double>): PoseSequence {
        val random = java.util.Random(seed.toLong())
        val frames = ArrayList<PoseFrame>()
        // A pose model is wrong in two ways: it flickers, and it drifts off and comes back.
        val drift = Array(PoseLandmarks.COUNT) { DoubleArray(2) }
        fun off(landmark: Int, axis: Int): Double {
            drift[landmark][axis] = drift[landmark][axis] * .9 + random.nextGaussian() * noise * .4
            return drift[landmark][axis] + random.nextGaussian() * noise
        }
        var at = path.first().first
        var t = 0.0
        for ((to, seconds) in path) {
            val steps = (seconds * fps).toInt().coerceAtLeast(1)
            for (i in 1..steps) {
                val f = i.toDouble() / steps
                val x = at.first + (to.first - at.first) * f
                val y = at.second + (to.second - at.second) * f
                val clean = PoseSynth.frame((t * 1e9).toLong(), x to y)
                frames.add(PoseFrame(clean.tNanos, clean.landmarks.mapIndexed { j, it ->
                    it.copy(x = it.x + off(j, 0), y = it.y + off(j, 1))
                }))
                t += 1 / fps
            }
            at = to
        }
        return PoseSequence(frames, fps)
    }

    private fun shot(jump: Double, jumpSeconds: Double = .1): Array<Pair<Pair<Double, Double>, Double>> {
        val gone = anchor.first + jump * cm to anchor.second
        return arrayOf(
            bowSide to 1.0, anchor to 1.2, anchor to 2.0, gone to jumpSeconds, gone to 1.0, (0.55 to 0.55) to .8, (0.55 to 0.55) to 1.0,
        )
    }

    private fun count(film: PoseSequence) = PoseShotSegmenter().segment(film).size

    @Test fun aQuietReleaseIsFoundAtEveryFrameRateAndThroughTheNoise() {
        for (fps in listOf(8.0, 12.0, 15.0, 20.0, 25.0, 30.0)) for (noise in listOf(0.0, .0015, .003, .005)) for (jump in listOf(8.0, 15.0)) {
            val found = (1..25).map { count(film(fps, noise, it, *shot(jump))) }
            assertTrue(found.count { it == 1 } >= 24, "$fps fps, noise $noise, $jump cm: $found")
        }
    }

    @Test fun everyShotOfAnEndCountsOnce() {
        val end = (1..6).flatMap { shot(10.0).toList() }.toTypedArray()
        for (fps in listOf(12.0, 20.0, 30.0)) for (seed in 1..10) assertEquals(6, count(film(fps, .002, seed, *end)), "$fps fps, $seed")
    }

    @Test fun aHandThatJustDropsAfterTheReleaseIsAShot() {
        val dead = arrayOf(bowSide to 1.0, anchor to 1.2, anchor to 2.0, (anchor.first + 2 * cm to anchor.second) to .1, (0.50 to 0.50) to .7, (0.50 to 0.50) to 1.0)
        for (seed in 1..20) assertEquals(1, count(film(20.0, .002, seed, *dead)), "$seed")
    }

    @Test fun lettingTheStringDownIsNotAShot() {
        for (seconds in listOf(.7, 1.5, 2.5)) for (fps in listOf(12.0, 30.0)) for (seed in 1..20) {
            val film = film(fps, .002, seed, bowSide to 1.0, anchor to 1.2, anchor to 2.0, bowSide to seconds, bowSide to 1.0, (0.4 to 0.55) to .8)
            assertEquals(0, count(film), "$seconds s at $fps fps, $seed")
        }
    }

    @Test fun settlingOnTheAnchorDoesNotMakeASecondShot() {
        val deeper = anchor.first + 3 * cm to anchor.second
        for (seed in 1..20) {
            val film = film(20.0, .002, seed, bowSide to 1.0, anchor to 1.2, anchor to 1.0, deeper to .8, *shot(12.0).drop(3).toTypedArray())
            assertEquals(1, count(film), "$seed")
        }
    }

    @Test fun aHandAtTheFaceWithoutADrawIsNotAShot() {
        val hip = 0.56 to 0.55
        for (seed in 1..20) assertEquals(0, count(film(20.0, .002, seed, hip to 1.0, anchor to .6, anchor to 2.0, hip to .5, hip to 1.0)), "$seed")
    }

    @Test fun theArcherMayStandFurtherAway() {
        fun PoseSequence.smaller() = PoseSequence(
            frames.map { f -> PoseFrame(f.tNanos, f.landmarks.map { it.copy(x = .3 + it.x / 2, y = .3 + it.y / 2) }) }, fps,
        )
        for (seed in 1..20) assertEquals(1, count(film(20.0, .002, seed, *shot(12.0)).smaller()), "$seed")
    }
}

class FormFeatureTest {
    private val extractor = FormFeatureExtractor()

    @Test fun straightBowArmScoresNear180() {
        val f = extractor.extract(PoseSynth.holdShot(PoseSynth.goodBodyPublic()))
        // good body has a straight, horizontal bow arm
        assertEquals(180.0, f[FormFeatureExtractor.BOW_ARM_ANGLE]!!, 2.0)
        assertTrue(f[FormFeatureExtractor.SPINE_LEAN]!! < 2.0)
    }

    @Test fun bentBowArmAndLeanAreDetected() {
        val good = extractor.extract(PoseSynth.holdShot(PoseSynth.goodBodyPublic()))
        val bent = extractor.extract(PoseSynth.holdShot(PoseSynth.bentBowArm()))
        val lean = extractor.extract(PoseSynth.holdShot(PoseSynth.leaning()))
        assertTrue(bent[FormFeatureExtractor.BOW_ARM_ANGLE]!! < good[FormFeatureExtractor.BOW_ARM_ANGLE]!! - 10)
        assertTrue(lean[FormFeatureExtractor.SPINE_LEAN]!! > good[FormFeatureExtractor.SPINE_LEAN]!! + 5)
    }
}

class FormVisibilityTest {
    private val extractor = FormFeatureExtractor()

    /** The clean hold with one joint reported as [visibility] in the first [frames] frames. */
    private fun holdWith(joint: Int, visibility: Double, frames: Int): PoseShot {
        val shot = PoseSynth.holdShot(PoseSynth.goodBodyPublic())
        val altered = shot.window.frames.mapIndexed { i, f ->
            if (i >= frames) f
            else PoseFrame(f.tNanos, f.landmarks.mapIndexed { j, l -> if (j == joint) l.copy(visibility = visibility) else l })
        }
        return shot.copy(window = PoseSequence(altered, shot.window.fps))
    }

    @Test fun aHiddenJointLeavesItsFeaturesOutInsteadOfGuessing() {
        val f = extractor.extract(holdWith(PoseLandmarks.RIGHT_ELBOW, 0.2, frames = 20))
        assertTrue(FormFeatureExtractor.DRAW_ELBOW_ANGLE !in f)
        assertTrue(FormFeatureExtractor.DRAW_ARM_TILT !in f)
        assertTrue(FormFeatureExtractor.BOW_ARM_ANGLE in f, "the other arm was visible")
    }

    @Test fun aBriefDropoutDoesNotDiscardTheFeature() {
        val f = extractor.extract(holdWith(PoseLandmarks.RIGHT_ELBOW, 0.2, frames = 6))
        assertTrue(FormFeatureExtractor.DRAW_ELBOW_ANGLE in f)
    }
}

class PoseEngineIntegrationTest {
    @Test fun baselineFromGoodFormFlagsPoorForm() {
        val extractor = FormFeatureExtractor()
        val builder = BaselineBuilder()
        // 10 good-form holds with small variation so the baseline has spread.
        repeat(10) { i ->
            val body = PoseSynth.goodBodyPublic().toMutableMap()
            val jitter = (i % 3 - 1) * 0.004
            body[PoseLandmarks.LEFT_WRIST] = (0.16 + jitter) to (0.30 + jitter)
            builder.add(extractor.extract(PoseSynth.holdShot(body)))
        }
        val baseline = builder.build()
        assertTrue(baseline.isReady())

        val scorer = DeviationScorer(baseline, weights = ArcheryModule.deviationWeights)
        val good = scorer.score(extractor.extract(PoseSynth.holdShot(PoseSynth.goodBodyPublic()))).stability
        val poor = scorer.score(extractor.extract(PoseSynth.holdShot(PoseSynth.bentBowArm()))).stability
        assertTrue(good > poor, "good form ($good) should beat bent bow arm ($poor)")
        assertTrue(poor < 80.0)
    }
}
