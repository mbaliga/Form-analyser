package xyz.mdhv.formanalyser.app.domain

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.mdhv.formanalyser.wellness.PainDay
import xyz.mdhv.formanalyser.wellness.PhysioCheck
import xyz.mdhv.formanalyser.app.data.DocumentEntity
import xyz.mdhv.formanalyser.app.data.DocumentRetraction
import xyz.mdhv.formanalyser.app.data.InjuryEntity
import xyz.mdhv.formanalyser.app.data.PainLogEntity
import xyz.mdhv.formanalyser.app.data.PhysioExerciseEntity
import xyz.mdhv.formanalyser.app.data.PhysioPlanEntity
import xyz.mdhv.formanalyser.app.data.PhysioSessionEntity
import xyz.mdhv.formanalyser.app.data.Repository
import xyz.mdhv.formanalyser.app.vault.Vault

class BodyViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repository(app)
    val vault = Vault(app)
    private val documentRetraction = DocumentRetraction(repo.body, vault)

    private val _painToday =
        MutableStateFlow<Map<String, Int>>(emptyMap()) // region -> max intensity today
    val painToday: StateFlow<Map<String, Int>> = _painToday

    private val _painWeeks =
        MutableStateFlow<List<Map<String, Int>>>(emptyList()) // last 8 weeks, oldest first
    val painWeeks: StateFlow<List<Map<String, Int>>> = _painWeeks

    private val _regionHistory = MutableStateFlow<List<PainLogEntity>>(emptyList())
    val regionHistory: StateFlow<List<PainLogEntity>> = _regionHistory

    private val _injuries = MutableStateFlow<List<InjuryEntity>>(emptyList())
    val injuries: StateFlow<List<InjuryEntity>> = _injuries

    private val _plans = MutableStateFlow<List<PhysioPlanEntity>>(emptyList())
    val plans: StateFlow<List<PhysioPlanEntity>> = _plans

    private val _planExercises =
        MutableStateFlow<Map<String, List<PhysioExerciseEntity>>>(emptyMap())
    val planExercises: StateFlow<Map<String, List<PhysioExerciseEntity>>> = _planExercises

    /** The newest session of each plan, so one saved by mistake can be taken back. */
    private val _lastPhysio = MutableStateFlow<Map<String, PhysioSessionEntity>>(emptyMap())
    val lastPhysio: StateFlow<Map<String, PhysioSessionEntity>> = _lastPhysio

    private val _physioChecks = MutableStateFlow<Map<String, PhysioCheck.Result>>(emptyMap())
    /** Pain before and since each plan, by plan. */
    val physioChecks: StateFlow<Map<String, PhysioCheck.Result>> = _physioChecks

    private val _documents = MutableStateFlow<List<DocumentEntity>>(emptyList())
    val documents: StateFlow<List<DocumentEntity>> = _documents

    private val _vaultError = MutableStateFlow<String?>(null)
    val vaultError: StateFlow<String?> = _vaultError

    fun load() {
        viewModelScope.launch {
            val athlete = withContext(Dispatchers.IO) { repo.currentAthlete() } ?: return@launch
            withContext(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                val startOfToday =
                    LocalDate.now()
                        .atStartOfDay(java.time.ZoneId.systemDefault())
                        .toInstant()
                        .toEpochMilli()
                val eightWeeksAgo = now - 8L * 7 * 24 * 3600 * 1000
                val pain = repo.body.painSince(athlete.id, eightWeeksAgo)

                _painToday.value =
                    pain
                        .filter { it.ts >= startOfToday }
                        .groupBy { it.regionId }
                        .mapValues { (_, logs) -> logs.maxOf { it.intensity } }

                _painWeeks.value =
                    (7 downTo 0).map { w ->
                        val from = now - (w + 1L) * 7 * 24 * 3600 * 1000
                        val to = now - w * 7L * 24 * 3600 * 1000
                        pain
                            .filter { it.ts in from until to }
                            .groupBy { it.regionId }
                            .mapValues { (_, logs) -> logs.maxOf { it.intensity } }
                    }

                _injuries.value = repo.body.injuries(athlete.id)
                val plans = repo.body.allPlans(athlete.id)
                _plans.value = plans
                _planExercises.value = plans.associate { it.id to repo.body.exercisesFor(it.id) }
                val physio = plans.associate { it.id to repo.body.physioSessionsFor(it.id) }
                _lastPhysio.value = physio.mapNotNull { (id, sessions) -> sessions.firstOrNull()?.let { id to it } }.toMap()
                val allPain = if (plans.isEmpty()) emptyList() else
                    repo.body.painSince(athlete.id, 0L).map { PainDay(dayOf(it.ts), it.regionId, it.intensity) }
                _physioChecks.value = plans.associate { p ->
                    p.id to PhysioCheck.check(
                        JsonLists.decode(p.targetRegionsJson).toSet(),
                        LocalDate.parse(p.startDate),
                        LocalDate.parse(p.beganDate ?: p.startDate),
                        p.endDate?.let(LocalDate::parse),
                        JsonLists.decode(p.scheduleJson).mapNotNull(::weekday).toSet(),
                        physio[p.id].orEmpty().map { dayOf(it.ts) },
                        allPain,
                        LocalDate.now(),
                    )
                }
                _documents.value = repo.body.documents(athlete.id)
            }
        }
    }

    private fun dayOf(ms: Long): LocalDate =
        java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate()

    /** "MO" to Monday. */
    private fun weekday(code: String) = java.time.DayOfWeek.values().firstOrNull { it.name.startsWith(code.uppercase()) }

    fun loadRegionHistory(regionId: String) {
        viewModelScope.launch {
            val athlete = withContext(Dispatchers.IO) { repo.currentAthlete() } ?: return@launch
            _regionHistory.value =
                withContext(Dispatchers.IO) { repo.body.painForRegion(athlete.id, regionId, 50) }
        }
    }

    fun logPain(regionId: String, intensity: Int, tags: List<String>) {
        viewModelScope.launch {
            val athlete = withContext(Dispatchers.IO) { repo.currentAthlete() } ?: return@launch
            withContext(Dispatchers.IO) { savePain(athlete.id, regionId, intensity, tags) }
            load()
        }
    }

    private suspend fun savePain(athleteId: String, regionId: String, intensity: Int, tags: List<String>, at: Long = System.currentTimeMillis()) {
        // auto-link to an active injury covering this region (Phase 3 §E)
        val injury =
            repo.body.activeInjuries(athleteId).firstOrNull {
                regionId in JsonLists.decode(it.regionsJson)
            }
        repo.body.insertPain(
            PainLogEntity(
                id = UUID.randomUUID().toString(),
                athleteId = athleteId,
                ts = at,
                regionId = regionId,
                intensity = intensity,
                tagsJson = JsonLists.encode(tags),
                injuryId = injury?.id,
            )
        )
    }

    /**
     * Retract an injury the athlete logged by mistake.
     *
     * Not a delete: `pain_log.injuryId` and `document.injuryId` point at this row, and it has fed
     * readiness, the atlas overlay and the coach factsheet for as long as it has existed. It leaves
     * every list and every derived signal, and Settings → Data can put it back.
     */
    fun deleteInjury(id: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.body.retractInjury(id, System.currentTimeMillis()) }
            load()
            onDone()
        }
    }

    /** Retract one pain entry; it stops feeding the heat map and the region signals. */
    fun deletePainLog(id: String, regionId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.body.retractPainLog(id, System.currentTimeMillis()) }
            loadRegionHistory(regionId)
            load()
        }
    }

    /** RESOLVED stamps a resolved date (today, if none) — the invariant from the brief. */
    fun saveInjury(
        existing: InjuryEntity?,
        regions: List<String>,
        severity: Int,
        mechanism: String,
        status: String,
        notes: String?,
        since: LocalDate,
    ) {
        viewModelScope.launch {
            val athlete = withContext(Dispatchers.IO) { repo.currentAthlete() } ?: return@launch
            withContext(Dispatchers.IO) {
                repo.body.upsertInjury(
                    InjuryEntity(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        athleteId = athlete.id,
                        onset = since.toString(),
                        regionsJson = JsonLists.encode(regions),
                        severity = severity,
                        mechanism = mechanism,
                        status = status,
                        resolvedDate =
                            if (status == "RESOLVED")
                                (existing?.resolvedDate ?: LocalDate.now().toString())
                            else null,
                        notes = notes,
                    )
                )
            }
            load()
        }
    }

    fun savePlan(
        existing: PhysioPlanEntity?,
        title: String,
        regions: List<String>,
        schedule: List<String>,
        exercises: List<Triple<String, Int, Pair<Int?, Int?>>>,
        began: LocalDate,
    ) {
        viewModelScope.launch {
            val athlete = withContext(Dispatchers.IO) { repo.currentAthlete() } ?: return@launch
            withContext(Dispatchers.IO) {
                val planId = existing?.id ?: UUID.randomUUID().toString()
                val plan = PhysioPlanEntity(
                    id = planId,
                    athleteId = athlete.id,
                    title = title.ifBlank { "Physio plan" },
                    targetRegionsJson = JsonLists.encode(regions),
                    scheduleJson = JsonLists.encode(schedule),
                    startDate = existing?.startDate ?: LocalDate.now().toString(),
                    beganDate = began.toString(),
                )
                repo.body.upsertPlan(
                    if (existing == null) plan
                    else plan.copy(endDate = existing.endDate, source = existing.source, notes = existing.notes)
                )
                repo.body.clearExercises(planId)
                exercises
                    .filter { it.first.isNotBlank() }
                    .forEach { (name, sets, repsHold) ->
                        repo.body.upsertExercise(
                            PhysioExerciseEntity(
                                id = UUID.randomUUID().toString(),
                                planId = planId,
                                name = name,
                                sets = sets,
                                reps = repsHold.first,
                                holdS = repsHold.second,
                            )
                        )
                    }
            }
            load()
        }
    }

    fun endPlan(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.body.endPlan(id, LocalDate.now().minusDays(1).toString()) }
            load()
        }
    }

    /** For a plan made by mistake. Pain ratings are about the body, so they stay. */
    fun deletePlan(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.body.clearPhysioSessions(id)
                repo.body.clearExercises(id)
                repo.body.deletePlan(id)
            }
            load()
        }
    }

    fun deletePhysioSession(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.body.deletePhysioSession(id) }
            load()
        }
    }

    /** [pain] is how each treated place feels now, for those that were rated. */
    fun logPhysioSession(planId: String, completedExerciseIds: List<String>, note: String?, pain: Map<String, Int> = emptyMap(), day: LocalDate = LocalDate.now()) {
        val at = WaterLog.stamp(day, System.currentTimeMillis())
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.currentAthlete()?.let { a -> pain.forEach { (region, value) -> savePain(a.id, region, value, emptyList(), at) } }
                repo.body.insertPhysioSession(
                    PhysioSessionEntity(
                        UUID.randomUUID().toString(),
                        planId,
                        at,
                        JsonLists.encode(completedExerciseIds),
                        note,
                    )
                )
            }
            load()
        }
    }

    /**
     * Import a document into the encrypted vault. [sourceFileToDelete] is only used for the
     * app-created camera staging file; it is removed after encryption succeeds or fails so a
     * cancelled/failed capture cannot accumulate plaintext images in cache.
     */
    fun importDocument(
        source: Uri,
        title: String,
        mime: String,
        injuryId: String?,
        sourceFileToDelete: File? = null,
    ) {
        viewModelScope.launch {
            val athlete = withContext(Dispatchers.IO) { repo.currentAthlete() }
            if (athlete == null) {
                withContext(Dispatchers.IO) {
                    sourceFileToDelete?.let { runCatching { it.delete() } }
                }
                return@launch
            }
            withContext(Dispatchers.IO) {
                val docId = UUID.randomUUID().toString()
                var encryptedPath: String? = null
                try {
                    val enc = vault.encryptFrom(source, docId)
                    encryptedPath = enc.encPath
                    repo.body.insertDocument(
                        DocumentEntity(
                            id = docId,
                            athleteId = athlete.id,
                            ts = System.currentTimeMillis(),
                            title = title.ifBlank { "Document" },
                            mime = mime,
                            encPath = enc.encPath,
                            sha256 = enc.sha256,
                            sizeBytes = enc.sizeBytes,
                            injuryId = injuryId,
                        )
                    )
                } catch (t: Exception) {
                    if (t is CancellationException) throw t
                    encryptedPath?.let(vault::delete)
                    _vaultError.value = t.message ?: "Import failed"
                } finally {
                    sourceFileToDelete?.let { runCatching { it.delete() } }
                }
            }
            load()
        }
    }

    /**
     * "Delete" for a document is a retraction: the row is hidden and kept, the encrypted file stays
     * in the vault, and Settings -> Data can restore it or erase it permanently.
     */
    fun retractDocument(doc: DocumentEntity) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { documentRetraction.retract(doc.id) }
            load()
        }
    }

    /** A live document by id, or null when it is unknown or retracted — a retracted one is not openable. */
    suspend fun documentForView(id: String): DocumentEntity? =
        withContext(Dispatchers.IO) { repo.body.documentById(id)?.takeIf { it.deletedAt == null } }

    /** Decrypt for viewing; returns the plaintext cache file. */
    suspend fun openDocument(doc: DocumentEntity): File =
        withContext(Dispatchers.IO) {
            val ext =
                when {
                    doc.mime.contains("pdf") -> "pdf"
                    doc.mime.contains("png") -> "png"
                    else -> "jpg"
                }
            vault.decryptToView(doc.encPath, doc.id, ext)
        }

    fun clearVaultError() {
        _vaultError.value = null
    }

    override fun onCleared() {
        vault.wipeViewCache()
        super.onCleared()
    }
}
