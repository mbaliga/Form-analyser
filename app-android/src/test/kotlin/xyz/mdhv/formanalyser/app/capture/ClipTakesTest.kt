package xyz.mdhv.formanalyser.app.capture

import java.io.File
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClipTakesTest {
    private val deleted = mutableListOf<ClipFile>()
    private val takes = ClipTakes { deleted += it }
    private fun film(name: String) = ClipFile(File(name), 1L, 9_000L)

    @Test
    fun aVideoThatArrivesAfterItWasKeptIsKept() = runBlocking {
        takes.begin("one")
        val kept = async(start = CoroutineStart.UNDISPATCHED) { takes.keep(5_000) }
        assertEquals(true, takes.arrived("one", film("a")))
        takes.drop()
        assertEquals("one" to film("a"), kept.await())
        assertEquals(emptyList<ClipFile>(), deleted)
    }

    @Test
    fun aDroppedVideoGoesWheneverItArrives() = runBlocking {
        takes.begin("one")
        takes.arrived("one", film("a"))
        takes.drop()
        takes.begin("two")
        takes.drop()
        assertNull(takes.arrived("two", film("b")))
        assertEquals(listOf(film("a"), film("b")), deleted)
        assertNull(takes.keep(1))
    }

    @Test
    fun aNewTakeDropsTheLastOneAndAFailedOneHasNoVideo() = runBlocking {
        takes.begin("one")
        takes.arrived("one", film("a"))
        takes.begin("two")
        assertEquals(listOf(film("a")), deleted)
        assertEquals(false, takes.arrived("two", null))
        assertNull(takes.keep(1_000))
    }
}
