package xyz.mdhv.formanalyser.app.ui

import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.Instant
import java.util.Date
import xyz.mdhv.formanalyser.app.domain.WellnessViewModel
import xyz.mdhv.formanalyser.app.domain.WellnessViewModel.EntryKind
import xyz.mdhv.formanalyser.app.ui.components.BodyAtlasCanvas
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleChipFlow
import xyz.mdhv.formanalyser.app.ui.theme.HyleFiveScale
import xyz.mdhv.formanalyser.app.ui.theme.HyleListRow
import xyz.mdhv.formanalyser.app.ui.theme.HyleSectionHeader
import xyz.mdhv.formanalyser.app.ui.theme.HyleSegmented
import xyz.mdhv.formanalyser.app.ui.theme.HyleStepper
import xyz.mdhv.formanalyser.body.BodyFace

private enum class LogType(val label: String, val privateClass: Boolean = false) {
    CHECKIN("Wellness check-in"),
    WATER("Water"),
    EXERCISE("Exercise"),
    REST("Rest day"),
    MOOD("Mood", privateClass = true),
    LIFE("Life event", privateClass = true),
    CYCLE("Cycle", privateClass = true),
    MEDICATION("Medication"),
    EVENT("Event"),
}

/** The single "+ Log" surface (Phase 2 §D). One sheet per type, one decision per row. */
@Composable
fun LogScreen(vm: WellnessViewModel, cycleEnabled: Boolean, onDone: () -> Unit) {
    LaunchedEffect(Unit) { vm.load() }
    var picked by rememberSaveable { mutableStateOf<LogType?>(null) }
    // Going back to the types keeps what was typed, for when the form is opened again.
    val forms = rememberSaveableStateHolder()
    BackHandler(enabled = picked != null) { picked = null }
    val hiatusOffer by vm.hiatusOfferFor.collectAsState()
    val recent by vm.recentCheckins.collectAsState()

    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Log", style = MaterialTheme.typography.headlineMedium, color = Hyle.OnBackground)
        if (picked == null) {
            LogType.entries
                .filter { it != LogType.CYCLE || cycleEnabled }
                .forEach { t ->
                    HyleListRow(
                        title = t.label,
                        subtitle =
                            if (t.privateClass) "private — never leaves this device by default"
                            else null,
                        onClick = { picked = t },
                    )
                }
            // Log is where check-ins are made and the only surface that lists them, so it is where
            // one logged in the wrong state has to be takeable back. Two weeks is the window the
            // streak and readiness actually read; older entries stop mattering.
            if (recent.isNotEmpty()) {
                HyleSectionHeader("Last two weeks")
                recent.take(8).forEach { c ->
                    HyleListRow(
                        title =
                            "${DateFormat.getDateInstance(DateFormat.SHORT).format(Date(c.ts))} · ${c.kind.lowercase()}",
                        subtitle =
                            if (c.skipped) "skipped"
                            else
                                listOfNotNull(
                                        c.energy?.let { "energy $it" },
                                        c.sleep?.let { "sleep $it" },
                                        c.rpe?.let { "RPE ${it.toInt()}" },
                                    )
                                    .joinToString(" · ")
                                    .ifEmpty { null },
                        trailing = {
                            DeleteWithQuestion("this check-in", "Settings, Data can bring it back.") { vm.deleteCheckin(c.id) }
                        },
                    )
                }
            }
        } else {
            val open = picked
            forms.SaveableStateProvider(open?.name.orEmpty()) {
            when (open) {
                LogType.CHECKIN -> CheckinForm(vm, onDone)
                LogType.WATER -> WaterForm(vm)
                LogType.EXERCISE -> ExerciseForm(vm, onDone)
                LogType.REST -> RestForm(vm, onDone)
                LogType.MOOD -> MoodForm(vm, onDone)
                LogType.LIFE ->
                    LifeEventForm(vm) { impact ->
                        if (impact < 3) onDone() /* impact 3 stays for the hiatus offer */
                    }
                LogType.CYCLE -> CycleForm(vm, onDone)
                LogType.MEDICATION -> MedicationForm(vm, onDone)
                LogType.EVENT -> EventForm(vm, onDone)
                null -> {}
            }
            }
            LoggedEntries(vm, open)
            TextButton(onClick = { picked = null }) { Text("Back to types") }
        }
    }

    if (hiatusOffer != null) {
        AlertDialog(
            onDismissRequest = {
                vm.declineHiatusOffer()
                onDone()
            },
            title = { Text("Pause for a while?") },
            text = {
                Text(
                    "That's a heavy one. Want to pause the streak and quiet the app for a while? Nothing breaks, nothing nags — pick it back up whenever."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.acceptHiatusOffer()
                        onDone()
                    }
                ) {
                    Text("Pause")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        vm.declineHiatusOffer()
                        onDone()
                    }
                ) {
                    Text("Not now")
                }
            },
        )
    }
}

/** Asks for a day. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayDialog(day: LocalDate, last: LocalDate? = null, first: LocalDate? = null, onClose: () -> Unit, onDay: (LocalDate) -> Unit) {
    // The picker counts days in UTC, whatever the phone's time zone.
    val picker = rememberDatePickerState(
        day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) =
                (last == null || utcTimeMillis <= last.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()) &&
                    (first == null || utcTimeMillis >= first.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        },
    )
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(
                onClick = {
                    picker.selectedDateMillis?.let { onDay(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    onClose()
                }
            ) { Text("Choose") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    ) {
        DatePicker(picker)
    }
}

/** One stray tap may not take what was logged. */
@Composable
internal fun DeleteWithQuestion(what: String, after: String = "It can't be brought back.", label: String = "Delete", onDelete: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    TextButton(onClick = { asking = true }) { Text(label, color = Hyle.Danger) }
    if (asking) DeleteQuestion(what, after, { asking = false }, onDelete)
}

@Composable
internal fun DeleteQuestion(what: String, after: String, onClose: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Delete $what?") },
        text = { Text(after) },
        confirmButton = {
            TextButton(onClick = { onClose(); onDelete() }) { Text("Delete", color = Hyle.Danger) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Keep it") } },
    )
}

/** What was logged before under this type, so a mistake or something that is over can go. */
@Composable
private fun LoggedEntries(vm: WellnessViewModel, type: LogType?) {
    val kind =
        when (type) {
            LogType.REST -> EntryKind.REST
            LogType.MOOD -> EntryKind.MOOD
            LogType.LIFE -> EntryKind.LIFE
            LogType.CYCLE -> EntryKind.CYCLE
            LogType.MEDICATION -> EntryKind.MEDICATION
            LogType.EVENT -> EntryKind.EVENT
            LogType.EXERCISE -> EntryKind.EXERCISE
            LogType.CHECKIN, LogType.WATER, null -> return
        }
    val entries by vm.entries.collectAsState()
    val mine = entries.filter { it.kind == kind }
    if (mine.isEmpty()) return
    var all by rememberSaveable(kind) { mutableStateOf(false) }
    HyleSectionHeader("Logged before")
    // What is still going on comes first, however long ago it began.
    mine.sortedByDescending { it.ongoing }.take(if (all) mine.size else 8).forEach { e ->
        HyleListRow(
            title = e.title,
            subtitle = e.detail,
            trailing = {
                Row {
                    if (e.ongoing) TextButton(onClick = { vm.endLifeEvent(e.id) }) { Text("It's over") }
                    DeleteWithQuestion(e.title) { vm.deleteEntry(e) }
                }
            },
        )
    }
    if (!all && mine.size > 8) TextButton(onClick = { all = true }) { Text("Show all ${mine.size}") }
}

@Composable
private fun CheckinForm(vm: WellnessViewModel, onDone: () -> Unit) {
    var energy by rememberSaveable { mutableStateOf<Int?>(null) }
    var sleep by rememberSaveable { mutableStateOf<Int?>(null) }
    var motivation by rememberSaveable { mutableStateOf<Int?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    var face by rememberSaveable { mutableStateOf(BodyFace.FRONT) }
    var sore by rememberSaveable { mutableStateOf(listOf<String>()) }
    HyleFiveScale("Energy", energy, "Very low", "Very high") { energy = it }
    HyleFiveScale("Sleep", sleep, "Very poor", "Very good") { sleep = it }
    HyleFiveScale("Motivation", motivation, "Very low", "Very high") { motivation = it }
    Text("Anything sore? Tap where", color = Hyle.OnSurfaceDim)
    HyleSegmented(
        listOf(BodyFace.FRONT, BodyFace.BACK),
        face,
        { it.name.lowercase().replaceFirstChar(Char::uppercase) },
    ) {
        face = it
    }
    BodyAtlasCanvas(face = face, selected = sore.toSet(), onTap = { id -> sore = if (id in sore) sore - id else sore + id })
    OutlinedTextField(
        note,
        { note = it.take(200) },
        label = { Text("Note") },
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = {
            vm.logStandaloneCheckin(energy, sleep, motivation, sore, note.ifBlank { null })
            onDone()
        },
        enabled = energy != null || sleep != null || motivation != null || sore.isNotEmpty() || note.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Save")
    }
}

@Composable
private fun RestForm(vm: WellnessViewModel, onDone: () -> Unit) {
    var yesterday by rememberSaveable { mutableStateOf(false) }
    var planned by rememberSaveable { mutableStateOf(true) }
    var note by rememberSaveable { mutableStateOf("") }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Switch(checked = yesterday, onCheckedChange = { yesterday = it })
        Text(if (yesterday) "For yesterday" else "For today", color = Hyle.OnSurfaceDim)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Switch(checked = planned, onCheckedChange = { planned = it })
        Text(if (planned) "Planned rest" else "Unplanned", color = Hyle.OnSurfaceDim)
    }
    OutlinedTextField(
        note,
        { note = it.take(200) },
        label = { Text("Note") },
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = {
            vm.logRestDay(
                if (yesterday) LocalDate.now().minusDays(1) else LocalDate.now(),
                planned,
                note.ifBlank { null },
            )
            onDone()
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Save")
    }
}

@Composable
private fun MoodForm(vm: WellnessViewModel, onDone: () -> Unit) {
    var mood by rememberSaveable { mutableStateOf<Int?>(null) }
    var tags by rememberSaveable { mutableStateOf(setOf<String>()) }
    var note by rememberSaveable { mutableStateOf("") }
    HyleFiveScale("Mood", mood, "Very low", "Very good") { mood = it }
    HyleChipFlow {
        listOf("stressed", "anxious", "flat", "okay", "great").forEach { t ->
            FilterChip(
                selected = t in tags,
                onClick = { tags = if (t in tags) tags - t else tags + t },
                label = { Text(t) },
            )
        }
    }
    OutlinedTextField(
        note,
        { note = it.take(200) },
        label = { Text("Note") },
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = {
            mood?.let {
                vm.logMood(it, tags.toList(), note.ifBlank { null })
                onDone()
            }
        },
        enabled = mood != null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Save")
    }
}

@Composable
private fun LifeEventForm(vm: WellnessViewModel, onSaved: (Int) -> Unit) {
    val categories =
        listOf("BEREAVEMENT", "ILLNESS", "EXAMS", "WORK", "TRAVEL", "RELATIONSHIP", "OTHER")
    var category by rememberSaveable { mutableStateOf("OTHER") }
    var impact by rememberSaveable { mutableIntStateOf(1) }
    var title by rememberSaveable { mutableStateOf("") }
    var ongoing by rememberSaveable { mutableStateOf(true) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HyleChipFlow {
            categories.forEach { c ->
                FilterChip(
                    selected = category == c,
                    onClick = { category = c },
                    label = { Text(c.lowercase()) },
                )
            }
        }
    }
    Text("Impact", color = Hyle.OnSurfaceDim)
    HyleSegmented(listOf(1, 2, 3), impact, { "$it" }) { impact = it }
    OutlinedTextField(
        title,
        { title = it.take(60) },
        label = { Text("Title") },
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Switch(checked = ongoing, onCheckedChange = { ongoing = it })
        Text(if (ongoing) "Ongoing" else "One-day", color = Hyle.OnSurfaceDim)
    }
    Button(
        onClick = {
            vm.logLifeEvent(category, impact, title.ifBlank { category.lowercase() }, ongoing)
            onSaved(impact)
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Save")
    }
}

@Composable
private fun CycleForm(vm: WellnessViewModel, onDone: () -> Unit) {
    var daysAgo by rememberSaveable { mutableIntStateOf(0) }
    var flow by rememberSaveable { mutableStateOf<Int?>(null) }
    Text("Period start", color = Hyle.OnSurfaceDim)
    HyleStepper(daysAgo, { daysAgo = it }, 0..14, suffix = " days ago")
    Text("Flow", color = Hyle.OnSurfaceDim)
    HyleSegmented(listOf(1, 2, 3), flow ?: 0, { if (it == 0) "·" else "$it" }) {
        if (it != 0) flow = it
    }
    Button(
        onClick = {
            vm.logCycleStart(LocalDate.now().minusDays(daysAgo.toLong()), flow)
            onDone()
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Save")
    }
}

@Composable
private fun MedicationForm(vm: WellnessViewModel, onDone: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var dose by rememberSaveable { mutableStateOf("") }
    var taken by rememberSaveable { mutableStateOf(true) }
    OutlinedTextField(
        name,
        { name = it.take(60) },
        label = { Text("Name") },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        dose,
        { dose = it.take(40) },
        label = { Text("Dose (e.g. 400 mg)") },
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Switch(checked = taken, onCheckedChange = { taken = it })
        Text(if (taken) "Taken" else "Skipped", color = Hyle.OnSurfaceDim)
    }
    Button(
        onClick = {
            if (name.isNotBlank()) {
                vm.logMedication(name, dose, taken)
                onDone()
            }
        },
        enabled = name.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Save")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EventForm(vm: WellnessViewModel, onDone: () -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        title,
        { title = it.take(80) },
        label = { Text("What is it? A trip, a new string") },
        modifier = Modifier.fillMaxWidth(),
    )
    TextButton(onClick = { choosing = true }) {
        val date = LocalDate.parse(day)
        Text(
            (if (date == LocalDate.now()) "Today" else date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))) + "  >"
        )
    }
    if (choosing) {
        DayDialog(LocalDate.parse(day), onClose = { choosing = false }) { day = it.toString() }
    }
    Button(
        onClick = {
            if (title.isNotBlank()) {
                vm.logEvent(title, LocalDate.parse(day))
                onDone()
            }
        },
        enabled = title.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Save")
    }
}
