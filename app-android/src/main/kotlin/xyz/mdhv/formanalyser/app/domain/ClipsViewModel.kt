package xyz.mdhv.formanalyser.app.domain

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.mdhv.crocodyl.engine.model.FeatureVector
import xyz.mdhv.crocodyl.movement.MovementKind
import xyz.mdhv.crocodyl.session.MovementReview
import xyz.mdhv.formanalyser.app.data.Repository
import xyz.mdhv.formanalyser.app.sport.MovementText
import xyz.mdhv.formanalyser.app.sport.PastSession
import xyz.mdhv.formanalyser.app.sport.SportSummary
import xyz.mdhv.formanalyser.app.ui.components.featureLabel

/** A kept video with what was measured in it. Only clips with the same [subject] are worth comparing. */
data class Clip(
    val id: String,
    val path: String,
    val atMs: Long,
    val durationMs: Long,
    val subject: String,
    val numbers: Map<String, String> = emptyMap(),
    /** When the camera was last put somewhere new, for archery, or a number of its own when that is not known. Null for the other sports. */
    val cameraSpot: Long? = null,
    /** False for a climb without a name, which could be any climb. */
    val comparable: Boolean = true,
)

class ClipsViewModel(app: Application) : AndroidViewModel(app) {
    private val _clips = MutableStateFlow<List<Clip>?>(null)
    /** Oldest first. Null until read. */
    val clips: StateFlow<List<Clip>?> = _clips

    fun load() {
        viewModelScope.launch { _clips.value = withContext(Dispatchers.IO) { read(Repository(getApplication())) } }
    }

    companion object {
        internal suspend fun read(repo: Repository): List<Clip> {
            val athlete = repo.currentAthlete() ?: return emptyList()
            val media = repo.allCaptureMedia().filter { File(it.path).isFile }.associateBy { it.id }
            val filmed = repo.allSportSessions(athlete.id).flatMap { PastSession.of(it).document.reviews }.mapNotNull { review ->
                val file = media[review.clipId] ?: return@mapNotNull null
                Clip(file.id, file.path, file.videoStartedAtMs, file.durationMs, subject(review), mapOf("Filmed for" to SportSummary.clock(review.seconds * 1000L)) + MovementText.lines(review), comparable = review.kind != MovementKind.CLIMB.id || review.label != null)
            }
            val spots = repo.wellness.cameraSpots()
            val shot = repo.allSessions(athlete.id).flatMap { session ->
                val mine = media.values.filter { it.sessionId == session.id }
                val shots = if (mine.isEmpty()) emptyList() else repo.shotsOnce(session.id)
                mine.map { file ->
                    val features = shots.filter { it.captureMediaId == file.id }.map { ArcheryAnalyzer.featuresFromJson(it.featuresJson) }
                    Clip(
                        file.id, file.path, file.videoStartedAtMs, file.durationMs, "Archery",
                        archeryNumbers(features), spots.lastOrNull { it <= session.startedAtEpochMs } ?: -file.videoStartedAtMs,
                    )
                }
            }
            return (filmed + shot).sortedBy { it.atMs }
        }

        /** What was filmed. A climb is only like another go at the same climb. */
        internal fun subject(review: MovementReview): String {
            val kind = MovementKind.fromId(review.kind)?.let(MovementText::title) ?: review.kind
            return review.label?.let { "$kind / ${it.trim()}" } ?: if (review.kind == MovementKind.CLIMB.id) "Climbs without a name" else kind
        }

        /** The average of the shots in one clip. */
        internal fun archeryNumbers(shots: List<FeatureVector>): Map<String, String> {
            if (shots.isEmpty()) return emptyMap()
            val names = shots.flatMap { it.keys }.distinct()
            return mapOf("Shots" to shots.size.toString()) + names.associate { name ->
                val mean = shots.mapNotNull { it[name] }.average()
                featureLabel(name) to when {
                    name.endsWith("Deg") -> "${Math.round(mean)}°"
                    name.endsWith("S") -> String.format(Locale.getDefault(), "%.1f s", mean)
                    else -> String.format(Locale.getDefault(), "%.2f", mean)
                }
            }
        }

        /** The clips of one subject, whatever way its name was typed. */
        internal fun sameSubject(clips: List<Clip>, subject: String) = clips.filter { it.subject.equals(subject, ignoreCase = true) }

        /** Subjects with at least two clips first, then by the newest clip. */
        internal fun subjects(clips: List<Clip>): List<String> =
            clips.groupBy { it.subject.lowercase() }.values
                .sortedWith(compareByDescending<List<Clip>> { it.size > 1 }.thenByDescending { it.last().atMs })
                .map { it.last().subject }

        /** Each number with its earlier and later value. Archery angles only compare from the same camera spot. */
        internal fun changes(earlier: Clip, later: Clip): List<Triple<String, String, String>> =
            if (earlier.cameraSpot != later.cameraSpot || !earlier.comparable) emptyList()
            else later.numbers.mapNotNull { (name, now) -> earlier.numbers[name]?.let { Triple(name, it, now) } }
    }
}
