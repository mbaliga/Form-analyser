package xyz.mdhv.formanalyser.wellness

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** A sport on a day, planned or done. */
data class SportDay(val date: LocalDate, val sport: String)

/** One week on the way to a competition: days trained, days still planned, and planned days that passed without training. */
data class RunUpWeek(val start: LocalDate, val done: Int, val ahead: Int, val missed: Int)

/** The way to a competition, in weeks: what was planned and what was done. It counts, and advises nothing. */
object RunUp {
    fun daysLeft(competition: LocalDate, today: LocalDate): Long = ChronoUnit.DAYS.between(today, competition)

    /** For example "in 12 days". */
    fun phrase(days: Long): String = when {
        days < 0 -> "over"
        days == 0L -> "today"
        days == 1L -> "tomorrow"
        days < 21 -> "in $days days"
        else -> "in ${days / 7} weeks"
    }

    /**
     * Up to four weeks back and twelve ahead, ending with the competition's own week. Only its sport
     * counts, and only the days before it. Weeks before the first plan or training are left out.
     */
    fun weeks(
        competition: SportDay,
        today: LocalDate,
        firstDay: DayOfWeek,
        planned: List<SportDay>,
        done: Set<SportDay>,
    ): List<RunUpWeek> {
        fun startOf(d: LocalDate) = d.with(TemporalAdjusters.previousOrSame(firstDay))
        fun mine(days: Collection<SportDay>) = days.filter { it.sport == competition.sport && it.date < competition.date }.map { it.date }
        val plannedDays = mine(planned)
        val doneDays = mine(done).distinct()
        val thisWeek = startOf(minOf(today, competition.date))
        val first = (plannedDays + doneDays).minOrNull()?.let(::startOf) ?: thisWeek
        val last = minOf(startOf(competition.date), thisWeek.plusWeeks(12))
        return generateSequence(minOf(thisWeek, maxOf(first, thisWeek.minusWeeks(4)))) { it.plusWeeks(1) }
            .takeWhile { !it.isAfter(last) }
            .map { week ->
                fun inWeek(d: LocalDate) = !d.isBefore(week) && d.isBefore(week.plusWeeks(1))
                val open = plannedDays.distinct().filter { inWeek(it) && it !in doneDays }
                RunUpWeek(week, doneDays.count(::inWeek), open.count { !it.isBefore(today) }, open.count { it.isBefore(today) })
            }
            .toList()
    }
}
