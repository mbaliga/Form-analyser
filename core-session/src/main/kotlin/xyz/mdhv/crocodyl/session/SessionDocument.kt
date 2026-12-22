package xyz.mdhv.crocodyl.session

import kotlinx.serialization.Serializable

/**
 * What happened in one session. Stored as JSON in `sport_session.detailsJson` and exported with it,
 * so every field has a default and ids are plain strings: an older or newer reader must be able to
 * open the parts it knows.
 */
@Serializable
data class SessionDocument(
    val schemaVersion: Int = VERSION,
    val segments: List<SessionSegment> = emptyList(),
    val bouts: List<BoutRecord> = emptyList(),
    val rounds: List<RoundRecord> = emptyList(),
    val climbs: List<ClimbRecord> = emptyList(),
    val reviews: List<MovementReview> = emptyList(),
    val note: String? = null,
) {
    val isEmpty: Boolean
        get() = segments.isEmpty() && bouts.isEmpty() && rounds.isEmpty() && climbs.isEmpty() && reviews.isEmpty()

    companion object {
        /** 1 was the single-form journal; see [SessionCodec.decode]. */
        const val VERSION = 2
    }
}

/** One touch. [scorer] is "me", "them", "left" or "right". */
@Serializable
data class TouchRecord(val scorer: String, val action: String? = null, val zone: String? = null)

@Serializable
data class BoutRecord(
    val id: String,
    val weapon: String,
    val format: String,
    /** True when the user fenced; false when they refereed two other people. */
    val fenced: Boolean,
    val myScore: Int,
    val theirScore: Int,
    /** "me", "them", or null for practice without a result. In a refereed bout "me" is the left side. */
    val winner: String? = null,
    val fencingTimeS: Int = 0,
    val myCards: List<String> = emptyList(),
    val theirCards: List<String> = emptyList(),
    val doubles: Int = 0,
    val touches: List<TouchRecord> = emptyList(),
    /** Only what the user typed. Never part of a coach request. */
    val opponent: String? = null,
)

@Serializable
data class RoundRecord(
    val focus: String,
    val workS: Int,
    val restS: Int = 0,
    val techniques: List<String> = emptyList(),
)

@Serializable
data class ClimbRecord(
    val id: String,
    /** "boulder", "top_rope", "lead" or "auto_belay". */
    val discipline: String,
    val gradeSystem: String,
    val grade: String,
    val wall: String = "unknown",
    val attempts: Int = 1,
    /** "sent", "zone" or "not_sent". */
    val result: String,
    /** "onsight", "flash", "redpoint" or "clean"; null when not sent or not said. */
    val ascent: String? = null,
)

/** A camera review. Holds numbers only: no frame, landmark or video is kept. */
@Serializable
data class MovementReview(
    val kind: String,
    val seconds: Int,
    /** Share of analysed frames in which every needed joint was visible, 0..1. */
    val coverage: Double,
    val metrics: Map<String, Double> = emptyMap(),
    val label: String? = null,
)
