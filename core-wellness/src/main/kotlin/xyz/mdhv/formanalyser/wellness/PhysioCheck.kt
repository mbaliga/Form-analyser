package xyz.mdhv.formanalyser.wellness

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class PainDay(val date: LocalDate, val region: String, val intensity: Int)

/**
 * Pain where a physio plan aims, from before it began against its latest two weeks. It reports the
 * two numbers and the sessions done, and never that one caused the other.
 */
object PhysioCheck {
    const val BEFORE_DAYS = 28L
    /** The first days still count as before, since nothing changes that fast. */
    const val SETTLING_DAYS = 2L
    const val LATEST_DAYS = 14L
    const val MIN_DAYS = 2

    enum class Missing { REGION, BEFORE, TIME, ENDED, LATEST }

    data class Result(
        val sessionsDone: Int,
        /** Null when the plan has no days. */
        val sessionsPlanned: Int?,
        val before: Double? = null,
        val latest: Double? = null,
        /** The places that were rated often enough both before and lately. Only these are compared. */
        val places: List<String> = emptyList(),
        /** On how many days those places were rated, before and lately. */
        val beforeDays: Int = 0,
        val latestDays: Int = 0,
        val ended: Boolean = false,
        /** Why there is no comparison yet, or null when there is one. */
        val missing: Missing? = null,
    ) {
        /** Later minus earlier, so below zero is less pain. */
        val change: Double? = if (missing == null && before != null && latest != null) latest - before else null
    }

    fun check(
        regions: Set<String>,
        start: LocalDate,
        end: LocalDate?,
        days: Set<DayOfWeek>,
        sessions: List<LocalDate>,
        pain: List<PainDay>,
        today: LocalDate,
    ): Result {
        val last = minOf(end ?: today, today)
        val ended = last < today
        // A plan is ended as of yesterday, and a session on its last day still counts.
        val doneDays = sessions.filter { it in start..today }.toSet()
        // Today is only missed once it is over.
        val planned = if (days.isEmpty()) null else
            generateSequence(start) { it.plusDays(1) }.takeWhile { it <= last }
                .count { it.dayOfWeek in days && (it < today || it in doneDays) }
        val settled = start.plusDays(SETTLING_DAYS)
        val from = maxOf(last.minusDays(LATEST_DAYS - 1), settled.plusDays(1))
        // Each place against itself: a sore shoulder before and an easy elbow now say nothing together.
        fun rated(region: String, days: ClosedRange<java.time.chrono.ChronoLocalDate>): List<Int> =
            pain.filter { it.region == region && it.date in days }.groupBy({ it.date }, { it.intensity })
                .map { it.value.max() }.takeIf { it.size >= MIN_DAYS }.orEmpty()
        val before = regions.associateWith { rated(it, start.minusDays(BEFORE_DAYS)..settled) }.filterValues { it.isNotEmpty() }
        val latest = before.keys.associateWith { rated(it, from..last) }.filterValues { it.isNotEmpty() }
        val missing = when {
            regions.isEmpty() -> Missing.REGION
            before.isEmpty() -> Missing.BEFORE
            ChronoUnit.DAYS.between(start, last) < LATEST_DAYS -> if (ended) Missing.ENDED else Missing.TIME
            latest.isEmpty() -> Missing.LATEST
            else -> null
        }
        if (missing != null) return Result(doneDays.size, planned, missing = missing, ended = ended)
        return Result(
            doneDays.size, planned,
            before = latest.keys.map { before.getValue(it).average() }.average(),
            latest = latest.values.map { it.average() }.average(),
            places = latest.keys.sorted(),
            beforeDays = latest.keys.maxOf { before.getValue(it).size },
            latestDays = latest.values.maxOf { it.size },
            ended = ended,
        )
    }

    /** One point of ten is less than people can tell apart reliably. */
    fun phrase(change: Double, ended: Boolean = false): String {
        val since = if (ended) "in its last two weeks than before it began" else "than before you started"
        return when {
            change <= -1.0 -> "Less pain $since"
            change >= 1.0 -> "More pain $since"
            else -> if (ended) "About the same pain in its last two weeks as before it began" else "About the same as before you started"
        }
    }
}
