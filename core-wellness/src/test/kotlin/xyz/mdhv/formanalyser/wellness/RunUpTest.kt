package xyz.mdhv.formanalyser.wellness

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class RunUpTest {
    private val monday = LocalDate.of(2027, 1, 4)
    private fun day(n: Int, sport: String = "fencing") = SportDay(monday.plusDays(n.toLong()), sport)

    @Test fun theDaysLeftReadAsPeopleSayThem() {
        assertEquals("today", RunUp.phrase(0))
        assertEquals("tomorrow", RunUp.phrase(1))
        assertEquals("in 12 days", RunUp.phrase(12))
        assertEquals("in 5 weeks", RunUp.phrase(37))
        assertEquals("over", RunUp.phrase(-1))
    }

    @Test fun eachWeekCountsItsOwnSportUpToTheDayBefore() {
        val competition = day(19)
        val planned = listOf(day(1), day(3), day(8), day(15), day(19), day(9, "archery"))
        val done = setOf(day(1), day(2), day(9, "archery"), day(-5))
        val weeks = RunUp.weeks(competition, day(7).date, DayOfWeek.MONDAY, planned, done)
        assertEquals(
            listOf(
                RunUpWeek(monday.minusWeeks(1), done = 1, ahead = 0, missed = 0),
                // Trained on one of the two planned days and on a day that wasn't planned.
                RunUpWeek(monday, done = 2, ahead = 0, missed = 1),
                RunUpWeek(monday.plusWeeks(1), done = 0, ahead = 1, missed = 0),
                RunUpWeek(monday.plusWeeks(2), done = 0, ahead = 1, missed = 0),
            ),
            weeks,
        )
    }

    @Test fun aFarCompetitionShowsTheNextWeeksOnly() {
        val weeks = RunUp.weeks(day(300), monday, DayOfWeek.MONDAY, emptyList(), emptySet())
        assertEquals(13, weeks.size)
        assertEquals(monday, weeks.first().start)
    }

    @Test fun theWeekOfTheCompetitionStandsAloneWithNothingPlanned() {
        assertEquals(listOf(RunUpWeek(monday, 0, 0, 0)), RunUp.weeks(day(2), monday, DayOfWeek.MONDAY, emptyList(), emptySet()))
    }
}
