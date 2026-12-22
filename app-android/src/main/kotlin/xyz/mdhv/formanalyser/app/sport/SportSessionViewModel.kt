package xyz.mdhv.formanalyser.app.sport

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import xyz.mdhv.crocodyl.fencing.Bout
import xyz.mdhv.crocodyl.fencing.BoutFormat
import xyz.mdhv.crocodyl.fencing.FencerSide
import xyz.mdhv.crocodyl.fencing.FencingWeapon
import xyz.mdhv.crocodyl.muaythai.MuayThaiRoundFocus
import xyz.mdhv.crocodyl.muaythai.RoundPlan
import xyz.mdhv.crocodyl.muaythai.RoundTimer
import xyz.mdhv.crocodyl.muaythai.Technique
import xyz.mdhv.crocodyl.session.MovementReview
import xyz.mdhv.crocodyl.session.SegmentKind
import xyz.mdhv.crocodyl.session.SessionClock
import xyz.mdhv.crocodyl.session.SessionCodec
import xyz.mdhv.crocodyl.session.SessionDocument
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.crocodyl.session.Stopwatch
import xyz.mdhv.formanalyser.app.data.AppDatabase
import xyz.mdhv.formanalyser.app.data.AppPrefs
import xyz.mdhv.formanalyser.app.data.SportSessionEntity

data class PastSession(val entity: SportSessionEntity, val document: SessionDocument)

data class SportSessionState(
    val ready: Boolean = false,
    val live: LiveSession? = null,
    val history: List<PastSession> = emptyList(),
    val saving: Boolean = false,
    val message: String? = null,
    /** Offered for undo until the next change. */
    val deleted: SportSessionEntity? = null,
)

/**
 * The session screen for every sport: one session under way, saved after each change, and the ones
 * already done.
 */
class SportSessionViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = AppPrefs(app)
    private val stateHolder = MutableStateFlow(SportSessionState())
    val state: StateFlow<SportSessionState> = stateHolder
    private var sport: Sport? = null

    private fun now() = System.currentTimeMillis()

    fun open(sport: Sport) {
        if (this.sport == sport) return
        this.sport = sport
        viewModelScope.launch {
            val saved = LiveSession.decode(prefs.liveSession(sport).first())
            stateHolder.update { it.copy(ready = true, live = saved) }
            loadHistory()
            // Conflated: a burst of taps writes the last state, never an older one after it.
            var written = saved
            stateHolder.drop(1).collect { s ->
                if (s.live != written) {
                    written = s.live
                    prefs.setLiveSession(sport, s.live?.let(LiveSession::encode))
                }
            }
        }
    }

    private suspend fun loadHistory() {
        val sport = sport ?: return
        val rows = withContext(Dispatchers.IO) {
            val db = AppDatabase.get(getApplication())
            val athlete = db.athleteDao().firstOrNull() ?: return@withContext emptyList()
            db.sportSessionDao().allForAthlete(athlete.id).filter { it.sportId == sport.id }
                .map { PastSession(it, SessionCodec.decode(it.detailsJson) ?: SessionDocument()) }
        }
        stateHolder.update { it.copy(history = rows) }
    }

    private fun edit(change: (LiveSession) -> LiveSession) =
        stateHolder.update { s -> s.live?.let { s.copy(live = change(it), message = null) } ?: s }

    // --- session ---

    fun start(kind: SegmentKind) {
        val sport = sport ?: return
        stateHolder.update {
            if (it.live != null) it
            else it.copy(
                live = LiveSession(UUID.randomUUID().toString(), sport.id, SessionClock.begin(kind, now())),
                message = null,
                deleted = null,
            )
        }
    }

    fun switchTo(kind: SegmentKind) = edit { it.copy(clock = it.clock.switchTo(kind, now())) }

    fun togglePause() = edit {
        it.copy(clock = if (it.clock.isPaused) it.clock.resume(now()) else it.clock.pause(now()))
    }

    /** Stops every clock, so time spent on the finish screen is not trained time. */
    fun pauseToFinish() = edit { s ->
        val now = now()
        s.copy(
            clock = s.clock.pause(now),
            bout = s.bout?.let { it.copy(bout = it.bout.halt(now)) },
            timer = s.timer?.let { it.copy(timer = it.timer.pause(now)) },
        )
    }

    /** Back from the finish screen. A bout or round starts again only when asked to. */
    fun keepGoing() = edit { it.copy(clock = it.clock.resume(now())) }

    /** For a session that was left running overnight. */
    fun setCurrentPartMinutes(minutes: Int) = edit {
        it.copy(clock = it.clock.copy(watch = Stopwatch(minutes * 60_000L)))
    }

    fun discard() = stateHolder.update { it.copy(live = null, message = null) }

    fun save(effort: Int?, note: String) {
        val live = stateHolder.value.live ?: return
        val sport = sport ?: return
        if (stateHolder.value.saving) return
        val document = live.toDocument(now(), note)
        if (document.isEmpty) {
            stateHolder.update { it.copy(live = null, message = "Nothing to save yet, so the session was closed.") }
            return
        }
        stateHolder.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    val db = AppDatabase.get(getApplication())
                    val athlete = db.athleteDao().firstOrNull() ?: error("Finish setting up your profile first.")
                    val duration = document.segments.sumOf { it.durationS }.coerceAtMost(MAX_SESSION_S)
                    db.sportSessionDao().insert(
                        // The live session's own id: saving twice after a crash replaces, never doubles.
                        SportSessionEntity(
                            id = live.id,
                            athleteId = athlete.id,
                            sportId = sport.id,
                            startedAtEpochMs = live.clock.startedAtMs,
                            durationSeconds = duration,
                            perceivedEffortRpe = effort?.takeIf { it in 1..10 },
                            summary = SportSummary.line(sport, document, duration).take(MAX_SUMMARY),
                            detailsJson = SessionCodec.encode(document),
                            featuresJson = JsonObject(SportSummary.features(document).mapValues { JsonPrimitive(it.value) }).toString(),
                        )
                    )
                }
            }
            stateHolder.update {
                outcome.fold(
                    onSuccess = { _ -> it.copy(saving = false, live = null, message = "Saved on this phone.") },
                    // The session stays open, so nothing is lost and it can be tried again.
                    onFailure = { e -> it.copy(saving = false, message = e.message ?: "The session could not be saved.") },
                )
            }
            loadHistory()
        }
    }

    fun delete(session: PastSession) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                AppDatabase.get(getApplication()).sportSessionDao().retract(session.entity.id, now())
            }
            stateHolder.update { it.copy(deleted = session.entity, message = null) }
            loadHistory()
        }
    }

    fun undoDelete() {
        val row = stateHolder.value.deleted ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { AppDatabase.get(getApplication()).sportSessionDao().restore(row.id) }
            stateHolder.update { it.copy(deleted = null) }
            loadHistory()
        }
    }

    fun dismissDeleted() = stateHolder.update { it.copy(deleted = null) }

    fun addReview(review: MovementReview) = edit { it.copy(reviews = it.reviews + review) }

    // --- fencing ---

    fun startBout(weapon: FencingWeapon, format: BoutFormat, mySide: FencerSide?, opponent: String) = edit {
        it.copy(bout = LiveBout(UUID.randomUUID().toString(), Bout(weapon, format), mySide, opponent.take(Bout.MAX_NAME)))
    }

    fun bout(change: Bout.(Long) -> Bout) = edit { s -> s.bout?.let { s.copy(bout = it.copy(bout = it.bout.change(now()))) } ?: s }

    /** Lots for priority are drawn by the phone, evenly and at the moment of asking. */
    fun drawPriority() = bout { now -> priority(if (Random.nextBoolean()) FencerSide.LEFT else FencerSide.RIGHT, now) }

    fun closeBout() = edit { s ->
        val live = s.bout ?: return@edit s
        val record = live.bout.finish(now()).toRecord(live.id, live.mySide, live.opponent, now())
        s.copy(bout = null, bouts = if (live.bout.events.isEmpty()) s.bouts else s.bouts + record)
    }

    fun dropBout() = edit { it.copy(bout = null) }

    // --- Muay Thai ---

    fun startRounds(plan: RoundPlan, focus: MuayThaiRoundFocus) = edit {
        it.copy(timer = LiveRounds(RoundTimer(plan).start(now()), focus.id))
    }

    fun toggleTimer() = edit { s ->
        val t = s.timer ?: return@edit s
        val now = now()
        s.copy(timer = t.copy(timer = if (t.timer.watch.isRunning) t.timer.pause(now) else t.timer.start(now)))
    }

    fun skipPhase() = edit { s -> s.timer?.let { s.copy(timer = it.copy(timer = it.timer.skip(now()))) } ?: s }

    fun setRoundFocus(round: Int, focus: MuayThaiRoundFocus) = edit { s ->
        s.timer?.let { s.copy(timer = it.copy(focusByRound = it.focusByRound + (round to focus.id))) } ?: s
    }

    fun toggleTechnique(round: Int, technique: Technique) = edit { s ->
        val t = s.timer ?: return@edit s
        val chosen = t.techniques[round].orEmpty()
        val next = if (technique.id in chosen) chosen - technique.id else chosen + technique.id
        s.copy(timer = t.copy(techniques = t.techniques + (round to next)))
    }

    fun closeRounds() = edit { s ->
        s.timer?.let { s.copy(timer = null, rounds = s.rounds + it.records(now())) } ?: s
    }

    // --- climbing ---

    fun startClimb(discipline: String, gradeSystem: String, grade: String, wall: String) = edit {
        it.copy(climb = LiveClimb(UUID.randomUUID().toString(), discipline, gradeSystem, grade.trim().take(24), wall))
    }

    fun attempt() = edit { s -> s.climb?.let { s.copy(climb = it.copy(attemptsAtMs = it.attemptsAtMs + now())) } ?: s }

    fun undoAttempt() = edit { s ->
        s.climb?.let { s.copy(climb = it.copy(attemptsAtMs = it.attemptsAtMs.dropLast(1))) } ?: s
    }

    fun closeClimb(result: String, ascent: String?) = edit { s ->
        s.climb?.let { s.copy(climb = null, climbs = s.climbs + it.close(result, ascent)) } ?: s
    }

    fun dropClimb() = edit { it.copy(climb = null) }

    private companion object {
        const val MAX_SUMMARY = 120
        const val MAX_SESSION_S = 86_400
    }
}
