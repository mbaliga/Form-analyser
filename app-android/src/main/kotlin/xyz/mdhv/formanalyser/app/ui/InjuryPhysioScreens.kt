package xyz.mdhv.formanalyser.app.ui

import xyz.mdhv.formanalyser.app.sport.Label
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import xyz.mdhv.formanalyser.app.data.DocumentEntity
import xyz.mdhv.formanalyser.app.domain.BodyViewModel
import xyz.mdhv.formanalyser.app.domain.JsonLists
import xyz.mdhv.formanalyser.app.ui.components.BodyAtlasCanvas
import xyz.mdhv.formanalyser.app.ui.components.decodePhoto
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleDayChips
import xyz.mdhv.formanalyser.app.ui.theme.HyleListRow
import xyz.mdhv.formanalyser.app.ui.theme.HyleSectionHeader
import xyz.mdhv.formanalyser.app.ui.theme.HyleSegmented
import xyz.mdhv.formanalyser.app.ui.theme.HyleStepper
import xyz.mdhv.formanalyser.body.BodyAtlas
import xyz.mdhv.formanalyser.body.BodyFace

@Serializable
private data class PhysioExerciseDraft(
    val name: String,
    val sets: Int,
    val reps: Int?,
    val holdS: Int?,
) {
    fun toEditorValue(): Triple<String, Int, Pair<Int?, Int?>> =
        Triple(name, sets, reps to holdS)

    companion object {
        fun fromEditorValue(value: Triple<String, Int, Pair<Int?, Int?>>) =
            PhysioExerciseDraft(value.first, value.second, value.third.first, value.third.second)
    }
}

private val physioDraftJson = Json { ignoreUnknownKeys = true }
private val physioExerciseDraftsSerializer = ListSerializer(PhysioExerciseDraft.serializer())

private fun encodePhysioExercises(values: List<Triple<String, Int, Pair<Int?, Int?>>>): String =
    physioDraftJson.encodeToString(
        physioExerciseDraftsSerializer,
        values.map { PhysioExerciseDraft.fromEditorValue(it) },
    )

private fun decodePhysioExercises(
    value: String,
    fallback: List<Triple<String, Int, Pair<Int?, Int?>>>,
): List<Triple<String, Int, Pair<Int?, Int?>>> =
    runCatching {
        physioDraftJson.decodeFromString(physioExerciseDraftsSerializer, value)
            .map(PhysioExerciseDraft::toEditorValue)
    }.getOrDefault(fallback)

/**
 * Guards a half-filled editor on the way out, and returns the function Cancel should call.
 *
 * An untouched form leaves immediately — a confirm on a screen the athlete only glanced at is
 * noise. A dirty one asks, because silently dropping what someone typed is the same instinct the
 * never-silently-delete law exists to check; these two editors can hold up to 500 characters of
 * injury notes, or a title, a region set, a weekly schedule and an unbounded exercise list.
 *
 * The [BackHandler] covers the system gesture; MainActivity's detail bar dispatches back rather
 * than popping the stack, so its arrow lands here too.
 */
@Composable
internal fun rememberDiscardGuard(
    dirty: Boolean,
    onLeave: () -> Unit,
    title: String = "Discard changes?",
    text: String = "What you have filled in here has not been saved.",
    stay: String = "Keep editing",
): () -> Unit {
    var asking by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = dirty) { asking = true }
    if (asking)
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(title) },
            text = { Text(text) },
            confirmButton = {
                TextButton(
                    onClick = {
                        asking = false
                        onLeave()
                    }
                ) {
                    Text("Discard", color = Hyle.Danger)
                }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stay) } },
        )
    return { if (dirty) asking = true else onLeave() }
}

/** Two-face multi-select region picker used by injury + physio editors. */
@Composable
fun RegionPicker(selected: Set<String>, onToggle: (String) -> Unit) {
    var face by rememberSaveable { mutableStateOf(BodyFace.BACK) }
    var regionListOpen by rememberSaveable { mutableStateOf(false) }
    HyleSegmented(
        listOf(BodyFace.FRONT, BodyFace.BACK),
        face,
        { it.name.lowercase().replaceFirstChar(Char::uppercase) },
    ) {
        face = it
    }
    OutlinedButton(
        onClick = { regionListOpen = true },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text("Choose regions from list")
    }
    BodyAtlasCanvas(face = face, selected = selected, onTap = onToggle)
    if (regionListOpen) {
        val regions = BodyAtlas.forFace(face).map { it.id }.sortedBy(::bodyRegionDisplayName)
        AlertDialog(
            onDismissRequest = { regionListOpen = false },
            title = { Text("Choose body regions") },
            text = {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Select each region to include or remove it.", color = Hyle.OnSurfaceDim)
                    regions.forEach { region ->
                        FilterChip(
                            selected = region in selected,
                            onClick = { onToggle(region) },
                            label = { Text(bodyRegionDisplayName(region)) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { regionListOpen = false }) { Text("Done") }
            },
        )
    }
}

@Composable
fun InjuryEditScreen(
    vm: BodyViewModel,
    injuryId: String?,
    onDone: () -> Unit,
    onOpenDocument: (String) -> Unit,
) {
    LaunchedEffect(Unit) { vm.load() }
    val injuries by vm.injuries.collectAsState()
    val documents by vm.documents.collectAsState()
    val vaultError by vm.vaultError.collectAsState()
    val existing = injuries.firstOrNull { it.id == injuryId }

    var regionsJson by rememberSaveable(existing?.id) {
        mutableStateOf(JsonLists.encode(JsonLists.decode(existing?.regionsJson)))
    }
    val regions = JsonLists.decode(regionsJson).toSet()
    var severity by rememberSaveable(existing?.id) { mutableIntStateOf(existing?.severity ?: 1) }
    var mechanism by
        rememberSaveable(existing?.id) { mutableStateOf(existing?.mechanism ?: "OVERUSE") }
    var status by rememberSaveable(existing?.id) { mutableStateOf(existing?.status ?: "ACTIVE") }
    var notes by rememberSaveable(existing?.id) { mutableStateOf(existing?.notes ?: "") }
    val today = remember { LocalDate.now().toString() }
    var since by rememberSaveable(existing?.id) { mutableStateOf(existing?.onset ?: today) }
    var choosingDay by rememberSaveable { mutableStateOf(false) }
    val dirty =
        regions != JsonLists.decode(existing?.regionsJson).toSet() ||
            severity != (existing?.severity ?: 1) ||
            mechanism != (existing?.mechanism ?: "OVERUSE") ||
            status != (existing?.status ?: "ACTIVE") ||
            notes != (existing?.notes ?: "") ||
            since != (existing?.onset ?: today)
    val leave = rememberDiscardGuard(dirty, onDone)
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteDoc by rememberSaveable { mutableStateOf<String?>(null) }

    val context = androidx.compose.ui.platform.LocalContext.current
    // Saved, because Android can rebuild this screen while the camera is in front of it.
    var pendingCapture by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraError by rememberSaveable { mutableStateOf<String?>(null) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null && existing != null) {
                val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                vm.importDocument(
                    uri,
                    title = "Report ${documents.size + 1}",
                    mime = mime,
                    injuryId = existing.id,
                )
            }
        }
    val camera =
        rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
            val file = pendingCapture?.let(::File)
            val uri = file?.let { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it) }
            pendingCapture = null
            if (captured && uri != null && file != null && existing != null) {
                vm.importDocument(
                    uri,
                    title = "Photo ${documents.size + 1}",
                    mime = "image/jpeg",
                    injuryId = existing.id,
                    sourceFileToDelete = file,
                )
            } else {
                file?.let { runCatching { it.delete() } }
            }
        }
    fun startCameraCapture() {
        cameraError = null
        runCatching {
            val dir = File(context.cacheDir, "camera").apply { mkdirs() }
            val file = File.createTempFile("crocodyl-document-", ".jpg", dir)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            pendingCapture = file.path
            camera.launch(uri)
        }.onFailure {
            pendingCapture?.let { pending -> runCatching { File(pending).delete() } }
            pendingCapture = null
            cameraError = it.message ?: "Camera could not be opened."
        }
    }
    val requestCameraPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCameraCapture()
            else {
                cameraError = "Camera permission is needed to capture a document photo."
                refused = true
            }
        }
    fun captureDocument() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            startCameraCapture()
        } else {
            requestCameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            if (existing == null) "Log injury" else "Injury",
            style = MaterialTheme.typography.headlineMedium,
            color = Hyle.OnBackground,
        )
        HyleSectionHeader("Regions")
        RegionPicker(selected = regions) { id ->
            regionsJson = JsonLists.encode((if (id in regions) regions - id else regions + id).toList())
        }
        HyleSectionHeader("Severity")
        HyleSegmented(listOf(1, 2, 3), severity, { "$it" }) { severity = it }
        HyleSectionHeader("Mechanism")
        HyleSegmented(listOf("ACUTE", "OVERUSE", "UNKNOWN"), mechanism, { it.lowercase() }) {
            mechanism = it
        }
        HyleSectionHeader("Since")
        TextButton(onClick = { choosingDay = true }) {
            Text(LocalDate.parse(since).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)) + "  >")
        }
        if (choosingDay) DayDialog(LocalDate.parse(since), last = LocalDate.now(), onClose = { choosingDay = false }) { since = it.toString() }
        HyleSectionHeader("Status")
        HyleSegmented(listOf("ACTIVE", "RECOVERING", "RESOLVED"), status, { it.lowercase() }) {
            status = it
        }
        if (status == "RESOLVED")
            Text("Resolving stamps today as the resolved date.", color = Hyle.OnSurfaceDim)
        OutlinedTextField(
            notes,
            { notes = it.take(500) },
            label = { Text("Notes") },
            modifier = Modifier.fillMaxWidth(),
        )

        if (existing != null) {
            HyleSectionHeader("Documents (encrypted vault)")
            vaultError?.let { Text(it, color = Hyle.Danger) }
            documents
                .filter { it.injuryId == existing.id }
                .forEach { doc ->
                    HyleListRow(
                        title = doc.title,
                        subtitle = "${doc.mime} · ${doc.sizeBytes / 1024} KB",
                        onClick = { onOpenDocument(doc.id) },
                        trailing = {
                            OutlinedButton(onClick = { confirmDeleteDoc = doc.id }) { Text("Delete") }
                        },
                    )
                }
            // The dialog is keyed by id and resolved against the live list, so a document that has
            // already been retracted (or never existed) simply shows no dialog.
            documents.firstOrNull { it.id == confirmDeleteDoc }?.let { doc ->
                AlertDialog(
                    onDismissRequest = { confirmDeleteDoc = null },
                    title = { Text("Delete this document?") },
                    text = {
                        Text(
                            "It is moved to Recently deleted in Settings → Data, where you can " +
                                "restore it or erase it permanently. The encrypted file stays on " +
                                "this device until you erase it."
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                confirmDeleteDoc = null
                                vm.retractDocument(doc)
                            }
                        ) {
                            Text("Delete", color = Hyle.Danger)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmDeleteDoc = null }) { Text("Keep") }
                    },
                )
            }
            OutlinedButton(
                onClick = { picker.launch(arrayOf("application/pdf", "image/*")) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Attach document (PDF / image)")
            }
            OutlinedButton(onClick = ::captureDocument, modifier = Modifier.fillMaxWidth()) {
                Text("Take document photo")
            }
            cameraError?.let { Text(it, color = Hyle.Danger) }
            if (refused && cameraError != null) TextButton(onClick = { openAppSettings(context) }) { Text("Open app settings") }
        }

        // Save is gated on a region, and used to be the ONLY control here — so an athlete who
        // opened this screen and picked nothing faced a disabled button, no explanation and no way
        // out. Say why it is disabled, and always offer a way to leave.
        if (regions.isEmpty())
            Text(
                "Pick at least one body region to save this injury.",
                color = Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.labelMedium,
            )
        if (existing != null) {
            // Mirrors "Delete rig". An injury logged against the wrong region colours the atlas,
            // badges the Body tab and shapes readiness until it is taken back.
            TextButton(onClick = { confirmDelete = true }) {
                Text("Delete this injury", color = Hyle.Danger)
            }
            if (confirmDelete)
                AlertDialog(
                    onDismissRequest = { confirmDelete = false },
                    title = { Text("Delete this injury?") },
                    text = {
                        Text(
                            "It will stop colouring the body atlas, badging the Body tab and " +
                                "affecting readiness. Nothing is erased — pain entries and any " +
                                "documents attached to it are kept, and you can restore it from " +
                                "Settings → Data."
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                confirmDelete = false
                                vm.deleteInjury(existing.id, onDone)
                            }
                        ) {
                            Text("Delete", color = Hyle.Danger)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmDelete = false }) { Text("Keep") }
                    },
                )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = leave, modifier = Modifier.weight(1f)) { Text("Cancel") }
            Button(
                onClick = {
                    vm.saveInjury(
                        existing,
                        regions.toList(),
                        severity,
                        mechanism,
                        status,
                        notes.ifBlank { null },
                        LocalDate.parse(since),
                    )
                    onDone()
                },
                enabled = regions.isNotEmpty(),
                modifier = Modifier.weight(1f),
            ) {
                Text("Save")
            }
        }
    }
}

@Composable
fun PhysioPlanEditScreen(vm: BodyViewModel, planId: String?, onDone: () -> Unit) {
    LaunchedEffect(Unit) { vm.load() }
    val plans by vm.plans.collectAsState()
    val planExercises by vm.planExercises.collectAsState()
    val existing = plans.firstOrNull { it.id == planId }

    var title by rememberSaveable(existing?.id) { mutableStateOf(existing?.title ?: "") }
    val defaultExercises = listOf(Triple<String, Int, Pair<Int?, Int?>>("", 3, Pair(10, null)))
    val persistedExercises =
        planExercises[existing?.id]?.map { Triple(it.name, it.sets, it.reps to it.holdS) }
            ?: defaultExercises
    var regionsJson by rememberSaveable(existing?.id) {
        mutableStateOf(JsonLists.encode(JsonLists.decode(existing?.targetRegionsJson)))
    }
    val regions = JsonLists.decode(regionsJson).toSet()
    var scheduleJson by rememberSaveable(existing?.id) {
        mutableStateOf(JsonLists.encode(JsonLists.decode(existing?.scheduleJson)))
    }
    val schedule = JsonLists.decode(scheduleJson).toSet()
    var exercisesJson by rememberSaveable(existing?.id, persistedExercises) {
        mutableStateOf(encodePhysioExercises(persistedExercises))
    }
    val exercises = decodePhysioExercises(exercisesJson, persistedExercises)
    fun updateExercises(value: List<Triple<String, Int, Pair<Int?, Int?>>>) {
        exercisesJson = encodePhysioExercises(value)
    }
    var started by rememberSaveable(existing?.id) { mutableStateOf(existing?.beganDate ?: existing?.startDate ?: LocalDate.now().toString()) }
    var choosingStart by rememberSaveable { mutableStateOf(false) }
    val dirty =
        title != (existing?.title ?: "") ||
            regions != JsonLists.decode(existing?.targetRegionsJson).toSet() ||
            schedule != JsonLists.decode(existing?.scheduleJson).toSet() ||
            exercises != persistedExercises || (existing != null && started != (existing.beganDate ?: existing.startDate))
    val leave = rememberDiscardGuard(dirty, onDone)

    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            if (existing == null) "New physio plan" else "Physio plan",
            style = MaterialTheme.typography.headlineMedium,
            color = Hyle.OnBackground,
        )
        OutlinedTextField(
            title,
            { title = it.take(60) },
            label = { Text("Title") },
            modifier = Modifier.fillMaxWidth(),
        )
        HyleSectionHeader("Target regions")
        RegionPicker(selected = regions) { id ->
            regionsJson =
                JsonLists.encode((if (id in regions) regions - id else regions + id).toList())
        }
        HyleSectionHeader("Days")
        HyleDayChips(schedule) { d ->
            scheduleJson = JsonLists.encode((if (d in schedule) schedule - d else schedule + d).toList())
        }
        Label("When it began", "If you had started before you added the plan here, set the real day. Pain before that day is compared with pain now. Planned sessions count from when you added the plan.")
        TextButton(onClick = { choosingStart = true }) {
            Text(LocalDate.parse(started).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) + "  >")
        }
        if (choosingStart) DayDialog(
            LocalDate.parse(started),
            last = existing?.endDate?.let(LocalDate::parse) ?: LocalDate.now(),
            onClose = { choosingStart = false },
        ) { started = it.toString() }
        HyleSectionHeader("Exercises")
        exercises.forEachIndexed { i, (name, sets, repsHold) ->
            OutlinedTextField(
                value = name,
                onValueChange = { v ->
                    updateExercises(
                        exercises.toMutableList().also {
                            it[i] = Triple(v.take(60), sets, repsHold)
                        }
                    )
                },
                label = { Text("Exercise ${i + 1}") },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column {
                    Text("Sets", color = Hyle.OnSurfaceDim)
                    HyleStepper(
                        sets,
                        { v ->
                            updateExercises(
                                exercises.toMutableList().also { it[i] = Triple(name, v, repsHold) }
                            )
                        },
                        1..10,
                    )
                }
                Column {
                    Text("Reps", color = Hyle.OnSurfaceDim)
                    HyleStepper(
                        repsHold.first ?: 0,
                        { v ->
                            updateExercises(
                                exercises.toMutableList().also {
                                    it[i] =
                                        Triple(
                                            name,
                                            sets,
                                            (if (v == 0) null else v) to repsHold.second,
                                        )
                                }
                            )
                        },
                        0..50,
                    )
                }
            }
        }
        OutlinedButton(
            onClick = {
                updateExercises(
                    exercises + Triple<String, Int, Pair<Int?, Int?>>("", 3, Pair(10, null))
                )
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Add exercise")
        }

        if (existing != null && (existing.endDate == null || existing.endDate >= LocalDate.now().toString())) {
            var ending by rememberSaveable { mutableStateOf(false) }
            TextButton(onClick = { ending = true }) { Text("End this plan", color = Hyle.Danger) }
            if (ending) {
                AlertDialog(
                    onDismissRequest = { ending = false },
                    title = { Text("End this plan?") },
                    text = { Text("It stops asking for sessions. What you did under it stays in your history. An ended plan can't be started again, but you can add a new one.") },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                ending = false
                                vm.endPlan(existing.id)
                                onDone()
                            }
                        ) { Text("End plan") }
                    },
                    dismissButton = { TextButton(onClick = { ending = false }) { Text("Keep going") } },
                )
            }
        }

        if (existing != null) DeleteWithQuestion(
            "this plan", "Its exercises and the sessions logged under it go for good. Pain you rated stays.", "Delete this plan",
        ) {
            vm.deletePlan(existing.id)
            onDone()
        }

        if (regions.isEmpty())
            Text(
                "Pick at least one target region to save this plan.",
                color = Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.labelMedium,
            )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = leave, modifier = Modifier.weight(1f)) { Text("Cancel") }
            Button(
                onClick = {
                    vm.savePlan(existing, title, regions.toList(), schedule.toList(), exercises, LocalDate.parse(started))
                    onDone()
                },
                enabled = regions.isNotEmpty(),
                modifier = Modifier.weight(1f),
            ) {
                Text("Save plan")
            }
        }
    }
}

/** Decrypts to the view cache and renders (image, or PDF page count note). Cache wiped on close. */
@Composable
fun DocumentViewerScreen(vm: BodyViewModel, documentId: String, onClose: () -> Unit) {
    // Looked up by id from the database, not from the live list: a retracted document must not be
    // openable even if something still holds its id (a stale route, a back-stack entry). `loaded`
    // separates "still looking" from "looked and it is not available".
    var doc by remember(documentId) { mutableStateOf<DocumentEntity?>(null) }
    var loaded by remember(documentId) { mutableStateOf(false) }
    var file by remember { mutableStateOf<File?>(null) }
    var bitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var failed by remember(documentId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(documentId) {
        doc = vm.documentForView(documentId)
        loaded = true
        val d = doc ?: return@LaunchedEffect
        scope.launch {
            val f =
                try {
                    vm.openDocument(d)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed = true
                    return@launch
                }
            file = f
            bitmap =
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    if (d.mime.contains("pdf")) renderPdfFirstPage(f) else decodePhoto { f.inputStream() }
                }
            failed = bitmap == null
        }
    }

    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            doc?.title ?: "Document",
            style = MaterialTheme.typography.headlineMedium,
            color = Hyle.OnBackground,
        )
        val bmp = bitmap
        if (bmp != null) {
            androidx.compose.foundation.Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = doc?.title,
                modifier = Modifier.fillMaxWidth(),
            )
            if (doc?.mime?.contains("pdf") == true) Text("Only the first page is shown here.", color = Hyle.OnSurfaceDim)
        } else if (loaded && doc == null) {
            Text(
                "This document is not available. If you deleted it, restore it from Settings → Data.",
                color = Hyle.OnSurfaceDim,
            )
        } else if (failed) {
            Text(
                "This phone doesn't have the file behind this record, or can't show it. The record itself is safe.",
                color = Hyle.OnSurfaceDim,
            )
        } else {
            Text("Opening…", color = Hyle.OnSurfaceDim)
        }
        Button(
            onClick = {
                vm.vault.wipeViewCache()
                onClose()
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Close")
        }
    }
}

private fun renderPdfFirstPage(file: File): android.graphics.Bitmap? =
    runCatching {
            val pfd =
                android.os.ParcelFileDescriptor.open(
                    file,
                    android.os.ParcelFileDescriptor.MODE_READ_ONLY,
                )
            val renderer = android.graphics.pdf.PdfRenderer(pfd)
            try {
                val page = renderer.openPage(0)
                try {
                    val scale = 2
                    val bmp =
                        android.graphics.Bitmap.createBitmap(
                            page.width * scale,
                            page.height * scale,
                            android.graphics.Bitmap.Config.ARGB_8888,
                        )
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(
                        bmp,
                        null,
                        null,
                        android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
                    )
                    bmp
                } finally {
                    page.close()
                }
            } finally {
                renderer.close()
            }
        }
        .getOrNull()
