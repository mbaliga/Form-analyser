package xyz.mdhv.formanalyser.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import xyz.mdhv.crocodyl.movement.MovementKind
import xyz.mdhv.crocodyl.session.MovementReview

class ClipsViewModelTest {
    private fun clip(id: String, at: Long, subject: String, numbers: Map<String, String> = emptyMap(), spot: Long? = null) =
        Clip(id, "/$id.mp4", at, 9_000, subject, numbers, spot)

    @Test
    fun aClimbIsItsOwnSubjectAndCaseDoesNotSplitIt() {
        val named = MovementReview(MovementKind.CLIMB.id, 20, .9, label = "Blue slab ")
        assertEquals("Climb / Blue slab", ClipsViewModel.subject(named))
        assertEquals("Footwork", ClipsViewModel.subject(MovementReview(MovementKind.FOOTWORK.id, 20, .9)))
        val clips = listOf(clip("1", 1, "Climb / Blue slab"), clip("2", 2, "Footwork"), clip("3", 3, "Climb / blue slab"), clip("4", 4, "Shadowboxing"))
        assertEquals(listOf("Climb / blue slab", "Shadowboxing", "Footwork"), ClipsViewModel.subjects(clips))
        assertEquals(listOf("1", "3"), ClipsViewModel.sameSubject(clips, "Climb / blue slab").map { it.id })
    }

    @Test
    fun onlyWhatWasMeasuredInBothIsCompared() {
        val before = clip("1", 1, "Footwork", mapOf("Lunges" to "4", "Lunge width" to "1.2"))
        val after = clip("2", 2, "Footwork", mapOf("Lunges" to "6", "Guard width" to "0.8"))
        assertEquals(listOf(Triple("Lunges", "4", "6")), ClipsViewModel.changes(before, after))
    }

    @Test
    fun archeryAnglesFromAnotherCameraSpotAreNotCompared() {
        val numbers = ClipsViewModel.archeryNumbers(listOf(mapOf("bowArmAngleDeg" to 170.0), mapOf("bowArmAngleDeg" to 174.0, "holdDurationS" to 2.0)))
        assertEquals("172°", numbers["Bow-arm line"])
        assertEquals("2", numbers["Shots"])
        val old = clip("1", 1, "Archery", numbers, spot = 10)
        assertEquals(3, ClipsViewModel.changes(old, clip("2", 2, "Archery", numbers, spot = 10)).size)
        assertEquals(0, ClipsViewModel.changes(old, clip("3", 3, "Archery", numbers, spot = 20)).size)
    }
}
