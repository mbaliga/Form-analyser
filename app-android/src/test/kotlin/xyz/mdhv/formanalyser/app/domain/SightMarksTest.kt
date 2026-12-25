package xyz.mdhv.formanalyser.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.mdhv.formanalyser.app.data.RigEntity

class SightMarksTest {
    @Test
    fun marksStayWithTheBowTheyWereSavedOn() {
        val marks = mapOf(18 to "6.2", 70 to "2.45")
        val saved = Tuning.encodeFull(RigTuning(markedLbs = 38.0, sightMarks = marks))
        assertEquals(marks, Tuning.parseFull(saved).sightMarks)
        assertEquals("The weight is still read the old way", 38.0, Tuning.parse(saved).markedLbs!!, 0.0)
    }

    @Test
    fun aBowSavedBeforeMarksExistedHasNone() {
        assertTrue(Tuning.parseFull("""{"v":2,"markedLbs":40.0}""").sightMarks.isEmpty())
    }

    private fun bow(json: String) = RigEntity(
        id = "bow", athleteId = "a", name = "Bow", bowType = "RECURVE", tuningJson = json, active = true, createdAt = 0,
    )

    @Test
    fun whatWasShotKeepsTheWeightTheBowHadThen() {
        val light = Tuning.encodeFull(RigTuning(otfLbs = 30.0))
        val heavier = Tuning.keepingPast(light, RigTuning(otfLbs = 36.0), nowMs = 1_000)
        val heaviest = Tuning.keepingPast(Tuning.encodeFull(heavier), RigTuning(otfLbs = 40.0), nowMs = 2_000)
        val rig = bow(Tuning.encodeFull(heaviest))
        fun lbs(atMs: Long) = Tuning.effectivePoundage(rig, null, atMs)!!.lbs
        assertEquals(30.0, lbs(500), 0.0)
        assertEquals(36.0, lbs(1_500), 0.0)
        assertEquals(40.0, lbs(2_500), 0.0)
    }

    @Test
    fun fillingInAWeightOrMovingASightMarkIsNotAChangeOfWeight() {
        assertTrue(Tuning.keepingPast("{}", RigTuning(otfLbs = 30.0), 1).pastWeights.isEmpty())
        val before = Tuning.encodeFull(RigTuning(otfLbs = 30.0))
        assertTrue(Tuning.keepingPast(before, RigTuning(otfLbs = 30.0, sightMarks = mapOf(18 to "6")), 1).pastWeights.isEmpty())
    }
}
