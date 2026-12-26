package xyz.mdhv.formanalyser.app.ui

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import xyz.mdhv.formanalyser.app.sport.SportSummary
import xyz.mdhv.formanalyser.app.SportSessionActivity
import xyz.mdhv.formanalyser.app.domain.ProgressViewModel
import xyz.mdhv.formanalyser.app.ui.components.TimeTrendLine
import xyz.mdhv.formanalyser.app.data.GoalEntity
import xyz.mdhv.formanalyser.app.data.TrainingPlanEntity
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleListRow
import xyz.mdhv.formanalyser.app.ui.theme.HyleSectionHeader
import xyz.mdhv.formanalyser.athlete.*
import xyz.mdhv.formanalyser.scoring.RoundPack
import xyz.mdhv.formanalyser.scoring.ScoringKind

@Composable
fun ProgressScreen(vm: ProgressViewModel, onClips: () -> Unit, onBody: () -> Unit) {
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.load() }
    val s by vm.state.collectAsState()
    val context = LocalContext.current
    var goalOpen by rememberSaveable { mutableStateOf(false) }
    var planOpen by rememberSaveable { mutableStateOf(false) }
    var interventionOpen by rememberSaveable { mutableStateOf(false) }
    var editGoal by remember { mutableStateOf<GoalEntity?>(null) }
    var editPlan by remember { mutableStateOf<TrainingPlanEntity?>(null) }
    if (s.loading) {
        Box(Modifier.fillMaxSize().padding(24.dp)) { CircularProgressIndicator() }
        return
    }
    // The rounds shot so far, latest first, then the ones the app knows. A match has no total to aim for.
    val goalRounds = remember(s.scorePoints) {
        s.scorePoints.sortedByDescending { it.atMs }.map { it.roundId to it.roundName } +
            RoundPack.builtIns.filter { it.scoringKind != ScoringKind.SET_MATCH }.map { it.id to it.name }
    }.distinctBy { it.first }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { ProgressHeader() }
        item {
            OutlinedButton(onClick = onBody, modifier = Modifier.fillMaxWidth()) {
                Text("Physical readiness and body history")
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.archer) MetricCard("Arrows · 28d", s.arrows28d.toString(), Modifier.weight(1f))
                MetricCard("Sessions · 28d", s.sessions28d.toString(), Modifier.weight(1f))
            }
        }
        items(s.practice28d, key = { it.sport.id }) { p ->
            HyleListRow(
                p.sport.label,
                subtitle = "${SportSummary.plural(p.sessions, "session")} / ${SportSummary.minutes(p.seconds)} in 28 days",
                onClick = { context.startActivity(SportSessionActivity.intent(context, p.sport)) },
            )
        }
        item { HyleListRow("Then and now", subtitle = "Two of your videos beside each other  >", onClick = onClips) }
        s.scoreSeries?.let { series ->
            item {
                val totals = series.points.map { it.total }
                SectionCard("Scores / ${series.roundName}") {
                    Text(
                        if (totals.size == 1) "${totals[0]} of ${series.max}"
                        else "${totals.size} rounds / average ${"%.0f".format(totals.average())} / best ${totals.max()} of ${series.max}",
                    )
                    if (totals.size > 1) {
                        TimeTrendLine(
                            series.points.takeLast(20).map { TimedValue(it.atMs, 100.0 * it.total / it.max.coerceAtLeast(1)) },
                            maxV = 100.0,
                        )
                    }
                }
            }
        }
        if (s.archer && s.scoreSeries == null) {
            item {
                SectionCard("Scores") {
                    Text("Finish a scored round to see it here.")
                }
            }
        }
        if (s.pbs.isNotEmpty()) {
            item { HyleSectionHeader("Personal bests") }
            items(s.pbs) { pb ->
                HyleListRow(pb.roundName, trailing = { Text("${pb.score}/${pb.max}") })
            }
        }
        s.formTrend?.let { t ->
            item {
                SectionCard("Form repeatability") {
                    Text("${"%.1f".format(t.lastValue)} / 100")
                    Text(
                        "How little your measured form varied from shot to shot. It says nothing about whether the form is right.",
                        color = Hyle.OnSurfaceDim,
                    )
                    TimeTrendLine(
                        s.formPoints.takeLast(20).map { TimedValue(it.atMs, it.stability) }
                    )
                }
            }
        }
        if (s.archer && s.formTrend == null) {
            item {
                SectionCard("Form repeatability") {
                    Text("No comparable capture series yet.")
                    Text(
                        "Record more sessions with usable pose data to see repeatability here.",
                        color = Hyle.OnSurfaceDim,
                    )
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                HyleSectionHeader("Goals", modifier = Modifier.weight(1f))
                TextButton(onClick = { goalOpen = true }) { Text("+ Goal") }
            }
        }
        if (s.goals.isEmpty())
            item {
                Text(
                    "No goals yet. Goals are evaluated against your recorded evidence, not synthetic projections.",
                    color = Hyle.OnSurfaceDim,
                )
            }
        else items(s.goals, key = { it.entity.id }) { g -> GoalRow(g, vm, goalRounds.toMap()) { editGoal = g.entity } }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                HyleSectionHeader("Training plans", modifier = Modifier.weight(1f))
                TextButton(onClick = { planOpen = true }) { Text("+ Plan") }
            }
        }
        items(s.plans, key = { it.id }) { p ->
            HyleListRow(
                p.title,
                subtitle = "${p.phase} · ${p.focus}" +
                    (p.weeklyArrowTarget?.let { " · ${s.arrowsThisWeek} of $it arrows this week" } ?: ""),
                onClick = { editPlan = p },
            )
        }
        if (s.archer) item {
            HyleSectionHeader("Equipment context")
            Text(
                "Descriptive only: different rounds, weather and training states are confounders. This is not causal equipment attribution.",
                color = Hyle.OnSurfaceDim,
            )
        }
        items(s.equipmentContext, key = { it.rigId }) { r ->
            HyleListRow(
                r.rigName,
                subtitle = "${r.rounds} complete rounds",
                trailing = { Text("${"%.1f".format(r.averagePercent)}%") },
            )
        }
        if (s.archer && s.equipmentContext.isEmpty()) {
            item {
                Text(
                    "Log complete rounds with an active rig to compare descriptive equipment context.",
                    color = Hyle.OnSurfaceDim,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                HyleSectionHeader("Interventions", modifier = Modifier.weight(1f))
                TextButton(onClick = { interventionOpen = true }) { Text("+ Change") }
            }
        }
        items(s.interventions, key = { it.id }) { i ->
            HyleListRow(
                i.title,
                subtitle = i.kind + (i.note?.let { " · $it" } ?: ""),
                trailing = {
                    DeleteWithQuestion(i.title) { vm.deleteIntervention(i.id) }
                },
            )
        }
        if (s.missingEvidence.isNotEmpty())
            item {
                SectionCard("Evidence gaps") {
                    s.missingEvidence.forEach { Text("• $it", color = Hyle.OnSurfaceDim) }
                }
            }
    }
    s.error?.let { message ->
        AlertDialog(
            onDismissRequest = vm::clearError,
            title = { Text("Progress") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = vm::clearError) { Text("OK") } },
        )
    }
    if (goalOpen)
        GoalDialog(
            onDismiss = { goalOpen = false },
            shoots = s.archer,
            rounds = goalRounds,
            onSave = { m, t, v, u, d, a, round ->
                goalOpen = false
                vm.saveGoal(m, t, v, u, d, a, scopeKey = round)
            },
        )
    editGoal?.let { goal ->
        EditGoalDialog(goal, onDismiss = { editGoal = null }) { title, target, unit ->
            editGoal = null
            vm.editGoal(goal, title, target, unit)
        }
    }
    if (planOpen || editPlan != null) {
        val existing = editPlan
        val close = {
            planOpen = false
            editPlan = null
        }
        PlanDialog(
            existing,
            onDismiss = close,
            onEnd = existing?.let { plan -> { close(); vm.endPlan(plan.id) } },
            onSave = { t, p, f, w, r ->
                close()
                vm.savePlan(existing, t, p, f, w, r)
            },
        )
    }
    if (interventionOpen)
        InterventionDialog(
            onDismiss = { interventionOpen = false },
            onSave = { k, t, n ->
                interventionOpen = false
                vm.addIntervention(k, t, n)
            },
        )
}

@Composable
private fun ProgressHeader() {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 144.dp).clip(RoundedCornerShape(26.dp))
            .background(
                Brush.linearGradient(listOf(Color(0xff211b2b), Color(0xff111814), Color(0xff101015)))
            )
            .border(1.dp, Hyle.HairlineStrong, RoundedCornerShape(26.dp)),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width * .88f, size.height * .5f)
            listOf(.78f, .56f, .34f, .13f).forEachIndexed { index, fraction ->
                drawCircle(
                    color = if (index == 3) Hyle.RadiumGreen.copy(alpha = .28f)
                    else Hyle.Accent.copy(alpha = .17f - index * .025f),
                    radius = size.height * fraction,
                    center = center,
                    style = Stroke(if (index == 3) 2.5f else 1.5f),
                )
            }
            drawLine(
                Hyle.OnBackground.copy(alpha = .3f),
                Offset(center.x - 75f, center.y + 56f),
                Offset(center.x + 28f, center.y - 44f),
                2f,
            )
        }
        Column(
            Modifier.fillMaxWidth(.76f).padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("THE LONG VIEW  /  LOCAL EVIDENCE", color = Hyle.RadiumGreen, style = MaterialTheme.typography.labelSmall)
            Text(
                "Training, in context",
                color = Hyle.OnBackground,
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                "Understand what changes performance. No projections, no causal shortcuts.",
                color = Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier) {
    Card(
        modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Hyle.Surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, Hyle.Hairline),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = MaterialTheme.typography.headlineMedium, color = Hyle.OnBackground)
            Text(label.uppercase(), color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Hyle.Surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, Hyle.Hairline),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun GoalRow(g: ProgressViewModel.GoalCard, vm: ProgressViewModel, rounds: Map<String, String>, onEdit: () -> Unit) {
    val p = g.progress
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(g.entity.title)
                Text(
                    if (g.entity.state == GoalState.PAUSED.name) "Paused"
                    else if (p.achieved) "Achieved"
                    else
                        p.currentValue?.let { "${"%.1f".format(it)} / ${g.entity.targetValue}" }
                            ?: "No evidence"
                )
            }
            p.progressFraction?.takeIf { g.entity.state != GoalState.PAUSED.name }?.let {
                LinearProgressIndicator(
                    progress = { it.toFloat() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(
                GoalMetric.valueOf(g.entity.metric).label +
                    if (!g.entity.metric.isPerRound()) "" else " · " + (g.entity.scopeKey?.let { rounds[it] ?: it } ?: "any round"),
                color = Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.bodySmall,
            )
            Row {
                when (g.entity.state) {
                    GoalState.ACTIVE.name ->
                        TextButton(onClick = { vm.setGoalState(g.entity.id, GoalState.PAUSED) }) { Text("Pause") }
                    GoalState.PAUSED.name ->
                        TextButton(onClick = { vm.setGoalState(g.entity.id, GoalState.ACTIVE) }) { Text("Resume") }
                }
                TextButton(onClick = onEdit) { Text("Edit") }
                DeleteWithQuestion("this goal", "Your training stays.") { vm.setGoalState(g.entity.id, GoalState.ARCHIVED) }
            }
        }
    }
}

private val GoalMetric.label get() = when (this) {
    GoalMetric.ROUND_TOTAL -> "Round score"
    GoalMetric.ARROW_AVERAGE -> "Average arrow"
    GoalMetric.VOLUME_ARROWS -> "Arrows shot"
    GoalMetric.FORM_STABILITY -> "Steady form"
    GoalMetric.TRAINING_SESSIONS -> "Training sessions"
    GoalMetric.PHYSIO_ADHERENCE -> "Physio done"
}

private val GoalMetric.unit get() = when (this) {
    GoalMetric.ROUND_TOTAL, GoalMetric.ARROW_AVERAGE, GoalMetric.FORM_STABILITY -> "pts"
    GoalMetric.VOLUME_ARROWS -> "arrows"
    GoalMetric.TRAINING_SESSIONS -> "sessions"
    GoalMetric.PHYSIO_ADHERENCE -> "%"
}

/** Scores of different rounds do not compare, so a goal on one names it. */
private fun String.isPerRound() = this == GoalMetric.ROUND_TOTAL.name || this == GoalMetric.ARROW_AVERAGE.name

private fun signed(v: Double) = (if (v >= 0) "+" else "") + "%.1f".format(v)

@Composable
private fun EditGoalDialog(goal: GoalEntity, onDismiss: () -> Unit, onSave: (String, Double, String) -> Unit) {
    var title by rememberSaveable { mutableStateOf(goal.title) }
    var target by rememberSaveable { mutableStateOf(goal.targetValue.toString().removeSuffix(".0")) }
    var unit by rememberSaveable { mutableStateOf(goal.unit) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit goal") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Goal") })
                OutlinedTextField(
                    target,
                    { target = it.replace(',', '.') },
                    label = { Text("Target") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(unit, { unit = it }, label = { Text("Unit") })
            }
        },
        confirmButton = {
            Button(
                onClick = { target.toDoubleOrNull()?.let { onSave(title, it, unit) } },
                enabled = target.toDoubleOrNull() != null,
            ) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun GoalDialog(
    shoots: Boolean,
    rounds: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onSave: (GoalMetric, String, Double, String, GoalDirection, GoalAggregation, String?) -> Unit,
) {
    var round by rememberSaveable { mutableStateOf(rounds.firstOrNull()?.first) }
    val metrics = GoalMetric.entries.filter { shoots || it == GoalMetric.TRAINING_SESSIONS || it == GoalMetric.PHYSIO_ADHERENCE }
    var metric by rememberSaveable { mutableStateOf(metrics.first()) }
    var title by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf(metrics.first().unit) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New goal") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("Metric")
                metrics.forEach { m ->
                    FilterChip(
                        metric == m,
                        { metric = m; unit = m.unit },
                        label = { Text(m.label) },
                    )
                }
                if (metric.name.isPerRound()) {
                    Text("Round")
                    rounds.forEach { (id, name) ->
                        FilterChip(round == id, { round = id }, label = { Text(name) })
                    }
                }
                OutlinedTextField(title, { title = it }, label = { Text("Goal") })
                OutlinedTextField(
                    target,
                    { target = it.replace(',', '.') },
                    label = { Text("Target") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(unit, { unit = it }, label = { Text("Unit") })
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        metric,
                        title,
                        target.toDoubleOrNull() ?: 0.0,
                        unit,
                        GoalDirection.AT_LEAST,
                        when (metric) {
                            GoalMetric.VOLUME_ARROWS,
                            GoalMetric.TRAINING_SESSIONS -> GoalAggregation.SUM
                            GoalMetric.ROUND_TOTAL -> GoalAggregation.MAX
                            else -> GoalAggregation.LATEST
                        },
                        round.takeIf { metric.name.isPerRound() },
                    )
                },
                enabled = target.toDoubleOrNull() != null,
            ) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PlanDialog(
    existing: TrainingPlanEntity?,
    onDismiss: () -> Unit,
    onEnd: (() -> Unit)?,
    onSave: (String, String, String, Int?, String?) -> Unit,
) {
    var t by rememberSaveable { mutableStateOf(existing?.title.orEmpty()) }
    var p by rememberSaveable { mutableStateOf(existing?.phase ?: "BUILD") }
    var f by rememberSaveable { mutableStateOf(existing?.focus.orEmpty()) }
    var w by rememberSaveable { mutableStateOf(existing?.weeklyArrowTarget?.toString().orEmpty()) }
    var r by rememberSaveable { mutableStateOf(existing?.recoveryNotes.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Training plan") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(t, { t = it }, label = { Text("Title") })
                OutlinedTextField(p, { p = it }, label = { Text("Phase") })
                OutlinedTextField(f, { f = it }, label = { Text("Focus") })
                OutlinedTextField(
                    w,
                    { w = it.filter(Char::isDigit) },
                    label = { Text("Arrows/week") },
                )
                OutlinedTextField(r, { r = it }, label = { Text("Recovery notes") })
            }
        },
        confirmButton = {
            Button(onClick = { onSave(t, p, f, w.toIntOrNull(), r) }) { Text("Save") }
        },
        dismissButton = {
            Row {
                onEnd?.let { TextButton(onClick = it) { Text("End plan", color = Hyle.Danger) } }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun InterventionDialog(onDismiss: () -> Unit, onSave: (String, String, String?) -> Unit) {
    var k by rememberSaveable { mutableStateOf("EQUIPMENT") }
    var t by rememberSaveable { mutableStateOf("") }
    var n by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record change") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(k, { k = it }, label = { Text("Kind") })
                OutlinedTextField(t, { t = it }, label = { Text("Title") })
                OutlinedTextField(n, { n = it }, label = { Text("Note") })
            }
        },
        confirmButton = { Button(onClick = { onSave(k, t, n) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
