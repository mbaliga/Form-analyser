package xyz.mdhv.formanalyser.app.domain

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import xyz.mdhv.formanalyser.app.ai.AiSettings
import xyz.mdhv.formanalyser.app.ai.ModelInstall
import xyz.mdhv.formanalyser.app.ai.OnDeviceEngineRegistry
import xyz.mdhv.formanalyser.app.ai.OnDeviceLlmClient
import xyz.mdhv.formanalyser.app.data.AppPrefs
import xyz.mdhv.formanalyser.app.data.Repository
import xyz.mdhv.formanalyser.coach.CoachFacts
import xyz.mdhv.formanalyser.coach.PracticeSummary
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.coach.CoachInsight
import xyz.mdhv.formanalyser.coach.CoachIntent
import xyz.mdhv.formanalyser.coach.CoachModel
import xyz.mdhv.formanalyser.coach.CompletionRequest
import xyz.mdhv.formanalyser.coach.CompletionResult
import xyz.mdhv.formanalyser.coach.LlmClient
import xyz.mdhv.formanalyser.coach.ModelRegistry
import xyz.mdhv.formanalyser.coach.PromptBuilder
import xyz.mdhv.formanalyser.coach.Redaction
import xyz.mdhv.formanalyser.coach.RigSummary
import xyz.mdhv.formanalyser.coach.RuleCoach
import xyz.mdhv.formanalyser.coach.ShotLoadSummary
import xyz.mdhv.formanalyser.coach.WithheldFact
import xyz.mdhv.formanalyser.wellness.InjurySummary

/**
 * The one place where the app's own local data becomes coaching. It has two faces:
 *
 *  - [insights]: the deterministic, offline [RuleCoach] read over the athlete's assembled
 *    [CoachFacts]. Always available.
 *  - [ask]: an optional turn on a language model the athlete installed on the phone. It grounds a
 *    [CoachIntent] over the SAME facts, runs them through [Redaction], builds a prompt from the
 *    *redacted* factsheet and completes it on [client] off the main thread.
 *
 * Neither face can reach a network: the app ships without the internet permission. [client] is a
 * seam only so a test can stand in for the MediaPipe runtime. This VM never duplicates wellness
 * math; it reuses [WellnessAssembler].
 */
class CoachViewModel(
    app: Application,
    private val client: LlmClient,
    private val aiSettings: AiSettings = AiSettings(app),
    private val isInstalled: (String?) -> Boolean = ModelInstall::isInstalled,
) : AndroidViewModel(app) {

    private val repo = Repository(app)
    private val prefs = AppPrefs(app)
    private val assembler = WellnessAssembler(repo)

    /** Deterministic offline coach output. Recomputed by [load]; empty until then / with no data. */
    private val _insights = MutableStateFlow<List<CoachInsight>>(emptyList())
    val insights: StateFlow<List<CoachInsight>> = _insights

    /** True once [load] has run — lets the screen tell "no data" from "not loaded yet". */
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded

    /** The selected coaching task. */
    private val _intent = MutableStateFlow(CoachIntent.SESSION_DEBRIEF)
    val intent: StateFlow<CoachIntent> = _intent

    /** File name of the usable installed model, or null, in which case the screen offers no ask. */
    private val _modelFile = MutableStateFlow<String?>(null)
    val modelFile: StateFlow<String?> = _modelFile

    /** Whether medications start switched on for an ask (Settings; off unless the athlete chose it). */
    private val _medicalDefault = MutableStateFlow(false)
    val medicalDefault: StateFlow<Boolean> = _medicalDefault

    /** The ask lifecycle. Also carries the withheld report so the UI can show what was excluded. */
    private val _ask = MutableStateFlow<CoachAskState>(CoachAskState.Idle)
    val ask: StateFlow<CoachAskState> = _ask

    /** Last-assembled facts, reused by [ask] so a completion doesn't re-hit the DB unnecessarily. */
    @Volatile private var facts: CoachFacts? = null

    fun setIntent(i: CoachIntent) { _intent.value = i }

    fun load() {
        viewModelScope.launch {
            _medicalDefault.value = aiSettings.medicalGrantDefault.first()
            _modelFile.value = installedModelFile()

            val assembled = withContext(Dispatchers.IO) { assembleFacts() }
            facts = assembled
            _insights.value = assembled?.let { RuleCoach.insights(it) } ?: emptyList()
            _loaded.value = true
        }
    }

    /** Trust the file, not just the preference: a deleted or cut-short file reads as not installed. */
    private suspend fun installedModelFile(): String? {
        val path = aiSettings.onDeviceModelPath.first()
        return withContext(Dispatchers.IO) { path?.takeIf(isInstalled)?.let { File(it).name } }
    }

    /**
     * One grounded turn on the installed model. The withheld list travels with every end state, so
     * the athlete always sees what the model was not shown.
     */
    fun ask(intent: CoachIntent, medicalGrant: Boolean) {
        if (_ask.value == CoachAskState.Loading) return
        _ask.value = CoachAskState.Loading
        viewModelScope.launch {
            val file = installedModelFile()
            _modelFile.value = file
            if (file == null) {
                _ask.value = CoachAskState.Error("No model is installed on this phone.", emptyList())
                return@launch
            }
            val keepPrivate = aiSettings.keepPrivate.first()
            _ask.value = withContext<CoachAskState>(Dispatchers.IO) {
                val f = facts ?: assembleFacts()
                    ?: return@withContext CoachAskState.Error("No data to coach on yet.", emptyList())
                val redacted =
                    Redaction.redactFor(f, MODEL, medicalGrant = medicalGrant, keepPrivate = keepPrivate)
                val request = CompletionRequest(model = MODEL, messages = PromptBuilder.build(intent, redacted))
                when (val result = client.complete(request)) {
                    is CompletionResult.Success ->
                        CoachAskState.Ready(file, result.response.text, redacted.withheld)
                    is CompletionResult.Failure ->
                        CoachAskState.Error(result.error.message, redacted.withheld)
                }
            }
        }
    }

    // ── fact assembly (IO + mapping only; all math lives in core-wellness / core-equipment) ──────

    private suspend fun assembleFacts(): CoachFacts? {
        val athlete = repo.currentAthlete() ?: return null
        val id = athlete.id
        val now = System.currentTimeMillis()

        val readiness = assembler.readiness(id)
        val acwrVal = assembler.loadRatio(id)
        val streak = assembler.streak(id, prefs.plannedRestDays.first())

        val sessions = repo.allSessions(id)
        val d7 = now - 7L * 24 * 3600 * 1000
        val d28 = now - 28L * 24 * 3600 * 1000
        val s7 = sessions.filter { it.startedAtEpochMs >= d7 }
        val s28 = sessions.filter { it.startedAtEpochMs >= d28 }
        suspend fun shots(list: List<xyz.mdhv.formanalyser.app.data.SessionEntity>): Int =
            list.sumOf { it.arrowsActual ?: repo.shotCount(it.id) }
        val load = ShotLoadSummary(
            sessions7d = s7.size,
            shots7d = shots(s7),
            sessions28d = s28.size,
            shots28d = shots(s28),
        )

        val practice = repo.allSportSessions(id).filter { it.startedAtEpochMs >= d28 }
            .groupBy { Sport.fromId(it.sportId) }
            .mapNotNull { (sport, group) ->
                sport?.let { PracticeSummary(it.label, group.size, group.sumOf { p -> p.durationSeconds } / 60) }
            }

        val injuries = repo.body.activeInjuries(id).map {
            InjurySummary(regions = JsonLists.decode(it.regionsJson), severity = it.severity)
        }

        val rig = repo.activeRig(id)?.let { r ->
            RigSummary(
                label = r.name,
                bowType = r.bowType,
                drawWeightLbs = Tuning.effectivePoundage(r, athlete.drawLengthMm)?.lbs,
                drawLengthInches = athlete.drawLengthMm?.let { it / 25.4 },
            )
        }

        val latestCheckin = repo.wellness.latestCheckin(id)
        val checkinAgeHours = latestCheckin?.let { (now - it.ts) / 3_600_000.0 }

        return CoachFacts(
            readinessLevel = readiness.level,
            readinessReasons = readiness.reasons,
            acwr = acwrVal,
            practice = practice,
            load = load,
            streak = streak,
            activeInjuries = injuries,
            rig = rig,
            checkinAgeHours = checkinAgeHours,
            // MEDICAL — rides behind an explicit per-request grant in Redaction.
            medications = repo.wellness.medicationNames(),
            // PRIVATE — reaches the model only when the athlete allows it; Redaction gates it.
            moodNote = latestCheckin?.note,
        )
    }

    companion object {
        /**
         * The registry entry that binds redaction to the on-device rules. The installed file, not
         * this id, decides which weights run.
         */
        private val MODEL: CoachModel = ModelRegistry.onDeviceModels().first()

        /** The default wiring: `viewModel(factory = CoachViewModel.factory(app))`. */
        fun factory(app: Application): androidx.lifecycle.ViewModelProvider.Factory =
            object : androidx.lifecycle.ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                    val aiSettings = AiSettings(app)
                    val onDevice = OnDeviceLlmClient(app, modelPath = {
                        runBlocking { aiSettings.onDeviceModelPath.first() }
                    })
                    OnDeviceEngineRegistry.register(onDevice)
                    return CoachViewModel(app, onDevice, aiSettings) as T
                }
            }
    }
}

/** The ask lifecycle surfaced to the UI. [withheld] is the auditable "what it wasn't shown" report. */
sealed interface CoachAskState {
    data object Idle : CoachAskState

    data object Loading : CoachAskState

    data class Ready(
        val modelFile: String,
        val text: String,
        val withheld: List<WithheldFact>,
    ) : CoachAskState

    data class Error(
        val message: String,
        val withheld: List<WithheldFact>,
    ) : CoachAskState
}
