package xyz.mdhv.formanalyser.archery

import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import xyz.mdhv.formanalyser.archery.pose.Geometry
import xyz.mdhv.formanalyser.archery.pose.Landmark
import xyz.mdhv.formanalyser.archery.pose.UprightProjection

class UprightProjectionTest {

    /**
     * Wrist and index fingertip of the same upward-pointing hand, from MediaPipe v0.10.26's own test
     * data: `pointing_up_landmarks.pbtxt`, and `pointing_up_rotated_landmarks.pbtxt`, which its test
     * detects with rotation_degrees = -90. The rotated file is still sideways, which is the evidence
     * that the library reports landmarks in the buffer's orientation.
     */
    @Test fun undoesTheRotationMediaPipeLeavesInPlace() {
        val square = UprightProjection(1000, 1000, -90)
        val wrist = square.project(Landmark(0.25546086, 0.47584262))
        val fingertip = square.project(Landmark(0.7998315, 0.4741413))
        assertEquals(0.47923622, wrist.x, 0.02)
        assertEquals(0.7426044, wrist.y, 0.02)
        assertEquals(0.47388697, fingertip.x, 0.02)
        assertEquals(0.19592366, fingertip.y, 0.02)
    }

    @Test fun anglesAreTheSameHoweverThePhoneIsPropped() {
        for (degrees in listOf(0.0, 15.0, 45.0, 80.0, 90.0)) {
            for (rotation in listOf(0, 90, 180, 270)) {
                val sideways = rotation == 90 || rotation == 270
                // The sensor buffer is landscape; upright it is portrait when the phone is.
                val projection = UprightProjection(640, 480, rotation)
                val uprightWidth = if (sideways) 480.0 else 640.0
                val uprightHeight = if (sideways) 640.0 else 480.0
                val rad = Math.toRadians(degrees)
                val a = 200.0 to 200.0
                val b = a.first + 100 * cos(rad) to a.second + 100 * sin(rad)
                val (pa, pb) = listOf(a, b).map { (x, y) ->
                    projection.project(toBuffer(x / uprightWidth, y / uprightHeight, rotation))
                }
                assertEquals(
                    degrees, Geometry.tiltFromHorizontalDeg(pa, pb), 1e-6,
                    "a $degrees° segment at rotation $rotation",
                )
            }
        }
    }

    @Test fun rawCoordinatesWereWrongInPortrait() {
        // Documents the defect: an upright spine in a portrait frame read as 90° of lean.
        val hip = toBuffer(0.5, 0.6, 90)
        val shoulder = toBuffer(0.5, 0.3, 90)
        assertEquals(90.0, Geometry.leanFromVerticalDeg(hip, shoulder), 1e-6)
        val upright = UprightProjection(640, 480, 90)
        assertEquals(0.0, Geometry.leanFromVerticalDeg(upright.project(hip), upright.project(shoulder)), 1e-6)
    }

    @Test fun visibilityAndDepthTravelUnchanged() {
        val out = UprightProjection(640, 480, 90).project(Landmark(0.1, 0.2, z = -0.3, visibility = 0.7))
        assertEquals(-0.3, out.z)
        assertEquals(0.7, out.visibility)
    }

    @Test fun rejectsAnglesAndSizesThatCannotDescribeAFrame() {
        assertFailsWith<IllegalArgumentException> { UprightProjection(640, 480, 45) }
        assertFailsWith<IllegalArgumentException> { UprightProjection(0, 480, 0) }
    }

    /** The inverse of the projection's rotation step: where an upright point sits in the raw buffer. */
    private fun toBuffer(u: Double, v: Double, rotation: Int): Landmark = when (rotation) {
        90 -> Landmark(v, 1.0 - u)
        180 -> Landmark(1.0 - u, 1.0 - v)
        270 -> Landmark(1.0 - v, u)
        else -> Landmark(u, v)
    }
}
