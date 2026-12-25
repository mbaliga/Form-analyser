package xyz.mdhv.formanalyser.wellness

import java.time.LocalDate
import xyz.mdhv.formanalyser.wellness.WellnessConstants as K

enum class AcwrZone { DETRAINING, SWEET, CAUTION, SPIKE }

data class AcwrPoint(
    val date: LocalDate,
    /** Load of the seven days up to [date]. */
    val lastSevenDays: Double,
    /** An average week of the ones before those, or null while there is none. */
    val usualWeek: Double?,
    val acwr: Double?,        // null when there is no usual week to compare with
    val zone: AcwrZone?,
)

data class AcwrSeries(
    val points: List<AcwrPoint>,
    val warmupComplete: Boolean,
    val calendarDays: Int,
    val trainingDays: Int,
) {
    val latest: AcwrPoint? get() = points.lastOrNull()
    /** Days remaining in the calendar warm-up (for the "building your baseline (d/21)" copy). */
    val warmupDaysElapsed: Int get() = calendarDays.coerceAtMost(K.WARMUP_DAYS)
}

/**
 * The last seven days against an average week of the up to four before them. Whole weeks on both
 * sides, so that training the same days every week always reads as the usual amount, however few
 * days those are. A running average does not: it jumps on each training day and sinks in between.
 */
object Acwr {
    fun zoneOf(acwr: Double): AcwrZone = when {
        acwr < K.ACWR_DETRAIN_HI -> AcwrZone.DETRAINING
        acwr <= K.ACWR_SWEET_HI -> AcwrZone.SWEET
        acwr <= K.ACWR_CAUTION_HI -> AcwrZone.CAUTION
        else -> AcwrZone.SPIKE
    }

    /**
     * The sRPE (session RPE, `duration_min × RPE`) lane run through the same comparison and warm-up as the default shot-load lane — a secondary read on training strain that catches
     * what shot count × poundage can't: a long, gruelling sRPE-only session (max holds, SPT work, a
     * hot/exhausting day) contributes no arrows but plenty of real load. Same [WellnessConstants]
     * thresholds as [compute]'s default: ACWR's sweet/caution/spike bands are a ratio-of-ramp
     * judgment, not calibrated to one particular load unit, so reusing them here is the standard
     * sports-science reading of a second ACWR lane rather than a shortcut.
     */
    fun computeSrpe(dailyLoads: List<DailyLoad>, today: LocalDate): AcwrSeries =
        compute(dailyLoads, today, loadOf = { it.srpeLoad })

    fun compute(
        dailyLoads: List<DailyLoad>,
        today: LocalDate,
        loadOf: (DailyLoad) -> Double = { it.shotLoad },
    ): AcwrSeries {
        if (dailyLoads.isEmpty()) return AcwrSeries(emptyList(), warmupComplete = false, calendarDays = 0, trainingDays = 0)
        val sorted = dailyLoads.sortedBy { it.date }
        val byDate = sorted.associateBy { it.date }
        val first = sorted.first().date
        val days = Stats.datesInclusive(first, today)

        // upTo[i] is the load of the first i days.
        val upTo = DoubleArray(days.size + 1)
        days.forEachIndexed { i, d -> upTo[i + 1] = upTo[i] + (byDate[d]?.let(loadOf) ?: 0.0) }
        val points = days.mapIndexed { i, d ->
            fun lastDays(n: Int) = upTo[i + 1] - upTo[(i + 1 - n).coerceAtLeast(0)]
            // An average week of those that ended before the last n days.
            fun usualBefore(n: Int): Double? {
                val end = (i + 1 - n).coerceAtLeast(0)
                val weeks = (end / 7).coerceAtMost(K.USUAL_WEEKS)
                return if (weeks == 0) null else (upTo[end] - upTo[end - weeks * 7]) / weeks
            }
            fun ratioOver(n: Int) = usualBefore(n)?.takeIf { it >= K.CHRONIC_GUARD }?.let { lastDays(n) / it }
            val ratio = ratioOver(7)?.let { r ->
                // A session a day early or a day late is not a change in how much someone trains.
                val onlyMoved = if (r > 1) ratioOver(6)?.let { it <= 1 } else ratioOver(8)?.let { it >= 1 }
                if (onlyMoved == true) 1.0 else r
            }
            AcwrPoint(d, lastDays(7), usualBefore(7), ratio, ratio?.let(::zoneOf))
        }

        val trainingDays = sorted.count { loadOf(it) > 0.0 }
        val calendarDays = days.size
        val warmup = calendarDays >= K.WARMUP_DAYS && trainingDays >= K.WARMUP_TRAINING_DAYS
        return AcwrSeries(points, warmup, calendarDays, trainingDays)
    }
}
