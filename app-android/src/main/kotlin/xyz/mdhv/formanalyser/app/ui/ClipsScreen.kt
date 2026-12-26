package xyz.mdhv.formanalyser.app.ui

import android.view.TextureView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import xyz.mdhv.formanalyser.app.domain.Clip
import xyz.mdhv.formanalyser.app.domain.ClipsViewModel
import xyz.mdhv.formanalyser.app.sport.Choices
import xyz.mdhv.formanalyser.app.sport.Label
import xyz.mdhv.formanalyser.app.sport.MainButton
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleListRow

/** Two kept videos of the same thing beside each other, an earlier and a later one. */
@Composable
fun ClipsScreen(vm: ClipsViewModel, onCaptureSettings: () -> Unit) {
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.load() }
    val clips = vm.clips.collectAsState().value ?: return
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (clips.isEmpty()) {
            Text(
                "No saved session has a video yet. Turn on Keep raw video, then film a few sessions from the same spot.",
                color = Hyle.OnSurfaceDim,
            )
            MainButton("Open the setting", Modifier.fillMaxWidth(), onClick = onCaptureSettings)
            return@Column
        }
        val subjects = ClipsViewModel.subjects(clips)
        var chosen by rememberSaveable { mutableStateOf<String?>(null) }
        val subject = chosen?.takeIf { it in subjects } ?: subjects.first()
        if (subjects.size > 1) Choices(subjects, subject, { it }) { chosen = it }
        val mine = ClipsViewModel.sameSubject(clips, subject)
        if (mine.size < 2) {
            Text("There is one video of this so far. The next one can be set beside it.", color = Hyle.OnSurfaceDim)
        }
        var firstId by rememberSaveable(subject) { mutableStateOf(mine.first().id) }
        var secondId by rememberSaveable(subject) { mutableStateOf(mine.last().id) }
        // Whichever was picked where, the older one is the earlier one.
        val (first, second) = listOf(
            mine.firstOrNull { it.id == firstId } ?: mine.first(), mine.firstOrNull { it.id == secondId } ?: mine.last(),
        ).sortedBy { it.atMs }
        fun show(one: Clip, other: Clip) {
            firstId = one.id
            secondId = other.id
        }
        TwoClips(first, second, mine, { show(it, second) }, { show(first, it) })
    }
}

@Composable
private fun TwoClips(first: Clip, second: Clip, all: List<Clip>, onFirst: (Clip) -> Unit, onSecond: (Clip) -> Unit) {
    // Turning the phone rebuilds the players, so where they stood is kept.
    var places by rememberSaveable(first.id, second.id) { mutableStateOf(listOf(0, 0)) }
    val left = remember(first.id) { ClipPlayer(first.path, places[0]) }
    val right = remember(second.id) { ClipPlayer(second.path, places[1]) }
    // One clip alone is shown once.
    val players = if (all.size > 1) listOf(left, right) else listOf(left)
    var playing by remember(first.id, second.id) { mutableStateOf(false) }
    var speed by rememberSaveable { mutableFloatStateOf(1f) }
    // Where each clip stood when it was last started, to go back to.
    var marks by rememberSaveable(first.id, second.id) { mutableStateOf<List<Int>?>(null) }
    fun stop() {
        players.forEach { it.pause() }
        playing = false
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        stop()
        places = listOf(left.positionMs, right.positionMs)
    }
    LaunchedEffect(playing, speed) {
        if (!playing) return@LaunchedEffect
        players.forEach { it.play(speed) }
        delay(150)
        while (players.any { it.isPlaying }) {
            players.forEach { it.follow() }
            delay(50)
        }
        players.forEach { it.follow() }
        playing = false
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Side("Earlier", first, left, all, Modifier.weight(1f), onFirst) { stop(); marks = null }
        if (players.size > 1) Side("Later", second, right, all, Modifier.weight(1f), onSecond) { stop(); marks = null }
    }
    Label("Line them up", "Slide each video to the same moment, such as the release or the start of a lunge, then play both from there.")
    MainButton(if (playing) "Pause" else if (players.size > 1) "Play both" else "Play", Modifier.fillMaxWidth(), players.all { it.ready || it.failed } && players.any { it.ready }) {
        if (playing) stop() else {
            // At the end, playing starts again from where it was lined up.
            if (players.any { it.ready && it.positionMs >= it.lengthMs - 60 }) players.forEachIndexed { i, p -> p.seek(marks?.getOrNull(i) ?: 0) }
            else if (marks == null) marks = players.map { it.positionMs }
            playing = true
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Choices(listOf(1f, .5f, .25f), speed, { if (it == 1f) "Full speed" else if (it == .5f) "Half" else "Quarter" }, Modifier.weight(1f)) { speed = it }
        TextButton(onClick = {
            stop()
            players.forEachIndexed { i, p -> p.seek(marks?.getOrNull(i) ?: 0) }
        }) { Text("Back to start") }
    }
    if (players.size > 1) Changes(first, second)
}

@Composable
private fun Side(name: String, clip: Clip, player: ClipPlayer, all: List<Clip>, modifier: Modifier, onPick: (Clip) -> Unit, onSlide: () -> Unit) {
    var choosing by rememberSaveable(clip.id) { mutableStateOf(false) }
    val day = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(clip.atMs))
    Column(modifier) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).then(
                if (all.size > 1) Modifier.clickable(onClickLabel = "Choose another video") { choosing = true } else Modifier
            )
        ) {
            if (all.size > 1) Text(name, color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.labelMedium)
            Text(if (all.size > 1) "$day  >" else day, color = Hyle.OnBackground)
        }
        if (player.failed) Text("This video can't be played.", color = Hyle.OnSurfaceDim)
        // Another clip gets a new view, because a view keeps the player it was made with.
        else key(clip.id) {
            AndroidView(
                factory = { context ->
                    TextureView(context).apply {
                        surfaceTextureListener = player
                        contentDescription = "$name video, $day"
                    }
                },
                onRelease = { player.release() },
                modifier = Modifier.fillMaxWidth().aspectRatio(player.shape).clip(RoundedCornerShape(12.dp)),
            )
        }
        Slider(
            value = player.positionMs.toFloat(),
            onValueChange = {
                onSlide()
                player.seek(it.toInt())
            },
            valueRange = 0f..player.lengthMs.coerceAtLeast(1).toFloat(),
            enabled = player.ready,
            modifier = Modifier.semantics {
                contentDescription = "Place in the $name video"
                stateDescription = seconds(player.positionMs)
            },
        )
        Text(seconds(player.positionMs), color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.labelMedium)
    }
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text("$name video") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                all.asReversed().forEach {
                    HyleListRow(
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it.atMs)),
                        subtitle = "${it.durationMs / 1000} s" + if (it.id == clip.id) "  /  showing" else "",
                        onClick = {
                            choosing = false
                            onPick(it)
                        },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { choosing = false }) { Text("Close") } },
    )
}

private fun seconds(ms: Int) = String.format(Locale.getDefault(), "%.1f s", ms / 1000f)

@Composable
private fun Changes(first: Clip, second: Clip) {
    val changes = ClipsViewModel.changes(first, second)
    if (changes.isEmpty()) {
        Text(
            if (!first.comparable) "Name a climb when you log it, and its films are compared by numbers too."
            else if (first.cameraSpot != second.cameraSpot) "These were not filmed from the same camera spot, as far as Crocodyl knows, so their angles aren't compared."
            else "Nothing was measured in both of these.",
            color = Hyle.OnSurfaceDim,
        )
        return
    }
    Label(
        "What was measured",
        "The earlier value, then the later one. They are estimates from one camera. A change can also come from the camera's place, " +
            "the light or your clothes, and it doesn't say what is better.",
    )
    changes.forEach { (name, then, now) ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 32.dp).clearAndSetSemantics { contentDescription = "$name, $then, then $now" },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name, Modifier.weight(1f), color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.bodyMedium)
            Text("$then  >  $now", color = Hyle.OnBackground, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
