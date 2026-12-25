package xyz.mdhv.formanalyser.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.hypot
import kotlin.math.roundToInt
import xyz.mdhv.formanalyser.app.data.SessionEntity
import xyz.mdhv.formanalyser.app.domain.ScoringInputMode
import xyz.mdhv.formanalyser.app.domain.ScoringViewModel
import xyz.mdhv.formanalyser.app.ui.components.EndScanPhoto
import xyz.mdhv.formanalyser.app.ui.components.TargetFaceCanvas
import xyz.mdhv.formanalyser.app.ui.theme.HapticCue
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleChipFlow
import xyz.mdhv.formanalyser.app.ui.theme.HyleListRow
import xyz.mdhv.formanalyser.app.ui.theme.rememberHaptics
import xyz.mdhv.formanalyser.scoring.ArrowScore
import xyz.mdhv.formanalyser.scoring.EndScan
import xyz.mdhv.formanalyser.scoring.EndSummary
import xyz.mdhv.formanalyser.scoring.RoundPack
import xyz.mdhv.formanalyser.scoring.FaceLayout
import xyz.mdhv.formanalyser.scoring.ScoreInput
import xyz.mdhv.formanalyser.scoring.SetMatchSummary.Winner

@Composable
fun ScoringScreen(vm: ScoringViewModel, cardId: String? = null) {
    LaunchedEffect(Unit) { vm.load(cardId) }
    val state by vm.state.collectAsState()
    val snapshot = state.snapshot
    val haptic = rememberHaptics()
    var chooser by rememberSaveable { mutableStateOf(false) }
    var fromList by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = fromList && snapshot != null) { fromList = false; vm.closeCard() }
    var custom by rememberSaveable { mutableStateOf(false) }
    var linking by rememberSaveable { mutableStateOf(false) }
    var contextOpen by rememberSaveable { mutableStateOf(false) }

    if (state.loading) {
        Box(Modifier.fillMaxSize().padding(24.dp)) { CircularProgressIndicator() }
        return
    }
    state.error?.let { error ->
        AlertDialog(
            onDismissRequest = vm::clearError,
            title = { Text("Scoring") },
            text = { Text(error) },
            confirmButton = { TextButton(onClick = vm::clearError) { Text("OK") } },
        )
    }

    state.sameSession?.let { filmed ->
        AlertDialog(
            onDismissRequest = { vm.answerSameSession(false) },
            title = { Text("Did you film these arrows?") },
            text = { Text("You filmed a session at ${sessionDay(filmed.startedAtEpochMs)}. If it was the same shooting, its arrows count once.") },
            confirmButton = { TextButton(onClick = { vm.answerSameSession(true) }) { Text("Same arrows") } },
            dismissButton = { TextButton(onClick = { vm.answerSameSession(false) }) { Text("Other arrows") } },
        )
    }
    // A full card counts nowhere until it is finished, so it asks once instead of waiting quietly.
    val full = snapshot?.takeIf { it.session.status == "ACTIVE" && it.card.isComplete() }
    var askedAbout by rememberSaveable { mutableStateOf<String?>(null) }
    if (full == null) {
        if (askedAbout != null && snapshot != null) askedAbout = null
    } else if (askedAbout != full.session.id && !state.saving) {
        AlertDialog(
            onDismissRequest = { askedAbout = full.session.id },
            title = { Text("That's every arrow") },
            text = { Text("${full.card.total} points. Finish the round to count it.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        askedAbout = full.session.id
                        haptic(HapticCue.COMPLETE)
                        vm.finish()
                    }
                ) { Text("Finish") }
            },
            dismissButton = { TextButton(onClick = { askedAbout = full.session.id }) { Text("Check it first") } },
        )
    }

    if (snapshot == null) {
        LazyColumn(
            Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(containerColor = Hyle.SurfaceRich),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Hyle.HairlineStrong),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                "ON THE LINE  /  LOCAL SCORE",
                                color = Hyle.RadiumGreen,
                                style = MaterialTheme.typography.labelSmall,
                            )
                            Text(
                                "Every arrow,\naccounted for.",
                                style = MaterialTheme.typography.headlineSmall,
                                color = Hyle.OnBackground,
                            )
                            Text(
                                "Manual scoring stays on this device and resumes safely.",
                                color = Hyle.OnSurfaceDim,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        TargetFaceCanvas(
                            arrows = emptyList(),
                            layout = FaceLayout.SINGLE,
                            enabled = false,
                            onPlot = {},
                            modifier = Modifier.size(104.dp)
                                .semantics { contentDescription = "Example ten-ring target face" },
                        )
                    }
                }
            }
            item {
                Button(
                    onClick = vm::quickStart,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) {
                    Text("Quick score")
                }
            }
            item {
                OutlinedButton(onClick = { chooser = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Choose round")
                }
            }
            item {
                OutlinedButton(onClick = { custom = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Custom practice")
                }
            }
            if (state.recent.isNotEmpty()) {
                item { Text("Scorecards", style = MaterialTheme.typography.titleLarge) }
                items(state.recent, key = { it.id }) { s ->
                    ListItem(
                        headlineContent = { Text(s.roundName) },
                        supportingContent = {
                            Text("${s.total} · ${s.distanceMeters} m · ${sessionDay(s.completedAt ?: s.startedAt)}" + if (s.status == "ACTIVE") " · not finished" else "")
                        },
                        // Without this the list was inert and ScoringViewModel.openScorecard had no
                        // caller: an interrupted card could only be resumed via Quick score, and a
                        // finished one could not be reviewed at all.
                        modifier = Modifier.fillMaxWidth().clickable { fromList = true; vm.openScorecard(s.id) },
                    )
                }
            }
        }
    } else {
        val card = snapshot.card
        val session = snapshot.session
        // An End Scan takes over the whole tab while it runs: the athlete is standing at the boss
        // holding the phone up to a target face, and a scorecard behind the camera is nothing but a
        // mis-tap waiting to happen. Nothing is written until they file the findings, and the flow's
        // own BackHandler brings them back here.
        val scan by vm.endScan.collectAsState()
        val openScan = scan
        if (openScan != null) {
            EndScanFlow(vm, openScan, card.round.faceLayout)
            return
        }
        val match = card.setMatchSummary()
        val grouping = card.grouping()
        // A finished scorecard is read-only. The repository refuses to mutate one anyway, so
        // leaving the controls live would only produce an error dialog on every tap.
        val open = session.status == "ACTIVE"
        val canScore = open && !state.saving
        // Loaded with the card, not with the dialog, so the row can name the linked session rather
        // than saying only "Linked" until the athlete happens to open the picker.
        LaunchedEffect(session.id) { vm.loadLinkableFormSessions() }
        LazyColumn(
            Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(card.round.name, style = MaterialTheme.typography.titleLarge)
                        Text(
                            "${card.total} · ${card.xCount} X · ${card.arrowCount}/${card.round.maxArrows}",
                            color = Hyle.OnSurfaceDim,
                        )
                    }
                    if (open && card.arrows.isEmpty() && card.opponentEndTotals.isEmpty())
                        TextButton(onClick = vm::deleteScorecard, enabled = !state.saving) { Text("Change round") }
                    else TextButton(onClick = vm::togglePinned) {
                        Text(if (session.pinned) "Pinned" else "Pin")
                    }
                }
            }
            match?.let { m ->
                item {
                    Text(
                        "Set points ${m.athleteSetPoints}–${m.opponentSetPoints}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
            item {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ScoringInputMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.inputMode == mode,
                            onClick = { vm.setInputMode(mode) },
                            label = {
                                Text(
                                    when (mode) {
                                        ScoringInputMode.NUMBERS -> "Numbers"
                                        ScoringInputMode.PLOT -> "Plot"
                                        ScoringInputMode.OBSERVER -> "Observer"
                                        ScoringInputMode.END_SCAN -> "End Scan"
                                    }
                                )
                            },
                        )
                    }
                }
            }
            when (state.inputMode) {
                ScoringInputMode.NUMBERS ->
                    item {
                        Keypad(
                            tokens = ScoreInput.keypad(card.round.faceLayout),
                            onToken = {
                                haptic(HapticCue.ARROW)
                                vm.recordToken(it)
                            },
                            enabled = canScore,
                        )
                    }
                ScoringInputMode.PLOT ->
                    item {
                        Column {
                            TargetFaceCanvas(
                                card.arrows,
                                card.round.faceLayout,
                                canScore,
                                vm::recordPlot,
                            )
                            Text(
                                "Tap where each arrow is. Its ring is scored from there." +
                                    if (card.round.distanceMeters <= 25) " This scores as recurve: indoors with a compound, only the inner ring is a 10." else "",
                                color = Hyle.OnSurfaceDim,
                            )
                            if (card.arrows.lastOrNull()?.plot?.let { EndScan.isLineCutter(it.radius) } == true)
                                Text(
                                    "That one is on a line. If it touches, it scores the higher ring: tap it in the list below to change it.",
                                    color = Hyle.Warning,
                                )
                        }
                    }
                ScoringInputMode.OBSERVER ->
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Live Observer · tap",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                "For someone calling the arrows. Only the ring is kept, not where on it the arrow landed.",
                                color = Hyle.OnSurfaceDim,
                            )
                            Keypad(
                                ScoreInput.keypad(card.round.faceLayout),
                                {
                                    haptic(HapticCue.ARROW)
                                    vm.recordObserverToken(it)
                                },
                                canScore,
                            )
                        }
                    }
                ScoringInputMode.END_SCAN ->
                    item {
                        EndScanPanel(
                            candidates = state.endScanCandidates,
                            vm = vm,
                            enabled = canScore,
                            maxArrows =
                                if (card.isFull) 0
                                else card.round.arrowsPerEnd - card.currentArrowIndex,
                            faceLayout = card.round.faceLayout,
                        )
                    }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            haptic(HapticCue.UNDO)
                            vm.undo()
                        },
                        enabled = card.arrows.isNotEmpty() && canScore,
                    ) {
                        Text("Undo")
                    }
                    if (open) {
                        Button(
                            onClick = {
                                haptic(HapticCue.COMPLETE)
                                vm.finish()
                            },
                            enabled = canScore && card.arrows.isNotEmpty(),
                        ) {
                            Text(if (card.isComplete()) "Finish" else "Finish early")
                        }
                    } else {
                        OutlinedButton(onClick = vm::reopen, enabled = !state.saving) { Text("Reopen") }
                    }
                }
            }
            if (card.arrows.isNotEmpty()) item {
                Ends(card.ends(), card.round.faceLayout, editable = open && !state.saving, onReplace = vm::replaceArrow)
            }
            grouping?.let { g ->
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Grouping", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Mean radius ${"%.1f".format(g.meanRadiusCm)} cm · spread ${"%.1f".format(g.maxSpreadCm)} cm"
                            )
                            Text(
                                "Centre offset ${"%.1f".format(g.centerOffsetCm)} cm",
                                color = Hyle.OnSurfaceDim,
                            )
                        }
                    }
                }
            }
            item {
                HyleListRow(
                    title = "Training session",
                    subtitle =
                        session.linkedFormSessionId?.let { id ->
                            state.linkableFormSessions
                                .firstOrNull { it.id == id }
                                ?.let { "Linked · ${sessionDay(it.startedAtEpochMs)}" } ?: "Linked"
                        } ?: "Not linked · counted as its own session",
                    onClick = { linking = true },
                )
            }
            item {
                HyleListRow(
                    title = "Session context",
                    subtitle = contextSummary(session),
                    onClick = { contextOpen = true },
                )
            }
            if (card.round.scoringKind.name == "SET_MATCH")
                item { MatchControls(card.pendingOpponentEndIndex, vm, card.opponentEndTotals, card.isTiedAfterAllSets, card.shootOffWinner, canScore) }
            state.completionMessage?.let { msg ->
                item { Card(Modifier.fillMaxWidth()) { Text(msg, Modifier.padding(16.dp)) } }
            }
            item {
                // The only way to remove a single bad scorecard. Before this the athlete's choices
                // were to keep a mis-scored round in their PB history forever or wipe everything.
                TextButton(onClick = vm::previewDeletion) {
                    Text("Delete this scorecard", color = Hyle.Danger)
                }
            }
        }
    }

    if (chooser)
        AlertDialog(
            onDismissRequest = { chooser = false },
            title = { Text("Choose round") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RoundPack.builtIns.forEach { r ->
                        TextButton(
                            onClick = {
                                chooser = false
                                vm.startBuiltIn(r.id)
                            }
                        ) {
                            Text(r.name)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { chooser = false }) { Text("Cancel") }
            },
        )
    state.deletionPreview?.let { p ->
        AlertDialog(
            onDismissRequest = vm::dismissDeletion,
            title = { Text(if (p.permanent) "Discard ${p.label}?" else "Delete ${p.label}?") },
            text = { Text(p.detail) },
            confirmButton = {
                TextButton(onClick = vm::deleteScorecard) {
                    Text(if (p.permanent) "Discard" else "Delete", color = Hyle.Danger)
                }
            },
            dismissButton = { TextButton(onClick = vm::dismissDeletion) { Text("Keep") } },
        )
    }
    if (linking && snapshot != null)
        LinkFormSessionDialog(
            sessions = state.linkableFormSessions,
            linkedId = snapshot.session.linkedFormSessionId,
            onDismiss = { linking = false },
            onPick = { id ->
                linking = false
                vm.setLinkedFormSession(id)
            },
        )
    if (contextOpen && snapshot != null)
        ScoringContextDialog(
            initial = snapshot.session,
            onDismiss = { contextOpen = false },
            onSave = { sightMark, venue, conditions, trainingIntent ->
                contextOpen = false
                vm.updateContext(sightMark, venue, conditions, trainingIntent)
            },
        )
    if (custom)
        CustomRoundDialog(
            onDismiss = { custom = false },
            onStart = { n, d, f, a, e ->
                custom = false
                vm.startCustom(n, d, f, a, e)
            },
        )
}

private fun contextSummary(session: xyz.mdhv.formanalyser.app.data.ScoreSessionEntity): String {
    val values =
        listOfNotNull(
            session.sightMark?.takeIf { it.isNotBlank() }?.let { "Sight $it" },
            session.venue?.takeIf { it.isNotBlank() },
            session.conditions?.takeIf { it.isNotBlank() },
            session.trainingIntent?.takeIf { it.isNotBlank() },
        )
    return values.joinToString(" · ").ifBlank { "Sight mark, venue, conditions, intent" }
}

@Composable
private fun ScoringContextDialog(
    initial: xyz.mdhv.formanalyser.app.data.ScoreSessionEntity,
    onDismiss: () -> Unit,
    onSave: (sightMark: String?, venue: String?, conditions: String?, trainingIntent: String?) -> Unit,
) {
    var sightMark by rememberSaveable(initial.id) { mutableStateOf(initial.sightMark.orEmpty()) }
    var venue by rememberSaveable(initial.id) { mutableStateOf(initial.venue.orEmpty()) }
    var conditions by rememberSaveable(initial.id) { mutableStateOf(initial.conditions.orEmpty()) }
    var trainingIntent by rememberSaveable(initial.id) { mutableStateOf(initial.trainingIntent.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Session context") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Optional context stays with this scorecard and helps explain changes without inventing a cause.",
                    color = Hyle.OnSurfaceDim,
                )
                OutlinedTextField(
                    sightMark,
                    { sightMark = it },
                    label = { Text("Sight mark") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    venue,
                    { venue = it },
                    label = { Text("Venue") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    conditions,
                    { conditions = it },
                    label = { Text("Conditions") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
                OutlinedTextField(
                    trainingIntent,
                    { trainingIntent = it },
                    label = { Text("Training intent") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        sightMark.trim().takeIf { it.isNotEmpty() },
                        venue.trim().takeIf { it.isNotEmpty() },
                        conditions.trim().takeIf { it.isNotEmpty() },
                        trainingIntent.trim().takeIf { it.isNotEmpty() },
                    )
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Attach a scorecard to the capture session it was shot alongside.
 *
 * The link is what stops Progress counting one afternoon twice — once as a form session and once as
 * a scorecard. It cannot be guessed: getting it wrong in the other direction would *drop* arrows
 * from the athlete's volume, so this dialog is the only thing that ever writes it, and "Not linked"
 * is always reachable.
 */
@Composable
private fun LinkFormSessionDialog(
    sessions: List<SessionEntity>,
    linkedId: String?,
    onDismiss: () -> Unit,
    onPick: (String?) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Link to a training session") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "Linked, this scorecard and that session count as one session in Progress instead of two.",
                    color = Hyle.OnSurfaceDim,
                )
                if (sessions.isEmpty())
                    Text("No recorded training sessions yet.", color = Hyle.OnSurfaceDim)
                // The current choice is marked with a glyph, not a colour: Hyle never encodes state
                // by hue alone.
                TextButton(onClick = { onPick(null) }) {
                    Text(if (linkedId == null) "✓ Not linked" else "Not linked")
                }
                sessions.forEach { s ->
                    TextButton(onClick = { onPick(s.id) }) {
                        Text(
                            (if (s.id == linkedId) "✓ " else "") +
                                "${sessionDay(s.startedAtEpochMs)} · ${s.distanceMeters} m"
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Day-level label for a capture session.
 *
 * Deliberately the athlete's local date and time rather than a raw epoch: they are recognising "the
 * session I shot on Tuesday evening", and two sessions on one day are common enough that the date
 * alone would be ambiguous.
 */
private fun sessionDay(atMs: Long): String =
    Instant.ofEpochMilli(atMs)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("d MMM, HH:mm"))

/** Every arrow by end, so the card can be checked. Tapping an arrow of an open card changes it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Ends(ends: List<EndSummary>, faceLayout: FaceLayout, editable: Boolean, onReplace: (String, String) -> Unit) {
    var changing by rememberSaveable { mutableStateOf<String?>(null) }
    changing?.let { id ->
        AlertDialog(
            onDismissRequest = { changing = null },
            title = { Text("What did it score?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Keypad(ScoreInput.keypad(faceLayout), { onReplace(id, it); changing = null }, enabled = true)
                }
            },
            confirmButton = { TextButton(onClick = { changing = null }) { Text("Cancel") } },
        )
    }
    Column {
        ends.forEach { end ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${end.endIndex + 1}", Modifier.widthIn(min = 28.dp), color = Hyle.OnSurfaceDim)
                FlowRow(Modifier.weight(1f)) {
                    end.arrows.forEach { arrow ->
                        val token = arrow.score.token()
                        Box(
                            Modifier.sizeIn(minWidth = 40.dp, minHeight = 48.dp)
                                .clickable(enabled = editable, onClickLabel = "Change") { changing = arrow.id }
                                .semantics { contentDescription = "End ${end.endIndex + 1}, arrow ${arrow.arrowIndex + 1}: $token" },
                            contentAlignment = Alignment.Center,
                        ) { Text(token, color = Hyle.OnBackground) }
                    }
                }
                Text("${end.total}", color = Hyle.OnBackground, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

private fun ArrowScore.token() = if (isX) "X" else if (points == 0) "M" else "$points"

@Composable
private fun Keypad(tokens: List<String>, onToken: (String) -> Unit, enabled: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tokens.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t ->
                    Button(
                        onClick = { onToken(t) },
                        enabled = enabled,
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                    ) {
                        Text(t)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EndScanPanel(
    candidates: List<xyz.mdhv.formanalyser.app.data.ScoreCandidateEntity>,
    vm: ScoringViewModel,
    enabled: Boolean,
    maxArrows: Int,
    faceLayout: xyz.mdhv.formanalyser.scoring.FaceLayout,
) {
    var changing by rememberSaveable { mutableStateOf<String?>(null) }
    changing?.let { id ->
        AlertDialog(
            onDismissRequest = { changing = null },
            title = { Text("What did it score?") },
            text = {
                HyleChipFlow {
                    ScoreInput.keypad(faceLayout).forEach { t ->
                        TextButton(
                            onClick = {
                                vm.confirmEndScanCandidate(id, t)
                                changing = null
                            }
                        ) { Text(t) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { changing = null }) { Text("Cancel") } },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("End Scan", style = MaterialTheme.typography.titleMedium)
        Text(
            "Choose a target photo, calibrate its centre and edge, then mark each arrow. Crocodyl calculates provisional rings; nothing affects your total until you confirm it.",
            color = Hyle.OnSurfaceDim,
        )
        // The automatic read finds one face, so a triple is marked by hand.
        if (faceLayout == FaceLayout.SINGLE) {
            Button(
                onClick = vm::beginEndScan,
                enabled = enabled && maxArrows > 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Photograph the target (automatic read)")
            }
            Text(
                "Automatic target detection is not yet range-validated. It only proposes; every arrow " +
                    "still costs you one deliberate Confirm.",
                color = Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.labelMedium,
            )
        }
        EndScanPhoto(
            maxArrows = maxArrows,
            faceLayout = faceLayout,
            enabled = enabled && maxArrows > 0,
            onCandidates = vm::acceptDetectedCandidates,
        )
        if (candidates.none { it.status == "PROPOSED" })
            Text(
                if (maxArrows > 0) "No arrows waiting for review."
                else "This end is full. Confirm or reject any remaining proposals below.",
                color = Hyle.OnSurfaceDim,
            )
        candidates
            .filter { it.status == "PROPOSED" }
            .forEach { c ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text(
                                    if (c.isX) "X" else if (c.points == 0) "M" else c.points.toString(),
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                c.confidence?.let {
                                    Text(
                                        "${(it * 100).roundToInt()}% confident",
                                        color = Hyle.OnSurfaceDim,
                                    )
                                }
                            }
                            Row {
                                TextButton(onClick = { changing = c.id }, enabled = enabled) { Text("Change") }
                                TextButton(
                                    onClick = { vm.rejectEndScanCandidate(c.id) },
                                    enabled = enabled,
                                ) {
                                    Text("Reject")
                                }
                                Button(
                                    onClick = { vm.confirmEndScanCandidate(c.id) },
                                    enabled = enabled,
                                ) {
                                    Text("Confirm")
                                }
                            }
                        }
                        // Recomputed from the stored coordinates rather than read from a column: the
                        // flag is a function of the plot and the current tolerance, and a stored
                        // copy would keep asserting last release's answer after the tolerance moved.
                        val plotX = c.plotX
                        val plotY = c.plotY
                        val plotted = if (plotX != null && plotY != null) hypot(plotX, plotY) else null
                        if (plotted != null && EndScan.isLineCutter(plotted))
                            Text(
                                "On a ring line. A line-cutter scores the higher value and a photo cannot see whether it touches -- check this one on the boss.",
                                color = Hyle.Warning,
                            )
                    }
                }
            }
    }
}

/**
 * Opponent totals and the shoot-off decision for a set match.
 *
 * [pendingEnd] is the set awaiting a total ([Scorecard.pendingOpponentEndIndex]) — never
 * `currentEndIndex`, which has already advanced to the set about to be shot. Filing a total against
 * that future set leaves the set actually owed one unfilled, and `Scorecard.record` then refuses
 * every subsequent arrow, deadlocking the match after set 1. When nothing is outstanding the input
 * is hidden, but the shoot-off prompt still has to render, so it lives outside that branch.
 */
@Composable
private fun MatchControls(
    pendingEnd: Int?,
    vm: ScoringViewModel,
    recorded: Map<Int, Int>,
    tied: Boolean,
    shootOff: Winner?,
    enabled: Boolean,
) {
    var total by rememberSaveable(pendingEnd) { mutableStateOf("") }
    var correcting by rememberSaveable { mutableStateOf<Int?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (pendingEnd != null) {
            OutlinedTextField(
                total,
                { total = it.filter(Char::isDigit) },
                label = { Text("Opponent total for set ${pendingEnd + 1}") },
                enabled = enabled,
            )
            Button(
                onClick = {
                    total.toIntOrNull()?.let { vm.setOpponentEndTotal(pendingEnd, it) }
                    total = ""
                },
                enabled = enabled && total.toIntOrNull() in 0..30,
            ) {
                Text("Record opponent")
            }
        }
        // A mistyped total can be put right for as long as the match is open.
        if (enabled) {
            recorded.toSortedMap().forEach { (end, points) ->
                TextButton(onClick = { correcting = end }) { Text("Opponent, set ${end + 1}: $points  >") }
            }
        }
        correcting?.let { end ->
            var fixed by rememberSaveable(end) { mutableStateOf(recorded[end]?.toString().orEmpty()) }
            AlertDialog(
                onDismissRequest = { correcting = null },
                title = { Text("Opponent, set ${end + 1}") },
                text = { OutlinedTextField(fixed, { fixed = it.filter(Char::isDigit).take(2) }, label = { Text("Total") }) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            fixed.toIntOrNull()?.let { vm.setOpponentEndTotal(end, it) }
                            correcting = null
                        },
                        enabled = fixed.toIntOrNull() in 0..30,
                    ) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = { correcting = null }) { Text("Cancel") } },
            )
        }
        if (tied) {
            Text(
                when (shootOff) {
                    null -> "Shoot-off winner"
                    Winner.ATHLETE -> "Shoot-off won. Tap to change"
                    Winner.OPPONENT -> "Shoot-off lost. Tap to change"
                },
            )
            Row {
                TextButton(
                    onClick = { vm.setShootOffWinner(Winner.ATHLETE) },
                    enabled = enabled,
                ) {
                    Text("Athlete")
                }
                TextButton(
                    onClick = { vm.setShootOffWinner(Winner.OPPONENT) },
                    enabled = enabled,
                ) {
                    Text("Opponent")
                }
            }
        }
    }
}

@Composable
private fun CustomRoundDialog(
    onDismiss: () -> Unit,
    onStart: (String, Int, Int, Int, Int) -> Unit,
) {
    var n by rememberSaveable { mutableStateOf("Custom practice") }
    var d by rememberSaveable { mutableStateOf("18") }
    var f by rememberSaveable { mutableStateOf("40") }
    var a by rememberSaveable { mutableStateOf("3") }
    var e by rememberSaveable { mutableStateOf("10") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom practice") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(n, { n = it }, label = { Text("Name") })
                OutlinedTextField(
                    d,
                    { d = it.filter(Char::isDigit) },
                    label = { Text("Distance m") },
                )
                OutlinedTextField(f, { f = it.filter(Char::isDigit) }, label = { Text("Face cm") })
                OutlinedTextField(
                    a,
                    { a = it.filter(Char::isDigit) },
                    label = { Text("Arrows/end") },
                )
                OutlinedTextField(e, { e = it.filter(Char::isDigit) }, label = { Text("Ends") })
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onStart(n.ifBlank { "Custom practice" }, d.toInt(), f.toInt(), a.toInt(), e.toInt())
                },
                enabled = listOf(d, f, a, e).all { (it.toIntOrNull() ?: 0) > 0 },
            ) {
                Text("Start")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
