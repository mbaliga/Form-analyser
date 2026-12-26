package xyz.mdhv.formanalyser.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale
import xyz.mdhv.formanalyser.app.domain.WaterLog
import xyz.mdhv.formanalyser.app.domain.WellnessViewModel
import xyz.mdhv.formanalyser.app.sport.Choices
import xyz.mdhv.formanalyser.app.sport.Label
import xyz.mdhv.formanalyser.app.sport.MainButton
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleSectionHeader
import xyz.mdhv.formanalyser.app.ui.theme.HyleStepper

/** Chooses a day up to today. */
@Composable
internal fun PastDay(day: LocalDate, first: LocalDate? = null, onDay: (LocalDate) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val today = LocalDate.now()
    TextButton(onClick = { choosing = true }) {
        Text((if (day == today) "Today" else day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))) + "  >")
    }
    if (choosing) DayDialog(day, last = today, first = first, onClose = { choosing = false }, onDay = onDay)
}

/** Each tap adds a drink, so there is nothing to save. */
@Composable
internal fun WaterForm(vm: WellnessViewModel) {
    val drinks by vm.water.collectAsState()
    val goal by vm.waterGoal.collectAsState(0)
    // Null follows the calendar, so a screen left open past midnight means the new day.
    var day by rememberSaveable { mutableStateOf<String?>(null) }
    var other by rememberSaveable { mutableIntStateOf(750) }
    var setting by rememberSaveable { mutableStateOf(false) }
    val date = day?.let(LocalDate::parse) ?: LocalDate.now()
    val mine = WaterLog.on(drinks, date)
    val total = mine.sumOf { it.ml }

    PastDay(date) { picked -> day = picked.takeIf { it != LocalDate.now() }?.toString() }
    Text(
        "$total ml" + if (goal > 0) "  /  $goal" else "",
        style = MaterialTheme.typography.headlineMedium,
        color = Hyle.OnBackground,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(250, 330, 500).forEach { ml -> TextButton(onClick = { vm.logWater(ml, day?.let(LocalDate::parse) ?: LocalDate.now()) }) { Text("+ $ml ml") } }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        HyleStepper(other, { other = it }, 50..3000, step = 50, suffix = " ml")
        TextButton(onClick = { vm.logWater(other, day?.let(LocalDate::parse) ?: LocalDate.now()) }) { Text("+ Add") }
    }
    if (setting) {
        Label("Your goal for a day", "Only you know what suits you, so Crocodyl suggests no number. 0 means no goal.")
        HyleStepper(goal, { vm.setWaterGoal(it) }, 0..10_000, step = 250, suffix = " ml")
    } else {
        TextButton(onClick = { setting = true }) { Text(if (goal > 0) "Change the goal  >" else "Set a goal  >") }
    }

    val week = WaterLog.week(drinks, LocalDate.now())
    if (week.any { it.second > 0 }) {
        HyleSectionHeader("Last 7 days")
        val most = maxOf(week.maxOf { it.second }, goal, 1)
        week.forEach { (d, ml) ->
            val name = d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault())
            Row(
                Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "$name, $ml ml" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(name, Modifier.width(44.dp), color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.bodyMedium)
                Box(Modifier.weight(1f)) {
                    Box(Modifier.fillMaxWidth(ml / most.toFloat()).height(4.dp).background(Hyle.RadiumGreen))
                }
                Text("$ml ml", color = Hyle.OnBackground, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    if (mine.isNotEmpty()) {
        HyleSectionHeader("Drinks that day")
        mine.forEach { drink ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    // A drink added to an earlier day has no hour of its own.
                    if (date == LocalDate.now()) "${drink.ml} ml  /  ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(drink.ts))}"
                    else "${drink.ml} ml",
                    Modifier.weight(1f),
                    color = Hyle.OnBackground,
                )
                TextButton(onClick = { vm.deleteWater(drink.id) }) { Text("Take back", color = Hyle.OnSurfaceDim) }
            }
        }
    }
}

internal val EXERCISES = listOf("Strength", "Running", "Cycling", "Swimming", "Conditioning", "Mobility", "Other")

@Composable
internal fun ExerciseForm(vm: WellnessViewModel, onDone: () -> Unit) {
    var kind by rememberSaveable { mutableStateOf(EXERCISES.first()) }
    var minutes by rememberSaveable { mutableIntStateOf(45) }
    var effort by rememberSaveable { mutableStateOf<Int?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableStateOf<String?>(null) }
    Label("Training beside your sport", "Time your sport itself from Home, so that nothing is counted twice.")
    if (vm.entries.collectAsState().value.none { it.kind == WellnessViewModel.EntryKind.EXERCISE }) Text(
        "If you did this before too, add the last few weeks. Otherwise your training looks like it jumped.",
        color = Hyle.OnSurfaceDim,
    )
    Choices(EXERCISES, kind, { it }) { kind = it }
    HyleStepper(minutes, { minutes = it }, 5..600, step = 5, suffix = " min")
    Label("How hard was it?", "1 is very light and 10 is the hardest you can imagine. Effort times minutes joins your training load.")
    Choices((1..10).toList(), effort, { it.toString() }) { effort = it }
    PastDay(day?.let(LocalDate::parse) ?: LocalDate.now()) { picked -> day = picked.takeIf { it != LocalDate.now() }?.toString() }
    OutlinedTextField(note, { note = it.take(200) }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())
    var saving by remember { mutableStateOf(false) }
    MainButton("Save", Modifier.fillMaxWidth(), enabled = effort != null && !saving) {
        effort?.takeUnless { saving }?.let {
            saving = true
            vm.logExercise(kind, minutes, it, note, day?.let(LocalDate::parse) ?: LocalDate.now())
            onDone()
        }
    }
    if (effort == null) Text("Choose how hard it was to save it.", color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.bodyMedium)
}
