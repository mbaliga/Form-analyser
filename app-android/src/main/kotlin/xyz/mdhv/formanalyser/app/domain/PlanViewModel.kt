package xyz.mdhv.formanalyser.app.domain

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.WeekFields
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.data.AppPrefs
import xyz.mdhv.formanalyser.app.data.PlannedSessionEntity
import xyz.mdhv.formanalyser.app.data.Repository
import xyz.mdhv.formanalyser.wellness.RunUp
import xyz.mdhv.formanalyser.wellness.RunUpWeek
import xyz.mdhv.formanalyser.wellness.SportDay

/** What the athlete typed for a day to come. */
data class PlanDraft(
    val competition: Boolean,
    val sport: Sport,
    val title: String,
    val date: LocalDate,
    val place: String,
    val note: String,
    /** How many weeks in a row, counting the first. */
    val weeks: Int = 1,
)

/** The days to come: practices, competitions and the weeks that lead up to them. */
class PlanViewModel(app: Application) : AndroidViewModel(app) {
    data class Plans(
        val all: List<PlannedSessionEntity>,
        val sports: List<Sport>,
        /** The weeks before the next competition in each sport, by its id. */
        val runUps: Map<String, List<RunUpWeek>>,
        val today: LocalDate,
        val done: Set<SportDay> = emptySet(),
    ) {
        val coming = all.filter { LocalDate.parse(it.date) >= today }

        fun on(day: LocalDate) = all.filter { it.date == day.toString() }

        /** True while a practice planned for [day] has not been done. */
        fun open(day: LocalDate) = on(day).any { !it.isCompetition && SportDay(day, it.sportId) !in done }
    }

    private val repo = Repository(app)
    private val prefs = AppPrefs(app)

    private val _plans = MutableStateFlow<Plans?>(null)
    val plans: StateFlow<Plans?> = _plans

    private val _asked = MutableStateFlow(false)
    /** True when another screen asked for a new plan. */
    val asked: StateFlow<Boolean> = _asked

    fun startNew() { _asked.value = true }

    fun started() { _asked.value = false }

    fun load() = change {}

    /** [changed] runs once the plans on show are the new ones. */
    fun save(draft: PlanDraft, old: PlannedSessionEntity?, changed: () -> Unit) = change(changed) { athleteId ->
        repo.log.savePlanned(rows(draft, old, athleteId, System.currentTimeMillis()))
    }

    fun delete(plan: PlannedSessionEntity, laterToo: Boolean, changed: () -> Unit) = change(changed) {
        val series = plan.seriesId
        if (laterToo && series != null) repo.log.deleteSeriesFrom(series, plan.date) else repo.log.deletePlanned(plan.id)
    }

    private fun change(changed: () -> Unit = {}, write: suspend (String) -> Unit) {
        viewModelScope.launch {
            _plans.value = withContext(Dispatchers.IO) {
                val athlete = repo.currentAthlete() ?: return@withContext null
                write(athlete.id)
                val today = LocalDate.now()
                val all = repo.log.planned(athlete.id)
                val done = WellnessAssembler(repo).sportDays(athlete.id)
                Plans(all, prefs.sports.first(), runUps(all, done, today, WeekFields.of(Locale.getDefault()).firstDayOfWeek), today, done)
            }
            changed()
        }
    }

    companion object {
        internal fun rows(draft: PlanDraft, old: PlannedSessionEntity?, athleteId: String, nowMs: Long): List<PlannedSessionEntity> {
            val weeks = if (old != null || draft.competition) 1 else draft.weeks.coerceAtLeast(1)
            val series = if (weeks > 1) UUID.randomUUID().toString() else old?.seriesId?.takeUnless { draft.competition }
            return (0 until weeks).map { week ->
                PlannedSessionEntity(
                    id = old?.id ?: UUID.randomUUID().toString(),
                    athleteId = athleteId,
                    kind = if (draft.competition) PlannedSessionEntity.COMPETITION else PlannedSessionEntity.PRACTICE,
                    sportId = draft.sport.id,
                    date = draft.date.plusWeeks(week.toLong()).toString(),
                    title = draft.title.trim().ifEmpty { if (draft.competition) "Competition" else "Practice" },
                    place = draft.place.trim().ifEmpty { null },
                    note = draft.note.trim().ifEmpty { null },
                    seriesId = series,
                    createdAtMs = old?.createdAtMs ?: nowMs,
                    updatedAtMs = nowMs,
                )
            }
        }

        internal fun runUps(all: List<PlannedSessionEntity>, done: Set<SportDay>, today: LocalDate, firstDay: DayOfWeek = DayOfWeek.MONDAY): Map<String, List<RunUpWeek>> {
            val planned = all.filterNot { it.isCompetition }.map { SportDay(LocalDate.parse(it.date), it.sportId) }
            return all.filter { it.isCompetition && LocalDate.parse(it.date) >= today }
                .distinctBy { it.sportId }
                .associate { it.id to RunUp.weeks(SportDay(LocalDate.parse(it.date), it.sportId), today, firstDay, planned, done) }
        }
    }
}
