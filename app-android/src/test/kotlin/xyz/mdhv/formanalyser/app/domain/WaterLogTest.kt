package xyz.mdhv.formanalyser.app.domain

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test
import xyz.mdhv.formanalyser.app.data.WaterLogEntity

class WaterLogTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2027, 1, 10)
    private fun at(day: LocalDate, hour: Int) = day.atTime(hour, 30).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun drinksAddUpByTheDayOnThePhone() {
        val drinks = listOf(
            WaterLogEntity("1", "a", at(today, 0), 250),
            WaterLogEntity("2", "a", at(today, 23), 500),
            WaterLogEntity("3", "a", at(today.minusDays(6), 9), 330),
            WaterLogEntity("4", "a", at(today.minusDays(7), 9), 900),
        )
        val week = WaterLog.week(drinks, today, zone)
        assertEquals(listOf(330, 0, 0, 0, 0, 0, 750), week.map { it.second })
        assertEquals(listOf("1", "2"), WaterLog.on(drinks, today, zone).map { it.id })
    }

    @Test
    fun anEarlierDayIsStampedAtNoonAndTodayAtNow() {
        val now = at(today, 8)
        assertEquals(now, WaterLog.stamp(today, now, zone))
        val noon = today.minusDays(1).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(noon, WaterLog.stamp(today.minusDays(1), now, zone))
    }
}
