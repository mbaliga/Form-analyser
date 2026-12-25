package xyz.mdhv.formanalyser.app.domain

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.data.AppDataReset
import xyz.mdhv.formanalyser.app.data.AppPrefs
import xyz.mdhv.formanalyser.app.data.CaptureMediaEntity
import xyz.mdhv.formanalyser.app.data.DocumentRetraction
import xyz.mdhv.formanalyser.app.data.Repository
import xyz.mdhv.formanalyser.app.data.ScoringRepository
import xyz.mdhv.formanalyser.app.vault.Vault

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = AppPrefs(app)
    private val repo = Repository(app)

    val reduceMotion: Flow<Boolean> = prefs.reduceMotion
    val hapticStrength: Flow<String> = prefs.hapticStrength
    val glowIntensity: Flow<Int> = prefs.glowIntensity
    val themeMode: Flow<String> = prefs.themeMode
    val keepRawVideo: Flow<Boolean> = prefs.keepRawVideo
    val rawVideoRetentionDays: Flow<Int> = prefs.rawVideoRetentionDays

    fun setReduceMotion(v: Boolean) = viewModelScope.launch { prefs.setReduceMotion(v) }

    fun setHapticStrength(v: String) = viewModelScope.launch { prefs.setHapticStrength(v) }

    fun setGlowIntensity(v: Int) = viewModelScope.launch { prefs.setGlowIntensity(v) }

    fun setThemeMode(v: String) = viewModelScope.launch { prefs.setThemeMode(v) }

    fun setKeepRawVideo(v: Boolean) = viewModelScope.launch { prefs.setKeepRawVideo(v) }

    fun setRawVideoRetentionDays(v: Int) =
        viewModelScope.launch { prefs.setRawVideoRetentionDays(v) }

    private val _clips = MutableStateFlow<List<CaptureMediaEntity>>(emptyList())
    /** Every clip kept on this phone, also those whose session was deleted. */
    val clips: StateFlow<List<CaptureMediaEntity>> = _clips

    fun loadClips() {
        viewModelScope.launch { _clips.value = withContext(Dispatchers.IO) { repo.allCaptureMedia() } }
    }

    fun deleteClip(clip: CaptureMediaEntity) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.deleteCaptureMedia(clip) }
            loadClips()
        }
    }

    /** Wipe everything on device and drop back to onboarding. */
    fun wipe(onDone: () -> Unit, onFailure: () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { AppDataReset.wipe(getApplication()) }
                onDone()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onFailure()
            }
        }
    }

    /**
     * One retracted row as Settings → Data lists it. [erasable] is true only for rows the athlete may
     * remove for good from here (a vault document); everything else can only be restored.
     */
    data class Retracted(
        val id: String,
        val kind: Kind,
        val label: String,
        val detail: String,
        val erasable: Boolean = false,
    ) {
        enum class Kind {
            SESSION,
            SCORECARD,
            CHECKIN,
            PAIN,
            INJURY,
            DOCUMENT,
            PRACTICE,
            RIG,
        }
    }

    private val scoring = ScoringRepository(app)

    private val _retracted = MutableStateFlow<List<Retracted>>(emptyList())

    /**
     * What deleting actually did, and the way back.
     *
     * The delete confirmations promise the athlete their history is retracted rather than erased.
     * Without somewhere to see and undo it that promise is unfalsifiable — this is the surface that
     * makes it true.
     */
    val retracted: StateFlow<List<Retracted>> = _retracted

    fun loadRetracted() {
        viewModelScope.launch {
            _retracted.value =
                withContext(Dispatchers.IO) {
                    val a = repo.currentAthlete() ?: return@withContext emptyList()
                    repo.retiredRigs(a.id).map { Retracted(it.id, Retracted.Kind.RIG, "Bow", it.name) } +
                    repo.retractedSessions(a.id).map {
                        Retracted(
                            it.id,
                            Retracted.Kind.SESSION,
                            "Training session",
                            "${it.distanceMeters} m · ${it.arrowsActual ?: repo.shotCount(it.id)} arrow(s)",
                        )
                    } +
                        scoring.retractedScorecards().map {
                            Retracted(
                                it.id,
                                Retracted.Kind.SCORECARD,
                                it.roundName,
                                "${it.total} · ${it.distanceMeters} m",
                            )
                        } +
                        repo.wellness.retractedCheckins(a.id).map {
                            Retracted(
                                it.id,
                                Retracted.Kind.CHECKIN,
                                "Check-in",
                                it.kind.lowercase(),
                            )
                        } +
                        repo.body.retractedPainLogs(a.id).map {
                            Retracted(
                                it.id,
                                Retracted.Kind.PAIN,
                                "Pain entry",
                                "${xyz.mdhv.formanalyser.app.ui.plainRegions(it.regionId)} · ${it.intensity}/10",
                            )
                        } +
                        repo.body.retractedInjuries(a.id).map {
                            Retracted(
                                it.id,
                                Retracted.Kind.INJURY,
                                "Injury",
                                "${it.mechanism.lowercase()} · severity ${it.severity}",
                            )
                        } +
                        repo.retractedSportSessions(a.id).map {
                            Retracted(
                                it.id,
                                Retracted.Kind.PRACTICE,
                                Sport.fromId(it.sportId)?.label ?: "Training session",
                                it.summary,
                            )
                        } +
                        repo.body.retractedDocuments(a.id).map {
                            Retracted(
                                it.id,
                                Retracted.Kind.DOCUMENT,
                                it.title,
                                "${it.mime} · ${it.sizeBytes / 1024} KB",
                                erasable = true,
                            )
                        }
                }
        }
    }

    fun restore(item: Retracted) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                when (item.kind) {
                    Retracted.Kind.SESSION -> repo.restoreSession(item.id)
                    Retracted.Kind.SCORECARD -> scoring.restoreScorecard(item.id)
                    Retracted.Kind.CHECKIN -> repo.wellness.restoreCheckin(item.id)
                    Retracted.Kind.PAIN -> repo.body.restorePainLog(item.id)
                    Retracted.Kind.INJURY -> repo.body.restoreInjury(item.id)
                    Retracted.Kind.DOCUMENT -> repo.body.restoreDocument(item.id)
                    Retracted.Kind.RIG -> repo.restoreRig(item.id)
                    Retracted.Kind.PRACTICE -> repo.restoreSportSession(item.id)
                }
            }
            loadRetracted()
        }
    }

    /**
     * Remove a retracted document and its encrypted file for good. Only reachable from the second,
     * separately confirmed step in Settings → Data; refused for anything that is not an erasable,
     * already-retracted document. [onFailed] runs when the file could not be removed, in which case
     * the row is kept so the athlete can retry.
     */
    fun erasePermanently(item: Retracted, onFailed: () -> Unit = {}) {
        if (!item.erasable || item.kind != Retracted.Kind.DOCUMENT) return
        viewModelScope.launch {
            val erased =
                withContext(Dispatchers.IO) {
                    DocumentRetraction(repo.body, Vault(getApplication())).erasePermanently(item.id)
                }
            if (!erased) onFailed()
            loadRetracted()
        }
    }
}
