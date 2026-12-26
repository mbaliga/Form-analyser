package xyz.mdhv.formanalyser.app.sport

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import xyz.mdhv.crocodyl.movement.MovementKind
import xyz.mdhv.crocodyl.session.MovementReview
import xyz.mdhv.formanalyser.app.capture.PoseCamera
import xyz.mdhv.formanalyser.app.capture.cameraPermissionRequiresSettings
import xyz.mdhv.formanalyser.app.data.AppPrefs
import xyz.mdhv.formanalyser.app.ui.DeleteQuestion
import xyz.mdhv.formanalyser.app.ui.rememberDiscardGuard
import xyz.mdhv.formanalyser.app.ui.theme.Hyle

/** Films one stretch, shows what was measured, and lets it be added to the session. */
@Composable
internal fun MovementReviewScreen(
    kind: MovementKind,
    sessionId: String,
    before: MovementReview?,
    onKeep: (review: MovementReview, videoLost: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val vm: MovementReviewViewModel = viewModel()
    val context = LocalContext.current
    // Null until the setting has been read: the camera is not set up before that.
    val keepVideo by remember { AppPrefs(context).keepRawVideo }.collectAsState(null as Boolean?)
    val videoSaved by vm.videoSaved.collectAsState()
    val keeping by vm.keeping.collectAsState()
    val state by vm.state.collectAsState()
    val close = {
        vm.reset()
        onClose()
    }
    BackHandler(onBack = close)
    // A film under way or ready to add is not thrown away by one gesture.
    val waiting = state is FilmState.Filming || state.let { it is FilmState.Done && (it.reading.usable || (keepVideo == true && videoSaved != false)) }
    rememberDiscardGuard(
        waiting && !keeping, close,
        title = "Discard this film?", text = "It has not been added to your session.", stay = "Keep it here",
    )
    val busyFilming = state is FilmState.Filming || state is FilmState.GetReady
    // Turning the phone would rebuild the screen and end the video.
    DisposableEffect(busyFilming) {
        val activity = context as? Activity
        if (busyFilming) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        onDispose { if (busyFilming) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if ((context as? Activity)?.isChangingConfigurations != true) vm.leftScreen(kind)
    }
    val interrupted by vm.interrupted.collectAsState()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Film  /  ${MovementText.title(kind)}", color = Hyle.OnBackground, style = MaterialTheme.typography.titleLarge)
        if (interrupted && state is FilmState.Done) {
            Text("Filming stopped when the app left the screen.", color = Hyle.OnSurfaceDim)
        }
        when (val s = state) {
            is FilmState.Done -> Result(
                kind, s, before,
                video = when {
                    keepVideo != true -> null
                    videoSaved == true -> "The video is kept too. Only this phone has it."
                    videoSaved == false -> "The video could not be saved. The numbers can still be added."
                    else -> "Saving the video"
                },
                hasVideo = keepVideo == true && videoSaved == true,
                saving = keepVideo == true && videoSaved == null,
                measures = vm.recorder.isAvailable,
                busy = keeping,
                onAgain = vm::reset,
                onKeep = { review ->
                    vm.keep(sessionId, review) {
                        onKeep(it, keepVideo == true && it.clipId == null)
                        close()
                    }
                },
                onClose = close,
            )
            else -> keepVideo?.let { keep -> CameraGate(keep, close) { Filming(vm, kind, s, keep, close) } }
        }
    }
}

/** Shows [content] once the camera may be used, and otherwise the one step that gets there. */
@Composable
private fun CameraGate(keepVideo: Boolean, onClose: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val hasCamera = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    fun allowed() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    var blocked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        blocked = cameraPermissionRequiresSettings(
            requestCompleted = true,
            granted = it,
            shouldShowRationale = activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true,
        )
    }
    // Permission can be changed in the phone's settings while this screen waits.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = allowed() }
    when {
        !hasCamera -> Text("This device has no camera.", color = Hyle.OnSurfaceDim)
        granted -> content()
        blocked -> {
            Text("The camera is blocked for Crocodyl in this phone's settings.", color = Hyle.OnSurfaceDim)
            QuietButton("Open settings") {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                )
            }
        }
        else -> {
            Text(
                "Crocodyl needs the camera to see how you move. " +
                    if (keepVideo) "The video stays on this phone." else "No video is saved.",
                color = Hyle.OnSurfaceDim,
            )
            MainButton("Allow the camera", Modifier.fillMaxWidth()) { ask.launch(Manifest.permission.CAMERA) }
        }
    }
    if (!hasCamera || !granted) QuietButton("Back", onClick = onClose)
}

@Composable
private fun Filming(vm: MovementReviewViewModel, kind: MovementKind, state: FilmState, keepVideo: Boolean, onClose: () -> Unit) {
    val frame by vm.recorder.liveFrame.collectAsState()
    val bell = rememberBell()
    val filming = state is FilmState.Filming
    LaunchedEffect(filming) { if (filming) bell(Bell.START) }

    val measures = vm.recorder.isAvailable
    if (!measures && !keepVideo) {
        Text("The part that finds the body could not start, so there is nothing to measure. To film without numbers, turn on Keep raw video in Settings, Capture.", color = Hyle.OnSurfaceDim)
        QuietButton("Back", onClick = onClose)
        return
    }
    if (state == FilmState.Idle) {
        Label(MovementText.setUp(kind), MovementText.limits(kind))
        if (!measures) Text("This phone can't find the body in the picture, so you get the video without numbers.", color = Hyle.OnSurfaceDim)
        Text(
            (if (keepVideo) "The video is kept on this phone when you add the film to the session, because Keep raw video is on in Settings, Capture. "
                else "Nothing you film is saved, only the numbers. To compare films later, turn on Keep raw video in Settings, Capture. ") +
                "If anyone else is in the picture, ask them first. " +
                "For someone under 18, ask a parent or guardian too.",
            color = Hyle.OnSurfaceDim,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    PoseCamera(
        vm.recorder,
        Modifier.fillMaxWidth().height(420.dp).clip(RoundedCornerShape(24.dp)),
        keepVideo,
        takeId = (state as? FilmState.Filming)?.takeId,
        onClip = vm::clipDone,
    )
    val inView = frame?.let(kind::sees) == true
    when (state) {
        FilmState.Idle -> {
            if (measures) Text(if (inView) "You are fully in view" else "Step back until your whole body is in view", color = Hyle.OnSurfaceDim)
            MainButton("Start in ${MovementReviewViewModel.LEAD_IN_S} seconds", Modifier.fillMaxWidth()) { vm.start(kind, keepVideo) }
            QuietButton("Back", onClick = onClose)
        }
        is FilmState.GetReady -> Row {
            BigFigure(state.secondsLeft.toString(), "Starting in ${state.secondsLeft}", Modifier.weight(1f))
            QuietButton("Cancel") { vm.stop(kind) }
        }
        is FilmState.Filming -> {
            val now = rememberNow(true)
            val time = SportSummary.clock(now - state.startedAtMs)
            Row {
                BigFigure(time, "Filming for $time", Modifier.weight(1f))
                MainButton("Stop") { vm.stop(kind) }
            }
            if (measures && !inView) Text("Not all of you is in view", color = Hyle.OnSurfaceDim)
        }
        else -> Text("Measuring", color = Hyle.OnSurfaceDim)
    }
}

@Composable
private fun Result(
    kind: MovementKind,
    state: FilmState.Done,
    before: MovementReview?,
    video: String?,
    hasVideo: Boolean,
    saving: Boolean,
    measures: Boolean,
    busy: Boolean,
    onAgain: () -> Unit,
    onKeep: (MovementReview) -> Unit,
    onClose: () -> Unit,
) {
    val reading = state.reading
    var again by remember { mutableStateOf(false) }
    if (again) DeleteQuestion("this film", "It has not been added to your session.", { again = false }, onAgain)
    var discard by remember { mutableStateOf(false) }
    if (discard) DeleteQuestion("this film", "It has not been added to your session.", { discard = false }, onClose)
    val review = MovementReview(kind.id, reading.seconds, reading.coverage, reading.metrics)
    if (!reading.usable) {
        Text(
            if (!measures) "This phone can't measure the film. The video can still be kept."
            else if (reading.seconds < MovementKind.MIN_SECONDS) "That was too short to measure. Film at least ten seconds."
            else "Your whole body was in view for ${Math.round(reading.coverage * 100)}% of the time, which is too little to " +
                "measure. Move the phone further back or add light.",
            color = Hyle.OnBackground,
        )
        video?.let { Text(if (hasVideo) "The video is here and can be kept." else it.replace(" The numbers can still be added.", ""), color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.bodyMedium) }
        MainButton("Film again", Modifier.fillMaxWidth(), enabled = !busy && !saving) { if (hasVideo) again = true else onAgain() }
        // Kept without numbers, because the athlete asked for films to be kept.
        if (hasVideo) QuietButton("Keep the video only", enabled = !busy) { onKeep(review.copy(metrics = emptyMap())) }
        QuietButton(if (hasVideo) "Discard" else "Back", enabled = !busy && !saving) { if (hasVideo) discard = true else onClose() }
        return
    }
    Label(
        "Seen for ${Math.round(reading.coverage * 100)}% of ${SportSummary.clock(reading.seconds * 1000L)}",
        MovementText.limits(kind) + " Numbers from different camera positions do not compare well.",
    )
    ReviewLines(review, before)
    video?.let { Text(it, color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.bodyMedium) }
    MainButton("Add to session", Modifier.fillMaxWidth(), enabled = !busy) { onKeep(review) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        QuietButton("Film again", enabled = !busy) { again = true }
        QuietButton("Discard", enabled = !busy) { discard = true }
    }
}

@Composable
internal fun ReviewLines(review: MovementReview, before: MovementReview? = null) {
    Column { MovementText.lines(review, before).forEach { (name, value) -> Fact(name, value) } }
}
