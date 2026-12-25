package xyz.mdhv.formanalyser.app.capture

import androidx.camera.video.VideoRecordEvent.Finalize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.mdhv.formanalyser.app.domain.captureNotice
import xyz.mdhv.formanalyser.archery.pose.ArmLandmarks
import xyz.mdhv.formanalyser.archery.pose.Handedness
import xyz.mdhv.formanalyser.archery.pose.Landmark
import xyz.mdhv.formanalyser.archery.pose.PoseFrame
import xyz.mdhv.formanalyser.archery.pose.PoseLandmarks

class CaptureOutcomeTest {
    @Test
    fun aVideoCutShortIsStillAVideo() {
        assertTrue(videoIsPlayable(Finalize.ERROR_NONE))
        assertTrue(videoIsPlayable(Finalize.ERROR_SOURCE_INACTIVE))
        assertTrue(videoIsPlayable(Finalize.ERROR_INSUFFICIENT_STORAGE))
        assertFalse(videoIsPlayable(Finalize.ERROR_NO_VALID_DATA))
        assertFalse(videoIsPlayable(Finalize.ERROR_ENCODING_FAILED))
        assertFalse(videoIsPlayable(Finalize.ERROR_RECORDER_ERROR))
    }

    @Test
    fun everyRecordingSaysWhatBecameOfIt() {
        assertEquals("6 shots found.", captureNotice(bodySeen = true, shots = 6, interrupted = false))
        assertEquals(
            "Recording stopped at 20 minutes, the longest one end can be. 6 shots found.",
            captureNotice(bodySeen = true, shots = 6, interrupted = false, full = true),
        )
        assertEquals("No shots were found.", captureNotice(bodySeen = true, shots = 0, interrupted = false))
        assertEquals("No body was seen, so nothing was measured.", captureNotice(bodySeen = false, shots = 0, interrupted = false))
        assertEquals(
            "This phone can't read your form, so only the video was kept.",
            captureNotice(bodySeen = false, shots = 0, interrupted = false, canRead = false),
        )
        assertEquals(
            "Recording stopped because the camera left the screen. 1 shot found.",
            captureNotice(bodySeen = true, shots = 1, interrupted = true),
        )
    }

    /** Left arm straight, right arm bent to a right angle. */
    private fun frame(rightElbowVisibility: Double = 1.0): PoseFrame {
        val points = MutableList(PoseLandmarks.COUNT) { Landmark(0.0, 0.0) }
        points[PoseLandmarks.LEFT_SHOULDER] = Landmark(0.5, 0.4)
        points[PoseLandmarks.LEFT_ELBOW] = Landmark(0.4, 0.4)
        points[PoseLandmarks.LEFT_WRIST] = Landmark(0.3, 0.4)
        points[PoseLandmarks.RIGHT_SHOULDER] = Landmark(0.5, 0.4)
        points[PoseLandmarks.RIGHT_ELBOW] = Landmark(0.6, 0.4, visibility = rightElbowVisibility)
        points[PoseLandmarks.RIGHT_WRIST] = Landmark(0.6, 0.3)
        return PoseFrame(0, points)
    }

    @Test
    fun theLiveAngleIsReadFromTheArmHoldingTheBow() {
        assertEquals(180.0, PoseRecorder.liveBowArmAngle(frame(), ArmLandmarks(Handedness.RIGHT))!!, 0.01)
        assertEquals(90.0, PoseRecorder.liveBowArmAngle(frame(), ArmLandmarks(Handedness.LEFT))!!, 0.01)
    }

    @Test
    fun aHiddenJointGivesNoLiveAngle() {
        assertNull(PoseRecorder.liveBowArmAngle(frame(rightElbowVisibility = 0.2), ArmLandmarks(Handedness.LEFT)))
    }
}
