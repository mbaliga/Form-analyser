package xyz.mdhv.crocodyl.muaythai

import kotlinx.serialization.Serializable
import xyz.mdhv.crocodyl.session.RoundRecord
import xyz.mdhv.crocodyl.session.Stopwatch

/** What the athlete worked on. Their own words for the round, never read from video. */
enum class Technique(val id: String, val label: String) {
    PUNCHES("punches", "Punches"),
    ELBOWS("elbows", "Elbows"),
    KNEES("knees", "Knees"),
    KICKS("kicks", "Kicks"),
    TEEPS("teeps", "Teeps"),
    CLINCH("clinch", "Clinch"),
    DEFENCE("defence", "Defence"),
    FOOTWORK("footwork", "Footwork"),
    ;

    companion object {
        fun fromId(id: String?): Technique? = entries.firstOrNull { it.id == id }
    }
}

@Serializable
data class RoundPlan(val rounds: Int, val workS: Int, val restS: Int) {
    init {
        require(rounds in 1..MAX_ROUNDS) { "rounds must be 1..$MAX_ROUNDS" }
        require(workS in 30..900) { "work must be 30..900 seconds" }
        require(restS in 0..600) { "rest must be 0..600 seconds" }
    }

    val label: String get() = "$rounds × ${clock(workS)} / ${clock(restS)}"

    companion object {
        const val MAX_ROUNDS = 20
        /** Named by their timing: round length differs between sanctioning bodies and classes. */
        val PRESETS = listOf(RoundPlan(3, 180, 60), RoundPlan(3, 120, 60), RoundPlan(5, 180, 120), RoundPlan(5, 180, 60))

        private fun clock(s: Int): String = if (s % 60 == 0) "${s / 60}" else "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }
}

enum class RoundPhase { GET_READY, WORK, REST, DONE }

/** Where the timer stands. [round] counts from 1 and stays on the round just finished during rest. */
data class RoundMoment(val phase: RoundPhase, val round: Int, val remainingMs: Long)

/** The moments worth a sound or a buzz, because nobody looks at a phone mid-round. */
enum class RoundCue { START, WARNING, STOP, DONE }

@Serializable
data class RoundTimer(
    val plan: RoundPlan,
    val watch: Stopwatch = Stopwatch(),
    /** Seconds really worked in rounds that were cut short, by round number. */
    val cutShort: Map<Int, Int> = emptyMap(),
) {
    fun start(nowMs: Long): RoundTimer = copy(watch = watch.start(nowMs))
    fun pause(nowMs: Long): RoundTimer = copy(watch = watch.stop(nowMs))

    /** Jumps to the start of the next phase, keeping the timer running or paused as it was. */
    fun skip(nowMs: Long): RoundTimer {
        val at = watch.elapsedMs(nowMs)
        val moment = momentAt(at)
        return copy(
            watch = Stopwatch(at + moment.remainingMs, if (watch.isRunning) nowMs else null),
            cutShort =
                if (moment.phase == RoundPhase.WORK) cutShort + (moment.round to workedS(moment)) else cutShort,
        )
    }

    fun moment(nowMs: Long): RoundMoment = momentAt(watch.elapsedMs(nowMs))

    private val cycleMs: Long get() = (plan.workS + plan.restS) * 1000L
    private val endMs: Long get() = LEAD_IN_MS + cycleMs * plan.rounds - plan.restS * 1000L

    private fun momentAt(elapsed: Long): RoundMoment {
        if (elapsed < LEAD_IN_MS) return RoundMoment(RoundPhase.GET_READY, 1, LEAD_IN_MS - elapsed)
        if (elapsed >= endMs) return RoundMoment(RoundPhase.DONE, plan.rounds, 0)
        val since = elapsed - LEAD_IN_MS
        val round = (since / cycleMs).toInt() + 1
        val into = since % cycleMs
        val work = plan.workS * 1000L
        return if (into < work) RoundMoment(RoundPhase.WORK, round, work - into)
        else RoundMoment(RoundPhase.REST, round, cycleMs - into)
    }

    private fun workedS(moment: RoundMoment): Int = plan.workS - (moment.remainingMs / 1000).toInt()

    /**
     * Cues passed since the last look. After a gap (the phone slept, the app was away) only the
     * newest is returned, so a burst of old bells never plays.
     */
    fun cueBetween(fromElapsedMs: Long, toElapsedMs: Long): RoundCue? {
        if (toElapsedMs <= fromElapsedMs) return null
        return cues().lastOrNull { (at, _) -> at > fromElapsedMs && at <= toElapsedMs }?.second
    }

    private fun cues(): List<Pair<Long, RoundCue>> = buildList {
        for (r in 0 until plan.rounds) {
            val start = LEAD_IN_MS + cycleMs * r
            val stop = start + plan.workS * 1000L
            add(start to RoundCue.START)
            add(stop - WARNING_MS to RoundCue.WARNING)
            add(stop to if (r == plan.rounds - 1) RoundCue.DONE else RoundCue.STOP)
        }
    }

    /**
     * The rounds actually done. The one under way counts for the time it ran, unless it had barely
     * begun; the timer never credits a round that was only planned.
     */
    fun rounds(nowMs: Long, focus: (Int) -> MuayThaiRoundFocus, techniques: (Int) -> List<Technique>): List<RoundRecord> {
        val moment = moment(nowMs)
        return (1..plan.rounds).mapNotNull { r ->
            val workS = when {
                r < moment.round || moment.phase == RoundPhase.DONE || (r == moment.round && moment.phase == RoundPhase.REST) ->
                    cutShort[r] ?: plan.workS
                r == moment.round && moment.phase == RoundPhase.WORK -> workedS(moment)
                else -> 0
            }
            if (workS < MIN_ROUND_S) null
            else RoundRecord(focus(r).id, workS, if (r < moment.round) plan.restS else 0, techniques(r).map { it.id }, plan.workS)
        }
    }

    companion object {
        const val LEAD_IN_MS = 10_000L
        const val WARNING_MS = 10_000L
        const val MIN_ROUND_S = 10
    }
}
