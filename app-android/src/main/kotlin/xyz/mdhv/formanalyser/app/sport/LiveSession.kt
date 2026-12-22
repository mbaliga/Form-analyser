package xyz.mdhv.formanalyser.app.sport

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import xyz.mdhv.crocodyl.fencing.Bout
import xyz.mdhv.crocodyl.fencing.FencerSide
import xyz.mdhv.crocodyl.muaythai.MuayThaiRoundFocus
import xyz.mdhv.crocodyl.muaythai.RoundTimer
import xyz.mdhv.crocodyl.muaythai.Technique
import xyz.mdhv.crocodyl.session.BoutRecord
import xyz.mdhv.crocodyl.session.ClimbRecord
import xyz.mdhv.crocodyl.session.MovementReview
import xyz.mdhv.crocodyl.session.RoundRecord
import xyz.mdhv.crocodyl.session.SessionClock
import xyz.mdhv.crocodyl.session.SessionDocument
import xyz.mdhv.crocodyl.session.Sport

/** The bout being fenced or refereed now. [mySide] is null when refereeing. */
@Serializable
data class LiveBout(val id: String, val bout: Bout, val mySide: FencerSide?, val opponent: String = "")

/** The rounds being timed now. Focus and techniques are kept by round number, from 1. */
@Serializable
data class LiveRounds(
    val timer: RoundTimer,
    val focus: String,
    val focusByRound: Map<Int, String> = emptyMap(),
    val techniques: Map<Int, List<String>> = emptyMap(),
) {
    fun focusOf(round: Int): MuayThaiRoundFocus {
        // A focus chosen for one round carries on until it is changed.
        val id = (round downTo 1).firstNotNullOfOrNull { focusByRound[it] } ?: focus
        return MuayThaiRoundFocus.entries.firstOrNull { it.id == id } ?: MuayThaiRoundFocus.SHADOWBOXING
    }

    fun records(nowMs: Long): List<RoundRecord> =
        timer.rounds(nowMs, ::focusOf) { r -> techniques[r].orEmpty().mapNotNull(Technique::fromId) }
}

/** The climb being tried now. */
@Serializable
data class LiveClimb(
    val id: String,
    val discipline: String,
    val gradeSystem: String,
    val grade: String,
    val wall: String,
    val attemptsAtMs: List<Long> = emptyList(),
)

/** A session under way. Everything needed to pick it up again after the process is gone. */
@Serializable
data class LiveSession(
    val id: String,
    val sport: String,
    val clock: SessionClock,
    val bouts: List<BoutRecord> = emptyList(),
    val rounds: List<RoundRecord> = emptyList(),
    val climbs: List<ClimbRecord> = emptyList(),
    val reviews: List<MovementReview> = emptyList(),
    val bout: LiveBout? = null,
    val timer: LiveRounds? = null,
    val climb: LiveClimb? = null,
) {
    /** The finished session. A bout, timer or climb still open is closed as it stands. */
    fun toDocument(nowMs: Long, note: String?): SessionDocument {
        val openBout = bout?.takeIf { it.bout.events.isNotEmpty() }
            ?.let { it.copy(bout = it.bout.finish(nowMs)) }
            ?.let { it.bout.toRecord(it.id, it.mySide, it.opponent, nowMs) }
        val openClimb = climb?.takeIf { it.attemptsAtMs.isNotEmpty() }?.close("not_sent", null)
        return SessionDocument(
            segments = clock.finish(nowMs),
            bouts = bouts + listOfNotNull(openBout),
            rounds = rounds + timer?.records(nowMs).orEmpty(),
            climbs = climbs + listOfNotNull(openClimb),
            reviews = reviews,
            note = note?.trim()?.take(MAX_NOTE)?.ifBlank { null },
        )
    }

    companion object {
        const val MAX_NOTE = 400

        private val json = Json { ignoreUnknownKeys = true }

        fun encode(session: LiveSession): String = json.encodeToString(session)

        /** Null when the saved text cannot be read, for example after an update changed its shape. */
        fun decode(text: String?): LiveSession? =
            text?.let { runCatching { json.decodeFromString<LiveSession>(it) }.getOrNull() }
                ?.takeIf { Sport.fromId(it.sport) != null }
    }
}

internal fun LiveClimb.close(result: String, ascent: String?): ClimbRecord =
    ClimbRecord(
        id = id,
        discipline = discipline,
        gradeSystem = gradeSystem,
        grade = grade,
        wall = wall,
        attempts = attemptsAtMs.size.coerceAtLeast(1),
        result = result,
        ascent = ascent,
    )
