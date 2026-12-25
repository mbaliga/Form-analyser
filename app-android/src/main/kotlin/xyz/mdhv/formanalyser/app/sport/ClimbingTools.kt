package xyz.mdhv.formanalyser.app.sport

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import xyz.mdhv.crocodyl.bouldering.Ascent
import xyz.mdhv.crocodyl.bouldering.BoulderStyle
import xyz.mdhv.crocodyl.bouldering.ClimbDiscipline
import xyz.mdhv.crocodyl.bouldering.ClimbStats
import xyz.mdhv.crocodyl.bouldering.GradeScale
import xyz.mdhv.crocodyl.session.ClimbRecord
import xyz.mdhv.formanalyser.app.ui.theme.Hyle

/** [earlier] is one list of climbs per past session, oldest first. */
@Composable
internal fun ClimbingTools(vm: SportSessionViewModel, live: LiveSession, earlier: List<List<ClimbRecord>>) {
    val climb = live.climb
    val projects = remember(earlier, live.climbs) { ClimbStats.projects(earlier + listOf(live.climbs)) }
    if (climb == null) ClimbSetup(vm, live.climbs.lastOrNull() ?: earlier.flatten().lastOrNull(), projects.filter { it.attemptsToSend == null })
    else ClimbScreen(vm, climb, projects.firstOrNull { ClimbStats.sameClimb(it.latest, climb.close("not_sent", null)) })
}

@Composable
private fun ClimbSetup(vm: SportSessionViewModel, last: ClimbRecord?, open: List<ClimbStats.Project>) {
    var disciplineId by rememberSaveable { mutableStateOf(last?.discipline ?: ClimbDiscipline.BOULDER.id) }
    val discipline = ClimbDiscipline.fromId(disciplineId) ?: ClimbDiscipline.BOULDER
    var scaleId by rememberSaveable { mutableStateOf(last?.gradeSystem ?: discipline.gradeScales.first().id) }
    val scale = GradeScale.fromId(scaleId)?.takeIf { it in discipline.gradeScales } ?: discipline.gradeScales.first()
    var grade by rememberSaveable { mutableStateOf(last?.grade ?: "") }
    var wallId by rememberSaveable { mutableStateOf(BoulderStyle.UNKNOWN.id) }
    var name by rememberSaveable { mutableStateOf("") }
    val ready = if (scale == GradeScale.OWN) grade.isNotBlank() else scale.rank(grade) != null

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (open.isNotEmpty()) {
            Label("Try again", "Climbs you named and have not sent yet.")
            Choices(open.take(6), null, { "${it.name} ${it.grade}" }) { p ->
                vm.startClimb(p.latest.discipline, p.latest.gradeSystem, p.latest.grade, p.latest.wall, p.name)
            }
        }
        Label("Climbing")
        Choices(ClimbDiscipline.entries, discipline, { it.label }) { disciplineId = it.id }
        Label("Grade", "Grades stay in the system you choose and are never converted. Pick Own for a gym's colours or circuits.")
        Choices(discipline.gradeScales, scale, { it.label }) {
            if (it != scale) grade = ""
            scaleId = it.id
        }
        if (scale == GradeScale.OWN) {
            OutlinedTextField(
                grade,
                { grade = it.take(24) },
                label = { Text("Grade or colour") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
        } else {
            GradeStrip(scale, grade) { grade = it }
        }
        Label("Wall")
        Choices(BoulderStyle.entries, BoulderStyle.entries.firstOrNull { it.id == wallId }, { it.label }) { wallId = it.id }
        OutlinedTextField(
            name,
            { name = it.take(SportSessionViewModel.MAX_CLIMB_NAME) },
            label = { Text("Name it to follow it over time (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        )
        MainButton("Start climb", Modifier.fillMaxWidth().padding(top = 12.dp), enabled = ready) {
            vm.startClimb(discipline.id, scale.id, grade, wallId, name)
        }
    }
}

@Composable
internal fun GradeStrip(scale: GradeScale, grade: String, onSelect: (String) -> Unit) {
    // One line, because the grades run in order. Opens near the grade climbed last.
    val scroll = rememberScrollState(((scale.rank(grade) ?: 0) - 2).coerceAtLeast(0) * GRADE_STEP_PX)
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        scale.grades.forEach { g ->
            Box(
                Modifier.selectable(g == grade, role = Role.RadioButton) { onSelect(g) }
                    .heightIn(min = 48.dp).widthIn(min = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    g,
                    color = if (g == grade) Hyle.OnBackground else Hyle.OnSurfaceDim,
                    fontWeight = if (g == grade) FontWeight.SemiBold else FontWeight.Normal,
                    textDecoration = if (g == grade) TextDecoration.Underline else null,
                    style = MaterialTheme.typography.titleLarge,
                )
            }
        }
    }
}

private const val GRADE_STEP_PX = 150

@Composable
private fun ClimbScreen(vm: SportSessionViewModel, climb: LiveClimb, before: ClimbStats.Project?) {
    val now = rememberNow(climb.attemptsAtMs.isNotEmpty())
    val discipline = ClimbDiscipline.fromId(climb.discipline) ?: ClimbDiscipline.BOULDER
    var sending by rememberSaveable(climb.id) { mutableStateOf(false) }
    val tries = climb.attemptsAtMs.size

    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BigFigure(climb.grade, "Grade ${climb.grade}", size = if (climb.grade.length > 6) 32 else 72)
        Text(
            listOfNotNull(
                climb.name.ifBlank { null },
                discipline.label,
                SportSummary.plural(tries, "attempt"),
                climb.attemptsAtMs.lastOrNull()?.let { "${SportSummary.clock(now - it)} since the last" },
            ).joinToString("  /  "),
            color = Hyle.OnSurfaceDim,
            style = MaterialTheme.typography.bodyMedium,
        )
        before?.let {
            val visits = if (it.visits == 1) "1 visit" else "${it.visits} visits"
            Text(
                "Before: ${SportSummary.plural(it.attempts, "attempt")} over $visits",
                color = Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (!sending) {
            MainButton("Attempt", Modifier.fillMaxWidth(), onClick = vm::attempt)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuietButton("Sent", Modifier.weight(1f)) {
                    val styles = styles(discipline, tries, before != null)
                    if (styles.size == 1) vm.closeClimb("sent", styles.single().id) else sending = true
                }
                if (discipline == ClimbDiscipline.BOULDER) {
                    QuietButton("Zone", Modifier.weight(1f)) { vm.closeClimb("zone", null) }
                }
                QuietButton("Not sent", Modifier.weight(1f)) { vm.closeClimb("not_sent", null) }
            }
            QuietButton(if (tries == 0) "Discard" else "Undo attempt") {
                if (tries == 0) vm.dropClimb() else vm.undoAttempt()
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                Label("How it went", "Onsight: first try, knowing nothing about it. Flash: first try, after seeing or hearing how it goes.")
                Choices(styles(discipline, tries, before != null), null, { it.label }) { vm.closeClimb("sent", it.id) }
                QuietButton("Back") { sending = false }
            }
        }
    }
}

/** A flash or onsight is only offered while it could still be true. */
private fun styles(discipline: ClimbDiscipline, tries: Int, triedBefore: Boolean): List<Ascent> =
    discipline.ascents.filter { !it.firstTry || (tries <= 1 && !triedBefore) }
