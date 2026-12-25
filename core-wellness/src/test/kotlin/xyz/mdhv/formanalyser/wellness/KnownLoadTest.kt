package xyz.mdhv.formanalyser.wellness

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KnownLoadTest {
    private val start = LocalDate.of(2026, 1, 5)

    private fun session(day: Int, rpe: Double? = 5.0, archery: Boolean = false, arrows: Int? = null, lbs: Double? = null) =
        SessionLoad(start.plusDays(day.toLong()), arrows, lbs, durationMin = 60.0, rpe = rpe, usesBow = arrows != null, archery = archery)

    private fun effortRatio(sessions: List<SessionLoad>, day: Int): Double? =
        Acwr.computeSrpe(LoadModel.dailyLoads(LoadModel.effortSessions(sessions)), start.plusDays(day.toLong()))
            .let { if (it.warmupComplete) it.latest?.acwr else null }

    @Test fun steadyTrainingRatedOnlyFromWeekFiveIsNoJump() {
        val days = (0 until 84).filter { it % 7 in listOf(0, 2, 4, 5) }
        val sessions = days.map { session(it, rpe = if (it < 28) null else 5.0) }
        assertEquals(null, effortRatio(sessions.filter { it.date < start.plusDays(40) }, 39))
        val ratios = (28 until 84).mapNotNull { day -> effortRatio(sessions.filter { it.date <= start.plusDays(day.toLong()) }, day) }
        assertTrue(ratios.isNotEmpty())
        assertTrue(ratios.all { it < WellnessConstants.ACWR_SWEET_HI }, "$ratios")
    }

    @Test fun aRiseInRatedTrainingShowsBesideUnratedArchery() {
        val boxing = (0 until 56).filter { it % 7 in listOf(1, 3, 5) }.map { session(it, rpe = if (it < 49) 3.0 else 10.0) }
        val archery = (0 until 56 step 3).map { session(it, rpe = null, archery = true, arrows = 60, lbs = 38.0) }
        assertTrue(effortRatio(boxing + archery, 54)!! > WellnessConstants.ACWR_SWEET_HI)
    }

    @Test fun arrowsShotBeforeTheBowsWeightWasKnownAreLeftOut() {
        val known = LoadModel.arrowSessions(
            listOf(session(0, arrows = 60, archery = true), session(3, arrows = 60, lbs = 38.0, archery = true)),
        )
        assertEquals(listOf(start.plusDays(3)), known.map { it.date })
    }
}
