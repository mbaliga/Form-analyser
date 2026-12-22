package xyz.mdhv.formanalyser.app.capture

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.concurrent.Executors

/**
 * Shows the camera and hands every frame to [recorder]. There is no recorder for video here: the
 * picture is measured and thrown away.
 */
@Composable
fun PoseCamera(recorder: PoseRecorder, modifier: Modifier = Modifier) {
    val lifecycleOwner = LocalLifecycleOwner.current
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
    val binding = remember(lifecycleOwner, preview, analysis) {
        DeferredResourceBinding<ProcessCameraProvider> { runCatching { it.unbind(preview, analysis) } }
    }
    DisposableEffect(binding) { onDispose { binding.close() } }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            val view = PreviewView(context)
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener(
                {
                    val provider = runCatching { future.get() }.getOrNull() ?: return@addListener
                    runCatching {
                        binding.bindIfOpen(provider) {
                            preview.setSurfaceProvider(view.surfaceProvider)
                            val selector = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
                                .firstOrNull(provider::hasCamera)
                            if (selector != null) provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                        }
                    }
                },
                ContextCompat.getMainExecutor(context),
            )
            view
        },
        // Without the display's rotation every landmark would be read sideways.
        update = { view -> view.display?.rotation?.let { analysis.targetRotation = it } },
    )
}
