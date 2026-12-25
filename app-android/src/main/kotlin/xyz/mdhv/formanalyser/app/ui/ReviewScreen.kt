package xyz.mdhv.formanalyser.app.ui

import xyz.mdhv.formanalyser.app.sport.Choices
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.VideoView
import java.io.File
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import xyz.mdhv.crocodyl.engine.sport.FeatureScoreRelation
import xyz.mdhv.formanalyser.app.domain.SessionViewModel
import xyz.mdhv.formanalyser.app.domain.ShotView
import xyz.mdhv.formanalyser.app.sport.Label
import xyz.mdhv.formanalyser.app.ui.components.Scatter
import xyz.mdhv.formanalyser.app.ui.components.TrendLine
import xyz.mdhv.formanalyser.app.ui.components.featureLabel
import xyz.mdhv.formanalyser.app.ui.components.ImprovementAreas
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.archery.FormFeatureExtractor

private class ReplayRequest(val ms: Long)

/** Where the player is in the list: after the title, the baseline line, the caution, correcting and what to work on. */
private const val PLAYER_ITEM = 5

@Composable
fun ReviewScreen(vm: SessionViewModel, onFilmMore: () -> Unit, onDeleted: () -> Unit) {
    val canFilmMore by vm.canFilmMore.collectAsState()
    val newSpot by vm.newCameraSpot.collectAsState()
    val shots by vm.shots.collectAsState()
    val baseline by vm.baseline.collectAsState()
    val fatigue by vm.fatigue.collectAsState()
    val correlations by vm.correlations.collectAsState()
    val preview by vm.deletionPreview.collectAsState()
    val media by vm.captureMedia.collectAsState()
    val postPending by vm.postPending.collectAsState()
    postPending?.let { pending ->
        PostCheckinSheet(pending, onSave = vm::savePostCheckin, onSkip = vm::skipPostCheckin)
    }
    var player by remember { mutableStateOf<VideoView?>(null) }
    var selectedMediaId by remember { mutableStateOf<String?>(null) }
    // A new object each time, so pressing Replay on the same shot again replays it again.
    var replay by remember { mutableStateOf<ReplayRequest?>(null) }
    val list = rememberLazyListState()
    val selectedMedia = media.firstOrNull { it.id == selectedMediaId } ?: media.firstOrNull()
    LaunchedEffect(replay) {
        val request = replay ?: return@LaunchedEffect
        // The player sits above the shots and only exists while it is on screen.
        list.animateScrollToItem(PLAYER_ITEM)
        val view = snapshotFlow { player }.filterNotNull().first()
        view.seekTo(request.ms.toInt().coerceAtLeast(0))
        view.start()
    }

    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text(
                "Session review",
                style = MaterialTheme.typography.headlineMedium,
                color = Hyle.OnBackground,
            )
        }
        item {
            val msg =
                if (baseline.ready) "Baseline ready (${baseline.repCount} shots)"
                else if (baseline.needed == 1L) "Mark one more good shot for a baseline"
                else "Mark ${baseline.needed} more good shots for a baseline"
            Label(
                msg,
                "Angles come from one camera beside you, so they are estimates: good for spotting a change, not for " +
                    "measuring a joint. The baseline only uses shots filmed from this camera spot.",
            )
            newSpot?.let { new ->
                Label("Camera spot for this session", "Shots are only compared with a baseline filmed from the same spot, height and distance.")
                Choices(listOf(true, false), new, { if (it) "New" else "Same as before" }, onSelect = vm::correctCameraSpot)
            }
        }

        item {
            if (canFilmMore) TextButton(onClick = onFilmMore) { Text("Film another end  >") }
            TextButton(onClick = vm::askHowItWent) { Text("Correct time, arrows and effort  >") }
        }

        item {
            Text(
                "Finding shots in a film is new and still being tested, so some can be missed or counted twice.",
                color = Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        item { ImprovementAreas(shots) }

        selectedMedia?.takeIf { File(it.path).exists() }?.let { capture ->
            item {
                SectionCard("Replay") {
                    AndroidView(
                        factory = { context ->
                            VideoView(context).also { view ->
                                view.contentDescription = "Video of this end. Tap to play or pause."
                                view.setOnClickListener { if (view.isPlaying) view.pause() else view.start() }
                                player = view
                            }
                        },
                        onRelease = { player = null },
                        update = { view ->
                            if (view.tag != capture.path) {
                                view.tag = capture.path
                                view.setVideoPath(capture.path)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(220.dp),
                    )
                    Text(
                        "${capture.durationMs / 1000}s · ${capture.sizeBytes / (1024 * 1024).coerceAtLeast(1)} MB · private on this device",
                        color = Hyle.OnSurfaceDim,
                    )
                    DeleteWithQuestion("this video", label = "Delete raw video") { vm.deleteRawVideo(capture.id) }
                }
            }
        }

        item {
            SectionCard("Bow-arm angle through the session") {
                TrendLine(
                    values =
                        shots
                            .sortedBy { it.index }
                            .mapNotNull { it.features[FormFeatureExtractor.BOW_ARM_ANGLE] },
                    minV = 90.0,
                    maxV = 180.0,
                )
                fatigue?.let {
                    Text(
                        if (it.repCount >= MIN_TREND_SHOTS && it.trendStrength >= MIN_TREND_R2)
                            "The angle changed by ${fmtPct(-it.decayFraction)} across ${it.repCount} shots. " +
                                "Tiredness is one possible reason; so is a deliberate change."
                        else "No clear trend across ${it.repCount} shots.",
                        color = Hyle.OnSurfaceDim,
                    )
                }
            }
        }

        item {
            SectionCard("Bow-arm angle vs arrow score") {
                val pts =
                    shots.mapNotNull { s ->
                        val angle = s.features[FormFeatureExtractor.BOW_ARM_ANGLE]
                        val score = s.score
                        if (angle != null && score != null) angle to score else null
                    }
                Scatter(points = pts)
            }
        }

        if (correlations.isNotEmpty()) {
            item {
                SectionCard("What goes with your scores") {
                    val links = correlations.filter { it.isTrustworthy() }
                    if (links.isEmpty()) {
                        Text("Nothing stands out from chance yet.", color = Hyle.OnSurfaceDim)
                    } else {
                        links.take(3).forEach { CorrelationRow(it) }
                    }
                    Label(
                        "How this is worked out",
                        "Shots are compared with others from the same session. A link is only shown after 20 scored " +
                            "shots, and when luck would produce one this strong less than once in a hundred times. " +
                            "It says two things move together, not that one causes the other.",
                    )
                }
            }
        }

        item {
            Text("Shots", style = MaterialTheme.typography.titleLarge, color = Hyle.OnBackground)
        }

        items(shots, key = { it.id }) { shot ->
            ShotCard(
                shot = shot,
                onScore = { vm.setScore(shot.id, it) },
                onBaseline = { vm.toggleBaseline(shot.id, it) },
                onNotAShot = { vm.removeShot(shot.id) },
                onReplay = media.firstOrNull { it.id == shot.captureMediaId }?.let { capture ->
                    {
                        selectedMediaId = capture.id
                        val relative = ((shot.drawStartS ?: shot.releaseS ?: 0.0) * 1000).toLong()
                        replay = ReplayRequest(relative + capture.poseStartedAtMs - capture.videoStartedAtMs)
                    }
                },
            )
        }

        item {
            // A capture that went wrong — the phone knocked over, the wrong person in frame — was
            // previously permanent: the only removal path in the app erased everything.
            TextButton(onClick = vm::previewSessionDeletion) {
                Text("Delete this session", color = Hyle.Danger)
            }
        }
    }

    preview?.let { detail ->
        AlertDialog(
            onDismissRequest = vm::dismissSessionDeletion,
            title = { Text("Delete this session?") },
            text = { Text(detail) },
            confirmButton = {
                TextButton(onClick = { vm.deleteOpenSession(onDeleted) }) {
                    Text("Delete", color = Hyle.Danger)
                }
            },
            dismissButton = { TextButton(onClick = vm::dismissSessionDeletion) { Text("Keep") } },
        )
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Hyle.Surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = Hyle.OnBackground, style = MaterialTheme.typography.labelMedium)
            content()
        }
    }
}

@Composable
private fun CorrelationRow(r: FeatureScoreRelation) {
    val direction = if (r.r > 0) "higher" else "lower"
    Text(
        "${featureLabel(r.feature)}: a larger reading goes with $direction scores / ${r.n} shots",
        color = Hyle.OnBackground,
    )
}

@Composable
private fun ShotCard(
    shot: ShotView,
    onScore: (Double?) -> Unit,
    onBaseline: (Boolean) -> Unit,
    onNotAShot: () -> Unit,
    onReplay: (() -> Unit)?,
) {
    var scoreText by
        rememberSaveable(shot.id) {
            mutableStateOf(shot.score?.let { it.toInt().toString() } ?: "")
        }
    Card(
        colors = CardDefaults.cardColors(containerColor = Hyle.SurfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    "Shot ${shot.index + 1}",
                    color = Hyle.OnBackground,
                    style = MaterialTheme.typography.titleLarge,
                )
                shot.stability?.let { Text("${it.toInt()} / 100 like your baseline", color = Hyle.RadiumGreen) }
            }
            Text(
                "bow arm ${fmt(shot.features[FormFeatureExtractor.BOW_ARM_ANGLE], 0)}° · " +
                    "draw elbow ${fmt(shot.features[FormFeatureExtractor.DRAW_ELBOW_ANGLE], 0)}° · " +
                    "spine ${fmt(shot.features[FormFeatureExtractor.SPINE_LEAN], 0)}° · " +
                    "shoulders ${fmt(shot.features[FormFeatureExtractor.SHOULDER_TILT], 0)}°",
                color = Hyle.OnSurfaceDim,
            )
            shot.topDeviationFeature?.let {
                Text("Furthest from your baseline: ${featureLabel(it).lowercase()}", color = Hyle.OnSurfaceDim)
            }
            if (onReplay != null && shot.drawStartS != null) {
                Button(onClick = onReplay) {
                    Text("Replay draw · ${String.format("%.1f", shot.drawStartS)}s")
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = scoreText,
                    onValueChange = { raw ->
                        val cleaned = raw.filter { it.isDigit() }.take(2)
                        scoreText = cleaned
                        val v = cleaned.toIntOrNull()
                        // A number that can't be a score changes nothing.
                        if (v == null || v <= 10) onScore(v?.toDouble())
                    },
                    label = { Text("Score 0–10") },
                    isError = (scoreText.toIntOrNull() ?: 0) > 10,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(140.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Baseline", color = Hyle.OnSurfaceDim)
                    Switch(checked = shot.isBaseline, onCheckedChange = onBaseline)
                }
            }
            DeleteWithQuestion("shot ${shot.index + 1}", "Its angles and score go too.", label = "Not a shot", onDelete = onNotAShot)
        }
    }
}

/** A straight line through a handful of shots always has a slope; below these it is not a trend. */
private const val MIN_TREND_SHOTS = 12
private const val MIN_TREND_R2 = 0.3

private fun fmt(d: Double?, digits: Int): String {
    if (d == null) return "—"
    return if (digits == 0) d.toInt().toString() else String.format(java.util.Locale.ROOT, "%.${digits}f", d)
}

private fun fmtPct(frac: Double): String = "${(frac * 100).toInt()}%"
