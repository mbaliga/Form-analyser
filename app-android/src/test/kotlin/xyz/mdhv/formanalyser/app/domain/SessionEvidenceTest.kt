package xyz.mdhv.formanalyser.app.domain

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import xyz.mdhv.formanalyser.app.data.AppDatabase
import xyz.mdhv.formanalyser.app.data.AthleteEntity
import xyz.mdhv.formanalyser.app.data.CheckinEntity
import xyz.mdhv.formanalyser.app.data.Repository
import xyz.mdhv.formanalyser.app.data.SessionEntity
import xyz.mdhv.formanalyser.app.data.SorenessEntity
import xyz.mdhv.formanalyser.wellness.ReadinessLevel

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SessionEvidenceTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private val hour = 3_600_000L
    private val now = 1_800_000_000_000L

    @Before
    fun open() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = Repository(db)
        db.athleteDao().upsert(AthleteEntity("a", "Test", 70.0))
    }

    @After fun close() = db.close()

    private suspend fun level() = WellnessAssembler(repo).readiness("a", nowMs = now).level

    @Test
    fun aNewAthleteIsNotReady() = runBlocking {
        assertEquals(ReadinessLevel.NO_DATA, level())
    }

    @Test
    fun theAfterSessionSheetAndASkipDoNotHideLowEnergy() = runBlocking {
        repo.wellness.insertCheckin(CheckinEntity("pre", "a", now - 3 * hour, "PRE", energy = 1, sleep = 4))
        repo.wellness.insertSoreness(listOf(SorenessEntity("pre", "hand_l")))
        repo.wellness.insertCheckin(CheckinEntity("post", "a", now - hour, "POST", rpe = 7.0, feel = 3))
        repo.wellness.insertCheckin(CheckinEntity("skip", "a", now, "PRE", skipped = true))

        assertEquals(ReadinessLevel.REST_ADVISED, level())
        assertEquals(setOf("hand_l"), WellnessAssembler(repo).checkinEvidence("a", now).soreRegions)
        assertEquals(now - 3 * hour, repo.wellness.latestAnsweredAt("a"))
    }

    @Test
    fun goodAnswersAreReadyUntilTheyAreOld() = runBlocking {
        repo.wellness.insertCheckin(CheckinEntity("pre", "a", now - 2 * hour, "PRE", energy = 4, sleep = 4))
        assertEquals(ReadinessLevel.READY, level())
        repo.wellness.retractCheckin("pre", now)
        repo.wellness.insertCheckin(CheckinEntity("old", "a", now - 40 * hour, "PRE", energy = 4, sleep = 4))
        val result = WellnessAssembler(repo).readiness("a", nowMs = now)
        assertEquals(ReadinessLevel.NO_DATA, result.level)
        assertEquals(listOf("No recent check-in"), result.reasons)
    }

    @Test
    fun endsAddUpAndFinishingKeepsThem() = runBlocking {
        db.sessionDao().insert(SessionEntity("s", "a", now, 40.0, 70))
        repo.addEnd("s", 100, 6)
        repo.addEnd("s", 80, 5)
        assertEquals(180, repo.sessionById("s")!!.durationS)
        assertNull("Until it is confirmed, the shots are counted", repo.sessionById("s")!!.arrowsActual)

        repo.finishSession("s", "post", 180, 12)
        repo.addEnd("s", 60, 6)
        val session = repo.sessionById("s")!!
        assertEquals(240, session.durationS)
        assertEquals(240, session.durationAutoS)
        assertEquals(18, session.arrowsActual)
        assertEquals("post", session.postCheckinId)
    }
}
