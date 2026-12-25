package xyz.mdhv.formanalyser.app.domain

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.mdhv.crocodyl.engine.fatigue.FatigueTrajectory
import xyz.mdhv.crocodyl.engine.model.FeatureVector
import xyz.mdhv.crocodyl.engine.sport.FeatureScoreRelation
import xyz.mdhv.formanalyser.app.capture.PoseRecorder
import xyz.mdhv.formanalyser.app.data.*
import xyz.mdhv.formanalyser.archery.EffectiveHandedness
import xyz.mdhv.formanalyser.archery.HandednessNormalizer
import xyz.mdhv.formanalyser.athlete.SessionDefaults
import xyz.mdhv.formanalyser.model.Handedness
import xyz.mdhv.formanalyser.wellness.DurationModel

/** Pre-check-in data from the gate sheet (≤15 s by construction). Skips are recorded. */
data class PreCheckinData(
    val skipped: Boolean,
    val energy: Int? = null,
    val sleep: Int? = null,
    val motivation: Int? = null,
    val sorenessRegionIds: List<String> = emptyList(),
    val note: String? = null,
)

/** An end filmed within this time of the start belongs to the same session. */
private const val SAME_SESSION_MS = 12 * 3_600_000L

/** One recording. An end takes a few minutes. */
private const val MAX_RECORDING_MS = 20 * 60_000L

/** What the session holds so far, for the closing sheet to confirm or correct. */
data class PostPending(val durationAutoS: Int, val detectedArrows: Int)

/** One line after each recording: what was kept, or why nothing was. */
internal fun captureNotice(
    bodySeen: Boolean,
    shots: Int,
    interrupted: Boolean,
    canRead: Boolean = true,
    full: Boolean = false,
): String {
    val result = when {
        !canRead -> "This phone can't read your form, so only the video was kept."
        !bodySeen -> "No body was seen, so nothing was measured."
        shots == 0 -> "No shots were found."
        shots == 1 -> "1 shot found."
        else -> "$shots shots found."
    }
    return when {
        interrupted -> "Recording stopped because the camera left the screen. $result"
        full -> "Recording stopped at 20 minutes, the longest one end can be. $result"
        else -> result
    }
}

/** A captured shot as the UI sees it: features + outcome + how far it deviates from baseline. */
data class ShotView(
    val id: String,
    val index: Int,
    val features: FeatureVector,
    val score: Double?,
    val stability: Double?,
    val topDeviationFeature: String?,
    val isBaseline: Boolean,
    val drawStartS: Double?,
    val releaseS: Double?,
    val captureMediaId: String?,
)

data class ActiveCapture(val id: String)

data class BaselineInfo(val ready: Boolean, val repCount: Long) {
    val needed: Long
        get() = (8L - repCount).coerceAtLeast(0)
}

internal fun canAcceptSessionStart(sessionStarting: Boolean, recording: Boolean): Boolean =
    !sessionStarting && !recording

/**
 * Drives the IMU-first MVP loop (handoff §11): capture → segment → features → baseline → deviation
 * → fatigue + signal↔score. Uses manual refresh after each mutation (simple and predictable) rather
 * than reactive Room Flows.
 */
class SessionViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repository(app)
    private val prefs = AppPrefs(app)
    private val athleteFeatures = AthleteFeatureRepository(app)
    val recorder = PoseRecorder(app)
    val liveTracking: StateFlow<Boolean>
        get() = recorder.liveTracking

    val liveBowArmAngle: StateFlow<Double?>
        get() = recorder.liveBowArmAngle

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording
    private val _sessionActive = MutableStateFlow(false)
    val sessionActive: StateFlow<Boolean> = _sessionActive
    private val _sessionStarting = MutableStateFlow(false)
    val sessionStarting: StateFlow<Boolean> = _sessionStarting
    private val _sessionStartError = MutableStateFlow<String?>(null)
    val sessionStartError: StateFlow<String?> = _sessionStartError
    private val _sessionStartWarning = MutableStateFlow<String?>(null)
    val sessionStartWarning: StateFlow<String?> = _sessionStartWarning
    private val _shots = MutableStateFlow<List<ShotView>>(emptyList())
    val shots: StateFlow<List<ShotView>> = _shots
    private val _baseline = MutableStateFlow(BaselineInfo(false, 0))
    val baseline: StateFlow<BaselineInfo> = _baseline
    private val _fatigue = MutableStateFlow<FatigueTrajectory?>(null)
    val fatigue: StateFlow<FatigueTrajectory?> = _fatigue
    private val _correlations = MutableStateFlow<List<FeatureScoreRelation>>(emptyList())
    val correlations: StateFlow<List<FeatureScoreRelation>> = _correlations
    private val _athleteName = MutableStateFlow("Athlete")
    val athleteName: StateFlow<String> = _athleteName
    private val _activeRig = MutableStateFlow<RigEntity?>(null)
    val activeRig: StateFlow<RigEntity?> = _activeRig
    private val _athleteHandedness = MutableStateFlow(Handedness.RH)
    val athleteHandedness: StateFlow<Handedness> = _athleteHandedness
    private val _postPending = MutableStateFlow<PostPending?>(null)
    val postPending: StateFlow<PostPending?> = _postPending
    private val _captureMedia = MutableStateFlow<List<CaptureMediaEntity>>(emptyList())
    val captureMedia: StateFlow<List<CaptureMediaEntity>> = _captureMedia
    private val _activeCapture = MutableStateFlow<ActiveCapture?>(null)
    val activeCapture: StateFlow<ActiveCapture?> = _activeCapture
    /** Whether this session is filmed from the last spot. Null when there is nothing to choose. */
    private val _sameCameraSpot = MutableStateFlow<Boolean?>(null)
    val sameCameraSpot: StateFlow<Boolean?> = _sameCameraSpot

    fun setSameCameraSpot(same: Boolean) {
        if (_sameCameraSpot.value != null) _sameCameraSpot.value = same
    }

    /** The open session's spot as noted down: true for a new one. Null when there is nothing to put right. */
    private val _newCameraSpot = MutableStateFlow<Boolean?>(null)
    val newCameraSpot: StateFlow<Boolean?> = _newCameraSpot

    /** Whether the open session is recent enough for another end to belong to it. */
    private val _canFilmMore = MutableStateFlow(false)
    val canFilmMore: StateFlow<Boolean> = _canFilmMore

    /** The last session, while it is recent enough to go on with. */
    private val _unfinished = MutableStateFlow<SessionEntity?>(null)
    val unfinished: StateFlow<SessionEntity?> = _unfinished

    /** Counts recordings that ended at the longest length, with the archer still at the shooting line. */
    private val _stoppedByItself = MutableStateFlow(0)
    val stoppedByItself: StateFlow<Int> = _stoppedByItself

    fun lookForUnfinished() {
        viewModelScope.launch {
            _unfinished.value = withContext(Dispatchers.IO) {
                repo.currentAthlete()?.let { repo.recentSessions(it.id, 1).firstOrNull() }?.takeIf { it.goesOn() }
            }
        }
    }

    private fun SessionEntity.goesOn() = System.currentTimeMillis() - startedAtEpochMs in 0..SAME_SESSION_MS

    fun correctCameraSpot(new: Boolean) {
        val sid = currentSessionId ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.sessionById(sid)?.let { repo.setCameraSpot(it, new) } }
            refresh()
        }
    }

    private val _captureNotice = MutableStateFlow<String?>(null)
    val captureNotice: StateFlow<String?> = _captureNotice
    /** When each capture's first measured frame arrived, which is what its shot times count from. */
    private val poseStarts = mutableMapOf<String, Long>()
    private var spotNoted = true
    private var currentSessionId: String? = null
    private var currentHandednessOverride: Handedness? = null

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.deleteUnlistedClips(java.io.File(app.filesDir, "captures"))
                val days = prefs.rawVideoRetentionDays.first()
                if (days > 0) {
                    repo.purgeCaptureMediaOlderThan(
                        System.currentTimeMillis() - days * 24L * 60L * 60L * 1000L
                    )
                }
            }
            val a =
                withContext(Dispatchers.IO) {
                    repo.ensureAthlete(UUID.randomUUID().toString(), "Athlete", 70.0)
                }
            _athleteName.value = a.displayName
            _athleteHandedness.value = Handedness.fromStorage(a.handedness)
            aimLiveAngle(_athleteHandedness.value)
            _activeRig.value = withContext(Dispatchers.IO) { repo.activeRig(a.id) }
        }
    }

    /** Reads the live angle from the arm that saved shots of this session use. */
    private fun aimLiveAngle(athlete: Handedness) {
        recorder.handedness =
            when (EffectiveHandedness.resolve(athlete, currentHandednessOverride)) {
                Handedness.RH -> xyz.mdhv.formanalyser.archery.pose.Handedness.RIGHT
                Handedness.LH -> xyz.mdhv.formanalyser.archery.pose.Handedness.LEFT
            }
    }

    fun refreshActiveRig() {
        viewModelScope.launch {
            val a = withContext(Dispatchers.IO) { repo.currentAthlete() } ?: return@launch
            _activeRig.value = withContext(Dispatchers.IO) { repo.activeRig(a.id) }
            // It may have been changed in Settings since this screen was last open.
            _athleteHandedness.value = Handedness.fromStorage(a.handedness)
        }
    }

    /**
     * Start a session from the athlete's active rig; legacy draw-weight is written from its
     * effective poundage (measured>estimated>marked) for compatibility. The pre-check-in (or its
     * recorded skip) is written first and linked (Phase 2 §D).
     */
    fun startSession(
        distanceMeters: Int,
        handednessOverride: Handedness? = null,
        pre: PreCheckinData? = null,
        context: SessionDefaults? = null,
    ): Boolean {
        if (!canAcceptSessionStart(_sessionStarting.value, _isRecording.value)) return false
        // A prior session may still be loaded in this ViewModel. Close its capture gate before
        // launching the new asynchronous insert so Capture cannot accidentally record against it.
        currentSessionId = null
        currentHandednessOverride = handednessOverride
        _sessionActive.value = false
        _sessionStarting.value = true
        _sessionStartError.value = null
        _sessionStartWarning.value = null
        _captureNotice.value = null
        viewModelScope.launch {
            var createdSessionId: String? = null
            var createdSessionStartedAt: Long? = null
            var createdSessionRigId: String? = null
            try {
                val athlete =
                    withContext(Dispatchers.IO) { repo.currentAthlete() }
                        ?: run {
                            _sessionStartError.value =
                                "Athlete profile is unavailable. Go back to session setup and try again."
                            return@launch
                        }
                val rig = withContext(Dispatchers.IO) { repo.activeRig(athlete.id) }
                _activeRig.value = rig
                aimLiveAngle(Handedness.fromStorage(athlete.handedness))
                val poundage =
                    rig?.let { Tuning.effectivePoundage(it, athlete.drawLengthMm)?.lbs } ?: 0.0
                val sid = UUID.randomUUID().toString()
                val startedAtMs = System.currentTimeMillis()
                val checkinId = pre?.let { UUID.randomUUID().toString() }
                val checkin =
                    pre?.let { p ->
                        CheckinEntity(
                            checkinId!!,
                            athlete.id,
                            System.currentTimeMillis(),
                            "PRE",
                            p.skipped,
                            p.energy,
                            p.sleep,
                            p.motivation,
                            note = p.note,
                        )
                    }
                val soreness =
                    if (checkinId != null)
                        pre.sorenessRegionIds.distinct().map { SorenessEntity(checkinId, it) }
                    else emptyList()
                withContext(Dispatchers.IO) {
                    repo.createSessionWithPreCheckin(
                        SessionEntity(
                            sid,
                            athlete.id,
                            startedAtMs,
                            poundage,
                            distanceMeters,
                            rigId = rig?.id,
                            handednessOverride = handednessOverride?.name,
                            preCheckinId = checkinId,
                        ),
                        checkin,
                        soreness,
                    )
                }
                currentSessionId = sid
                // A new spot unless told otherwise: a wrong "same" would show as changed form.
                _sameCameraSpot.value =
                    if (withContext(Dispatchers.IO) { repo.hasCameraSpot() }) false else null
                spotNoted = false
                createdSessionId = sid
                createdSessionStartedAt = startedAtMs
                createdSessionRigId = rig?.id
                _sessionActive.value = true
                _shots.value = emptyList()
                _postPending.value = null
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _sessionStartError.value =
                    "Couldn't save this session. Check available storage, then go back to session setup and try again."
            } finally {
                _sessionStarting.value = false
            }
            val savedSessionId = createdSessionId ?: return@launch
            context?.let { defaults ->
                try {
                    withContext(Dispatchers.IO) {
                        athleteFeatures.saveSessionContext(
                            savedSessionId,
                            defaults.copy(rigId = createdSessionRigId ?: defaults.rigId, distanceMeters = distanceMeters),
                            createdSessionStartedAt ?: System.currentTimeMillis(),
                        )
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    _sessionStartWarning.value =
                        "Session saved, but its optional training context couldn't be saved. You can review it later."
                }
            }
            try {
                refresh()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _sessionStartWarning.value =
                    "Session saved, but recent form data couldn't be loaded. Capture can continue."
            }
        }
        return true
    }

    /** Reopen an existing session (e.g. from Home's recent list) into Review. */
    fun openSession(sessionId: String) {
        currentSessionId = sessionId
        spotNoted = true
        _sameCameraSpot.value = null
        currentHandednessOverride = null
        _sessionStarting.value = false
        _sessionStartError.value = null
        _sessionStartWarning.value = null
        _sessionActive.value = true
        _captureNotice.value = null
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                // Filming more into this session has to use the hand it was started with.
                currentHandednessOverride =
                    repo.sessionById(sessionId)?.handednessOverride?.let(Handedness::fromStorage)
                repo.currentAthlete()?.let { aimLiveAngle(Handedness.fromStorage(it.handedness)) }
                // Left before anything was filmed: where the camera stands is still to be said.
                val nothingFilmed = repo.sessionById(sessionId)?.durationS == null && repo.shotCount(sessionId) == 0
                if (nothingFilmed && currentSessionId == sessionId) {
                    spotNoted = false
                    _sameCameraSpot.value = if (repo.hasCameraSpot()) false else null
                }
            }
            refresh()
        }
    }

    private val _deletionPreview = MutableStateFlow<String?>(null)
    /** Non-null while the delete confirmation for the open session is showing. */
    val deletionPreview: StateFlow<String?> = _deletionPreview

    /**
     * Fetch the account of what deleting the open session would remove.
     *
     * Deliberately a separate call from [deleteOpenSession]: asking what would happen is not asking
     * for it to happen, and nothing is touched until the athlete accepts the confirmation.
     */
    fun previewSessionDeletion() {
        val sid = currentSessionId ?: return
        viewModelScope.launch {
            _deletionPreview.value =
                runCatching { withContext(Dispatchers.IO) { repo.previewSessionDeletion(sid) } }
                    .getOrNull()
        }
    }

    fun dismissSessionDeletion() {
        _deletionPreview.value = null
    }

    /** Erase the open session. [onDone] runs on the main thread once the rows are gone. */
    fun deleteOpenSession(onDone: () -> Unit) {
        val sid = currentSessionId ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.deleteSession(sid) }
            currentSessionId = null
            _sessionActive.value = false
            _shots.value = emptyList()
            _fatigue.value = null
            _deletionPreview.value = null
            onDone()
        }
    }

    /** [keepsVideo] lets a phone without the pose library film too: there is then a video, and no shots. */
    private var recordingSinceMs = 0L

    fun startRecording(keepsVideo: Boolean = false) {
        if (!(recorder.isAvailable || keepsVideo) || _isRecording.value) return
        _activeCapture.value = ActiveCapture(UUID.randomUUID().toString())
        _captureNotice.value = null
        noteCameraSpot()
        recorder.start()
        recordingSinceMs = SystemClock.elapsedRealtime()
        _isRecording.value = true
        // Left running, it would fill the phone's memory and lose everything in it.
        val capture = _activeCapture.value?.id
        viewModelScope.launch {
            delay(MAX_RECORDING_MS)
            if (_isRecording.value && _activeCapture.value?.id == capture) stopRecordingAndAnalyze(full = true)
        }
    }

    /** The first recording settles where the camera is for the whole session. */
    private fun noteCameraSpot() {
        val sid = currentSessionId ?: return
        if (spotNoted) return
        spotNoted = true
        val same = _sameCameraSpot.value == true
        _sameCameraSpot.value = null
        if (!same) viewModelScope.launch(Dispatchers.IO) { repo.sessionById(sid)?.let { repo.startCameraSpot(it) } }
    }

    /**
     * Stop capture, segment the window into shots, persist them, and refresh the analysis. The end's
     * time is added to the session, which stays open for the next end until [askHowItWent].
     * [interrupted] is for a recording that the athlete didn't stop themselves.
     */
    fun stopRecordingAndAnalyze(interrupted: Boolean = false, full: Boolean = false) {
        if (!_isRecording.value) return
        _isRecording.value = false
        if (full) _stoppedByItself.value++
        val window = recorder.stop()
        val captureId = _activeCapture.value?.id
        recorder.firstFrameAtMs?.let { at -> captureId?.let { poseStarts[it] = at } }
        val sid = currentSessionId ?: return
        if (window == null) {
            _captureNotice.value =
                captureNotice(bodySeen = false, shots = 0, interrupted = interrupted, canRead = recorder.isAvailable, full = full)
            // Nothing was measured, but the time was still spent. A few seconds is a mistaken tap.
            val seconds = ((SystemClock.elapsedRealtime() - recordingSinceMs) / 1000).toInt()
            if (seconds >= 10) viewModelScope.launch {
                withContext(Dispatchers.IO) { repo.addEnd(sid, seconds, 0) }
                refresh()
            }
            return
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val athlete = repo.currentAthlete() ?: return@withContext
                // Single handedness normalization point: mirror LH captures into the canonical RH
                // frame before the segmenter/extractor touch them (Phase 1 §B).
                val handed =
                    EffectiveHandedness.resolve(
                        Handedness.fromStorage(athlete.handedness),
                        currentHandednessOverride,
                    )
                val normalized = HandednessNormalizer.normalize(window, handed)
                val analysis = ArcheryAnalyzer.analyzeWithSpans(normalized)
                val offset = repo.shotsOnce(sid).maxOfOrNull { it.indexInSession + 1 } ?: 0
                repo.saveShots(
                    analysis.features.mapIndexed { i, f ->
                        val span = analysis.spans.getOrNull(i)
                        ShotEntity(
                            UUID.randomUUID().toString(),
                            sid,
                            athlete.id,
                            offset + i,
                            ArcheryAnalyzer.featuresToJson(f),
                            null,
                            false,
                            span?.drawStartS,
                            span?.releaseS,
                            captureId,
                        )
                    }
                )
                // Idle-trimmed (Phase 2 §A4), and added to the ends filmed before this one.
                val duration = DurationModel.auto(analysis.spans, analysis.recordingSeconds)
                repo.addEnd(sid, duration.seconds.toInt(), analysis.features.size)
                _captureNotice.value =
                    captureNotice(bodySeen = true, shots = analysis.features.size, interrupted = interrupted, full = full)
            }
            refresh()
        }
    }

    /** Attach CameraX's finalized file to the active session and preserve both clock origins. */
    fun attachRawVideo(
        captureId: String,
        path: String,
        videoStartedAtMs: Long,
        durationMs: Long,
        sizeBytes: Long,
    ) {
        val sid = currentSessionId ?: return
        // With no body seen there are no shots to line up with, so any start will do.
        val poseStartedAtMs = poseStarts.remove(captureId) ?: videoStartedAtMs
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.saveCaptureMedia(
                    CaptureMediaEntity(
                        id = captureId,
                        sessionId = sid,
                        path = path,
                        poseStartedAtMs = poseStartedAtMs,
                        videoStartedAtMs = videoStartedAtMs,
                        durationMs = durationMs,
                        sizeBytes = sizeBytes,
                        createdAtMs = System.currentTimeMillis(),
                    )
                )
            }
            _captureMedia.value = withContext(Dispatchers.IO) { repo.captureMedia(sid) }
        }
    }

    fun deleteRawVideo(mediaId: String) {
        val sid = currentSessionId ?: return
        val media = _captureMedia.value.firstOrNull { it.id == mediaId } ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.deleteCaptureMedia(media)
            }
            _captureMedia.value = withContext(Dispatchers.IO) { repo.captureMedia(sid) }
        }
    }

    /** Open the closing sheet, filled in with every end filmed so far. */
    fun askHowItWent() {
        val sid = currentSessionId ?: return
        if (_isRecording.value) return
        viewModelScope.launch {
            _postPending.value = withContext(Dispatchers.IO) {
                val session = repo.sessionById(sid)
                PostPending(session?.durationS ?: 0, session?.arrowsActual ?: repo.shotCount(sid))
            }
        }
    }

    /** Save the post-check-in and close out the session row (duration + arrow reconciliation). */
    fun savePostCheckin(rpe: Double?, feel: Int?, durationOverrideS: Int?, arrowsActual: Int?) {
        val sid = currentSessionId ?: return
        val pending = _postPending.value
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val a = repo.currentAthlete() ?: return@withContext
                val cid = UUID.randomUUID().toString()
                // Closed before: what isn't answered again stays, and the new answers replace the old ones.
                val session = repo.sessionById(sid)
                val before = session?.postCheckinId?.let { repo.wellness.checkinById(it) }?.takeIf { it.deletedAt == null }
                repo.wellness.insertCheckin(
                    CheckinEntity(
                        cid,
                        a.id,
                        // Said days later, it is still about that day.
                        before?.ts ?: System.currentTimeMillis().let { now ->
                            session?.takeIf { now - it.startedAtEpochMs > 12 * 3_600_000L }
                                ?.let { it.startedAtEpochMs + (it.durationS ?: 0) * 1000L } ?: now
                        },
                        "POST",
                        false,
                        rpe = rpe ?: before?.rpe,
                        feel = feel ?: before?.feel,
                    )
                )
                repo.finishSession(
                    sid,
                    cid,
                    durationOverrideS ?: pending?.durationAutoS,
                    arrowsActual ?: pending?.detectedArrows,
                )
                before?.let { repo.wellness.retractCheckin(it.id, System.currentTimeMillis()) }
            }
            _postPending.value = null
        }
    }

    /** Skip the closing sheet. Each end was already added when it was filmed. */
    fun skipPostCheckin() {
        _postPending.value = null
    }

    fun setScore(shotId: String, score: Double?) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.setScore(shotId, score) }
            refresh()
        }
    }

    /** What was read as a shot and wasn't leaves the session's figures. */
    fun removeShot(shotId: String) {
        val sid = currentSessionId ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.removeShot(sid, shotId) }
            refresh()
        }
    }

    fun toggleBaseline(shotId: String, isBaseline: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.setBaseline(shotId, isBaseline) }
            refresh()
        }
    }

    /** Recompute baseline, per-shot deviation, fatigue, and signal→score correlation. */
    private suspend fun refresh() {
        val sid = currentSessionId ?: return
        val c =
            withContext(Dispatchers.IO) {
                val a = repo.currentAthlete() ?: return@withContext null
                val entities = repo.shotsOnce(sid)
                val session = repo.sessionById(sid)
                val baselineFeatures =
                    session?.let { repo.baselineShots(it) }.orEmpty().map {
                        ArcheryAnalyzer.featuresFromJson(it.featuresJson)
                    }
                val model = ArcheryAnalyzer.buildBaseline(baselineFeatures)
                val views =
                    entities.map { e ->
                        val f = ArcheryAnalyzer.featuresFromJson(e.featuresJson)
                        val dev = if (model.isReady()) ArcheryAnalyzer.score(model, f).takeIf { it.perFeature.isNotEmpty() } else null
                        ShotView(
                            e.id,
                            e.indexInSession,
                            f,
                            e.score,
                            dev?.stability,
                            if (dev == null) null else ArcheryAnalyzer.standout(model, f),
                            e.isBaseline,
                            e.drawStartS,
                            e.releaseS,
                            e.captureMediaId,
                        )
                    }
                Computed(
                    views,
                    BaselineInfo(model.isReady(), model.repCount),
                    ArcheryAnalyzer.fatigue(views.sortedBy { it.index }.map { it.features }),
                    ArcheryAnalyzer.correlations(repo.scoredReps(a.id)),
                    session?.goesOn() == true,
                    session?.takeIf { entities.isNotEmpty() }?.let { repo.startsCameraSpot(it) },
                )
            } ?: return
        _shots.value = c.shots
        _baseline.value = c.baseline
        _fatigue.value = c.fatigue
        _correlations.value = c.correlations
        _canFilmMore.value = c.canFilmMore
        _newCameraSpot.value = c.newCameraSpot
        _captureMedia.value = currentSessionId?.let { withContext(Dispatchers.IO) { repo.captureMedia(it) } }.orEmpty()
    }

    private data class Computed(
        val shots: List<ShotView>,
        val baseline: BaselineInfo,
        val fatigue: FatigueTrajectory?,
        val correlations: List<FeatureScoreRelation>,
        val canFilmMore: Boolean,
        val newCameraSpot: Boolean?,
    )

    override fun onCleared() {
        if (_isRecording.value) recorder.stop()
        recorder.close()
        super.onCleared()
    }
}
