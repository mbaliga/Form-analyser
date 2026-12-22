package xyz.mdhv.formanalyser.app.sport

import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import xyz.mdhv.crocodyl.movement.MovementKind
import xyz.mdhv.crocodyl.session.MovementReview

class MovementTextTest {
    private val usual = Locale.getDefault()

    @BeforeTest fun plainNumbers() = Locale.setDefault(Locale.US)
    @AfterTest fun restore() = Locale.setDefault(usual)

    private fun review(vararg metrics: Pair<String, Double>) = MovementReview("footwork", 40, .9, mapOf(*metrics))

    @Test
    fun `a missing measurement leaves no line, and the last one stands beside the new one`() {
        val lines = MovementText.lines(review("recovery_s" to .62, "lunges" to 6.0), review("recovery_s" to .8))
        assertEquals(listOf("Lunges" to "6", "Back in guard after" to "0.6 s  /  last time 0.8 s"), lines)
    }

    @Test
    fun `lift height is told in body terms`() {
        fun lift(v: Double) = MovementText.lines(review("highest_lift" to v)).single().second
        assertEquals(listOf("Hip height", "Rib height", "Shoulder height"), listOf(.1, .5, 1.0).map(::lift))
    }

    @Test
    fun `every review says what it cannot see`() {
        MovementKind.entries.forEach { assertTrue("cannot" in MovementText.limits(it), it.id) }
    }
}
