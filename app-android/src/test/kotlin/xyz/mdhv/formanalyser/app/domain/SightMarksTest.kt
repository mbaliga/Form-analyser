package xyz.mdhv.formanalyser.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
