package xyz.mdhv.formanalyser.app.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import xyz.mdhv.formanalyser.app.data.WaterLogEntity

/** Drinks by day. */
object WaterLog {
    private fun day(ms: Long, zone: ZoneId) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    fun on(drinks: List<WaterLogEntity>, date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<WaterLogEntity> =
        drinks.filter { day(it.ts, zone) == date }

    /** The last seven days, oldest first, with the days without a drink. */
    fun week(drinks: List<WaterLogEntity>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<Pair<LocalDate, Int>> {
        val totals = drinks.groupBy({ day(it.ts, zone) }, { it.ml })
        return (6 downTo 0).map { today.minusDays(it.toLong()) }.map { it to totals[it].orEmpty().sum() }
    }

    /** Now for today, and noon for an earlier day. */
    fun stamp(date: LocalDate, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        if (date == day(nowMs, zone)) nowMs else date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
}
