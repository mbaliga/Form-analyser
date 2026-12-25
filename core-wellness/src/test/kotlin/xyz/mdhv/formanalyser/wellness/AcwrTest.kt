package xyz.mdhv.formanalyser.wellness

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AcwrTest {
    private val d0 = LocalDate.of(2026, 1, 1)

    private fun days(count: Int, load: (Int) -> Double) = (0 until count).map { DailyLoad(d0.plusDays(it.toLong()), load(it), load(it), true) }
    private fun ratio(loads: List<DailyLoad>, day: Int) = Acwr.compute(loads, d0.plusDays(day.toLong())).latest!!.acwr

    @Test fun theSameDaysEveryWeekAlwaysReadAsUsual() {
        val schedules = listOf(setOf(0), setOf(1, 3), setOf(5, 6), setOf(0, 2, 4), setOf(0, 1, 2, 3, 4, 5, 6))
        for (schedule in schedules) {
            val loads = days(120) { if (it % 7 in schedule) 100.0 + it % 7 * 10 else 0.0 }
            for (day in 21 until 120) assertEquals(1.0, ratio(loads.take(day + 1), day)!!, 1e-9, "$schedule on day $day")
        }
    }

    @Test fun aSessionADayEarlyOrLateIsNoChange() {
        for (moved in listOf(69, 71)) {
            val loads = days(80) { if (it == moved || (it % 7 == 0 && it != 70)) 100.0 else 0.0 }
            for (day in 40 until 78) assertEquals(1.0, ratio(loads.take(day + 1), day)!!, 1e-9, "moved to $moved, day $day")
        }
    }

    @Test fun aRealRiseAndARealBreakShow() {
        val doubled = days(56) { if (it >= 49) 200.0 else 100.0 }
        assertEquals(2.0, ratio(doubled, 55)!!, 1e-9)
        val stopped = days(56) { if (it >= 49) 0.0 else 100.0 }
        assertEquals(0.0, ratio(stopped + DailyLoad(d0.plusDays(56), 0.0, 0.0, true), 56)!!, 1e-9)
    }

    @Test fun warmupGateAndChronicGuard() {
        // young history → warm-up not complete
        val young = listOf(DailyLoad(d0, 100.0, 0.0, true), DailyLoad(d0.plusDays(1), 120.0, 0.0, true))
        assertFalse(Acwr.compute(young, d0.plusDays(1)).warmupComplete)

        // all-zero load → chronic below guard → acwr null
        val zero = listOf(DailyLoad(d0, 0.0, 0.0, true))
        assertNull(Acwr.compute(zero, d0).latest!!.acwr)
        assertNull("Nothing before the first week".let { Acwr.compute(young, d0.plusDays(1)).latest!!.acwr })
    }

    @Test fun warmupCompletesWithEnoughHistory() {
        // 25 consecutive training days → 25 calendar, 25 training ≥ thresholds
        val loads = (0 until 25).map { DailyLoad(d0.plusDays(it.toLong()), 100.0, 0.0, true) }
        val s = Acwr.compute(loads, d0.plusDays(24))
        assertTrue(s.warmupComplete)
        assertEquals(25, s.calendarDays)
        assertEquals(25, s.trainingDays)
    }

    @Test fun zoneBoundaries() {
        assertEquals(AcwrZone.DETRAINING, Acwr.zoneOf(0.5))
        assertEquals(AcwrZone.SWEET, Acwr.zoneOf(1.0))
        assertEquals(AcwrZone.CAUTION, Acwr.zoneOf(1.4))
        assertEquals(AcwrZone.SPIKE, Acwr.zoneOf(1.8))
    }

    @Test fun srpeLaneReadsTheOtherFieldEntirely() {
        val loads = (0 until 28).map { DailyLoad(d0.plusDays(it.toLong()), if (it >= 21) 500.0 else 100.0, 50.0, true) }
        val today = d0.plusDays(27)
        assertEquals(1.0, Acwr.computeSrpe(loads, today).latest!!.acwr!!, 1e-9)
        assertEquals(5.0, Acwr.compute(loads, today).latest!!.acwr!!, 1e-9)
    }
}
