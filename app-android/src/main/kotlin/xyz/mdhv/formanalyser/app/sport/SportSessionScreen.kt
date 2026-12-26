package xyz.mdhv.formanalyser.app.sport

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.text.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Date
import xyz.mdhv.crocodyl.movement.MovementKind
import xyz.mdhv.crocodyl.session.MovementReview
import xyz.mdhv.crocodyl.session.SegmentKind
import xyz.mdhv.crocodyl.session.SessionDocument
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.ui.DayDialog
import xyz.mdhv.formanalyser.app.ui.DeleteWithQuestion
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleStepper

/** One screen for every sport: start, record, finish, look back. */
@Composable
fun SportSessionScreen(sport: Sport, openedId: String? = null, onBack: () -> Unit) {
    val vm: SportSessionViewModel = viewModel()
    val state by vm.state.collectAsState()
    var filming by rememberSaveable { mutableStateOf(false) }
    var finishing by rememberSaveable { mutableStateOf(false) }
    val kind = MovementText.kindFor(sport)
    LaunchedEffect(sport) { vm.open(sport) }
    LaunchedEffect(state.live == null) {
        if (state.live == null && state.ready) {
            finishing = false
            filming = false
        }
    }
    val live = state.live
    BackHandler(enabled = finishing && live != null) {
        finishing = false
        vm.keepGoing()
    }
    // The arrow does what the phone's own back does, so a film or a half-finished session asks first.
    val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    KeepScreenOn(live != null && !finishing)

    Scaffold(containerColor = Hyle.Background) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { back?.onBackPressed() ?: onBack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Hyle.OnBackground)
                }
                Text(sport.label, color = Hyle.OnBackground, style = MaterialTheme.typography.headlineMedium)
            }
            if (state.ready) {
                when {
                    live == null -> {
                        state.history.firstOrNull { it.entity.id == openedId }?.let { PastRow(vm, sport, it, startsOpen = true) }
                        Idle(vm, sport, state)
                    }
                    finishing -> Finish(vm, sport, live, state.saving) {
                        finishing = false
                        vm.keepGoing()
                    }
                    filming && kind != null -> {
                        val label = live.climb?.filmLabel()
                        fun comparable(r: MovementReview) = r.kind == kind.id && r.metrics.isNotEmpty() &&
                            (kind != MovementKind.CLIMB || (label != null && label.equals(r.label, ignoreCase = true)))
                        MovementReviewScreen(
                            kind,
                            live.id,
                            before = live.reviews.lastOrNull(::comparable)
                                ?: state.history.firstNotNullOfOrNull { p -> p.document.reviews.lastOrNull(::comparable) },
                            onKeep = { review, videoLost -> vm.addReview(review.copy(label = label), videoLost) },
                            onClose = { filming = false },
                        )
                    }
                    else -> Live(vm, sport, live, state, onFilm = { filming = true }) {
                        vm.pauseToFinish()
                        finishing = true
                    }
                }
                state.message?.let { Text(it, color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.bodyMedium) }
                if (live == null) History(vm, sport, state)
            }
        }
    }
}

// --- before a session ---

@Composable
private fun Idle(vm: SportSessionViewModel, sport: Sport, state: SportSessionState) {
    var first by rememberSaveable { mutableStateOf(SegmentKind.WARM_UP) }
    Column {
        Label("Start with", "Time is kept for each part of the session. Move between them as you go, in any order.")
        Choices(SegmentKind.entries, first, { it.label(sport) }) { first = it }
        MainButton("Start session", Modifier.fillMaxWidth().padding(top = 12.dp)) { vm.start(first) }
    }
    AddPast(vm)
    Recent28(sport, state.history)
    if (sport == Sport.CLIMBING) Projects(state.history)
}

/** For a session nobody timed. */
@Composable
private fun AddPast(vm: SportSessionViewModel) {
    var open by rememberSaveable { mutableStateOf(false) }
    if (!open) {
        QuietButton("Add a past session") { open = true }
        return
    }
    var daysAgo by rememberSaveable { mutableIntStateOf(0) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var minutes by rememberSaveable { mutableIntStateOf(60) }
    var effort by rememberSaveable { mutableStateOf<Int?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Label("When")
        val day = LocalDate.now().minusDays(daysAgo.toLong())
        QuietButton(if (daysAgo == 0) "Today  >" else "${day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))}  >") { choosing = true }
        if (choosing) DayDialog(day, last = LocalDate.now(), onClose = { choosing = false }) {
            daysAgo = ChronoUnit.DAYS.between(it, LocalDate.now()).toInt().coerceIn(0, 3650)
        }
        Label("How long")
        HyleStepper(minutes, { minutes = it }, 5..600, step = 5, suffix = " min")
        EffortAndNote(effort, { effort = it }, note, { note = it })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            QuietButton("Add") {
                vm.addPast(daysAgo, minutes, effort, note)
                open = false
            }
            QuietButton("Cancel") { open = false }
        }
    }
}

@Composable
private fun Projects(history: List<PastSession>) {
    val projects = SportTrends.projects(history.asReversed().map { it.document })
    if (projects.isEmpty()) return
    Column {
        Label("Your climbs", "Climbs you gave a name. The same name and grade is counted as the same climb.")
        projects.take(8).forEach { (name, value) -> Fact(name, value) }
    }
}

@Composable
private fun Recent28(sport: Sport, history: List<PastSession>) {
    val since = System.currentTimeMillis() - 28L * 24 * 60 * 60 * 1000
    val recent = history.filter { it.entity.startedAtEpochMs >= since }
    if (recent.isEmpty()) return
    val documents = recent.asReversed().map { it.document }
    val earlier = history.filter { it.entity.startedAtEpochMs < since }.asReversed().map { it.document }
    val lines = buildList {
        add(SportSummary.plural(recent.size, "session") to SportSummary.minutes(recent.sumOf { it.entity.durationSeconds }))
        addAll(SportTrends.lines(sport, documents, earlier))
    }
    Column {
        Label("Last 28 days")
        lines.forEach { (name, value) -> Fact(name, value) }
    }
}

@Composable
internal fun Fact(name: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(name, color = Hyle.OnBackground, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(value, color = Hyle.OnSurfaceDim, modifier = Modifier.weight(1.4f), style = MaterialTheme.typography.bodyLarge)
    }
}

// --- during a session ---

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Live(
    vm: SportSessionViewModel,
    sport: Sport,
    live: LiveSession,
    state: SportSessionState,
    onFilm: () -> Unit,
    onFinish: () -> Unit,
) {
    val now = rememberNow(!live.clock.isPaused)
    val total = SportSummary.clock(live.clock.totalMs(now))
    // The buttons go under the time where the two don't fit side by side.
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        BigFigure(total, "Session time $total", size = 40)
        Row {
            QuietButton(if (live.clock.isPaused) "Resume" else "Pause", onClick = vm::togglePause)
            QuietButton("Finish", onClick = onFinish)
        }
    }
    SegmentStrip(vm, sport, live, now)
    if (live.clock.current == SegmentKind.MAIN) {
        when (sport) {
            Sport.FENCING -> {
                val last = live.bouts.lastOrNull() ?: state.history.firstNotNullOfOrNull { it.document.bouts.lastOrNull() }
                FencingTools(vm, live, last?.weapon)
            }
            Sport.MUAY_THAI -> MuayThaiTools(vm, live)
            Sport.CLIMBING ->
                ClimbingTools(vm, live, state.history.asReversed().map { it.document.climbs })
            Sport.ARCHERY -> Text(
                "Film ends in Train and score rounds in Score. This keeps the time around them.",
                color = Hyle.OnSurfaceDim,
            )
        }
    } else {
        // A bout or a round left open in the main part keeps running, so say so here.
        if (live.bout != null || live.timer != null || live.climb != null) {
            QuietButton("Back to ${SegmentKind.MAIN.label(sport).lowercase()}") { vm.switchTo(SegmentKind.MAIN) }
        }
    }
    val kind = MovementText.kindFor(sport)
    if (kind != null && live.bout == null && live.timer == null) {
        QuietButton(if (live.climb != null) "Film this climb" else "Film ${MovementText.title(kind).lowercase()}", onClick = onFilm)
    }
    Records(live.counted, onChange = vm::setCounted)
    live.reviews.forEach { review -> FilmedReview(review) { vm.removeReview(review) } }
}

/** The parts of the session in order. Tapping one moves to it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SegmentStrip(vm: SportSessionViewModel, sport: Sport, live: LiveSession, now: Long) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SegmentKind.entries.forEachIndexed { index, kind ->
            val current = kind == live.clock.current
            val doneS = live.clock.done.filter { it.kind == kind.id }.sumOf { it.durationS }
            val ms = doneS * 1000L + if (current) live.clock.segmentMs(now) else 0L
            Row(
                Modifier.heightIn(min = 48.dp).clickable(role = Role.Tab) { vm.switchTo(kind) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (index > 0) Text(">", color = Hyle.InkFaint)
                Text(
                    kind.label(sport) + if (ms > 0) " ${SportSummary.clock(ms)}" else "",
                    color = if (current) Hyle.OnBackground else Hyle.OnSurfaceDim,
                    fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}

@Composable
private fun FilmedReview(review: MovementReview, canRemove: Boolean = true, onRemove: () -> Unit) {
    val title = MovementKind.fromId(review.kind)?.let(MovementText::title) ?: review.kind
    Column {
        Label("${review.label?.let { "$title / $it" } ?: title}, filmed for ${SportSummary.clock(review.seconds * 1000L)}")
        ReviewLines(review)
        if (canRemove) DeleteWithQuestion(
            "this film", if (review.clipId != null) "Its numbers go for good, and its video if it is on this phone." else "Its numbers go for good.", "Remove", onRemove,
        )
    }
}

// --- finishing ---

private const val LONG_PART_MIN = 180

@Composable
private fun Finish(vm: SportSessionViewModel, sport: Sport, live: LiveSession, saving: Boolean, onKeepGoing: () -> Unit) {
    var effort by rememberSaveable(live.id) { mutableStateOf<Int?>(null) }
    var note by rememberSaveable(live.id) { mutableStateOf("") }
    var discarding by rememberSaveable(live.id) { mutableStateOf(false) }
    val now = rememberNow(false)
    val document = live.toDocument(now, null)
    val seconds = document.segments.sumOf { it.durationS }

    Text(SportSummary.line(sport, document, seconds), color = Hyle.OnBackground, style = MaterialTheme.typography.titleLarge)
    Column {
        document.segments.forEach { s ->
            Fact(s.segmentKind?.label(sport) ?: s.kind, SportSummary.minutes(s.durationS))
        }
    }
    val partMinutes = (live.clock.segmentMs(now) / 60_000).toInt()
    val longPart by rememberSaveable(live.id) { mutableStateOf(partMinutes >= LONG_PART_MIN) }
    if (longPart) {
        Column {
            Label("${live.clock.current.label(sport)} ran for a long time. Was it left on? Set the real minutes.")
            HyleStepper(partMinutes, vm::setCurrentPartMinutes, 0..24 * 60, step = 15, suffix = " min")
        }
    }
    EffortAndNote(effort, { effort = it }, note, { note = it })
    MainButton(if (saving) "Saving" else "Save session", Modifier.fillMaxWidth(), enabled = !saving) { vm.save(effort, note) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        QuietButton("Keep going", enabled = !saving, onClick = onKeepGoing)
        if (discarding) QuietButton("Yes, discard it", enabled = !saving, onClick = vm::discard)
        else QuietButton("Discard", enabled = !saving) { discarding = true }
    }
}

@Composable
private fun EffortAndNote(effort: Int?, onEffort: (Int?) -> Unit, note: String, onNote: (String) -> Unit) {
    Column {
        Label(
            "How hard was the whole session?",
            "Optional. 1 is very light and 10 is the hardest you can imagine. Effort times minutes is how Crocodyl " +
                "compares training across sports.",
        )
        Choices((1..10).toList(), effort, { it.toString() }) { onEffort(if (effort == it) null else it) }
        OutlinedTextField(
            note,
            { onNote(it.take(LiveSession.MAX_NOTE)) },
            label = { Text("Note (optional)") },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
}

// --- looking back ---

@Composable
private fun History(vm: SportSessionViewModel, sport: Sport, state: SportSessionState) {
    if (state.deleted != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (state.deletedHasVideo) "Session deleted. Its video stays in Settings, Capture." else "Session deleted", color = Hyle.OnSurfaceDim, modifier = Modifier.weight(1f))
            QuietButton("Undo", onClick = vm::undoDelete)
        }
    }
    Column {
        Label("Sessions")
        if (state.history.isEmpty()) Text("Your sessions will be listed here.", color = Hyle.OnSurfaceDim)
        var shown by rememberSaveable { mutableIntStateOf(20) }
        state.history.take(shown).forEach { PastRow(vm, sport, it) }
        if (state.history.size > shown) QuietButton("Show more") { shown += 50 }
    }
}

@Composable
private fun PastRow(vm: SportSessionViewModel, sport: Sport, session: PastSession, startsOpen: Boolean = false) {
    var open by rememberSaveable(session.entity.id) { mutableStateOf(startsOpen) }
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(session.entity.startedAtEpochMs))
    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .clickable(onClickLabel = if (open) "Close" else "Open") { open = !open }
                .padding(vertical = 10.dp),
        ) {
            Text(session.entity.summary, color = Hyle.OnBackground, style = MaterialTheme.typography.bodyLarge)
            Text(
                "$date  /  ${SportSummary.minutes(session.entity.durationSeconds)}" +
                    (session.entity.perceivedEffortRpe?.let { "  /  Effort $it" } ?: ""),
                color = Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (open) PastDetails(vm, sport, session.document, session)
    }
}

@Composable
private fun PastDetails(vm: SportSessionViewModel, sport: Sport, document: SessionDocument, session: PastSession) {
    var changing by rememberSaveable(session.entity.id) { mutableStateOf(false) }
    if (changing) {
        ChangePast(vm, sport, session) { changing = false }
        return
    }
    Column(Modifier.padding(start = 12.dp, bottom = 12.dp)) {
        document.segments.forEach { s ->
            Fact(s.segmentKind?.label(sport) ?: s.kind, SportSummary.minutes(s.durationS))
        }
        Records(document.counted, addsTo = sport.takeIf { session.readable }) { vm.changeCounted(session, it) }
        document.reviews.forEach { review -> FilmedReview(review, session.readable) { vm.removeReview(session, review) } }
        document.note?.let { Text(it, color = Hyle.OnSurfaceDim, modifier = Modifier.padding(vertical = 8.dp)) }
        Row {
            if (session.readable) QuietButton("Change") { changing = true }
            QuietButton("Delete") { vm.delete(session) }
        }
    }
}

/** Time, effort and note. What was counted is corrected where it is listed. */
@Composable
private fun ChangePast(vm: SportSessionViewModel, sport: Sport, session: PastSession, onDone: () -> Unit) {
    val segments = session.document.segments
    var seconds by rememberSaveable { mutableStateOf(segments.map { it.durationS }) }
    var effort by rememberSaveable { mutableStateOf(session.entity.perceivedEffortRpe) }
    var note by rememberSaveable { mutableStateOf(session.document.note.orEmpty()) }
    val startedOn = remember(session.entity.id) {
        Instant.ofEpochMilli(session.entity.startedAtEpochMs).atZone(ZoneId.systemDefault()).toLocalDate()
    }
    var day by rememberSaveable { mutableStateOf(startedOn.toString()) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    if (choosing) DayDialog(LocalDate.parse(day), last = LocalDate.now(), onClose = { choosing = false }) { day = it.toString() }
    Column(Modifier.padding(start = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        QuietButton("${LocalDate.parse(day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))}  >") { choosing = true }
        segments.forEachIndexed { i, s ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(s.segmentKind?.label(sport) ?: s.kind, color = Hyle.OnBackground, modifier = Modifier.weight(1f))
                HyleStepper(
                    (seconds[i] + 30) / 60,
                    { m -> seconds = seconds.toMutableList().also { it[i] = m * 60 } },
                    1..24 * 60,
                    step = 5,
                    suffix = " min",
                )
            }
        }
        EffortAndNote(effort, { effort = it }, note, { note = it })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            QuietButton("Save changes") {
                vm.change(session, seconds, effort, note, ChronoUnit.DAYS.between(startedOn, LocalDate.parse(day)))
                onDone()
            }
            QuietButton("Cancel", onClick = onDone)
        }
    }
}
