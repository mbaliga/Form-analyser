package xyz.mdhv.formanalyser.app.domain

import xyz.mdhv.formanalyser.app.widget.WidgetDates
import java.util.Locale
import java.time.temporal.WeekFields
import java.time.ZoneId
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.data.*
import xyz.mdhv.formanalyser.app.data.AppPrefs
import xyz.mdhv.formanalyser.app.data.SportSessionEntity
import xyz.mdhv.formanalyser.athlete.*

class ProgressViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repository(app)
    private val prefs = AppPrefs(app)
    private val scoring = ScoringRepository(app)
    private val features = AthleteFeatureRepository(app)

    data class ScorePoint(
        val atMs: Long,
        val total: Int,
        val max: Int,
        val roundId: String,
        val roundName: String,
        val rigId: String?,
    )

    /** One kind of round over time. Different rounds never share a line: their scores don't compare. */
    data class ScoreSeries(val roundName: String, val max: Int, val points: List<ScorePoint>)

    data class VolumePoint(val atMs: Long, val arrows: Int)

    data class FormPoint(val atMs: Long, val stability: Double, val sessionId: String)

    data class GoalCard(val entity: GoalEntity, val progress: GoalProgress)

    data class PracticeTotal(val sport: Sport, val sessions: Int, val seconds: Int)

    data class RoundPb(val roundName: String, val score: Int, val max: Int)

    data class RigScoreContext(
        val rigId: String,
        val rigName: String,
        val rounds: Int,
        val averagePercent: Double,
        val bestPercent: Double,
    )

    data class UiState(
        val loading: Boolean = true,
        val scorePoints: List<ScorePoint> = emptyList(),
        val volumePoints: List<VolumePoint> = emptyList(),
        val formPoints: List<FormPoint> = emptyList(),
        val scoreSeries: ScoreSeries? = null,
        val formTrend: TrendSummary? = null,
        val arrows28d: Int = 0,
        val arrowsThisWeek: Int = 0,
        val sessions28d: Int = 0,
        /** Bow figures are only worth space when the athlete shoots. */
        val archer: Boolean = true,
        val practice28d: List<PracticeTotal> = emptyList(),
        val pbs: List<RoundPb> = emptyList(),
        val equipmentContext: List<RigScoreContext> = emptyList(),
        val goals: List<GoalCard> = emptyList(),
        val interventions: List<InterventionEntity> = emptyList(),
        val plans: List<TrainingPlanEntity> = emptyList(),
        val missingEvidence: List<String> = emptyList(),
        /** Surfaced when a write was rejected — e.g. a goal target that is not a real number. */
        val error: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    fun load() {
        viewModelScope.launch {
            // Progress reads every goal, plan and scorecard the athlete has. One malformed row
            // must not brick the whole surface with no way back: without this, a goal that fails
            // GoalDefinition's require() throws on every load and Progress can never be opened
            // again to delete it.
            _state.value =
                runCatching { withContext(Dispatchers.IO) { buildState() } }
                    .getOrElse { t ->
                        UiState(
                            loading = false,
                            missingEvidence =
                                listOf("Could not load Progress: ${t.message ?: "unknown error"}"),
                        )
                    }
        }
    }

    private suspend fun buildState(): UiState {
        val athlete =
            repo.currentAthlete()
                ?: return UiState(loading = false, missingEvidence = listOf("No athlete profile"))
        val formSessions = repo.trainedSessions(athlete.id)
        val scoreSessions = scoring.recent(250).filter { it.status == "FINISHED" }
        val cumulative = scoreSessions.filter { it.scoringKind != "SET_MATCH" && it.roundComplete }
        val scores =
            cumulative
                .sortedBy { it.completedAt ?: it.updatedAt }
                .map { s ->
                    ScorePoint(
                        s.completedAt ?: s.updatedAt,
                        s.total,
                        s.arrowsPerEnd * s.endCount * 10,
                        s.roundId,
                        s.roundName,
                        s.rigId,
                    )
                }
        val form =
            formSessions
                .mapNotNull { s ->
                    val shots = repo.shotsOnce(s.id)
                    val v =
                        formStability(
                            shots.map { ArcheryAnalyzer.featuresFromJson(it.featuresJson) }
                        ) ?: return@mapNotNull null
                    FormPoint(s.startedAtEpochMs, v, s.id)
                }
                .sortedBy { it.atMs }
        // Arrows scored on cards the athlete attached to a capture session fold into that session's
        // volume point; TrainingVolume holds the rule (shared with the home-screen widget).
        val formIds = formSessions.mapTo(mutableSetOf()) { it.id }
        // A link whose capture session is gone is not a link — the card stands on its own rather
        // than folding its arrows into a session that will never be plotted.
        fun ScoreSessionEntity.absorbedBy() = linkedFormSessionId?.takeIf { it in formIds }
        val volume =
            TrainingVolume.points(
                    formSessions.map { s ->
                        TrainingVolume.Capture(
                            s.id,
                            s.startedAtEpochMs,
                            s.arrowsActual ?: repo.shotCount(s.id),
                        )
                    },
                    scoreSessions.map { s ->
                        TrainingVolume.Card(
                            s.completedAt ?: s.updatedAt,
                            s.linkedFormSessionId,
                            scoringArrowCount(s),
                        )
                    },
                )
                .map { VolumePoint(it.atMs, it.arrows) }
        // Filming or scoring during a timed archery practice is the same session, not a second one.
        val archeryTimes = formSessions.map { it.startedAtEpochMs } + scoreSessions.map { it.startedAt }
        val practices = repo.allSportSessions(athlete.id).filterNot { p ->
            p.sportId == Sport.ARCHERY.id &&
                archeryTimes.any { it in p.startedAtEpochMs..(p.startedAtEpochMs + p.durationSeconds * 1000L) }
        }
        val from28 = System.currentTimeMillis() - 28L * 86_400_000L
        val goals =
            features.goals().map { e ->
                GoalCard(
                    e,
                    GoalEngine.evaluate(
                        e.toDefinition(),
                        observationsFor(e, scoreSessions, scores, formSessions, form, volume, practices),
                    ),
                )
            }
        goals
            .filter { it.entity.state == GoalState.ACTIVE.name && it.progress.achieved }
            .forEach { features.setGoalState(it.entity.id, GoalState.ACHIEVED) }
        // From the whole history, not the recent-250 display window, so this agrees with the
        // "New PB" the scorer announces via ScoringDao.previousBest.
        val pbs =
            scoring
                .bestPerRound()
                .map { RoundPb(it.roundName, it.best, it.arrowsPerEnd * it.endCount * 10) }
                .sortedByDescending { it.score.toDouble() / it.max.coerceAtLeast(1) }
        val names = repo.rigsOnce(athlete.id).associate { it.id to it.name }
        val equipment =
            scores
                .filter { it.rigId != null }
                .groupBy { it.rigId!! }
                .map { (rid, p) ->
                    val pct = p.map { 100.0 * it.total / it.max.coerceAtLeast(1) }
                    RigScoreContext(
                        rid,
                        names[rid] ?: "Saved rig",
                        p.size,
                        pct.average(),
                        pct.maxOrNull() ?: 0.0,
                    )
                }
                .sortedByDescending { it.rounds }
        val archer = Sport.ARCHERY in prefs.sports.first() || scores.isNotEmpty() || form.isNotEmpty()
        val missing = buildList {
            if (archer && scores.isEmpty()) add("Score a complete round to unlock score/PB trends")
            if (archer && form.size < 2) add("Record more form sessions to establish a stability trend")
            if (goals.isEmpty()) add("Add a goal to track a target against your own history")
        }
        // From the same day as the week on the home screen widget.
        val thisWeek = WidgetDates.weekStart(LocalDate.now(), WeekFields.of(Locale.getDefault()).firstDayOfWeek)
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return UiState(
            false,
            scores,
            volume.sortedBy { it.atMs },
            form,
            scoreSeries(scores),
            TrendEngine.summarize(
                form.map { MetricObservation(it.atMs, it.stability, it.sessionId) }
            ),
            volume.filter { it.atMs >= from28 }.sumOf { it.arrows },
            volume.filter { it.atMs >= thisWeek }.sumOf { it.arrows },
            (formSessions.map { it.id to it.startedAtEpochMs } +
                    scoreSessions
                        .filter { it.absorbedBy() == null }
                        .map { it.id to (it.completedAt ?: it.updatedAt) } +
                    practices.map { it.id to it.startedAtEpochMs })
                .count { it.second >= from28 },
            archer,
            practices.filter { it.startedAtEpochMs >= from28 }
                .groupBy { Sport.fromId(it.sportId) }
                .mapNotNull { (sport, group) ->
                    sport?.let { PracticeTotal(it, group.size, group.sumOf { s -> s.durationSeconds }) }
                }
                .sortedByDescending { it.seconds },
            pbs,
            equipment,
            goals,
            features.interventions(),
            features.plans(),
            missing,
        )
    }

    private suspend fun observationsFor(
        g: GoalEntity,
        ss: List<ScoreSessionEntity>,
        sp: List<ScorePoint>,
        fs: List<SessionEntity>,
        fp: List<FormPoint>,
        v: List<VolumePoint>,
        practices: List<SportSessionEntity>,
    ): List<MetricObservation> =
        when (GoalMetric.valueOf(g.metric)) {
            GoalMetric.ROUND_TOTAL ->
                sp.filter { g.scopeKey == null || it.roundId == g.scopeKey }
                    .map {
                        MetricObservation(it.atMs, it.total.toDouble(), it.roundId + "@" + it.atMs)
                    }
            GoalMetric.ARROW_AVERAGE ->
                ss.filter { g.scopeKey == null || it.roundId == g.scopeKey }
                    .mapNotNull { s ->
                        val c = scoringArrowCount(s)
                        if (c <= 0) null
                        else
                            MetricObservation(
                                s.completedAt ?: s.updatedAt,
                                s.total.toDouble() / c,
                                s.id,
                            )
                    }
            GoalMetric.VOLUME_ARROWS ->
                v.map { MetricObservation(it.atMs, it.arrows.toDouble(), "volume@${it.atMs}") }
            GoalMetric.FORM_STABILITY ->
                fp.map { MetricObservation(it.atMs, it.stability, it.sessionId) }
            GoalMetric.TRAINING_SESSIONS -> {
                // Same absorption rule the volume/session count uses, so a "sessions per week" goal
                // and the session count on the same screen can never disagree.
                val formIds = fs.mapTo(mutableSetOf()) { it.id }
                fs.map { MetricObservation(it.startedAtEpochMs, 1.0, it.id) } +
                    ss.filter { it.linkedFormSessionId?.takeIf { id -> id in formIds } == null }
                        .map { MetricObservation(it.completedAt ?: it.updatedAt, 1.0, it.id) } +
                    practices.map { MetricObservation(it.startedAtEpochMs, 1.0, it.id) }
            }
            GoalMetric.PHYSIO_ADHERENCE -> physioAdherenceObservation()
        }

    private suspend fun physioAdherenceObservation(): List<MetricObservation> {
        val a = repo.currentAthlete() ?: return emptyList()
        val today = LocalDate.now()
        val from = today.minusDays(27)
        val window =
            repo.body.activePlans(a.id, today.toString()).fold(PhysioAdherence.Window.EMPTY) {
                acc,
                p ->
                acc +
                    PhysioAdherence.forPlan(
                        LocalDate.parse(p.startDate),
                        p.endDate?.let(LocalDate::parse),
                        from,
                        today,
                        JsonLists.decode(p.scheduleJson),
                        repo.body.physioSessionsFor(p.id).map {
                            java.time.Instant.ofEpochMilli(it.ts)
                                .atZone(java.time.ZoneId.systemDefault())
                                .toLocalDate()
                        },
                    )
            }
        val percent = window.percent ?: return emptyList()
        return listOf(MetricObservation(System.currentTimeMillis(), percent, "physio-28d"))
    }

    private suspend fun scoringArrowCount(s: ScoreSessionEntity) =
        xyz.mdhv.formanalyser.app.data.AppDatabase.get(getApplication<Application>())
            .scoringDao()
            .activeArrowCount(s.id)

    fun saveGoal(
        metric: GoalMetric,
        title: String,
        target: Double,
        unit: String,
        direction: GoalDirection,
        aggregation: GoalAggregation,
        targetAtMs: Long? = null,
        scopeKey: String? = null,
    ) = mutate {
        features.saveGoal(
            metric = metric,
            title = title,
            targetValue = target,
            unit = unit,
            direction = direction,
            aggregation = aggregation,
            targetAtMs = targetAtMs,
            scopeKey = scopeKey,
        )
    }

    /** Changes a goal's name and target. What it measures stays, so its progress still fits. */
    fun editGoal(goal: GoalEntity, title: String, target: Double, unit: String) = mutate {
        features.saveGoal(
            existing = goal,
            metric = GoalMetric.valueOf(goal.metric),
            title = title,
            targetValue = target,
            unit = unit,
            direction = GoalDirection.valueOf(goal.direction),
            aggregation = GoalAggregation.valueOf(goal.aggregation),
            targetAtMs = goal.targetAtMs,
            baselineValue = goal.baselineValue,
            scopeKey = goal.scopeKey,
        )
        // A new target has to be met again.
        if (goal.state == GoalState.ACHIEVED.name) features.setGoalState(goal.id, GoalState.ACTIVE)
    }

    fun deleteIntervention(id: String) = mutate { features.dao.deleteIntervention(id) }

    fun endPlan(id: String) = mutate { features.dao.setPlanState(id, "ARCHIVED", System.currentTimeMillis()) }

    fun setGoalState(id: String, s: GoalState) = mutate { features.setGoalState(id, s) }

    fun deleteGoal(id: String) = mutate { features.dao.deleteGoal(id) }

    fun addIntervention(k: String, t: String, n: String?) = mutate {
        features.addIntervention(k, t, n)
    }

    fun savePlan(existing: TrainingPlanEntity?, t: String, p: String, f: String, w: Int?, r: String?) = mutate {
        features.upsertPlan(
            existing, t, p, f,
            existing?.startDate ?: LocalDate.now().toString(), existing?.endDate, w, existing?.intensity ?: "MIXED", r,
        )
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    /**
     * Run a write off the main thread, then reload.
     *
     * The writes validate their input now (see AthleteFeatureRepository.saveGoal), so they can
     * reject. Reporting that back as state rather than letting it escape the coroutine is the
     * difference between "that target isn't a number" and the app disappearing.
     */
    private fun mutate(block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { block() } }
                .onSuccess { load() }
                .onFailure { t ->
                    _state.value =
                        _state.value.copy(error = t.message ?: "Could not save that change")
                }
        }
    }

    companion object {
        /** The round shot last, or the last one shot more than once if there is one. */
        fun scoreSeries(scores: List<ScorePoint>): ScoreSeries? {
            val rounds = scores.sortedBy { it.atMs }.groupBy { it.roundId }.values.sortedByDescending { it.last().atMs }
            val shown = rounds.firstOrNull { it.size > 1 } ?: rounds.firstOrNull() ?: return null
            return ScoreSeries(shown.last().roundName, shown.last().max, shown)
        }

        /**
         * Shot-to-shot consistency across a session, 0–100, averaged over the pose features.
         *
         * Measured as spread against a per-feature tolerance rather than as a coefficient of
         * variation. CV (`sd / |mean|`) is wrong for this data: four of the nine features
         * (`spineLeanDeg`, `shoulderTiltDeg`, `headLeanDeg`, `drawArmTiltDeg`) are deviations from
         * level or vertical, so a well-aligned archer drives the mean toward zero, the ratio
         * explodes, and the score clamps to 0 — the better the alignment, the worse it read.
         * Dispersion is what "stability" means here, and it is meaningful on its own scale.
         *
         * Tolerances are first-pass, in the same spirit as the deviation weights in ArcheryModule:
         * the band of shot-to-shot spread beyond which a feature stops looking repeatable. Worth
         * tuning against real footage and scores.
         */
        fun formStability(shots: List<Map<String, Double>>): Double? {
            if (shots.size < 2) return null
            val vals =
                shots
                    .flatMap { it.keys }
                    .toSet()
                    .mapNotNull { k ->
                        val v = shots.mapNotNull { it[k] }.filter { it.isFinite() }
                        if (v.size < 2) return@mapNotNull null
                        val m = v.average()
                        val sd = sqrt(v.sumOf { (it - m) * (it - m) } / v.size)
                        (1.0 - sd / toleranceFor(k)).coerceIn(0.0, 1.0) * 100
                    }
            return vals.takeIf { it.isNotEmpty() }?.average()
        }

        /** Spread at which a feature stops reading as repeatable, keyed off the unit suffix. */
        private fun toleranceFor(key: String): Double =
            when {
                key.endsWith("Deg") -> 5.0 // degrees of shot-to-shot wobble
                key.endsWith("Ratio") -> 0.10 // stance width, relative to shoulder width
                key.endsWith("S") -> 1.0 // seconds of draw/hold timing
                else -> 1.0
            }
    }
}
