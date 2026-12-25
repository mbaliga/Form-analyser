package xyz.mdhv.formanalyser.app.sport

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.awaitUntil
import xyz.mdhv.formanalyser.app.data.AppDatabase
import xyz.mdhv.formanalyser.app.data.SportSessionEntity
import xyz.mdhv.formanalyser.app.data.AthleteEntity

/** Sessions entered or put right after the fact, against a real database. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SportSessionViewModelTest {
    private lateinit var vm: SportSessionViewModel

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        AppDatabase.resetForTests()
        app.deleteDatabase("form-analyser.db")
        runBlocking { AppDatabase.get(app).athleteDao().upsert(AthleteEntity("a1", "Test Athlete", 70.0)) }
        vm = SportSessionViewModel(app)
        vm.open(Sport.FENCING)
        vm.state.awaitUntil { it.ready }
    }

    @After
    fun tearDown() = AppDatabase.resetForTests()

    @Test
    fun aPastSessionCanBeAddedChangedDeletedAndBroughtBack() {
        vm.addPast(daysAgo = 2, minutes = 90, effort = null, note = " Club night ")
        val added = vm.state.awaitUntil { it.history.size == 1 }.history.single()
        assertEquals(5_400, added.entity.durationSeconds)
        assertNull(added.entity.perceivedEffortRpe)
        assertEquals("Club night", added.document.note)

        vm.change(added, partSeconds = listOf(3_600), effort = 7, note = "")
        val changed = vm.state.awaitUntil { it.history.single().entity.perceivedEffortRpe == 7 }.history.single()
        assertEquals(added.entity.id, changed.entity.id)
        assertEquals(added.entity.startedAtEpochMs, changed.entity.startedAtEpochMs)
        assertEquals(3_600, changed.entity.durationSeconds)
        assertNull(changed.document.note)

        vm.delete(changed)
        vm.state.awaitUntil { it.history.isEmpty() && it.deleted != null }
        vm.undoDelete()
        assertEquals(7, vm.state.awaitUntil { it.history.size == 1 }.history.single().entity.perceivedEffortRpe)
    }

    @Test
    fun aSessionFromTheFirstJournalKeepsItsTimeAndUnreadableOnesStayAsTheyAre() {
        fun row(details: String) =
            SportSessionEntity("old", "a1", "muay_thai", 1_000, 2_700, 6, "3 rounds", details, "{}")
        val old = PastSession.of(row("""{"schemaVersion":1,"focus":"technique","rounds":[{"workSeconds":180,"restSeconds":60}]}"""))
        assertTrue(old.readable)
        assertEquals(2_700, old.document.segments.sumOf { it.durationS })
        assertFalse(PastSession.of(row("not json")).readable)
    }
}
