package xyz.mdhv.formanalyser.app.sport

import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.text.DateFormat
import java.util.Date
import xyz.mdhv.crocodyl.bouldering.ClimbStats
import xyz.mdhv.crocodyl.bouldering.GradeScale
import xyz.mdhv.crocodyl.fencing.FencingWeapon
import xyz.mdhv.crocodyl.movement.MovementKind
import xyz.mdhv.crocodyl.muaythai.MuayThaiRoundFocus
import xyz.mdhv.crocodyl.muaythai.Technique
import xyz.mdhv.crocodyl.session.BoutRecord
import xyz.mdhv.crocodyl.session.ClimbRecord
import xyz.mdhv.crocodyl.session.MovementReview
import xyz.mdhv.crocodyl.session.RoundRecord
import xyz.mdhv.crocodyl.session.SegmentKind
import xyz.mdhv.crocodyl.session.SessionDocument
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleStepper

/** One screen for every sport: start, record, finish, look back. */
@Composable
fun SportSessionScreen(sport: Sport, onBack: () -> Unit) {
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
    KeepScreenOn(live != null && !finishing)

    Scaffold(containerColor = Hyle.Background) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Hyle.OnBackground)
                }
                Text(sport.label, color = Hyle.OnBackground, style = MaterialTheme.typography.headlineMedium)
            }
            if (state.ready) {
                when {
                    live == null -> Idle(vm, sport, state)
                    finishing -> Finish(vm, sport, live, state.saving) {
                        finishing = false
                        vm.keepGoing()
                    }
                    filming && kind != null -> MovementReviewScreen(
                        kind,
                        before = live.reviews.lastOrNull { it.kind == kind.id }
                            ?: state.history.firstNotNullOfOrNull { p -> p.document.reviews.lastOrNull { it.kind == kind.id } },
                        onKeep = vm::addReview,
                        onClose = { filming = false },
                    )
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
        Label("Start with", "Time is kept for each part of the evening. Move between them as you go, in any order.")
        Choices(SegmentKind.entries, first, { it.label(sport) }) { first = it }
        MainButton("Start session", Modifier.fillMaxWidth().padding(top = 12.dp)) { vm.start(first) }
    }
    Recent28(sport, state.history)
}

@Composable
private fun Recent28(sport: Sport, history: List<PastSession>) {
    val since = System.currentTimeMillis() - 28L * 24 * 60 * 60 * 1000
    val recent = history.filter { it.entity.startedAtEpochMs >= since }
    if (recent.isEmpty()) return
    val documents = recent.map { it.document }
    val lines = buildList {
        add(SportSummary.plural(recent.size, "session") to SportSummary.minutes(recent.sumOf { it.entity.durationSeconds }))
        when (sport) {
            Sport.FENCING -> addAll(fencingLines(documents.flatMap { it.bouts }))
            Sport.MUAY_THAI -> documents.flatMap { it.rounds }.takeIf { it.isNotEmpty() }?.let { rounds ->
                add(SportSummary.plural(rounds.size, "round") to SportSummary.minutes(rounds.sumOf { it.workS }))
            }
            Sport.CLIMBING -> addAll(climbingLines(documents.flatMap { it.climbs }))
            Sport.ARCHERY -> Unit
        }
    }
    Column {
        Label("Last 28 days")
        lines.forEach { (name, value) -> Fact(name, value) }
    }
}

private fun fencingLines(bouts: List<BoutRecord>): List<Pair<String, String>> = buildList {
    val fenced = bouts.filter { it.fenced }
    FencingWeapon.entries.forEach { weapon ->
        val mine = fenced.filter { it.weapon == weapon.id }
        if (mine.isNotEmpty()) {
            val won = mine.count { it.winner == "me" }
            val lost = mine.count { it.winner == "them" }
            add(weapon.displayName to "$won won, $lost lost / touches ${mine.sumOf { it.myScore }} to ${mine.sumOf { it.theirScore }}")
        }
    }
    val scored = SportSummary.actionsScored(fenced, "me")
    if (scored.isNotEmpty()) add("You score with" to scored.take(3).joinToString(", ") { "${it.first} ${it.second}" })
    val against = SportSummary.actionsScored(fenced, "them")
    if (against.isNotEmpty()) add("Scored against you" to against.take(3).joinToString(", ") { "${it.first} ${it.second}" })
}

private fun climbingLines(climbs: List<ClimbRecord>): List<Pair<String, String>> =
    ClimbStats.byGrade(climbs).take(8).map { line ->
        val name = if (line.scale == GradeScale.OWN) line.grade else "${line.grade} ${line.scale.label}"
        name to "${line.sent} of ${line.climbs} sent / ${SportSummary.plural(line.attempts, "attempt")}"
    }

@Composable
internal fun Fact(name: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(name, color = Hyle.OnBackground, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(value, color = Hyle.OnSurfaceDim, modifier = Modifier.weight(1.4f), style = MaterialTheme.typography.bodyLarge)
    }
}

// --- during a session ---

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
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BigFigure(total, "Session time $total", Modifier.weight(1f), size = 40)
        QuietButton(if (live.clock.isPaused) "Go on" else "Pause", onClick = vm::togglePause)
        QuietButton("Finish", onClick = onFinish)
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
                ClimbingTools(vm, live, state.history.firstNotNullOfOrNull { it.document.climbs.lastOrNull() })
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
    if (kind != null && live.bout == null && live.timer == null && live.climb == null) {
        QuietButton("Film ${MovementText.title(kind).lowercase()}", onClick = onFilm)
    }
    Records(live.bouts, live.rounds, live.climbs)
    live.reviews.forEach { FilmedReview(it) }
}

/** The parts of the evening in order. Tapping one moves to it. */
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
private fun Records(bouts: List<BoutRecord>, rounds: List<RoundRecord>, climbs: List<ClimbRecord>) {
    if (bouts.isEmpty() && rounds.isEmpty() && climbs.isEmpty()) return
    Column {
        bouts.forEach { b ->
            val weapon = FencingWeapon.fromId(b.weapon)?.displayName ?: b.weapon
            val who = if (!b.fenced) "Refereed" else b.opponent ?: when (b.winner) {
                "me" -> "Won"
                "them" -> "Lost"
                else -> "Practice"
            }
            Fact("$weapon ${b.myScore} : ${b.theirScore}", who)
        }
        rounds.forEachIndexed { i, r ->
            val focus = MuayThaiRoundFocus.entries.firstOrNull { it.id == r.focus }?.label ?: r.focus
            val techniques = r.techniques.mapNotNull { Technique.fromId(it)?.label?.lowercase() }
            Fact("Round ${i + 1}  ${SportSummary.clock(r.workS * 1000L)}", (listOf(focus) + techniques).joinToString(", "))
        }
        climbs.forEach { c ->
            val result = when (c.result) {
                "sent" -> "Sent"
                "zone" -> "Zone"
                else -> "Not sent"
            }
            Fact(c.grade, "$result / ${SportSummary.plural(c.attempts, "attempt")}")
        }
    }
}

@Composable
private fun FilmedReview(review: MovementReview) {
    val title = MovementKind.fromId(review.kind)?.let(MovementText::title) ?: review.kind
    Column {
        Label("$title, filmed for ${SportSummary.clock(review.seconds * 1000L)}")
        ReviewLines(review)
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
    Column {
        Label(
            "How hard was the whole session?",
            "Optional. 1 is very light and 10 is the hardest you can imagine. Effort times minutes is how Crocodyl " +
                "compares training across sports.",
        )
        Choices((1..10).toList(), effort, { it.toString() }) { effort = if (effort == it) null else it }
        OutlinedTextField(
            note,
            { note = it.take(LiveSession.MAX_NOTE) },
            label = { Text("Note (optional)") },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
    MainButton(if (saving) "Saving" else "Save session", Modifier.fillMaxWidth(), enabled = !saving) { vm.save(effort, note) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        QuietButton("Keep going", enabled = !saving, onClick = onKeepGoing)
        if (discarding) QuietButton("Yes, discard it", enabled = !saving, onClick = vm::discard)
        else QuietButton("Discard", enabled = !saving) { discarding = true }
    }
}

// --- looking back ---

@Composable
private fun History(vm: SportSessionViewModel, sport: Sport, state: SportSessionState) {
    if (state.deleted != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Session deleted", color = Hyle.OnSurfaceDim, modifier = Modifier.weight(1f))
            QuietButton("Undo", onClick = vm::undoDelete)
        }
    }
    Column {
        Label("Sessions")
        if (state.history.isEmpty()) Text("Your sessions will be listed here.", color = Hyle.OnSurfaceDim)
        state.history.forEach { PastRow(vm, sport, it) }
    }
}

@Composable
private fun PastRow(vm: SportSessionViewModel, sport: Sport, session: PastSession) {
    var open by rememberSaveable(session.entity.id) { mutableStateOf(false) }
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
    Column(Modifier.padding(start = 12.dp, bottom = 12.dp)) {
        document.segments.forEach { s ->
            Fact(s.segmentKind?.label(sport) ?: s.kind, SportSummary.minutes(s.durationS))
        }
        Records(document.bouts, document.rounds, document.climbs)
        document.reviews.forEach { FilmedReview(it) }
        document.note?.let { Text(it, color = Hyle.OnSurfaceDim, modifier = Modifier.padding(vertical = 8.dp)) }
        QuietButton("Delete") { vm.delete(session) }
    }
}
