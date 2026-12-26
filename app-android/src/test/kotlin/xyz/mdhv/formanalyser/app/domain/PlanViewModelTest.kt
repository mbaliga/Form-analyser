package xyz.mdhv.formanalyser.app.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.data.PlannedSessionEntity
import xyz.mdhv.formanalyser.wellness.SportDay

class PlanViewModelTest {
    private val monday = LocalDate.of(2027, 1, 4)

    private fun draft(competition: Boolean = false, title: String = "", weeks: Int = 1, date: LocalDate = monday, sport: Sport = Sport.FENCING) =
        PlanDraft(competition, sport, title, date, " ", " bring both epees ", weeks)

    private fun rows(draft: PlanDraft, old: PlannedSessionEntity? = null) = PlanViewModel.rows(draft, old, "a1", 5L)

    @Test
    fun aWeeklyPracticeBecomesOneRowForEachWeek() {
        val rows = rows(draft(weeks = 3))
        assertEquals(listOf("2027-01-04", "2027-01-11", "2027-01-18"), rows.map { it.date })
        assertEquals(3, rows.map { it.id }.toSet().size)
        assertNotNull(rows.first().seriesId)
        assertEquals(1, rows.map { it.seriesId }.toSet().size)
        assertEquals("Practice", rows.first().title)
        assertNull(rows.first().place)
        assertEquals("bring both epees", rows.first().note)
    }

    @Test
    fun aCompetitionNeverRepeats() {
        assertNull(rows(draft(competition = true, title = "Nationals", weeks = 9)).single().seriesId)
    }

    @Test
    fun aChangeKeepsTheRowItChanges() {
        val old = rows(draft(weeks = 2)).last()
        val new = rows(draft(date = monday.plusDays(9)), old).single()
        assertEquals(old.id, new.id)
        assertEquals(old.seriesId, new.seriesId)
        assertEquals("2027-01-13", new.date)
    }

    @Test
    fun onlyTheNextCompetitionOfEachSportHasARunUp() {
        val all = listOf(
            draft(date = monday.plusDays(1)),
            draft(true, "Open", date = monday.plusDays(8)),
            draft(true, "Nationals", date = monday.plusDays(30)),
            draft(true, "Indoor", date = monday.plusDays(31), sport = Sport.ARCHERY),
            draft(true, "Last year", date = monday.minusDays(200)),
        ).flatMap { rows(it) }.sortedBy { it.date }
        val runUps = PlanViewModel.runUps(all, setOf(SportDay(monday, "fencing")), monday)
        assertEquals(setOf("Open", "Indoor"), all.filter { it.id in runUps }.map { it.title }.toSet())
        val open = runUps.getValue(all.first { it.title == "Open" }.id)
        assertEquals(1 to 1, open.first().ahead to open.first().done)
    }

    @Test
    fun aPracticeStaysOpenUntilItsOwnSportWasTrained() {
        val plans = PlanViewModel.Plans(rows(draft()), Sport.entries, emptyMap(), monday, setOf(SportDay(monday, "archery")))
        assertTrue(plans.open(monday))
        assertFalse(plans.copy(done = setOf(SportDay(monday, "fencing"))).open(monday))
        assertFalse(plans.open(monday.plusDays(1)))
    }

    @Test
    fun homeShowsTodayAndACompetitionThatIsNear() {
        val today = rows(draft()).single()
        val near = rows(draft(true, "Open", date = monday.plusDays(20))).single()
        val far = rows(draft(true, "Nationals", date = monday.plusDays(61))).single()
        assertEquals(listOf(today, near), HomeViewModel.comingUp(listOf(today, near, far), monday))
        assertEquals(emptyList<PlannedSessionEntity>(), HomeViewModel.comingUp(listOf(far), monday))
        assertEquals("Done is done", listOf(near), HomeViewModel.comingUp(listOf(today, near), monday, setOf(SportDay(monday, "fencing"))))
        assertEquals("Tomorrow shows too", listOf(today), HomeViewModel.comingUp(listOf(today), monday.minusDays(1)))
    }
}
