package xyz.mdhv.formanalyser.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import xyz.mdhv.formanalyser.app.BuildConfig
import xyz.mdhv.formanalyser.app.domain.RigsViewModel
import xyz.mdhv.formanalyser.app.domain.PoundageValidation
import xyz.mdhv.formanalyser.app.domain.SettingsViewModel
import xyz.mdhv.formanalyser.app.domain.Tuning
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleListRow
import xyz.mdhv.formanalyser.app.ui.theme.HyleSectionHeader
import xyz.mdhv.formanalyser.app.ui.theme.HyleSegmented
import xyz.mdhv.formanalyser.app.ui.theme.HyleStepper
import xyz.mdhv.formanalyser.app.ui.theme.ThemeMode
import xyz.mdhv.formanalyser.model.BowType
import xyz.mdhv.formanalyser.model.Handedness

private fun Modifier.col() = fillMaxSize().padding(16.dp)

@Composable
fun SettingsRootScreen(
    onProfile: () -> Unit,
    onForms: () -> Unit,
    onSports: () -> Unit,
    onRigs: () -> Unit,
    onCapture: () -> Unit,
    onWellness: () -> Unit,
    onStreak: () -> Unit,
    onCycle: () -> Unit,
    onMedication: () -> Unit,
    onAppearance: () -> Unit,
    onAi: () -> Unit,
    onData: () -> Unit,
    onAbout: () -> Unit,
) {
    Column(
        Modifier.col().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, color = Hyle.OnBackground)
        HyleListRow("Profile & identity", onClick = onProfile)
        HyleListRow("Forms", subtitle = "Answers for entry and medical forms", onClick = onForms)
        HyleListRow("Sports", onClick = onSports)
        HyleListRow("Equipment (rigs)", onClick = onRigs)
        HyleListRow("Capture", onClick = onCapture)
        HyleListRow("Wellness & check-ins", onClick = onWellness)
        HyleListRow("Streak & rest", onClick = onStreak)
        HyleListRow("Cycle tracking", onClick = onCycle)
        HyleListRow("Medication", onClick = onMedication)
        HyleListRow("Appearance", onClick = onAppearance)
        HyleListRow("AI coach", onClick = onAi)
        HyleListRow("Data", onClick = onData)
        HyleListRow("About", onClick = onAbout)
    }
}

/** Settings → Wellness & check-ins (Phase 3 adds the chips-vs-atlas soreness toggle). */
@Composable
fun SettingsWellnessScreen(prefsOwner: SettingsViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { xyz.mdhv.formanalyser.app.data.AppPrefs(context) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val chips by prefs.sorenessChips.collectAsState(initial = false)
    Column(Modifier.col().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Wellness & check-ins",
            style = MaterialTheme.typography.headlineMedium,
            color = Hyle.OnBackground,
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Use chips for soreness", color = Hyle.OnBackground)
            Switch(
                checked = chips,
                onCheckedChange = { v -> scope.launch { prefs.setSorenessChips(v) } },
            )
        }
        Text(
            if (chips) "Soreness is picked from named chips (accessibility fallback)."
            else "Soreness is tapped on the body map in the pre-session check-in.",
            color = Hyle.OnSurfaceDim,
        )
    }
}

@Composable
fun SettingsProfileScreen(vm: RigsViewModel, onLeave: () -> Unit) {
    LaunchedEffect(Unit) { vm.load() }
    val athlete by vm.athlete.collectAsState()
    val a = athlete
    if (a == null) {
        Text("Loading…", color = Hyle.OnSurfaceDim, modifier = Modifier.col())
        return
    }

    var name by rememberSaveable(a.id) { mutableStateOf(a.displayName) }
    var club by rememberSaveable(a.id) { mutableStateOf(a.club ?: "") }
    var handed by rememberSaveable(a.id) { mutableStateOf(Handedness.fromStorage(a.handedness)) }
    var drawSet by rememberSaveable(a.id) { mutableStateOf(a.drawLengthMm != null) }
    var drawMm by rememberSaveable(a.id) { mutableIntStateOf(a.drawLengthMm ?: 700) }
    val drawLength = if (drawSet) drawMm else null
    val changed = name.trim().ifBlank { a.displayName } != a.displayName || club.trim() != a.club.orEmpty() ||
        handed != Handedness.fromStorage(a.handedness) || drawLength != a.drawLengthMm
    var saved by rememberSaveable { mutableStateOf(false) }
    rememberDiscardGuard(dirty = changed, onLeave = onLeave)

    Column(
        Modifier.col().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Profile & identity",
            style = MaterialTheme.typography.headlineMedium,
            color = Hyle.OnBackground,
        )
        OutlinedTextField(
            name,
            { name = it.take(40) },
            label = { Text("Name") },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            club,
            { club = it.take(40) },
            label = { Text("Club") },
            modifier = Modifier.fillMaxWidth(),
        )
        HyleSectionHeader("Handedness")
        HyleSegmented(listOf(Handedness.RH, Handedness.LH), handed, { it.name }) { handed = it }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Switch(checked = drawSet, onCheckedChange = { drawSet = it })
            Text(
                if (drawSet) "Draw length set" else "Draw length not set",
                color = Hyle.OnSurfaceDim,
            )
        }
        if (drawSet) HyleStepper(drawMm, { drawMm = it }, 500..900, step = 5, suffix = " mm")
        Button(
            onClick = {
                vm.updateProfile(name, club, handed, drawLength)
                saved = true
            },
            enabled = changed,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (saved && !changed) "Saved" else "Save")
        }
    }
}

@Composable
fun SettingsRigsScreen(vm: RigsViewModel, onEdit: (String?) -> Unit) {
    LaunchedEffect(Unit) { vm.load() }
    val rigs by vm.rigs.collectAsState()
    var note by rememberSaveable { mutableStateOf<String?>(null) }

    Column(Modifier.col().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Rigs", style = MaterialTheme.typography.headlineMedium, color = Hyle.OnBackground)
        note?.let { Text(it, color = Hyle.Danger) }
        rigs.forEach { rig ->
            HyleListRow(
                title = rig.name + if (rig.active) "  • ACTIVE" else "",
                subtitle = rig.bowType.lowercase().replaceFirstChar(Char::uppercase),
                onClick = { onEdit(rig.id) },
                trailing = {
                    if (!rig.active)
                        OutlinedButton(onClick = { vm.activate(rig.id) }) { Text("Activate") }
                },
            )
        }
        Button(onClick = { onEdit(null) }, modifier = Modifier.fillMaxWidth()) { Text("Add rig") }
    }
}

@Composable
fun RigEditScreen(vm: RigsViewModel, rigId: String?, onDone: () -> Unit) {
    LaunchedEffect(Unit) { vm.load() }
    val rigs by vm.rigs.collectAsState()
    val existing = rigs.firstOrNull { it.id == rigId }
    val t = remember(existing?.id) { Tuning.parse(existing?.tuningJson) }

    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.name ?: "My bow") }
    var bow by
        rememberSaveable(existing?.id) { mutableStateOf(BowType.fromStorage(existing?.bowType)) }
    var riser by
        rememberSaveable(existing?.id) { mutableIntStateOf((t.riserLengthIn ?: 25.0).toInt()) }
    var marked by
        rememberSaveable(existing?.id) {
            mutableStateOf(
                t.markedLbs.plain()
            )
        }
    var otf by
        rememberSaveable(existing?.id) {
            mutableStateOf(
                t.otfLbs.plain()
            )
        }
    var note by rememberSaveable { mutableStateOf<String?>(null) }
    // Phase 4: the full tuning spec (advanced fields). Basics stay the source of truth in the
    // fields
    // above and are re-stamped onto this value at save time; here we only carry the advanced setup.
    // Kept as text, so turning the phone keeps what was typed.
    val savedJson = remember(existing?.id) { Tuning.encodeFull(Tuning.parseFull(existing?.tuningJson)) }
    var advJson by rememberSaveable(existing?.id) { mutableStateOf(savedJson) }
    val adv = remember(advJson) { Tuning.parseFull(advJson) }
    val shown = listOf(name, bow.name, riser, marked, otf, advJson)
    val first = remember(existing?.id) {
        listOf(
            existing?.name ?: "My bow", BowType.fromStorage(existing?.bowType).name, (t.riserLengthIn ?: 25.0).toInt(),
            t.markedLbs.plain(), t.otfLbs.plain(), savedJson,
        )
    }
    val leave = rememberDiscardGuard(dirty = shown != first && (rigId == null || existing != null), onLeave = onDone)

    Column(
        Modifier.col().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            if (existing == null) "Add rig" else "Edit rig",
            style = MaterialTheme.typography.headlineMedium,
            color = Hyle.OnBackground,
        )
        OutlinedTextField(
            name,
            { name = it.take(40) },
            label = { Text("Rig name") },
            modifier = Modifier.fillMaxWidth(),
        )
        HyleSegmented(
            listOf(BowType.RECURVE, BowType.BAREBOW, BowType.COMPOUND),
            bow,
            { it.name.lowercase().replaceFirstChar(Char::uppercase) },
        ) {
            bow = it
        }
        if (bow != BowType.COMPOUND) {
            HyleSectionHeader("Riser length")
            HyleSegmented(listOf(23, 25, 27), riser, { "$it″" }) { riser = it }
        }
        OutlinedTextField(
            marked,
            { marked = it.replace(',', '.').filter { c -> c.isDigit() || c == '.' } },
            label = {
                Text(if (bow == BowType.COMPOUND) "Peak weight (lbs)" else "Marked poundage (lbs)")
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            otf,
            { otf = it.replace(',', '.').filter { c -> c.isDigit() || c == '.' } },
            label = { Text("On-the-fingers (lbs, measured)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )

        SightMarks(adv.sightMarks) { advJson = Tuning.encodeFull(adv.copy(sightMarks = it)) }

        // Phase 4 advanced tuning (collapsible). Live effective poundage (measured OTF, else
        // marked)
        // and the estimated bow length feed the FOC/GPP readouts and the brace-band warnings.
        AdvancedTuningSection(
            initial = adv,
            drawLengthMm = null,
            effectiveLbs = otf.toDoubleOrNull() ?: marked.toDoubleOrNull(),
            bowLengthIn =
                Tuning.estimatedBowLengthIn(
                    if (bow == BowType.COMPOUND) null else riser.toDouble(),
                    bow,
                ),
            // The editor starts from the marks it was opened with; the ones above are newer.
            onChange = { advJson = Tuning.encodeFull(it.copy(sightMarks = adv.sightMarks)) },
        )

        val poundageValid = PoundageValidation.isValidInput(marked) && PoundageValidation.isValidInput(otf)
        if (!poundageValid) Text("Poundage must be between 1 and 120 lbs, or left blank.", color = Hyle.Danger)
        note?.let { Text(it, color = Hyle.Danger) }
        Button(
            onClick = {
                // Re-stamp the live basics onto the advanced spec and persist the full tuning.
                // RigTuning
                // keeps marked/riser/otf top-level, so the legacy V0 poundage path keeps resolving.
                val full =
                    adv.copy(
                        markedLbs = marked.toDoubleOrNull(),
                        riserLengthIn = if (bow == BowType.COMPOUND) null else riser.toDouble(),
                        otfLbs = otf.toDoubleOrNull(),
                    )
                vm.saveRig(existing?.id, name, bow, Tuning.encodeFull(full))
                onDone()
            },
            enabled = poundageValid,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Save")
        }
        TextButton(onClick = leave, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        if (existing != null) {
            var deleting by rememberSaveable { mutableStateOf(false) }
            if (deleting) DeleteQuestion(existing.name, "Settings, Data can bring it back. Rounds shot with it keep their weight.", { deleting = false }) {
                    vm.delete(existing) { ok ->
                        if (ok) onDone()
                        else note = "Can't delete the active or last rig — activate another first."
                    }
            }
            OutlinedButton(
                onClick = { deleting = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Delete rig")
            }
        }
    }
}

private fun Double?.plain(): String = this?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }.orEmpty()

/** The sight setting for each distance, kept with the bow it belongs to. */
@Composable
private fun SightMarks(marks: Map<Int, String>, onChange: (Map<Int, String>) -> Unit) {
    var distance by rememberSaveable { mutableStateOf("") }
    var mark by rememberSaveable { mutableStateOf("") }
    HyleSectionHeader("Sight marks")
    marks.toSortedMap().forEach { (metres, value) ->
        HyleListRow(
            title = "$metres m  /  $value",
            trailing = { TextButton(onClick = { onChange(marks - metres) }) { Text("Remove", color = Hyle.Danger) } },
        )
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            distance,
            { distance = it.filter(Char::isDigit).take(3) },
            label = { Text("Metres") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            mark,
            { mark = it.take(12) },
            label = { Text("Mark") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
    }
    val metres = distance.toIntOrNull()?.takeIf { it > 0 }
    TextButton(
        onClick = {
            onChange(marks + (metres!! to mark.trim()))
            distance = ""
            mark = ""
        },
        enabled = metres != null && mark.isNotBlank(),
    ) {
        Text(if (metres in marks) "Replace mark" else "Add mark")
    }
}

@Composable
fun SettingsCaptureScreen(vm: SettingsViewModel) {
    val keep by vm.keepRawVideo.collectAsState(initial = false)
    val retention by vm.rawVideoRetentionDays.collectAsState(initial = 0)
    val clips by vm.clips.collectAsState()
    LaunchedEffect(Unit) { vm.loadClips() }
    Column(Modifier.col().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Capture", style = MaterialTheme.typography.headlineMedium, color = Hyle.OnBackground)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Keep raw video", color = Hyle.OnBackground)
            Switch(checked = keep, onCheckedChange = { vm.setKeepRawVideo(it) })
        }
        Text(
            "Off by default. When it is on, archery films, and those you add to a session in any other sport, are kept on this phone. You can set two beside each other in Progress. " +
                "Turning it off stops new recordings. Kept videos follow the choice below.",
            color = Hyle.OnSurfaceDim,
        )
        HyleSectionHeader("Raw video retention")
        HyleSegmented(
            options = listOf(7, 30, 0),
            selected = retention,
            label = { if (it == 0) "Forever" else "$it days" },
            modifier = Modifier.fillMaxWidth(),
        ) { vm.setRawVideoRetentionDays(it) }
        Text(
            if (retention == 0) "Clips stay private on this device until you delete them, here or from Review."
            else "Expired clips are removed the next time Crocodyl opens its training workspace.",
            color = Hyle.OnSurfaceDim,
        )
        if (clips.isNotEmpty()) HyleSectionHeader("Kept videos")
        clips.forEach { clip ->
            HyleListRow(
                title = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
                    .format(java.util.Date(clip.videoStartedAtMs)),
                subtitle = "${clip.durationMs / 1000} s / ${(clip.sizeBytes / (1024 * 1024)).coerceAtLeast(1)} MB",
                trailing = {
                    DeleteWithQuestion("this video") { vm.deleteClip(clip) }
                },
            )
        }
    }
}

@Composable
fun SettingsAppearanceScreen(vm: SettingsViewModel) {
    val themeMode by vm.themeMode.collectAsState(initial = ThemeMode.SYSTEM.name)
    val reduce by vm.reduceMotion.collectAsState(initial = false)
    val haptic by vm.hapticStrength.collectAsState(initial = "MED")
    val glow by vm.glowIntensity.collectAsState(initial = 100)
    Column(Modifier.col().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Appearance",
            style = MaterialTheme.typography.headlineMedium,
            color = Hyle.OnBackground,
        )
        HyleSectionHeader("Theme")
        HyleSegmented(
            ThemeMode.entries,
            ThemeMode.fromStorage(themeMode),
            { it.name.lowercase().replaceFirstChar(Char::uppercase) },
        ) { vm.setThemeMode(it.name) }
        Text(
            when (ThemeMode.fromStorage(themeMode)) {
                ThemeMode.SYSTEM -> "Follows your device and changes automatically."
                ThemeMode.LIGHT -> "Warm paper surfaces with high-contrast athletic data."
                ThemeMode.DARK -> "Inky surfaces for training in low light."
            },
            color = Hyle.OnSurfaceDim,
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Reduce motion", color = Hyle.OnBackground)
            Switch(checked = reduce, onCheckedChange = { vm.setReduceMotion(it) })
        }
        HyleSectionHeader("Haptics")
        HyleSegmented(
            listOf("OFF", "LOW", "MED", "HIGH"),
            haptic,
            { it.lowercase().replaceFirstChar(Char::uppercase) },
        ) {
            vm.setHapticStrength(it)
        }
        HyleSectionHeader("Glow intensity")
        Slider(value = glow / 100f, onValueChange = { vm.setGlowIntensity((it * 100).toInt()) })
        Text("$glow%", color = Hyle.OnSurfaceDim)
    }
}

@Composable
fun SettingsDataScreen(vm: SettingsViewModel, onWiped: () -> Unit, onExport: () -> Unit) {
    // Deliberately not rememberSaveable: this is the gate on erasing the athlete's whole history,
    // and a half-typed confirmation that survives a rotation or a process restart is a gate that
    // has partly opened itself. It costs a few seconds to re-arm and re-type.
    var arming by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf("") }
    var wiping by remember { mutableStateOf(false) }
    var wipeFailed by remember { mutableStateOf(false) }
    // Same reasoning as the wipe gate above: a half-open erase confirmation must not survive a
    // rotation or process restart.
    var eraseTarget by remember { mutableStateOf<SettingsViewModel.Retracted?>(null) }
    var eraseFailed by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val retracted by vm.retracted.collectAsState()
    LaunchedEffect(Unit) { vm.loadRetracted() }
    val vaultInfo by
        androidx.compose.runtime.produceState<String?>(initialValue = null) {
            value =
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                            val repo = xyz.mdhv.formanalyser.app.data.Repository(context)
                            val a = repo.currentAthlete() ?: return@runCatching null
                            val n = repo.body.documentCount(a.id)
                            val kb = repo.body.documentBytes(a.id) / 1024
                            "Document vault: $n file(s) · $kb KB (encrypted)"
                        }
                        .getOrNull()
                }
        }
    // Scrollable now that "Recently deleted" can grow: the wipe gate is the last thing on the
    // screen and must stay reachable however many retracted rows sit above it.
    Column(
        Modifier.col().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Data", style = MaterialTheme.typography.headlineMedium, color = Hyle.OnBackground)
        vaultInfo?.let { Text(it, color = Hyle.OnSurfaceDim) }
        HyleListRow(
            title = "Export or import",
            subtitle = "Choose exactly what leaves this device, or bring a file in",
            onClick = onExport,
        )
        // The way back. Deleting a session or a scorecard retracts it rather than erasing it, and
        // that promise means nothing without somewhere to see and undo it.
        HyleSectionHeader("Recently deleted")
        if (retracted.isEmpty()) {
            Text("Nothing deleted.", color = Hyle.OnSurfaceDim)
        } else {
            Text(
                "These are kept on this device and excluded from your trends and exports until you restore them.",
                color = Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.labelMedium,
            )
            retracted.forEach { item ->
                HyleListRow(
                    title = item.label,
                    subtitle = item.detail,
                    trailing = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Erasing is offered only for rows that can be erased at all (vault
                            // documents), and only as a second step behind its own confirmation:
                            // the delete tap that put the row here never removed anything.
                            if (item.erasable) {
                                TextButton(onClick = { eraseTarget = item }) {
                                    Text("Erase", color = Hyle.Danger)
                                }
                            }
                            OutlinedButton(onClick = { vm.restore(item) }) { Text("Restore") }
                        }
                    },
                )
            }
        }
        eraseTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { eraseTarget = null },
                title = { Text("Erase this document permanently?") },
                text = {
                    Text(
                        "The encrypted file and its record are removed from this device. " +
                            "This cannot be undone."
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            eraseTarget = null
                            eraseFailed = false
                            vm.erasePermanently(target) { eraseFailed = true }
                        }
                    ) {
                        Text("Erase permanently", color = Hyle.Danger)
                    }
                },
                dismissButton = { TextButton(onClick = { eraseTarget = null }) { Text("Cancel") } },
            )
        }
        if (eraseFailed) {
            Text(
                "The encrypted file could not be removed, so nothing was erased. You can try again.",
                color = Hyle.Danger,
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        Text(
            "Everything runs on this device — nothing is stored anywhere else, so a wipe has no undo.",
            color = Hyle.OnSurfaceDim,
        )
        if (wipeFailed) {
            Text(
                "Some local data could not be removed. Your request was not reported as complete; please retry the wipe.",
                color = Hyle.Danger,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (!arming) {
            OutlinedButton(onClick = { arming = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Wipe everything")
            }
        } else {
            OutlinedTextField(
                confirm,
                { confirm = it },
                label = { Text("Type WIPE to confirm") },
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    wipeFailed = false
                    wiping = true
                    vm.wipe(onWiped) {
                        wiping = false
                        wipeFailed = true
                    }
                },
                enabled = confirm.trim() == "WIPE" && !wiping,
                colors = ButtonDefaults.buttonColors(containerColor = Hyle.Danger),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (wiping) "Erasing local data…" else "Erase all data")
            }
        }
    }
}

/**
 * Asset holding the third-party notices. The repository root `THIRD_PARTY_NOTICES.md` is its identical
 * twin (a release-tooling test fails if they differ), so what the app shows is what the repository says.
 */
internal const val THIRD_PARTY_NOTICES_ASSET = "licenses/THIRD_PARTY_NOTICES.md"

@Composable
fun SettingsAboutScreen(onLicences: () -> Unit) {
    Column(Modifier.col().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("About", style = MaterialTheme.typography.headlineMedium, color = Hyle.OnBackground)
        Text("Crocodyl ${BuildConfig.VERSION_NAME}", color = Hyle.OnBackground)
        Text(
            "Crocodyl keeps your sessions, poses, scores and profile on this device, with no account, " +
                "analytics or tracking. Nothing leaves it unless you send it: a question to an " +
                "online AI model goes to the provider you choose, with your own key, and an export or a " +
                "form goes only where you save or send it.",
            color = Hyle.OnSurfaceDim,
        )
        Text(
            "Crocodyl is not a medical device. It does not diagnose, treat, cure or prevent any medical condition. " +
                "Ask a doctor or another qualified professional before you act on anything here about your health.",
            color = Hyle.OnSurfaceDim,
        )
        HyleListRow(
            title = "Third-party licences",
            subtitle = "The libraries and the pose model Crocodyl uses, and their licences",
            onClick = onLicences,
        )
    }
}

/** Renders the bundled notices file as a scrollable page. Plain text: no network, no web view. */
@Composable
fun SettingsLicencesScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lines by
        androidx.compose.runtime.produceState<List<String>?>(initialValue = null, context) {
            value =
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                            context.assets.open(THIRD_PARTY_NOTICES_ASSET).bufferedReader().use {
                                it.readLines()
                            }
                        }
                        .getOrNull() ?: emptyList()
                }
        }
    val shown = lines
    when {
        shown == null -> Text("Loading…", color = Hyle.OnSurfaceDim, modifier = Modifier.col())
        shown.isEmpty() ->
            Text(
                "The licence notices could not be loaded.",
                color = Hyle.Danger,
                modifier = Modifier.col(),
            )
        else ->
            LazyColumn(Modifier.col()) { items(shown) { line -> NoticeLine(line) } }
    }
}

@Composable
private fun NoticeLine(line: String) {
    when {
        line.startsWith("# ") ->
            Text(
                line.removePrefix("# "),
                style = MaterialTheme.typography.headlineMedium,
                color = Hyle.OnBackground,
                modifier =
                    Modifier.padding(bottom = 8.dp).semantics { heading() },
            )
        line.startsWith("## ") ->
            Text(
                line.removePrefix("## "),
                style = MaterialTheme.typography.titleMedium,
                color = Hyle.OnBackground,
                modifier =
                    Modifier.padding(top = 12.dp, bottom = 2.dp).semantics { heading() },
            )
        line.isBlank() -> Spacer(Modifier.height(6.dp))
        else ->
            Text(line, style = MaterialTheme.typography.bodyMedium, color = Hyle.OnSurfaceDim)
    }
}
