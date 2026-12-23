package xyz.mdhv.crocodyl.muaythai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertNull

class RoundTimerTest {
    private val timer = RoundTimer(RoundPlan(3, 180, 60)).start(0)

    private fun phaseAt(seconds: Int) = timer.moment(seconds * 1000L).let { it.phase to it.round }

    @Test fun walksThroughWorkAndRest() {
        assertEquals(RoundPhase.GET_READY to 1, phaseAt(0))
        assertEquals(RoundPhase.WORK to 1, phaseAt(10))
        assertEquals(RoundPhase.REST to 1, phaseAt(190))
        assertEquals(RoundPhase.WORK to 2, phaseAt(250))
        assertEquals(RoundPhase.WORK to 3, phaseAt(669))
        assertEquals(RoundPhase.DONE to 3, phaseAt(670))
        assertEquals(1_000, timer.moment(669_000).remainingMs)
    }

    @Test fun pausingHoldsTheRound() {
        val paused = timer.pause(20_000)
        assertEquals(170_000, paused.moment(900_000).remainingMs)
        assertEquals(165_000, paused.start(900_000).moment(905_000).remainingMs)
    }

    @Test fun skipGoesToTheNextPhase() {
        val rest = timer.skip(5_000).skip(5_000)
        assertEquals(RoundPhase.REST, rest.moment(5_000).phase)
        assertEquals(60_000, rest.moment(5_000).remainingMs)
        assertEquals(55_000, rest.moment(10_000).remainingMs)
    }

    @Test fun aRoundCutShortIsNotCreditedInFull() {
        // Skipped 60 s into round 1, then left to run through round 2.
        val cut = timer.skip(70_000)
        val rounds = cut.rounds(900_000, { MuayThaiRoundFocus.PADS }, { emptyList() })
        assertTrue(rounds.all { it.plannedS == cut.plan.workS })
        assertEquals(listOf(60, 180, 180), rounds.map { it.workS })
    }

    @Test fun cuesSoundOnceAndNeverPileUp() {
        assertEquals(RoundCue.START, timer.cueBetween(9_900, 10_000))
        assertNull(timer.cueBetween(10_000, 10_100))
        assertEquals(RoundCue.WARNING, timer.cueBetween(179_900, 180_050))
        assertEquals(RoundCue.STOP, timer.cueBetween(189_900, 190_050))
        assertEquals(RoundCue.DONE, timer.cueBetween(0, 10_000_000), "only the newest after a gap")
    }

    @Test fun onlyRoundsThatHappenedAreRecorded() {
        fun done(seconds: Int) = timer.rounds(
            seconds * 1000L,
            focus = { if (it == 1) MuayThaiRoundFocus.SHADOWBOXING else MuayThaiRoundFocus.PADS },
            techniques = { if (it == 2) listOf(Technique.KICKS) else emptyList() },
        )
        assertEquals(emptyList(), done(5))
        assertEquals(emptyList(), done(15), "five seconds is not a round")
        assertEquals(listOf(180), done(200).map { it.workS })
        assertEquals(listOf(180, 40), done(290).map { it.workS })
        assertEquals(listOf("shadowboxing", "pads"), done(290).map { it.focus })
        assertEquals(listOf("kicks"), done(290)[1].techniques)
        assertEquals(listOf(180, 180, 180), done(5000).map { it.workS })
        assertEquals(listOf(60, 60, 0), done(5000).map { it.restS })
    }

    @Test fun plansReadAsTheirTiming() {
        assertEquals("3 × 3 / 1", RoundPlan(3, 180, 60).label)
        assertEquals("5 × 1:30 / 0:45", RoundPlan(5, 90, 45).label)
    }
}
