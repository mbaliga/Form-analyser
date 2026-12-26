package xyz.mdhv.formanalyser.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.data.PlannedSessionEntity
import xyz.mdhv.formanalyser.app.domain.PlanDraft
import xyz.mdhv.formanalyser.app.domain.PlanViewModel
import xyz.mdhv.formanalyser.app.sport.Choices
import xyz.mdhv.formanalyser.app.sport.Label
import xyz.mdhv.formanalyser.app.sport.MainButton
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleListRow
import xyz.mdhv.formanalyser.app.ui.theme.HyleSectionHeader
import xyz.mdhv.formanalyser.app.ui.theme.HyleStepper
import xyz.mdhv.formanalyser.wellness.RunUp
import xyz.mdhv.formanalyser.wellness.RunUpWeek

private val shortDay = DateTimeFormatter.ofPattern("d MMM")

internal fun planWhen(plan: PlannedSessionEntity, today: LocalDate): String =
    RunUp.phrase(RunUp.daysLeft(LocalDate.parse(plan.date), today))

/** What is planned from today on, with the weeks that lead up to the next competition in each sport. */
@Composable
internal fun ComingUp(plans: PlanViewModel.Plans, onOpen: (PlannedSessionEntity) -> Unit) {
    HyleSectionHeader("Coming up")
    if (plans.coming.isEmpty()) {
        Text("Nothing planned. Add a practice or a competition with + Plan.", color = Hyle.OnSurfaceDim)
        return
    }
    val competitions = plans.coming.filter { it.isCompetition }
    val practices = plans.coming.filterNot { it.isCompetition }
    var all by rememberSaveable { mutableStateOf(false) }
    competitions.forEach { plan ->
        PlanRow(plan, plans.today, onOpen)
        plans.runUps[plan.id]?.let { RunUpWeeks(it, plans.today, LocalDate.parse(plan.date)) }
    }
    practices.take(if (all) practices.size else 4).forEach { PlanRow(it, plans.today, onOpen) }
    if (!all && practices.size > 4) TextButton(onClick = { all = true }) { Text("Show all ${practices.size} practices") }
}

@Composable
internal fun PlanRow(plan: PlannedSessionEntity, today: LocalDate, onOpen: (PlannedSessionEntity) -> Unit) {
    val day = LocalDate.parse(plan.date)
    HyleListRow(
        plan.title,
        subtitle = listOfNotNull(
            day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
            planWhen(plan, today).takeIf { day >= today },
            Sport.fromId(plan.sportId)?.label,
            plan.place,
        ).joinToString(" / ") + "  >",
        onClick = { onOpen(plan) },
    )
}

@Composable
private fun RunUpWeeks(weeks: List<RunUpWeek>, today: LocalDate, competition: LocalDate) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Label(
            "The weeks before it",
            "● is a day you trained this sport, ◇ a practice still ahead and ○ one that passed. Training that you didn't plan counts too.",
        )
        weeks.forEach { week ->
            val name = if (today >= week.start && today < week.start.plusWeeks(1)) "This week" else "From ${week.start.format(shortDay)}"
            Row(
                Modifier.fillMaxWidth().clearAndSetSemantics {
                    contentDescription = "$name, ${week.done} done, ${week.ahead} ahead, ${week.missed} passed"
                },
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(name, color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.bodyMedium)
                Text(
                    runUpMarks(week).ifEmpty { "nothing" },
                    color = if (week.done + week.ahead > 0) Hyle.RadiumGreen else Hyle.OnSurfaceDim,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (weeks.last().start.plusWeeks(1) <= competition) Text(
            "The later weeks show up as they come closer.",
            color = Hyle.OnSurfaceDim,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

internal fun runUpMarks(week: RunUpWeek): String =
    ("●".repeat(week.done) + "○".repeat(week.missed) + "◇".repeat(week.ahead)).chunked(1).joinToString(" ")

/** Adds a practice or a competition, or changes [old]. */
@Composable
internal fun PlanForm(
    old: PlannedSessionEntity?,
    firstDay: LocalDate,
    sports: List<Sport>,
    onSave: (PlanDraft) -> Unit,
    onDelete: (laterToo: Boolean) -> Unit,
    onClose: () -> Unit,
    onForm: () -> Unit,
) {
    var competition by rememberSaveable { mutableStateOf(old?.isCompetition ?: false) }
    var sportId by rememberSaveable { mutableStateOf(old?.sportId ?: sports.first().id) }
    var title by rememberSaveable { mutableStateOf(old?.title.orEmpty()) }
    var day by rememberSaveable { mutableStateOf(old?.date ?: firstDay.toString()) }
    var place by rememberSaveable { mutableStateOf(old?.place.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(old?.note.orEmpty()) }
    var weeks by rememberSaveable { mutableIntStateOf(1) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var saving by rememberSaveable { mutableStateOf(false) }
    val sport = Sport.fromId(sportId) ?: sports.first()
    val changed = title != old?.title.orEmpty() || place != old?.place.orEmpty() || note != old?.note.orEmpty() ||
        (old == null && (weeks > 1 || day != firstDay.toString())) ||
        (old != null && (day != old.date || sportId != old.sportId || competition != old.isCompetition))
    val leave = rememberDiscardGuard(changed && !saving, onClose)

    Text(if (old == null) "Plan" else "Change the plan", style = MaterialTheme.typography.headlineMedium, color = Hyle.OnBackground)
    if (old?.isCompetition == true && LocalDate.parse(old.date) >= LocalDate.now() && !changed) TextButton(onClick = onForm) { Text("Fill in an entry form  >") }
    Choices(listOf(false, true), competition, { if (it) "Competition" else "Practice" }) { competition = it }
    if (sports.size > 1 || sport !in sports) {
        Label("Sport")
        Choices((sports + sport).distinct(), sport, { it.label }) { sportId = it.id }
    }
    OutlinedTextField(
        title,
        { title = it.take(80) },
        label = { Text(if (competition) "Name of the competition" else "What you'll do") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    TextButton(onClick = { choosing = true }) {
        Text(LocalDate.parse(day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)) + "  >")
    }
    if (choosing) DayDialog(LocalDate.parse(day), first = LocalDate.now().takeIf { old == null }, onClose = { choosing = false }) { day = it.toString() }
    if (old?.seriesId != null) Text("It repeats every week. A change here is for this one only.", color = Hyle.OnSurfaceDim)
    if (old == null && !competition) {
        Label("Weeks in a row")
        HyleStepper(weeks, { weeks = it }, 1..52)
    }
    OutlinedTextField(
        place,
        { place = it.take(80) },
        label = { Text("Place") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(note, { note = it.take(500) }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())
    MainButton("Save", Modifier.fillMaxWidth(), enabled = !saving && (!competition || title.isNotBlank())) {
        saving = true
        onSave(PlanDraft(competition, sport, title, LocalDate.parse(day), place, note, weeks))
    }
    if (competition && title.isBlank()) Text("Name the competition to save it.", color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.bodyMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = leave) { Text("Cancel") }
        if (old != null) DeletePlan(old, onDelete)
    }
}

@Composable
private fun DeletePlan(plan: PlannedSessionEntity, onDelete: (laterToo: Boolean) -> Unit) {
    if (plan.seriesId == null) return DeleteWithQuestion(plan.title) { onDelete(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { asking = true }) { Text("Delete", color = Hyle.Danger) }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Delete ${plan.title}?") },
        text = { Text("It repeats every week. What you delete can't be brought back.") },
        confirmButton = {
            Column {
                TextButton(onClick = { asking = false; onDelete(false) }) { Text("Only this one", color = Hyle.Danger) }
                TextButton(onClick = { asking = false; onDelete(true) }) { Text("This and the later ones", color = Hyle.Danger) }
            }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Keep it") } },
    )
}
