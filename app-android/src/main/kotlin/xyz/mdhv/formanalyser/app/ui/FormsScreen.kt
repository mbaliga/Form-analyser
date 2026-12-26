package xyz.mdhv.formanalyser.app.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.data.PlannedSessionEntity
import xyz.mdhv.formanalyser.app.domain.DetailField
import xyz.mdhv.formanalyser.app.domain.FormKind
import xyz.mdhv.formanalyser.app.domain.FormsViewModel
import xyz.mdhv.formanalyser.app.sport.Choices
import xyz.mdhv.formanalyser.app.sport.Label
import xyz.mdhv.formanalyser.app.sport.MainButton
import xyz.mdhv.formanalyser.app.sport.QuietButton
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleSectionHeader

private enum class FormTab(val label: String) { ENTRY("Competition entry"), MEDICAL("Medical form"), DETAILS("Your details") }

/** Answers saved once, set out the way a form asks for them, ready to copy or send. */
@Composable
fun FormsScreen(vm: FormsViewModel, competitionId: String?, onLeave: () -> Unit) {
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.load() }
    val state = vm.state.collectAsState().value ?: return
    var tab by rememberSaveable { mutableStateOf(if (competitionId != null || state.saved.isNotEmpty()) FormTab.ENTRY else FormTab.DETAILS) }
    var chosen by rememberSaveable { mutableStateOf(competitionId) }
    // What was typed and not saved yet, by field id. Kept here so that looking at a form doesn't lose it.
    var typed by rememberSaveable { mutableStateOf(mapOf<String, String>()) }
    val changed = typed.filter { (id, text) -> text.trim() != state.saved[id].orEmpty() }
    rememberDiscardGuard(changed.isNotEmpty(), onLeave)
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Choices(FormTab.entries, tab, { it.label }) { tab = it }
        when (tab) {
            FormTab.DETAILS -> Details(state, typed, changed.isNotEmpty(), onType = { id, text -> typed = typed + (id to text) }) {
                vm.save(changed) { typed = emptyMap() }
            }
            FormTab.ENTRY -> {
                if (changed.isNotEmpty()) Unsaved { vm.save(changed) { typed = emptyMap() } }
                val competition = state.competitions.firstOrNull { it.id == chosen } ?: state.competitions.firstOrNull()
                if (state.competitions.size > 1) Choices(state.competitions, competition, { "${it.title}, ${LocalDate.parse(it.date).format(competitionDay)}" }) { chosen = it.id }
                if (competition == null) Text("Plan a competition in the calendar and its name, date and place join in.", color = Hyle.OnSurfaceDim)
                Sheet(state, FormKind.ENTRY, competition) { tab = FormTab.DETAILS }
            }
            FormTab.MEDICAL -> {
                if (changed.isNotEmpty()) Unsaved { vm.save(changed) { typed = emptyMap() } }
                Sheet(state, FormKind.MEDICAL, null) { tab = FormTab.DETAILS }
            }
        }
    }
}

private val competitionDay = DateTimeFormatter.ofPattern("d MMM")

/** The forms show saved answers only, so newer ones that wait are named here. */
@Composable
private fun Unsaved(onSave: () -> Unit) {
    Text("You changed some details and haven't saved them. This form still shows the old ones.", color = Hyle.OnBackground)
    QuietButton("Save the changes", onClick = onSave)
}

@Composable
private fun Sheet(state: FormsViewModel.State, kind: FormKind, competition: PlannedSessionEntity?, onDetails: () -> Unit) {
    val context = LocalContext.current
    val lines = FormsViewModel.lines(state, kind, competition)
    var left by rememberSaveable(kind) { mutableStateOf(listOf<String>()) }
    val known = lines.filter { it.value != null }
    val missing = lines.filter { it.value == null && it.label != FormsViewModel.INJURIES }
    if (known.isEmpty()) {
        Text("Nothing is saved for this yet.", color = Hyle.OnSurfaceDim)
        MainButton("Add your details", Modifier.fillMaxWidth(), onClick = onDetails)
        return
    }
    Label("Untick what this form doesn't ask for", "Copy takes one answer at a time, for a form on a website. Copy all and Send take everything that is ticked.")
    known.forEach { line ->
        val on = line.label !in left
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .toggleable(on, role = Role.Checkbox) { left = if (on) left + line.label else left - line.label },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Checkbox(on, onCheckedChange = null)
                Column {
                    Text(line.label, color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.labelMedium)
                    Text(line.value.orEmpty(), color = if (on) Hyle.OnBackground else Hyle.InkFaint)
                }
            }
            TextButton(onClick = { copy(context, line.value.orEmpty()) }) { Text("Copy") }
        }
    }
    if (missing.isNotEmpty()) {
        Text("Not saved: " + missing.joinToString { it.label.lowercase() }, color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = onDetails) { Text("Add them  >") }
    }
    if (lines.any { it.label == FormsViewModel.INJURIES && it.value == null })
        Text("No injury is logged in Crocodyl.", color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.bodyMedium)
    val ticked = known.filter { it.label !in left }
    val text = if (ticked.isEmpty()) "" else FormsViewModel.text(ticked, FormsViewModel.unanswered(lines))
    MainButton("Copy all", Modifier.fillMaxWidth(), enabled = text.isNotEmpty()) { copy(context, text) }
    QuietButton("Send", Modifier.fillMaxWidth(), enabled = text.isNotEmpty()) {
        context.startActivity(
            Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Send the form")
        )
    }
}

/** Marked as private, so newer Androids don't show it on screen as it is copied. */
private fun copy(context: Context, text: String) {
    val clip = ClipData.newPlainText("Form", text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
    // Newer Androids say it themselves.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

@Composable
private fun Details(
    state: FormsViewModel.State,
    typed: Map<String, String>,
    changed: Boolean,
    onType: (String, String) -> Unit,
    onSave: () -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    fun value(id: String) = typed[id] ?: state.saved[id].orEmpty()
    fun type(id: String, text: String) = onType(id, text.take(300))
    Label("Save what forms keep asking", "It stays on this phone, and only leaves when you copy it, send it or choose it in an export. Every answer is optional.")
    DetailField.entries.groupBy { it.group }.forEach { (group, fields) ->
        HyleSectionHeader(group)
        fields.forEach { field ->
            if (field == DetailField.BIRTH_DATE) {
                val date = value(field.id).let { runCatching { LocalDate.parse(it) }.getOrNull() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { choosing = true }) { Text(date?.let { "Born ${FormsViewModel.long(it)}  >" } ?: "Date of birth  >") }
                    if (date != null) TextButton(onClick = { type(field.id, "") }) { Text("Clear", color = Hyle.OnSurfaceDim) }
                }
                if (choosing) DayDialog(date ?: state.today.minusYears(20), last = state.today, onClose = { choosing = false }) {
                    type(field.id, it.toString())
                }
            } else OutlinedTextField(
                value(field.id),
                { type(field.id, it) },
                label = { Text(field.label) },
                keyboardOptions = when (field) {
                    DetailField.EMAIL -> KeyboardOptions(keyboardType = KeyboardType.Email)
                    DetailField.PHONE, DetailField.EMERGENCY_PHONE -> KeyboardOptions(keyboardType = KeyboardType.Phone)
                    else -> KeyboardOptions.Default
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    HyleSectionHeader("Licence or member numbers")
    // Also a sport that was switched off, so that its number can still be seen and cleared.
    val sports = Sport.entries.filter { sport ->
        sport in state.sports || FormsViewModel.licenceField(sport) in state.saved || state.competitions.any { it.sportId == sport.id }
    }
    sports.forEach { sport ->
        val id = FormsViewModel.licenceField(sport)
        OutlinedTextField(value(id), { type(id, it) }, label = { Text(sport.label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    }
    MainButton(if (changed) "Save" else "Saved", Modifier.fillMaxWidth(), enabled = changed, onClick = onSave)
    Text("Your club, and an archer's hand, come from Profile, and injuries from Body.", color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.bodyMedium)
}
