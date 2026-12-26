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
import xyz.mdhv.formanalyser.app.data.ShotEntity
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
    fun aBaselineOnlyUsesShotsFromTheSameCameraSpot() = runBlocking {
        suspend fun filmed(id: String, at: Long): SessionEntity {
            val session = SessionEntity(id, "a", at, 40.0, 70)
            db.sessionDao().insert(session)
            repo.saveShots(listOf(ShotEntity("$id-shot", id, "a", 0, "{\"bowArmAngleDeg\":170.0}", null, isBaseline = true)))
            return session
        }
        suspend fun baseline(session: SessionEntity) = repo.baselineShots(session).map { it.sessionId }

        val before = filmed("before", 100)
        val older = filmed("older", 200)
        assertEquals("With no spot noted, a session stands alone", listOf("older"), baseline(older))

        val first = filmed("first", 300).also { repo.startCameraSpot(it) }
        val same = filmed("same", 400)
        val moved = filmed("moved", 500).also { repo.startCameraSpot(it) }
        assertEquals(listOf("first", "same"), baseline(same))
        assertEquals(listOf("first", "same"), baseline(first))
        assertEquals(listOf("moved"), baseline(moved))
        assertEquals(listOf("before"), baseline(before))

        // Said wrongly at the camera, it can be put right in the review.
        assertEquals("The first spot has none before it", null, repo.startsCameraSpot(first))
        assertEquals(true, repo.startsCameraSpot(moved))
        repo.setCameraSpot(moved, new = false)
        assertEquals(false, repo.startsCameraSpot(moved))
        assertEquals(listOf("first", "same", "moved"), baseline(moved))
        repo.setCameraSpot(same, new = true)
        assertEquals(listOf("same", "moved"), baseline(moved))
        assertEquals(listOf("first"), baseline(first))
    }

    @Test
    fun aShotOnlyStandsOutWellOutsideTheBaselinesOwnSpread() {
        val good = (0 until 8).map { mapOf("bowArmAngleDeg" to 166.0 + it, "spineLeanDeg" to 3.0 + it % 2 * 0.2, "holdDurationS" to 2.0) }
        val baseline = ArcheryAnalyzer.buildBaseline(good)
        good.forEach { assertNull(ArcheryAnalyzer.standout(baseline, it)) }
        assertNull("A lean of one degree is camera noise", ArcheryAnalyzer.standout(baseline, good[3] + ("spineLeanDeg" to 4.2)))
        assertEquals("bowArmAngleDeg", ArcheryAnalyzer.standout(baseline, good[3] + ("bowArmAngleDeg" to 155.0)))
    }

    @Test
    fun formFactsNeedABaselineAndARealDifference() {
        val good = (0 until 8).map { mapOf("bowArmAngleDeg" to 170.0 + it % 2, "spineLeanDeg" to 3.0 + it % 2) }
        val baseline = ArcheryAnalyzer.buildBaseline(good)
        val dropped = List(6) { mapOf("bowArmAngleDeg" to 160.0, "spineLeanDeg" to 4.5) }

        val change = ArcheryAnalyzer.formDeltas(baseline, dropped).single()
        assertEquals("bowArmAngleDeg", change.feature)
        assertEquals(-10.5, change.delta, 0.01)
        assertEquals(emptyList<Any>(), ArcheryAnalyzer.formDeltas(baseline, dropped.take(5)))
        assertEquals(emptyList<Any>(), ArcheryAnalyzer.formDeltas(ArcheryAnalyzer.buildBaseline(good.take(7)), dropped))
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

    @Test
    fun aSessionWithNothingInItIsNotTraining() = runBlocking {
        db.sessionDao().insert(SessionEntity("left", "a", now, 40.0, 70))
        assertEquals(emptyList<String>(), repo.trainedSessions("a").map { it.id })
        assertEquals(emptySet<Any>(), WellnessAssembler(repo).trainingDays("a"))

        repo.saveCaptureMedia(clip("clip", "left"))
        assertEquals(listOf("left"), repo.trainedSessions("a").map { it.id })
        assertEquals(1, WellnessAssembler(repo).trainingDays("a").size)
    }

    @Test
    fun exerciseCountsAsTrainingAndLoadButNotAsTheSport() = runBlocking {
        repo.log.saveExercise(xyz.mdhv.formanalyser.app.data.ExerciseLogEntity("e", "a", now, "Running", 40, 6))
        val assembler = WellnessAssembler(repo)
        assertEquals(1, assembler.trainingDays("a").size)
        assertEquals(emptySet<Any>(), assembler.sportDays("a"))
        val load = assembler.dailyLoads("a").single()
        assertEquals(240.0, load.srpeLoad, 0.01)
        assertEquals("It says nothing about arrows", true, load.complete)
    }

    @Test
    fun aRestoredSessionStillHoldsItsScorecard() = runBlocking {
        db.sessionDao().insert(SessionEntity("s", "a", now, 40.0, 70))
        val scoring = xyz.mdhv.formanalyser.app.data.ScoringRepository(db)
        val card = scoring.start(xyz.mdhv.formanalyser.scoring.RoundPack.customPractice("one", "One", 18, 40, 1, 1)).session.id
        scoring.recordNumeric(card, xyz.mdhv.formanalyser.scoring.ArrowScore(9))
        scoring.finish(card)
        scoring.setLinkedFormSession(card, "s")
        repo.deleteSession("s")
        assertNull("On its own while the session is gone", repo.scoredRounds("a").single().linkedSessionId)
        repo.restoreSession("s")
        assertEquals("s", repo.scoredRounds("a").single().linkedSessionId)
    }

    @Test
    fun aDeletedBowStillWeighsInOldRoundsAndCanComeBack() = runBlocking {
        fun bow(id: String, active: Boolean) = xyz.mdhv.formanalyser.app.data.RigEntity(
            id, "a", id, "RECURVE", Tuning.encodeFull(RigTuning(otfLbs = 36.0)), active, now,
        )
        repo.upsertRig(bow("old", active = false))
        assertEquals("The last bow stays", false, repo.deleteRig(bow("old", active = false)))
        repo.upsertRig(bow("new", active = true))
        assertEquals(true, repo.deleteRig(bow("old", active = false)))
        assertEquals(listOf("old"), repo.retiredRigs("a").map { it.id })
        assertEquals(36.0, Tuning.effectivePoundage(repo.rigsOnce("a").first { it.id == "old" }, null, now)!!.lbs, 0.0)
        repo.restoreRig("old")
        assertEquals(emptyList<String>(), repo.retiredRigs("a").map { it.id })
    }

    @Test
    fun whatWasNotAShotLeavesTheSessionAndItsCount() = runBlocking {
        db.sessionDao().insert(SessionEntity("s", "a", now, 40.0, 70))
        db.shotDao().insertAll((0..2).map { xyz.mdhv.formanalyser.app.data.ShotEntity("shot$it", "s", "a", it, "{}", null, false) })
        repo.removeShot("s", "shot1")
        assertEquals(listOf("shot0", "shot2"), repo.shotsOnce("s").map { it.id })
        assertNull(repo.sessionById("s")!!.arrowsActual)
        repo.finishSession("s", null, 60, 2)
        repo.removeShot("s", "shot0")
        assertEquals(1, repo.sessionById("s")!!.arrowsActual)
        repo.finishSession("s", null, 60, 6)
        repo.removeShot("s", "shot2")
        assertEquals("A count the athlete set stays", 6, repo.sessionById("s")!!.arrowsActual)
    }

    @Test
    fun aClipCanBeFoundAndDeletedAfterItsSessionWas() = runBlocking {
        db.sessionDao().insert(SessionEntity("s", "a", now, 40.0, 70))
        repo.saveCaptureMedia(clip("clip", "s"))
        repo.deleteSession("s")
        val kept = repo.allCaptureMedia().single()
        assertEquals("clip", kept.id)
        repo.deleteCaptureMedia(kept)
        assertEquals(0, repo.allCaptureMedia().size)
    }

    private fun clip(id: String, sessionId: String) =
        xyz.mdhv.formanalyser.app.data.CaptureMediaEntity(id, sessionId, "/nowhere/$id.mp4", now, now, 4_000, 1_000, now)
}
