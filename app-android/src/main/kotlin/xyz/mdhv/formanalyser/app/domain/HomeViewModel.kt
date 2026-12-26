package xyz.mdhv.formanalyser.app.domain

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.data.AppPrefs
import xyz.mdhv.formanalyser.app.data.AthleteEntity
import xyz.mdhv.formanalyser.app.data.PlannedSessionEntity
import xyz.mdhv.formanalyser.app.data.Repository
import xyz.mdhv.formanalyser.app.data.RigEntity
import xyz.mdhv.formanalyser.app.data.ScoringRepository
import xyz.mdhv.formanalyser.app.data.SessionEntity
import xyz.mdhv.formanalyser.app.data.SportSessionEntity
import xyz.mdhv.formanalyser.equipment.PoundageSource
import xyz.mdhv.formanalyser.wellness.ReadinessResult
import xyz.mdhv.formanalyser.wellness.SportDay
import xyz.mdhv.formanalyser.wellness.StreakState
import java.time.LocalDate

/** Home landing state (Phases 1–2). Manual refresh, matching the app's incumbent VM style. */
/** One thing done in training, whichever way it was recorded. */
sealed interface Practice {
    val atMs: Long

    data class Filmed(val session: SessionEntity) : Practice {
        override val atMs get() = session.startedAtEpochMs
    }

    data class Played(val session: SportSessionEntity) : Practice {
        override val atMs get() = session.startedAtEpochMs
    }

    data class Scored(val round: Repository.ScoredRound) : Practice {
        override val atMs get() = round.atMs
    }
}

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repository(app)
    private val prefs = AppPrefs(app)
    private val assembler = WellnessAssembler(repo)

    private val _athlete = MutableStateFlow<AthleteEntity?>(null)
    val athlete: StateFlow<AthleteEntity?> = _athlete

    private val _activeRig = MutableStateFlow<RigEntity?>(null)
    val activeRig: StateFlow<RigEntity?> = _activeRig

    private val _recent = MutableStateFlow<List<SessionEntity>>(emptyList())
    val recent: StateFlow<List<SessionEntity>> = _recent

    private val _sports = MutableStateFlow<List<Sport>?>(null)
    /** Null until read, so Home never flashes a sport the athlete does not train. */
    val sports: StateFlow<List<Sport>?> = _sports

    private val _running = MutableStateFlow<Set<Sport>>(emptySet())
    val running: StateFlow<Set<Sport>> = _running

    private val _recentSport = MutableStateFlow<List<SportSessionEntity>>(emptyList())
    val recentSport: StateFlow<List<SportSessionEntity>> = _recentSport

    private val _recentRounds = MutableStateFlow<List<Repository.ScoredRound>>(emptyList())
    val recentRounds: StateFlow<List<Repository.ScoredRound>> = _recentRounds

    private val _readiness = MutableStateFlow<ReadinessResult?>(null)
    val readiness: StateFlow<ReadinessResult?> = _readiness

    private val _streak = MutableStateFlow<StreakState?>(null)
    val streak: StateFlow<StreakState?> = _streak

    private val _activeInjuryCount = MutableStateFlow(0)
    val activeInjuryCount: StateFlow<Int> = _activeInjuryCount

    private val _practice = MutableStateFlow<List<Practice>?>(null)
    /** Everything ever filmed, played or scored, newest first. Null until read. */
    val practice: StateFlow<List<Practice>?> = _practice

    fun loadPractice() {
        viewModelScope.launch {
            _practice.value = withContext(Dispatchers.IO) {
                val a = repo.currentAthlete() ?: return@withContext emptyList()
                (repo.trainedSessions(a.id).map { Practice.Filmed(it) } +
                        repo.allSportSessions(a.id).map { Practice.Played(it) } +
                        repo.scoredRounds(a.id).map { Practice.Scored(it) })
                    .sortedByDescending { it.atMs }
            }
        }
    }

    private val _openCard = MutableStateFlow<ScoringRepository.OpenCard?>(null)
    val openCard: StateFlow<ScoringRepository.OpenCard?> = _openCard

    /** What is planned for today and tomorrow and not done yet, and the next competition when it is less than two months off. */
    private val _coming = MutableStateFlow<List<PlannedSessionEntity>>(emptyList())
    val coming: StateFlow<List<PlannedSessionEntity>> = _coming

    fun load() {
        viewModelScope.launch {
            _openCard.value = withContext(Dispatchers.IO) { ScoringRepository(getApplication()).openCard() }
            val a = withContext(Dispatchers.IO) { repo.currentAthlete() }
            _athlete.value = a
            _sports.value = prefs.sports.first()
            _running.value = Sport.entries.filter { prefs.liveSession(it).first() != null }.toSet()
            if (a != null) {
                _coming.value = withContext(Dispatchers.IO) { comingUp(repo.log.planned(a.id), LocalDate.now(), assembler.sportDays(a.id)) }
                _activeRig.value = withContext(Dispatchers.IO) { repo.activeRig(a.id) }
                _recent.value = withContext(Dispatchers.IO) { repo.trainedSessions(a.id).takeLast(5).asReversed() }
                _recentSport.value = withContext(Dispatchers.IO) { repo.allSportSessions(a.id).take(5) }
                _recentRounds.value =
                    withContext(Dispatchers.IO) { repo.scoredRounds(a.id).filter { it.linkedSessionId == null }.takeLast(5) }
                _readiness.value = withContext(Dispatchers.IO) { assembler.readiness(a.id) }
                val planned = prefs.plannedRestDays.first()
                _streak.value = withContext(Dispatchers.IO) { assembler.streak(a.id, planned) }
                _activeInjuryCount.value = withContext(Dispatchers.IO) { repo.body.activeInjuries(a.id).size }
            }
        }
    }

    companion object {
        internal fun comingUp(plans: List<PlannedSessionEntity>, today: LocalDate, done: Set<SportDay> = emptySet()): List<PlannedSessionEntity> {
            val next = plans.firstOrNull { it.isCompetition && LocalDate.parse(it.date) in today..today.plusDays(60) }
            val soon = plans.filter {
                val date = LocalDate.parse(it.date)
                (date == today || date == today.plusDays(1)) && (it.isCompetition || SportDay(date, it.sportId) !in done)
            }
            return (soon + listOfNotNull(next)).distinctBy { it.id }
        }
    }

    /** "≈ 36 lbs" / "40 lbs" label for the active rig, or null. */
    fun rigLabel(): String? {
        val rig = _activeRig.value ?: return null
        val ep = Tuning.effectivePoundage(rig, _athlete.value?.drawLengthMm) ?: return rig.name
        val prefix = if (ep.source == PoundageSource.ESTIMATED) "≈ " else ""
        return "${rig.name} · $prefix${"%.0f".format(ep.lbs)} lbs"
    }
}
