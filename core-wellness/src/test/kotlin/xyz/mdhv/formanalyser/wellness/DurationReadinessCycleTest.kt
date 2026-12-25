package xyz.mdhv.formanalyser.wellness

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DurationTest {
    @Test fun idleTrimGapCap() {
        // spans 2 s + 2 s, gap 398 s capped to 180 → 184
        val r = DurationModel.auto(listOf(ShotSpan(0.0, 2.0), ShotSpan(400.0, 402.0)), recordingLengthS = 500.0)
        assertEquals(184.0, r.seconds, 1e-9)
        assertFalse(r.flaggedNoShots)
    }

    @Test fun zeroShotsFallsBackFlagged() {
        val r = DurationModel.auto(emptyList(), recordingLengthS = 300.0)
        assertEquals(300.0, r.seconds, 1e-9)
        assertTrue(r.flaggedNoShots)
    }
}

class ReadinessTest {
    @Test fun cascadePrecedenceAndReasonAccumulation() {
        val r = Readiness.assess(ReadinessInput(acwr = 1.6, sleep = 1, sorenessRegionCount = 4))
        // More training than usual is worth weighing, but is not on its own a reason to rest.
        assertEquals(ReadinessLevel.CAUTION, r.level)
        assertTrue(r.reasons.any { it.startsWith("Training ") })
        assertTrue(r.reasons.contains("Poor sleep"))               // lower-section clauses still add reasons
        assertTrue(r.reasons.any { it.startsWith("Soreness in 4") })
    }

    @Test fun aHigherSectionSetsTheLevel() {
        val r = Readiness.assess(ReadinessInput(acwr = 1.6, energy = 1, sleep = 4))
        assertEquals(ReadinessLevel.REST_ADVISED, r.level)
        assertEquals(listOf("Very low energy", "Training 60% above your usual"), r.reasons)
    }

    @Test fun loadIsPutInPlainWords() {
        assertEquals("Training 60% above your usual", LoadRatio.phrase(1.6))
        assertEquals("Training about as much as usual", LoadRatio.phrase(1.05))
        assertEquals("Training 40% below your usual", LoadRatio.phrase(0.6))
    }

    @Test fun lifeEventEmitsContextNotContent() {
        val r = Readiness.assess(ReadinessInput(activeLifeEventMaxImpact = 3))
        assertEquals(ReadinessLevel.CAUTION, r.level)
        assertTrue(r.reasons.contains("high-stress window"))
        assertFalse(r.reasons.any { it.contains("bereavement") || it.contains("exam") })
    }

    @Test fun noAnswersIsNeverReady() {
        assertEquals(
            ReadinessResult(ReadinessLevel.NO_DATA, listOf("Energy and sleep not answered")),
            Readiness.assess(ReadinessInput()),
        )
        assertEquals(ReadinessLevel.NO_DATA, Readiness.assess(ReadinessInput(energy = 5)).level)
        assertEquals(listOf("No recent check-in"), Readiness.assess(ReadinessInput(latestCheckinAgeHours = 40.0)).reasons)
        assertEquals(ReadinessLevel.READY, Readiness.assess(ReadinessInput(energy = 4, sleep = 4)).level)
    }

    @Test fun aWarningStillCountsWithoutACheckin() {
        val r = Readiness.assess(ReadinessInput(acwr = 1.6, latestCheckinAgeHours = 40.0))
        assertEquals(ReadinessLevel.CAUTION, r.level)
        assertEquals("No recent check-in", r.reasons.last())
    }

    private val hour = 3_600_000L

    @Test fun anEmptyCheckinNeverHidesAnAnsweredOne() {
        val before = CheckinAnswers(100 * hour, energy = 1, sleep = 2, soreRegions = setOf("a", "b", "c"))
        val after = CheckinAnswers(102 * hour)
        val e = CheckinEvidence.from(listOf(before, after), 103 * hour)
        assertEquals(CheckinEvidence(1, 2, setOf("a", "b", "c"), 100 * hour, 100 * hour), e)
    }

    @Test fun theNewestAnswerToEachQuestionCounts() {
        val morning = CheckinAnswers(100 * hour, energy = 1, sleep = 4, soreRegions = setOf("a"))
        val noon = CheckinAnswers(104 * hour, energy = 3)
        val e = CheckinEvidence.from(listOf(noon, morning), 105 * hour)
        assertEquals(CheckinEvidence(3, 4, setOf("a"), 104 * hour, 100 * hour), e)
        // A later check-in with energy and sleep filled in and nothing sore does clear the soreness.
        val evening = CheckinAnswers(106 * hour, energy = 4, sleep = 4)
        assertTrue(CheckinEvidence.from(listOf(noon, evening, morning), 107 * hour).soreRegions.isEmpty())
    }

    @Test fun oldAnswersStopCounting() {
        val old = CheckinAnswers(0, energy = 5, sleep = 5)
        assertEquals(CheckinEvidence(), CheckinEvidence.from(listOf(old), 37 * hour))
        assertEquals(5, CheckinEvidence.from(listOf(old), 36 * hour).energy)
    }

    @Test fun hiatusIsQuiet() {
        assertEquals(ReadinessLevel.QUIET, Readiness.assess(ReadinessInput(hiatusActive = true, acwr = 1.9)).level)
    }

    @Test fun injuryClausesV3() {
        // severity 3 ACTIVE → REST_ADVISED
        val sev3 = Readiness.assess(ReadinessInput(activeInjuries = listOf(InjurySummary(listOf("rotator_cuff_r"), 3))))
        assertEquals(ReadinessLevel.REST_ADVISED, sev3.level)
        assertTrue(sev3.reasons.any { it.contains("rotator_cuff_r") })
        // severity 2 ACTIVE → CAUTION
        val sev2 = Readiness.assess(ReadinessInput(activeInjuries = listOf(InjurySummary(listOf("erector_l"), 2))))
        assertEquals(ReadinessLevel.CAUTION, sev2.level)
        // A mild one, or one still healing, is named and keeps the answer from being "ready".
        val rested = ReadinessInput(energy = 4, sleep = 4)
        val mild = Readiness.assess(rested.copy(activeInjuries = listOf(InjurySummary(listOf("hand_l"), 1))))
        assertEquals(ReadinessLevel.CAUTION, mild.level)
        val healing = Readiness.assess(rested.copy(recoveringInjuries = listOf(InjurySummary(listOf("knee_r"), 3))))
        assertEquals(ReadinessLevel.CAUTION, healing.level)
        assertTrue(healing.reasons.single().contains("knee_r"))
    }

    @Test fun yesterdaysEnergyAndSleepDoNotSpeakForToday() {
        val hour = 3_600_000L
        val now = 1_000 * hour
        val yesterday = CheckinAnswers(now - 24 * hour, energy = 4, sleep = 4, soreRegions = setOf("hand_l"))
        val evidence = CheckinEvidence.from(listOf(yesterday), now, dayStartMs = now - 8 * hour)
        assertEquals(null, evidence.energy)
        assertEquals(null, evidence.sleep)
        assertEquals(setOf("hand_l"), evidence.soreRegions)
        val result = Readiness.assess(ReadinessInput(latestCheckinAgeHours = 24.0))
        assertEquals(ReadinessResult(ReadinessLevel.NO_DATA, listOf("No check-in yet today")), result)
    }

    @Test fun recentPainKeepsItFromSayingReady() {
        val rested = ReadinessInput(energy = 4, sleep = 4)
        val strong = Readiness.assess(rested.copy(recentPain = mapOf("rotator_cuff_r" to 10)))
        assertEquals(ReadinessLevel.REST_ADVISED, strong.level)
        assertTrue(strong.reasons.single().contains("rotator_cuff_r"))
        assertEquals(ReadinessLevel.CAUTION, Readiness.assess(rested.copy(recentPain = mapOf("rotator_cuff_r" to 2))).level)
    }

    @Test fun readyOnlyClaimsWhatWasAnswered() {
        val sore = Readiness.assess(ReadinessInput(energy = 4, sleep = 4, sorenessRegionCount = 2))
        assertEquals(ReadinessLevel.READY, sore.level)
        assertTrue(sore.reasons.single().contains("a little soreness"))
    }
}

class CycleEstimatorTest {
    private val start = LocalDate.of(2026, 1, 1)

    @Test fun gateBelowThreeCycles() {
        // 3 starts = 2 intervals < 3 → null
        val starts = listOf(start, start.plusDays(28), start.plusDays(56))
        assertEquals(null, CycleEstimator.estimate(starts, start.plusDays(60)))
    }

    @Test fun noPhaseLongAfterTheLastStart() {
        val starts = (0..4).map { start.plusDays(it * 28L) }
        assertEquals(CyclePhase.LUTEAL, CycleEstimator.estimate(starts, starts.last().plusDays(40))!!.phase)
        assertEquals(null, CycleEstimator.estimate(starts, starts.last().plusDays(60)))
    }

    @Test fun medianMadAndBuckets() {
        // 5 starts, all 28-day intervals (4 intervals ≥ gate)
        val starts = (0..4).map { start.plusDays(it * 28L) }
        val latest = starts.last()

        val menstrual = CycleEstimator.estimate(starts, latest.plusDays(2))!!  // day 3
        assertEquals(28.0, menstrual.cycleLengthDays, 1e-9)
        assertEquals(0.0, menstrual.uncertaintyDays, 1e-9)
        assertEquals(CyclePhase.MENSTRUAL, menstrual.phase)

        val ovulatory = CycleEstimator.estimate(starts, latest.plusDays(13))!! // day 14 = 28−14
        assertEquals(CyclePhase.OVULATORY, ovulatory.phase)

        val luteal = CycleEstimator.estimate(starts, latest.plusDays(20))!!    // day 21
        assertEquals(CyclePhase.LUTEAL, luteal.phase)
    }
}
