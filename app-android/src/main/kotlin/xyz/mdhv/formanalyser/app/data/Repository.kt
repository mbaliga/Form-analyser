package xyz.mdhv.formanalyser.app.data

import xyz.mdhv.formanalyser.app.domain.Tuning
import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import xyz.mdhv.crocodyl.engine.model.Rep
import xyz.mdhv.formanalyser.app.domain.ArcheryAnalyzer

/** Thin persistence facade over the Room DAOs, with mapping to engine [Rep]s. */
class Repository internal constructor(private val db: AppDatabase) {
    constructor(context: Context) : this(AppDatabase.get(context))

    private val athletes = db.athleteDao()
    private val sessions = db.sessionDao()
    private val rigs = db.rigDao()
    private val shots = db.shotDao()
    private val media = db.captureMediaDao()
    private val sportSessions = db.sportSessionDao()
    private val scoring = db.scoringDao()

    /** Direct DAO access for the wellness (Phase 2) and body (Phase 3) layers — thin by design. */
    val wellness: WellnessDao = db.wellnessDao()
    val body: BodyDao = db.bodyDao()
    val log: AthleteLogDao = db.athleteLogDao()

    suspend fun allSessions(athleteId: String): List<SessionEntity> =
        sessions.allForAthlete(athleteId)

    /**
     * The sessions something was done in. One that was started and left holds no shot, no video, no
     * confirmed time or arrows and no scorecard, and it doesn't count as training.
     */
    suspend fun trainedSessions(athleteId: String): List<SessionEntity> =
        db.trainedSessions(athleteId)

    /** Sessions of every sport recorded in the session screen, newest first. */
    suspend fun allSportSessions(athleteId: String): List<SportSessionEntity> =
        sportSessions.allForAthlete(athleteId)

    /** A finished scorecard as training. One with no arrows on it is nothing shot. */
    data class ScoredRound(
        val id: String,
        val name: String,
        val atMs: Long,
        val arrows: Int,
        val total: Int,
        val rigId: String?,
        val linkedSessionId: String?,
    )

    suspend fun scoredRounds(athleteId: String): List<ScoredRound> {
        val here = sessions.allForAthlete(athleteId).mapTo(HashSet()) { it.id }
        return scoring.completedForAthlete(athleteId).mapNotNull {
            val arrows = scoring.activeArrowCount(it.id).takeIf { n -> n > 0 } ?: return@mapNotNull null
            ScoredRound(it.id, it.roundName, it.completedAt ?: it.updatedAt, arrows, it.total, it.rigId, it.linkedFormSessionId?.takeIf { id -> id in here })
        }
    }

    suspend fun retractedSportSessions(athleteId: String): List<SportSessionEntity> =
        sportSessions.retractedForAthlete(athleteId)

    suspend fun restoreSportSession(id: String) = sportSessions.restore(id)

    /** Takes out something that was read as a shot and wasn't. A confirmed count that matched follows. */
    suspend fun removeShot(sessionId: String, shotId: String) = db.withTransaction {
        val found = shots.countForSession(sessionId)
        shots.delete(shotId)
        if (sessions.byId(sessionId)?.arrowsActual == found) sessions.setArrows(sessionId, shots.countForSession(sessionId))
    }

    suspend fun shotCount(sessionId: String): Int = shots.countForSession(sessionId)

    suspend fun finishSession(
        sessionId: String,
        postCheckinId: String?,
        durationS: Int?,
        arrowsActual: Int?,
    ) = sessions.finishSession(sessionId, postCheckinId, durationS, arrowsActual)

    /** One filmed end: its time and shots join the session's. */
    suspend fun addEnd(sessionId: String, seconds: Int, shots: Int) = sessions.addEnd(sessionId, seconds, shots)

    suspend fun sessionById(id: String): SessionEntity? = sessions.byId(id)

    // --- Athlete profile ---
    suspend fun updateAthlete(athlete: AthleteEntity) = athletes.upsert(athlete)

    // --- Rigs (Phase 1) ---
    fun rigsFor(athleteId: String): Flow<List<RigEntity>> = rigs.observeForAthlete(athleteId)

    /** Every bow, the deleted ones too, because old rounds still need their name and weight. */
    suspend fun rigsOnce(athleteId: String): List<RigEntity> = rigs.forAthleteOnce(athleteId)

    suspend fun activeRig(athleteId: String): RigEntity? = rigs.activeForAthlete(athleteId)

    suspend fun rigCount(athleteId: String): Int = rigs.countForAthlete(athleteId)

    suspend fun upsertRig(rig: RigEntity) = rigs.upsert(rig)

    suspend fun setActiveRig(athleteId: String, rigId: String) = rigs.setActive(athleteId, rigId)

    /**
     * Puts a bow out of sight, for [restoreRig] to bring back. Refuses to delete the active rig or the last remaining rig — caller activates another first.
     */
    suspend fun deleteRig(rig: RigEntity): Boolean {
        if (rig.active) return false
        if (rigsOnce(rig.athleteId).count { !Tuning.isRetired(it) } <= 1) return false
        rigs.upsert(Tuning.retired(rig, System.currentTimeMillis()))
        return true
    }

    suspend fun retiredRigs(athleteId: String): List<RigEntity> = rigsOnce(athleteId).filter(Tuning::isRetired)

    suspend fun restoreRig(id: String) {
        val a = currentAthlete() ?: return
        rigsOnce(a.id).firstOrNull { it.id == id }?.let { rigs.upsert(Tuning.retired(it, null)) }
    }

    suspend fun ensureAthlete(id: String, name: String, bodyMassKg: Double): AthleteEntity {
        val existing = athletes.firstOrNull()
        if (existing != null) return existing
        val a = AthleteEntity(id, name, bodyMassKg)
        athletes.upsert(a)
        return a
    }

    suspend fun currentAthlete(): AthleteEntity? = athletes.firstOrNull()

    suspend fun createSession(session: SessionEntity) = sessions.insert(session)

    /** Persist the required capture session and its pre-check-in as one all-or-nothing operation. */
    suspend fun createSessionWithPreCheckin(
        session: SessionEntity,
        checkin: CheckinEntity?,
        soreness: List<SorenessEntity>,
    ) = db.withTransaction {
        if (checkin != null) {
            wellness.insertCheckin(checkin)
            if (soreness.isNotEmpty()) wellness.insertSoreness(soreness)
        }
        sessions.insert(session)
    }

    fun sessionsFor(athleteId: String): Flow<List<SessionEntity>> = sessions.forAthlete(athleteId)

    suspend fun recentSessions(athleteId: String, limit: Int): List<SessionEntity> =
        sessions.recent(athleteId, limit)

    suspend fun saveShots(shots: List<ShotEntity>) = this.shots.insertAll(shots)

    suspend fun saveCaptureMedia(value: CaptureMediaEntity) = media.insert(value)

    suspend fun captureMedia(sessionId: String): List<CaptureMediaEntity> = media.forSession(sessionId)

    /** Every kept clip, newest first, also those of sessions that were deleted. */
    suspend fun allCaptureMedia(): List<CaptureMediaEntity> = media.all()

    suspend fun deleteCaptureMedia(value: CaptureMediaEntity): Boolean {
        val file = java.io.File(value.path)
        if (file.exists() && !file.delete()) return false
        media.delete(value.id)
        return true
    }

    /** Removes films cut off when the app was killed. They have no ending, so nothing can play or list them. */
    suspend fun deleteUnlistedClips(folder: java.io.File, now: Long = System.currentTimeMillis()) {
        val listed = media.all().mapTo(HashSet()) { java.io.File(it.path).name }
        folder.listFiles().orEmpty()
            .filter { it.isFile && it.name !in listed && now - it.lastModified() > 3_600_000L }
            .forEach { it.delete() }
    }

    suspend fun purgeCaptureMediaOlderThan(cutoffMs: Long): Int {
        val expired = media.olderThan(cutoffMs)
        var removed = 0
        expired.forEach {
            if (deleteCaptureMedia(it)) removed++
        }
        return removed
    }

    fun shotsFor(sessionId: String): Flow<List<ShotEntity>> = shots.forSession(sessionId)

    suspend fun shotsOnce(sessionId: String): List<ShotEntity> = shots.forSessionOnce(sessionId)

    suspend fun setScore(shotId: String, score: Double?) = shots.setScore(shotId, score)

    suspend fun setBaseline(shotId: String, isBaseline: Boolean) =
        shots.setBaseline(shotId, isBaseline)

    /**
     * The good shots this session can be compared with: those filmed from the same camera spot.
     * Angles in a flat picture change when the camera moves, so shots from another spot would show
     * up as changed form. A session from before spots were noted down only counts its own shots.
     */
    suspend fun baselineShots(session: SessionEntity): List<ShotEntity> {
        val spots = wellness.cameraSpots()
        val start = session.startedAtEpochMs
        val from = spots.lastOrNull { it <= start } ?: return shots.forSessionOnce(session.id).filter { it.isBaseline }
        return shots.baselineShots(session.athleteId, from, spots.firstOrNull { it > start } ?: Long.MAX_VALUE)
    }

    /** Whether there is an earlier spot that a new session could still be filmed from. */
    suspend fun hasCameraSpot(): Boolean = wellness.cameraSpots().isNotEmpty()

    /** True when the camera was put somewhere new for [session]; null when there is no earlier spot to have kept. */
    suspend fun startsCameraSpot(session: SessionEntity): Boolean? {
        val spots = wellness.cameraSpots()
        if (spots.none { it < session.startedAtEpochMs }) return null
        return session.startedAtEpochMs in spots
    }

    /** Puts right which spot [session] was filmed from. Its angles stay as they were measured. */
    suspend fun setCameraSpot(session: SessionEntity, new: Boolean) =
        if (new) startCameraSpot(session) else wellness.deleteEvent("camera-spot-${session.id}")

    /** Notes that [session] is the first one filmed from a new spot. */
    suspend fun startCameraSpot(session: SessionEntity) =
        wellness.insertEvent(EventEntity("camera-spot-${session.id}", session.startedAtEpochMs, "New camera spot", "camera_spot"))

    /**
     * What deleting a capture session would destroy — shown to the athlete before anything goes.
     *
     * The linked-scorecard line matters: scores are separate evidence the athlete recorded by hand,
     * so they are kept and detached rather than deleted along with the capture. Saying so up front
     * is the difference between a delete they chose and one that surprised them.
     */
    suspend fun previewSessionDeletion(sessionId: String): String {
        val shotCount = shots.countForSession(sessionId)
        val cards = db.scoringDao().linkedCardCount(sessionId)
        return "$shotCount recorded shot(s) will stop counting towards your streak, your volume " +
            "and your form trends, and this session will leave the calendar. Nothing is erased — " +
            "you can restore it from Settings → Data." +
            (if (media.forSession(sessionId).isNotEmpty()) " Its video stays too, until you delete it in Settings → Capture." else "") +
            if (cards > 0)
                " $cards linked scorecard(s) are unaffected; they simply count as their own " +
                    "session in Progress from then on."
            else ""
    }

    /**
     * Retract a capture session.
     *
     * Not a delete. This session feeds the streak, the load series, the calendar grid and
     * Progress's volume and stability trends; dropping the rows would rewrite all of that with
     * nothing left on the device to account for the change. The athlete asked for it to stop
     * counting, and that is exactly what happens — reversibly.
     *
     * Its shots ride the retraction with no column of their own: they are only ever read by parent
     * id, except the two athlete-wide baseline queries, which now exclude a retracted session's
     * shots so the retraction is not merely cosmetic.
     *
     * A linked scorecard keeps its link, for a restore, but no longer reads as linked, because scores are separate evidence recorded by hand and
     * must go on counting as their own session. Pre- and post-session check-ins are left alone:
     * they are wellness entries about the athlete's body on a day, not properties of a recording.
     */
    suspend fun deleteSession(sessionId: String) =
        db.withTransaction {
            sessions.retract(sessionId, System.currentTimeMillis())
        }

    suspend fun restoreSession(sessionId: String) = sessions.restore(sessionId)

    suspend fun retractedSessions(athleteId: String): List<SessionEntity> =
        sessions.retractedForAthlete(athleteId)

    suspend fun scoredReps(athleteId: String): List<Rep> =
        shots.scoredShots(athleteId).map { it.toRep() }

    fun ShotEntity.toRep(): Rep =
        Rep(
            id = id,
            sessionId = sessionId,
            indexInSession = indexInSession,
            features = ArcheryAnalyzer.featuresFromJson(featuresJson),
            score = score,
        )
}

/** See [Repository.trainedSessions]. */
internal suspend fun AppDatabase.trainedSessions(athleteId: String): List<SessionEntity> =
    sessionDao().allForAthlete(athleteId).filter {
        (it.durationS ?: 0) > 0 || (it.arrowsActual ?: 0) > 0 || shotDao().countForSession(it.id) > 0 ||
            captureMediaDao().forSession(it.id).isNotEmpty() || scoringDao().linkedCardCount(it.id) > 0
    }
