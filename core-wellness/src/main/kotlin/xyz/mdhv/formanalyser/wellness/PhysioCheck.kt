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

    enum class Missing { REGION, BEFORE, TIME, LATEST }

    data class Result(
        val sessionsDone: Int,
        /** Null when the plan has no days. */
        val sessionsPlanned: Int?,
        val before: Double?,
        val latest: Double?,
        /** Why there is no comparison yet, or null when there is one. */
        val missing: Missing?,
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
        val doneDays = sessions.filter { it in start..last }.toSet()
        // Today is only missed once it is over.
        val planned = if (days.isEmpty()) null else
            generateSequence(start) { it.plusDays(1) }.takeWhile { it <= last }
                .count { it.dayOfWeek in days && (it < today || it in doneDays) }
        // The worst place on a day speaks for that day, the same as on the body map.
        val byDay = pain.filter { it.region in regions }.groupBy({ it.date }, { it.intensity }).mapValues { it.value.max() }
        val settled = start.plusDays(SETTLING_DAYS)
        val before = byDay.filterKeys { it >= start.minusDays(BEFORE_DAYS) && it <= settled }.values
        val from = maxOf(last.minusDays(LATEST_DAYS - 1), settled.plusDays(1))
        val latest = byDay.filterKeys { it in from..last }.values
        val missing = when {
            regions.isEmpty() -> Missing.REGION
            before.size < MIN_DAYS -> Missing.BEFORE
            ChronoUnit.DAYS.between(start, last) < LATEST_DAYS -> Missing.TIME
            latest.size < MIN_DAYS -> Missing.LATEST
            else -> null
        }
        return Result(
            doneDays.size, planned,
            before.takeIf { it.size >= MIN_DAYS }?.average(),
            latest.takeIf { it.size >= MIN_DAYS }?.average(),
            missing,
        )
    }

    /** One point of ten is less than people can tell apart reliably. */
    fun phrase(change: Double): String = when {
        change <= -1.0 -> "Less pain than before you started"
        change >= 1.0 -> "More pain than before you started"
        else -> "About the same as before you started"
    }
}
