package xyz.mdhv.formanalyser.wellness

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PhysioCheckTest {
    private val start = LocalDate.of(2027, 1, 4) // a Monday
    private val knee = setOf("knee_l")
    private fun pain(day: Int, value: Int, region: String = "knee_l") = PainDay(start.plusDays(day.toLong()), region, value)
    private fun check(pain: List<PainDay>, day: Int, regions: Set<String> = knee, sessions: List<Int> = emptyList(), end: Int? = null) =
        PhysioCheck.check(
            regions, start, end?.let { start.plusDays(it.toLong()) }, setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY),
            sessions.map { start.plusDays(it.toLong()) }, pain, start.plusDays(day.toLong()),
        )

    @Test fun lessPainThanBeforeShowsBothNumbers() {
        val r = check(listOf(pain(-10, 6), pain(-3, 7), pain(0, 5), pain(20, 3), pain(27, 2), pain(27, 9, "back")), 28)
        assertEquals(6.0, r.before)
        assertEquals(2.5, r.latest)
        assertEquals(-3.5, r.change)
        assertEquals("Less pain than before you started", PhysioCheck.phrase(r.change!!))
    }

    @Test fun oneRatingADayCountsTheWorst() {
        val r = check(listOf(pain(-1, 2), pain(-1, 6), pain(0, 4), pain(19, 4), pain(20, 4)), 21)
        assertEquals(5.0, r.before)
        assertEquals("About the same as before you started", PhysioCheck.phrase(-.5))
    }

    @Test fun itSaysWhatIsMissing() {
        assertEquals(PhysioCheck.Missing.REGION, check(emptyList(), 30, regions = emptySet()).missing)
        assertEquals(PhysioCheck.Missing.BEFORE, check(listOf(pain(-1, 6), pain(20, 3), pain(21, 3)), 30).missing)
        val before = listOf(pain(-2, 6), pain(-1, 6))
        assertEquals(PhysioCheck.Missing.TIME, check(before + pain(8, 1) + pain(9, 1), 10).missing)
        val r = check(before + pain(5, 1), 30)
        assertEquals(PhysioCheck.Missing.LATEST, r.missing)
        assertNull(r.change)
    }

    @Test fun sessionsAreCountedAgainstTheDaysOfThePlan() {
        // Mondays and Thursdays up to the next Monday, which is today and not over yet.
        val r = check(emptyList(), 7, sessions = listOf(0, 0, 4))
        assertEquals(2, r.sessionsDone)
        assertEquals(2, r.sessionsPlanned)
        assertEquals(3, check(emptyList(), 7, sessions = listOf(0, 7)).sessionsPlanned)
    }

    @Test fun anEndedPlanIsJudgedByItsOwnLastWeeks() {
        val r = check(listOf(pain(-2, 6), pain(-1, 6), pain(18, 2), pain(20, 2), pain(60, 9)), 70, end = 21)
        assertEquals(2.0, r.latest)
    }
}
