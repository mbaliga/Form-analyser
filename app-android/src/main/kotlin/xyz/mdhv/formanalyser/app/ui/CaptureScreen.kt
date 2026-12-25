package xyz.mdhv.formanalyser.app.ui

import xyz.mdhv.formanalyser.app.sport.rememberBell
import xyz.mdhv.formanalyser.app.sport.Bell
import android.content.pm.ActivityInfo
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.Executors
import xyz.mdhv.formanalyser.app.capture.DeferredResourceBinding
import xyz.mdhv.formanalyser.app.capture.captureCanStart
import xyz.mdhv.formanalyser.app.capture.cameraPermissionRequiresSettings
import xyz.mdhv.formanalyser.app.capture.videoIsPlayable
import xyz.mdhv.formanalyser.app.domain.SessionViewModel
import xyz.mdhv.formanalyser.app.data.AppPrefs
import xyz.mdhv.formanalyser.app.ui.components.CaptureFramingOverlay
import xyz.mdhv.formanalyser.app.ui.components.CaptureHowTo
import xyz.mdhv.formanalyser.app.sport.Choices
import xyz.mdhv.formanalyser.app.sport.KeepScreenOn
import xyz.mdhv.formanalyser.app.sport.Label
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.provenanceGlow

@Composable
fun CaptureScreen(vm: SessionViewModel, onReview: () -> Unit, onBackToSetup: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val prefs = remember { AppPrefs(context) }
    // Null until the stored setting has been read: the camera is not set up before that.
    val keepRawVideo by prefs.keepRawVideo.collectAsState(initial = null as Boolean?)
    var videoNotice by rememberSaveable { mutableStateOf<String?>(null) }
    // Two different questions that were previously conflated under one `hasCamera` flag: does this
    // device HAVE a camera, and have we been GRANTED it. The manifest no longer requires camera
    // hardware (that made the app un-installable on camera-less Chromebooks), so the app must now
    // run sensibly on a device where the answer to the first question is simply no — asking for a
    // permission that cannot help would be a dead end.
    val hasCameraHardware =
        remember(context) {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        }
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequested by rememberSaveable { mutableStateOf(false) }
    var permissionDeniedPermanently by rememberSaveable { mutableStateOf(false) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            granted = it
            permissionRequested = true
            permissionDeniedPermanently =
                cameraPermissionRequiresSettings(
                    requestCompleted = true,
                    granted = it,
                    shouldShowRationale =
                        context.findActivity()?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true,
                )
        }
    DisposableEffect(lifecycleOwner, context, permissionRequested) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted =
                    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                        PackageManager.PERMISSION_GRANTED
                if (permissionRequested && !granted) {
                    permissionDeniedPermanently =
                        cameraPermissionRequiresSettings(
                            requestCompleted = true,
                            granted = false,
                            shouldShowRationale =
                                context.findActivity()?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true,
                        )
                } else if (granted) {
                    permissionDeniedPermanently = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(hasCameraHardware) {
        if (hasCameraHardware && !granted) launcher.launch(Manifest.permission.CAMERA)
    }

    val recording by vm.isRecording.collectAsState()
    val sessionReady by vm.sessionActive.collectAsState()
    val sessionStarting by vm.sessionStarting.collectAsState()
    val sessionStartError by vm.sessionStartError.collectAsState()
    val sessionStartWarning by vm.sessionStartWarning.collectAsState()
    val activeCapture by vm.activeCapture.collectAsState()
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    // Leaving mid-recording throws away the pose window the recorder is holding — it is only
    // segmented into shots by stopRecordingAndAnalyze, so a back gesture during a live capture
    // silently discards everything filmed since the athlete pressed record. Ask first; when
    // nothing is being recorded, back behaves normally.
    BackHandler(enabled = recording) { confirmLeave = true }
    // The archer is metres away with a bow in hand, so nobody touches the screen for minutes.
    KeepScreenOn(recording)
    // Turning the phone would rebuild the screen and end the recording.
    DisposableEffect(recording) {
        val activity = context.findActivity()
        if (recording) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        onDispose { if (recording) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    // The archer can't read the notice from the shooting line, so a stop they didn't ask for is heard.
    val bell = rememberBell()
    val stoppedByItself by vm.stoppedByItself.collectAsState()
    LaunchedEffect(stoppedByItself) { if (stoppedByItself > 0) bell(Bell.STOP) }
    // The camera stops when the app leaves the screen. Keep what was filmed until then, and say so.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) vm.stopRecordingAndAnalyze(interrupted = true)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.stopRecordingAndAnalyze(interrupted = true)
        }
    }
    if (confirmLeave)
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Still recording") },
            text = {
                Text(
                    "Leaving stops the recording. What you filmed so far is kept and analysed."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLeave = false
                        vm.stopRecordingAndAnalyze()
                    }
                ) {
                    Text("Stop")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeave = false }) { Text("Keep recording") }
            },
        )

    val tracking by vm.liveTracking.collectAsState()
    val bowAngle by vm.liveBowArmAngle.collectAsState()
    val shots by vm.shots.collectAsState()
    val postPending by vm.postPending.collectAsState()
    val captureNotice by vm.captureNotice.collectAsState()

    postPending?.let { pending ->
        PostCheckinSheet(
            pending = pending,
            onSave = { rpe, feel, durS, arrows ->
                vm.savePostCheckin(rpe, feel, durS, arrows)
                onReview()
            },
            onSkip = {
                vm.skipPostCheckin()
                onReview()
            },
        )
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Film side-on",
            style = MaterialTheme.typography.titleLarge,
            color = Hyle.OnBackground,
        )
        CaptureHowTo(Modifier.fillMaxWidth())

        if (!hasCameraHardware) {
            Text(
                "This device has no camera, so form capture is unavailable here. Scoring, " +
                    "training logs and everything else still work.",
                color = Hyle.OnSurfaceDim,
            )
        } else if (granted) {
            Box(
                Modifier.fillMaxWidth().height(390.dp).clip(RoundedCornerShape(26.dp))
                    .provenanceGlow(if (tracking) Hyle.RadiumGreen else Hyle.Accent)
            ) {
                CameraPreview(
                    vm = vm,
                    recording = recording,
                    keepRawVideo = keepRawVideo,
                    activeCapture = activeCapture,
                    onVideoResult = { videoNotice = it },
                    modifier = Modifier.fillMaxSize(),
                )
                CaptureFramingOverlay(tracking, Modifier.fillMaxSize())
                Surface(
                    color = if (tracking) Hyle.RadiumGreen.copy(alpha = .9f) else Hyle.Surface.copy(alpha = .82f),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp),
                ) {
                    Text(
                        if (tracking) "BODY LOCKED" else "ALIGN WITH GUIDE",
                        color = if (tracking) Hyle.Background else Hyle.OnBackground,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                    )
                }
            }
        } else {
            Text(
                if (permissionDeniedPermanently)
                    "Camera access is blocked. Allow it in app settings to analyse form."
                else "Camera permission is required to analyse form.",
                color = Hyle.Danger,
            )
            Button(
                onClick = {
                    if (permissionDeniedPermanently) {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null),
                            )
                        )
                    } else {
                        launcher.launch(Manifest.permission.CAMERA)
                    }
                }
            ) {
                Text(if (permissionDeniedPermanently) "Open app settings" else "Grant camera")
            }
        }

        Text(
            when {
                !vm.recorder.isAvailable ->
                    if (keepRawVideo == true) "This phone can't read your form. It can still keep the video."
                    else "This phone can't read your form. Turn on Keep raw video in settings to film without it."
                tracking -> "Tracking ✓  bow arm ${bowAngle?.toInt() ?: "—"}°"
                else -> "No archer detected — frame the full body, side-on."
            },
            color = if (tracking) Hyle.RadiumGreen else Hyle.OnSurfaceDim,
        )
        if (keepRawVideo == true) {
            Text(
                videoNotice ?: "Video is kept too. Only this phone has it.",
                color = Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        if (!sessionReady && !sessionStarting) {
            Text(
                sessionStartError ?: "No session is ready to capture. Return to setup and try again.",
                color = Hyle.Danger,
            )
            OutlinedButton(onClick = onBackToSetup, modifier = Modifier.fillMaxWidth()) {
                Text("Back to session setup")
            }
        }
        if (sessionReady && sessionStartWarning != null) {
            Text(sessionStartWarning!!, color = Hyle.OnSurfaceDim)
        }

        val sameSpot by vm.sameCameraSpot.collectAsState()
        sameSpot?.takeIf { sessionReady && !recording }?.let { same ->
            Column(Modifier.fillMaxWidth()) {
                Label(
                    "Camera spot",
                    "Moving the camera changes the angles, even when your form stays the same. Shots are only " +
                        "compared with a baseline filmed from the same spot, height and distance.",
                )
                Choices(listOf(false, true), same, { if (it) "Same as last time" else "New" }) { vm.setSameCameraSpot(it) }
            }
        }

        val canStartCapture =
            captureCanStart(
                hasCameraHardware = hasCameraHardware,
                permissionGranted = granted,
                poseModelAvailable = vm.recorder.isAvailable,
                sessionReady = sessionReady,
                keepsVideo = keepRawVideo == true,
            )
        Button(
            onClick = {
                if (recording) vm.stopRecordingAndAnalyze() else vm.startRecording(keepsVideo = keepRawVideo == true)
            },
            enabled = canStartCapture,
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = if (recording) Hyle.Danger else Hyle.Accent
                ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                when {
                    !sessionReady && sessionStarting -> "Preparing session…"
                    !sessionReady -> "Session unavailable"
                    recording -> "Stop & analyze end"
                    else -> "Start recording"
                }
            )
        }

        captureNotice?.let { Text(it, color = Hyle.OnBackground) }
        if (captureNotice != null) Text(
            "Not the number you shot? Set it in Finish session. Shots are found best from the side, with your whole body in view.",
            color = Hyle.OnSurfaceDim,
            style = MaterialTheme.typography.bodySmall,
        )
        Text("Shots found this session: ${shots.size}", color = Hyle.OnBackground)
        if (sessionReady && !recording) {
            TextButton(onClick = vm::askHowItWent, modifier = Modifier.fillMaxWidth()) { Text("Finish session") }
        }
        OutlinedButton(onClick = onReview, modifier = Modifier.fillMaxWidth()) {
            Text("Review session →")
        }
    }
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

@Composable
private fun CameraPreview(
    vm: SessionViewModel,
    recording: Boolean,
    keepRawVideo: Boolean?,
    activeCapture: xyz.mdhv.formanalyser.app.domain.ActiveCapture?,
    onVideoResult: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) { onDispose { executor.shutdown() } }

    // Recompose (and therefore re-run `update`) whenever the configuration changes, which is what
    // carries a rotation or a window resize. Reading it here is the subscription.
    LocalConfiguration.current

    val preview = remember { Preview.Builder().build() }
    val recorder = remember {
        Recorder.Builder()
            .setQualitySelector(
                QualitySelector.fromOrderedList(
                    listOf(Quality.HD, Quality.SD),
                    androidx.camera.video.FallbackStrategy.lowerQualityOrHigherThan(Quality.SD),
                )
            )
            .build()
    }
    val videoCapture = remember { VideoCapture.withOutput(recorder) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var filmedCaptureId by remember { mutableStateOf<String?>(null) }
    val analysis = remember {
        ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
            .also { it.setAnalyzer(executor) { img -> vm.recorder.process(img) } }
    }
    // Provider acquisition is asynchronous: the composable may be disposed before its future
    // completes. This owner serializes late binding against disposal and unbinds only our use cases.
    val binding = remember(lifecycleOwner, preview, analysis, videoCapture) {
        DeferredResourceBinding<ProcessCameraProvider> {
            runCatching { it.unbind(preview, analysis, videoCapture) }
        }
    }
    DisposableEffect(binding) { onDispose { binding.close() } }

    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val previewView = remember { PreviewView(context) }
    LaunchedEffect(Unit) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            { provider = runCatching { future.get() }.getOrNull() },
            ContextCompat.getMainExecutor(context),
        )
    }

    // The camera is set up again if the setting turns out to be different, or changes. It waits for
    // the stored value, because a camera set up without video cannot save one later.
    var videoReady by remember { mutableStateOf(false) }
    LaunchedEffect(provider, keepRawVideo, binding) {
        val p = provider ?: return@LaunchedEffect
        val keep = keepRawVideo ?: return@LaunchedEffect
        videoReady = false
        binding.bindIfOpen(p) {
            preview.setSurfaceProvider(previewView.surfaceProvider)
            // Back camera preferred — the athlete films side-on with the phone facing them — but a
            // Chromebook or tablet may only have a front one.
            val selector =
                listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
                    .firstOrNull { runCatching { p.hasCamera(it) }.getOrDefault(false) }
                    ?: return@bindIfOpen
            // Unbind only OUR use cases. unbindAll() is process-global and could tear down another
            // window's camera on a foldable or desktop.
            runCatching { p.unbind(preview, analysis, videoCapture) }
            videoReady =
                keep && runCatching {
                    p.bindToLifecycle(lifecycleOwner, selector, preview, analysis, videoCapture)
                }.isSuccess
            if (!videoReady) {
                runCatching { p.unbind(preview, analysis, videoCapture) }
                runCatching { p.bindToLifecycle(lifecycleOwner, selector, preview, analysis) }
                if (keep) onVideoResult("This phone can't save video while it measures. Shots are still measured.")
            }
        }
    }

    LaunchedEffect(recording, videoReady, activeCapture?.id, activeRecording == null) {
        val capture = activeCapture
        if (recording && videoReady && activeRecording == null && capture != null && filmedCaptureId != capture.id) {
            filmedCaptureId = capture.id
            // Inside the app, where nothing plugged into the phone can read it.
            val dir = File(context.filesDir, "captures").apply { mkdirs() }
            val file = File(dir, "crocodyl-${System.currentTimeMillis()}.mp4")
            var videoStartedAtMs = System.currentTimeMillis()
            val output = FileOutputOptions.Builder(file).build()
            activeRecording =
                videoCapture.output
                    .prepareRecording(context, output)
                    .start(ContextCompat.getMainExecutor(context)) { event ->
                        if (event is VideoRecordEvent.Start) videoStartedAtMs = System.currentTimeMillis()
                        if (event is VideoRecordEvent.Finalize) {
                            activeRecording = null
                            val saved = videoIsPlayable(event.error) && file.length() > 0
                            if (saved) {
                                vm.attachRawVideo(
                                    captureId = capture.id,
                                    path = file.absolutePath,
                                    videoStartedAtMs = videoStartedAtMs,
                                    durationMs = event.recordingStats.recordedDurationNanos / 1_000_000L,
                                    sizeBytes = file.length(),
                                )
                            } else {
                                file.delete()
                            }
                            onVideoResult(
                                when {
                                    !saved -> "The video could not be saved. The measurements were kept."
                                    event.error == VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE ->
                                        "The phone ran out of space, so the video stops early."
                                    else -> "Video saved. Only this phone has it."
                                }
                            )
                        }
                    }
        } else if (!recording) {
            activeRecording?.stop()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { previewView },
        update = { view ->
            // The analyzer must know how the sensor is oriented relative to the display, or
            // MediaPipe receives a mis-rotated frame and every landmark, bow-arm angle, deviation
            // and fatigue figure downstream is quietly wrong — no crash, just bad numbers. This
            // was previously never set at all, which was survivable ONLY because rotation
            // destroyed the activity. It stops being survivable the moment the window can resize.
            view.display?.rotation?.let {
                analysis.targetRotation = it
                videoCapture.targetRotation = it
            }
        },
    )

    // The deferred binding above unbinds the camera use cases; a recording still in flight is
    // stopped here so its file is finalized rather than orphaned.
    DisposableEffect(Unit) { onDispose { activeRecording?.stop() } }
}
