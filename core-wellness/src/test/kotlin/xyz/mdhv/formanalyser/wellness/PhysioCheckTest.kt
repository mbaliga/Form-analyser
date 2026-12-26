package xyz.mdhv.formanalyser.wellness

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class PhysioCheckTest {
    private val start = LocalDate.of(2027, 1, 4) // a Monday
    private val knee = setOf("knee_l")
    private fun pain(day: Int, value: Int, region: String = "knee_l") = PainDay(start.plusDays(day.toLong()), region, value)
    private fun check(pain: List<PainDay>, day: Int, regions: Set<String> = knee, sessions: List<Int> = emptyList(), end: Int? = null, began: Int? = null) =
        PhysioCheck.check(
            regions, start, began?.let { start.plusDays(it.toLong()) } ?: start, end?.let { start.plusDays(it.toLong()) }, setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY),
            sessions.map { start.plusDays(it.toLong()) }, pain, start.plusDays(day.toLong()),
        )

    @Test fun lessPainThanBeforeShowsBothNumbers() {
        val r = check(listOf(pain(-10, 6), pain(-3, 7), pain(0, 5), pain(20, 3), pain(27, 2), pain(27, 9, "back")), 28)
        assertEquals(listOf(PhysioCheck.Place("knee_l", 6.0, 3, 2.5, 2)), r.places)
        assertEquals("Less pain than before you started", PhysioCheck.phrase(r.places, 0, r.ended))
    }

    @Test fun oneRatingADayCountsTheWorst() {
        val r = check(listOf(pain(-1, 2), pain(-1, 6), pain(0, 4), pain(19, 4), pain(20, 4)), 21)
        assertEquals(5.0, r.places.single().before)
        assertEquals("Less pain than before you started", PhysioCheck.phrase(r.places, 0, false))
        assertEquals("About the same pain as before you started", PhysioCheck.phrase(listOf(PhysioCheck.Place("knee_l", 5.0, 2, 4.5, 2)), 0, false))
    }

    @Test fun aPlaceIsOnlyComparedWithItself() {
        val both = setOf("shoulder_l", "elbow_l")
        fun shoulder(day: Int, value: Int) = pain(day, value, "shoulder_l")
        fun elbow(day: Int, value: Int) = pain(day, value, "elbow_l")
        val before = listOf(shoulder(-2, 6), shoulder(-1, 6))
        val other = check(before + elbow(20, 1) + elbow(21, 1), 25, regions = both)
        assertEquals(PhysioCheck.Missing.LATEST, other.missing)
        val silent = check(before + shoulder(20, 3) + shoulder(21, 3) + elbow(20, 8) + elbow(21, 8), 25, regions = both)
        assertEquals(listOf(PhysioCheck.LeftOut("elbow_l", null, 8.0)), silent.leftOut)
        assertEquals("Less pain in 1 of 2 places than before you started", PhysioCheck.phrase(silent.places, silent.leftOut.size, false))
        val r = check(before + elbow(-3, 2) + elbow(20, 1) + elbow(21, 1) + shoulder(20, 5) + shoulder(22, 5), 25, regions = both)
        assertEquals(listOf(PhysioCheck.Place("shoulder_l", 6.0, 2, 5.0, 2)), r.places)
    }

    @Test fun placesThatWentDifferentWaysAreNeverCalledLessPain() {
        fun place(name: String, before: Double, latest: Double) = PhysioCheck.Place(name, before, 2, latest, 2)
        val shoulder = place("shoulder_l", 8.0, 2.0)
        assertEquals("More pain in 1 of 2 places than before you started", PhysioCheck.phrase(listOf(place("knee_l", 2.0, 6.0), shoulder), 0, false))
        assertEquals("Less pain in 1 of 2 places than before you started", PhysioCheck.phrase(listOf(place("knee_l", 2.0, 2.0), shoulder), 0, false))
    }

    @Test fun sessionsCountFromWhenThePlanWasAddedAndPainFromWhenPhysioBegan() {
        val r = check(listOf(pain(-30, 6), pain(-29, 6), pain(1, 3), pain(2, 3)), 3, sessions = listOf(0), began = -28)
        assertEquals(1, r.sessionsPlanned)
        assertEquals(-3.0, r.places.single().change)
    }

    @Test fun aSessionOnTheDayThePlanEndsStillCounts() {
        assertEquals(1, check(emptyList(), 7, sessions = listOf(7), end = 6).sessionsDone)
        val r = check(listOf(pain(-2, 6), pain(-1, 6), pain(20, 3), pain(22, 3)), 22, sessions = listOf(22), end = 21)
        assertEquals(3.0, r.places.single().latest)
    }

    @Test fun itSaysWhatIsMissing() {
        assertEquals(PhysioCheck.Missing.REGION, check(emptyList(), 30, regions = emptySet()).missing)
        assertEquals(PhysioCheck.Missing.RATE_NOW, check(listOf(pain(0, 6)), 1).missing)
        assertEquals(PhysioCheck.Missing.BEFORE, check(listOf(pain(-1, 6), pain(20, 3), pain(21, 3)), 30).missing)
        val before = listOf(pain(-2, 6), pain(-1, 6))
        assertEquals(PhysioCheck.Missing.TIME, check(before + pain(8, 1) + pain(9, 1), 10).missing)
        val r = check(before + pain(5, 1), 30)
        assertEquals(PhysioCheck.Missing.LATEST, r.missing)
        assertEquals(emptyList(), r.places)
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
        assertEquals(2.0, r.places.single().latest)
        assertEquals("Less pain in its last two weeks than before it began", PhysioCheck.phrase(r.places, 0, r.ended))
        assertEquals(PhysioCheck.Missing.ENDED, check(listOf(pain(-2, 6), pain(-1, 6)), 40, end = 9).missing)
    }
}
