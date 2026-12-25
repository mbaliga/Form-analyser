package xyz.mdhv.formanalyser.app.capture

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.ImageProcessingOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import xyz.mdhv.formanalyser.archery.FormFeatureExtractor
import xyz.mdhv.formanalyser.archery.pose.ArmLandmarks
import xyz.mdhv.formanalyser.archery.pose.Geometry
import xyz.mdhv.formanalyser.archery.pose.Handedness
import xyz.mdhv.formanalyser.archery.pose.Landmark
import xyz.mdhv.formanalyser.archery.pose.PoseFrame
import xyz.mdhv.formanalyser.archery.pose.PoseLandmarks
import xyz.mdhv.formanalyser.archery.pose.PoseSequence
import xyz.mdhv.formanalyser.archery.pose.UprightProjection

/**
 * Captures pose frames from CameraX [ImageProxy]s via MediaPipe Pose (BlazePose), accumulating
 * a [PoseSequence] while recording. The phone sits on a tripod, lateral/sagittal to the archer
 * (handoff §3.6) — there is no bow-mounted hardware; vision is the modality.
 *
 * Uses RunningMode.IMAGE with a synchronous detect() per analysed frame (simpler than the
 * live-stream callback dance, and the analysis executor is already off the main thread).
 *
 * Reads the model bundled at assets/[MODEL_ASSET]. The library behind it exists for 64-bit ARM only, so
 * [isAvailable] is false on other phones, and they can film without being measured.
 */
class PoseRecorder(
    context: Context,
) {
    /** Which hand draws. Set for each session, so the live angle reads the arm holding the bow. */
    @Volatile
    var handedness: Handedness = Handedness.RIGHT
        set(value) {
            field = value
            arms = ArmLandmarks(value)
        }

    @Volatile
    private var arms = ArmLandmarks(handedness)

    /** When the first frame of the current or last recording reached the app, or null if none did. */
    @Volatile
    var firstFrameAtMs: Long? = null
        private set

    // Read from the camera screen on: people who never film should not wait for it at every start.
    private val opened = lazy { runCatching {
        PoseLandmarker.createFromOptions(
            context,
            PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL_ASSET).build())
                .setRunningMode(RunningMode.IMAGE)
                .setNumPoses(1)
                .build(),
        )
    }.onFailure { error ->
        Log.e(TAG, "Unable to initialize the bundled pose model", error)
    }.getOrNull() }
    private val landmarker: PoseLandmarker? by opened

    val isAvailable: Boolean get() = landmarker != null

    private val frameBuffer = PoseFrameBuffer()

    private val _liveTracking = MutableStateFlow(false)
    val liveTracking: StateFlow<Boolean> = _liveTracking

    /** The newest frame with a body in it, for telling the athlete whether they are fully in view. */
    private val _liveFrame = MutableStateFlow<PoseFrame?>(null)
    val liveFrame: StateFlow<PoseFrame?> = _liveFrame

    /** Live bow-arm angle (deg) for an in-the-moment form readout, or null when no pose. */
    private val _liveBowArmAngle = MutableStateFlow<Double?>(null)
    val liveBowArmAngle: StateFlow<Double?> = _liveBowArmAngle

    fun start() {
        firstFrameAtMs = null
        frameBuffer.start()
    }

    /** Analyse one camera frame. Always closes [image]. */
    fun process(image: ImageProxy) {
        // Capture this before inference: a frame already in flight when Start is pressed must not
        // be attributed to the new recording window when its slower inference completes.
        val frameGeneration = frameBuffer.generationForFrame()
        val arrivedAtMs = System.currentTimeMillis()
        val lm = landmarker
        if (lm == null) { image.close(); return }
        var bitmap: Bitmap? = null
        var mp: com.google.mediapipe.framework.image.MPImage? = null
        try {
            val frameBitmap = image.toBitmap()
            bitmap = frameBitmap
            mp = BitmapImageBuilder(frameBitmap).build()
            val opts = ImageProcessingOptions.builder()
                .setRotationDegrees(image.imageInfo.rotationDegrees)
                .build()
            val result = lm.detect(mp, opts)
            val poses = result.landmarks()
            if (poses.isEmpty()) {
                _liveTracking.value = false
                _liveFrame.value = null
                return
            }
            // Landmarks come back in the raw buffer's orientation, whatever rotation was requested.
            val upright = UprightProjection(
                frameBitmap.width, frameBitmap.height, image.imageInfo.rotationDegrees,
            )
            val frame = poses[0].toPoseFrame(image.imageInfo.timestamp, upright)
            _liveTracking.value = true
            _liveFrame.value = frame
            _liveBowArmAngle.value = liveBowArmAngle(frame, arms)
            if (frameBuffer.appendIfCurrent(frameGeneration, frame) && firstFrameAtMs == null) {
                firstFrameAtMs = arrivedAtMs
            }
        } catch (_: Throwable) {
            _liveTracking.value = false
        } finally {
            // MPImage owns the BitmapImageContainer (whose close recycles the bitmap).
            // If MPImage construction failed, reclaim the still-unowned bitmap directly.
            runCatching { mp?.close() }
            if (mp == null) runCatching { bitmap?.recycle() }
            image.close()
        }
    }

    /** Stop and return the captured window, or null if too little usable pose was seen. */
    fun stop(): PoseSequence? {
        val snapshot = frameBuffer.stop()
        if (snapshot.size < 2) return null
        // The usual gap between frames. An average would count time out of view as slow filming.
        val gap = snapshot.zipWithNext { a, b -> b.tNanos - a.tNanos }.sorted().let { it[it.size / 2] }
        val fps = if (gap > 0) 1e9 / gap else 30.0
        return PoseSequence(snapshot, fps)
    }

    fun close() {
        if (opened.isInitialized()) landmarker?.close()
    }

    private fun com.google.mediapipe.tasks.components.containers.NormalizedLandmark.toLandmark(): Landmark =
        Landmark(x().toDouble(), y().toDouble(), z().toDouble(), visibility().orElse(1.0f).toDouble())

    private fun List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>.toPoseFrame(
        tNanos: Long,
        upright: UprightProjection,
    ): PoseFrame {
        // Pad/truncate defensively to the expected 33 landmarks.
        val list = if (size >= PoseLandmarks.COUNT) {
            (0 until PoseLandmarks.COUNT).map { upright.project(this[it].toLandmark()) }
        } else {
            (0 until PoseLandmarks.COUNT).map { if (it < size) upright.project(this[it].toLandmark()) else Landmark(0.0, 0.0, 0.0, 0.0) }
        }
        return PoseFrame(tNanos, list)
    }

    companion object {
        private const val TAG = "CrocodylPose"
        const val MODEL_ASSET = "pose_landmarker_lite.task"

        /** Null when part of the arm is hidden, as it is for a saved shot, rather than a guess. */
        internal fun liveBowArmAngle(frame: PoseFrame, arms: ArmLandmarks): Double? {
            val joints = listOf(frame[arms.bowShoulder], frame[arms.bowElbow], frame[arms.bowWrist])
            if (joints.any { it.visibility < FormFeatureExtractor.MIN_VISIBILITY }) return null
            return Geometry.angleDeg(joints[0], joints[1], joints[2])
        }
    }
}
