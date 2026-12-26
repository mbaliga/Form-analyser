package xyz.mdhv.formanalyser.app.capture

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.util.concurrent.Executors

/** A finished video file that nothing lists yet. */
data class ClipFile(val file: File, val startedAtMs: Long, val durationMs: Long)

/**
 * Shows the camera and hands every frame to [recorder], which measures the picture and throws it
 * away. With [keepVideo] the picture is also saved for as long as [takeId] is set, and [onClip]
 * then gets the file for that take, or null when the phone could not save one.
 */
@Composable
fun PoseCamera(
    recorder: PoseRecorder,
    modifier: Modifier = Modifier,
    keepVideo: Boolean = false,
    takeId: String? = null,
    onClip: (takeId: String, clip: ClipFile?) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val deliver by rememberUpdatedState(onClip)
    // Read so that `update` runs again after a rotation or a window resize.
    LocalConfiguration.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(executor) { onDispose { executor.shutdown() } }
    val preview = remember { Preview.Builder().build() }
    val analysis = remember(recorder) {
        ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
            .also { it.setAnalyzer(executor) { image -> recorder.process(image) } }
    }
    val video = remember {
        VideoCapture.withOutput(
            Recorder.Builder().setQualitySelector(
                QualitySelector.fromOrderedList(
                    listOf(Quality.HD, Quality.SD),
                    FallbackStrategy.lowerQualityOrHigherThan(Quality.SD),
                )
            ).build()
        )
    }
    val binding = remember(lifecycleOwner, preview, analysis, video) {
        DeferredResourceBinding<ProcessCameraProvider> { runCatching { it.unbind(preview, analysis, video) } }
    }
    DisposableEffect(binding) { onDispose { binding.close() } }

    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    // Null until the camera is set up; false when it could only be set up without video.
    var videoReady by remember { mutableStateOf<Boolean?>(null) }
    val view = remember { PreviewView(context) }
    LaunchedEffect(Unit) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({ provider = runCatching { future.get() }.getOrNull() }, ContextCompat.getMainExecutor(context))
    }
    LaunchedEffect(provider, keepVideo, binding) {
        val camera = provider ?: return@LaunchedEffect
        videoReady = null
        runCatching {
            binding.bindIfOpen(camera) {
                preview.setSurfaceProvider(view.surfaceProvider)
                val selector = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
                    .firstOrNull { runCatching { camera.hasCamera(it) }.getOrDefault(false) } ?: return@bindIfOpen
                runCatching { camera.unbind(preview, analysis, video) }
                val withVideo = keepVideo &&
                    runCatching { camera.bindToLifecycle(lifecycleOwner, selector, preview, analysis, video) }.isSuccess
                if (!withVideo) {
                    runCatching { camera.unbind(preview, analysis, video) }
                    camera.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                }
                videoReady = withVideo
            }
        }
    }

    var recording by remember { mutableStateOf<Recording?>(null) }
    LaunchedEffect(takeId, videoReady) {
        if (takeId == null) {
            recording?.stop()
            recording = null
        } else if (keepVideo && videoReady == false) {
            deliver(takeId, null)
        } else if (keepVideo && videoReady == true && recording == null) {
            // Inside the app, where nothing plugged into the phone can read it.
            val file = File(File(context.filesDir, "captures").apply { mkdirs() }, "crocodyl-$takeId.mp4")
            // The screen was rebuilt in the middle of a take. Its first part is safe, and is not written over.
            if (file.exists()) return@LaunchedEffect
            var startedAtMs = System.currentTimeMillis()
            recording = runCatching {
                video.output.prepareRecording(context, FileOutputOptions.Builder(file).build())
                    .start(ContextCompat.getMainExecutor(context)) { event ->
                        if (event is VideoRecordEvent.Start) startedAtMs = System.currentTimeMillis()
                        if (event is VideoRecordEvent.Finalize) {
                            val saved = videoIsPlayable(event.error) && file.length() > 0
                            if (!saved) file.delete()
                            val length = event.recordingStats.recordedDurationNanos / 1_000_000L
                            deliver(takeId, if (saved) ClipFile(file, startedAtMs, length) else null)
                        }
                    }
            }.getOrNull()
            if (recording == null) deliver(takeId, null)
        }
    }
    // A video still running is stopped, so that its file gets an ending.
    DisposableEffect(Unit) { onDispose { recording?.stop() } }

    AndroidView(
        modifier = modifier,
        factory = { view },
        // Without the display's rotation every landmark would be read sideways.
        update = {
            it.display?.rotation?.let { rotation ->
                analysis.targetRotation = rotation
                video.targetRotation = rotation
            }
        },
    )
}
