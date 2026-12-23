package xyz.mdhv.crocodyl.bouldering

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import xyz.mdhv.crocodyl.session.ClimbRecord

class ClimbingGradesTest {
    private fun climb(system: String, grade: String, sent: Boolean = true, attempts: Int = 1) =
        ClimbRecord("$system-$grade", "boulder", system, grade, attempts = attempts, result = if (sent) "sent" else "not_sent")

    @Test fun gradesAreInOrder() {
        fun GradeScale.before(a: String, b: String) = assertTrue(rank(a)!! < rank(b)!!, "$a before $b")
        GradeScale.V.before("VB", "V0")
        GradeScale.V.before("V9", "V10")
        GradeScale.FONT.before("5+", "6A")
        GradeScale.FONT.before("6C+", "7A")
        GradeScale.FRENCH.before("4c", "5a")
        GradeScale.FRENCH.before("6c+", "7a")
        GradeScale.YDS.before("5.9", "5.10a")
        GradeScale.YDS.before("5.10d", "5.11a")
        for (scale in GradeScale.entries) assertEquals(scale.grades.size, scale.grades.toSet().size, "${scale.id} repeats")
        assertEquals("9c", GradeScale.FRENCH.grades.last())
        assertNull(GradeScale.OWN.rank("Purple"))
    }

    @Test fun boulderAndRopeNeverShareAScale() {
        val boulder = ClimbDiscipline.BOULDER.gradeScales - GradeScale.OWN
        val roped = ClimbDiscipline.LEAD.gradeScales - GradeScale.OWN
        assertTrue(boulder.intersect(roped.toSet()).isEmpty())
        assertFalse(Ascent.ONSIGHT in ClimbDiscipline.TOP_ROPE.ascents)
    }

    @Test fun hardestIsPerScaleAndOnlyWhenSent() {
        val hardest = ClimbStats.hardestSent(
            listOf(climb("v_scale", "V9"), climb("v_scale", "V10"), climb("v_scale", "V12", sent = false),
                climb("french", "6b+"), climb("custom", "Purple"), climb("uk", "5c"))
        )
        assertEquals(mapOf(GradeScale.V to "V10", GradeScale.FRENCH to "6b+"), hardest)
    }

    @Test fun aNamedClimbIsFollowedAcrossSessions() {
        fun visit(name: String?, sent: Boolean, attempts: Int, grade: String = "V4") = climb("v_scale", grade, sent, attempts).copy(name = name)
        val visits = listOf(
            listOf(visit("Blue arete", false, 5), visit("Crack", true, 2)),
            listOf(visit(" blue Arete ", false, 4), visit(null, true, 3)),
            listOf(visit("Blue arete", true, 1), visit("Blue arete", true, 1), visit("Blue arete", false, 2, grade = "V5")),
        )
        val projects = ClimbStats.projects(visits)
        assertEquals(listOf("Blue arete" to "V5", "Blue arete" to "V4", "Crack" to "V4"), projects.map { it.name to it.grade })
        val arete = projects[1]
        assertEquals(listOf(3, 11, 10), listOf(arete.visits, arete.attempts, arete.attemptsToSend))
        assertNull(projects[0].attemptsToSend)
        // Blue arete took 10, Crack 2 and the unnamed one 3.
        assertEquals(5.0, ClimbStats.attemptsToSend(visits).getValue(GradeScale.V to "V4"), 1e-9)
        // Only the last visit: Blue arete was first sent in it, and its earlier attempts still count.
        assertEquals(mapOf((GradeScale.V to "V4") to 10.0), ClimbStats.attemptsToSend(visits, since = 2))
        assertFalse(ClimbStats.sameClimb(visit(null, true, 1), visit(null, true, 1)))
    }

    @Test fun gradesAreSummedHardestFirst() {
        val lines = ClimbStats.byGrade(
            listOf(climb("v_scale", "V2"), climb("v_scale", "V4", sent = false, attempts = 5), climb("v_scale", "V4", attempts = 2))
        )
        assertEquals(listOf("V4", "V2"), lines.map { it.grade })
        assertEquals(Triple(2, 1, 7), lines[0].let { Triple(it.climbs, it.sent, it.attempts) })
    }
}
