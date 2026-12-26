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

    /** One place, rated on enough days both before and lately. */
    data class Place(val region: String, val before: Double, val beforeDays: Int, val latest: Double, val latestDays: Int) {
        /** Later minus earlier, so below zero is less pain. */
        val change get() = latest - before
        val less get() = change <= -NOTICEABLE
        val more get() = change >= NOTICEABLE
    }

    data class Result(
        val sessionsDone: Int,
        /** Null when the plan has no days. */
        val sessionsPlanned: Int?,
        val places: List<Place> = emptyList(),
        val ended: Boolean = false,
        /** Why there is no comparison yet, or null when there is one. */
        val missing: Missing? = null,
    )

    fun check(
        regions: Set<String>,
        /** When the plan was added here, which is what sessions are counted from. */
        added: LocalDate,
        /** When the physio itself began, which is what pain is compared around. */
        began: LocalDate,
        end: LocalDate?,
        days: Set<DayOfWeek>,
        sessions: List<LocalDate>,
        pain: List<PainDay>,
        today: LocalDate,
    ): Result {
        val last = minOf(end ?: today, today)
        val ended = last < today
        // A plan is ended as of yesterday, and a session on its last day still counts.
        val doneDays = sessions.filter { it in minOf(began, added)..today }.toSet()
        // Today is only missed once it is over.
        val planned = if (days.isEmpty()) null else
            generateSequence(added) { it.plusDays(1) }.takeWhile { it <= last }
                .count { it.dayOfWeek in days && (it < today || it in doneDays) }
        val settled = began.plusDays(SETTLING_DAYS)
        val from = maxOf(last.minusDays(LATEST_DAYS - 1), settled.plusDays(1))
        // Each place against itself: a sore shoulder before and an easy elbow now say nothing together.
        fun rated(region: String, days: ClosedRange<java.time.chrono.ChronoLocalDate>): List<Int> =
            pain.filter { it.region == region && it.date in days }.groupBy({ it.date }, { it.intensity })
                .map { it.value.max() }.takeIf { it.size >= MIN_DAYS }.orEmpty()
        val before = regions.associateWith { rated(it, began.minusDays(BEFORE_DAYS)..settled) }.filterValues { it.isNotEmpty() }
        val latest = before.keys.associateWith { rated(it, from..last) }.filterValues { it.isNotEmpty() }
        val missing = when {
            regions.isEmpty() -> Missing.REGION
            before.isEmpty() -> Missing.BEFORE
            ChronoUnit.DAYS.between(began, last) < LATEST_DAYS -> if (ended) Missing.ENDED else Missing.TIME
            latest.isEmpty() -> Missing.LATEST
            else -> null
        }
        if (missing != null) return Result(doneDays.size, planned, missing = missing, ended = ended)
        val places = latest.map { (region, now) ->
            val then = before.getValue(region)
            Place(region, then.average(), then.size, now.average(), now.size)
        }
        return Result(doneDays.size, planned, places.sortedBy { it.region }, ended)
    }

    /** One point of ten is less than people can tell apart reliably. */
    private const val NOTICEABLE = 1.0

    /** Never one word for places that went different ways. */
    fun phrase(places: List<Place>, ended: Boolean): String {
        val since = if (ended) "in its last two weeks than before it began" else "than before you started"
        return when {
            places.all { it.less } -> "Less pain $since"
            places.all { it.more } -> "More pain $since"
            places.none { it.less || it.more } ->
                if (ended) "About the same pain in its last two weeks as before it began" else "About the same as before you started"
            places.any { it.more } -> "More pain in at least one place $since"
            else -> "Less pain in some places $since"
        }
    }
}
