package xyz.mdhv.formanalyser.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.assertThrows
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import xyz.mdhv.formanalyser.scoring.ArrowScore
import xyz.mdhv.formanalyser.scoring.RoundPack

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScoringRepositoryTest {
    @Test
    fun activeCardAndArrowPersistAcrossDatabaseReopenAndResume() = runBlocking {
        withDatabase { database, name ->
            seedAthlete(database)
            val firstRepository = ScoringRepository(database)
            val started = firstRepository.start(RoundPack.WA_RECURVE_70M_72)
            firstRepository.recordNumeric(started.session.id, ArrowScore(10, isX = true))
            database.close()

            val reopened = openDatabase(name)
            try {
                val resumed = ScoringRepository(reopened).resumeActive()

                assertNotNull(resumed)
                assertEquals(started.session.id, resumed?.session?.id)
                assertEquals(10, resumed?.card?.total)
                assertEquals(1, resumed?.card?.arrows?.size)
                assertTrue(resumed?.card?.arrows?.single()?.score?.isX == true)
            } finally {
                reopened.close()
            }
        }
    }

    @Test
    fun tripleFaceRejectsImpossibleLowRingsFromNumericAndObserverInputs() = runBlocking {
        withDatabase { database, _ ->
            seedAthlete(database)
            val repository = ScoringRepository(database)
            val started = repository.start(RoundPack.WA_RECURVE_18M_60)

            assertThrows(IllegalStateException::class.java) {
                runBlocking { repository.recordNumeric(started.session.id, ArrowScore(5)) }
            }
            assertThrows(IllegalStateException::class.java) {
                runBlocking { repository.recordObserverTap(started.session.id, ring = 5) }
            }

            val unchanged = repository.snapshot(started.session.id)
            assertEquals(0, unchanged.card.arrows.size)
            assertEquals(0, unchanged.card.total)
        }
    }

    @Test
    fun finishedCardCannotBeChangedByLaterScoringOrUndo() = runBlocking {
        withDatabase { database, _ ->
            seedAthlete(database)
            val repository = ScoringRepository(database)
            val round = RoundPack.customPractice("single-arrow-test", "Single arrow", 18, 40, 1, 1)
            val started = repository.start(round)
            repository.recordNumeric(started.session.id, ArrowScore(9))
            val (finished, personalBest) = repository.finish(started.session.id)

            assertEquals("FINISHED", finished.session.status)
            assertNull(personalBest)
            assertThrows(IllegalStateException::class.java) {
                runBlocking { repository.recordNumeric(started.session.id, ArrowScore(1)) }
            }
            assertThrows(IllegalStateException::class.java) {
                runBlocking { repository.undo(started.session.id) }
            }

            val unchanged = repository.snapshot(started.session.id)
            assertEquals(1, unchanged.card.arrows.size)
            assertEquals(9, unchanged.card.total)
        }
    }

    @Test
    fun retractedCardLeavesHistoryViewsAndRestoresItsArrowsAndBest() = runBlocking {
        withDatabase { database, _ ->
            seedAthlete(database)
            val repository = ScoringRepository(database)
            val round = RoundPack.customPractice("retract-restore-test", "Practice", 18, 40, 1, 1)
            val started = repository.start(round)
            repository.recordNumeric(started.session.id, ArrowScore(9))
            repository.finish(started.session.id)

            val preview = repository.previewScorecardDeletion(started.session.id)
            assertFalse(preview.permanent)
            assertTrue(preview.detail.contains("1 arrow(s)"))

            repository.deleteScorecard(started.session.id)
            assertTrue(repository.recent().isEmpty())
            assertTrue(repository.bestPerRound().isEmpty())
            assertEquals(started.session.id, repository.retractedScorecards().single().id)

            repository.restoreScorecard(started.session.id)
            val restored = repository.snapshot(started.session.id)
            assertNull(restored.session.deletedAt)
            assertEquals(1, restored.card.arrows.size)
            assertEquals(9, restored.card.total)
            assertEquals(9, repository.bestPerRound().single().best)
            assertEquals(started.session.id, repository.recent().single().id)
        }
    }

    @Test
    fun anUnfinishedCardComesBackFinishedWhileAnotherIsOpen() = runBlocking {
        withDatabase { database, _ ->
            seedAthlete(database)
            val repository = ScoringRepository(database)
            val first = repository.quickStart()
            repository.recordNumeric(first.session.id, ArrowScore(9))
            repository.deleteScorecard(first.session.id)
            val second = repository.quickStart()
            repository.restoreScorecard(first.session.id)
            assertEquals("FINISHED", repository.snapshot(first.session.id).session.status)
            assertEquals(second.session.id, repository.resumeActive()!!.session.id)
        }
    }

    @Test
    fun onlyAnEmptyUntouchedCardUsesThePermanentDiscardPath() = runBlocking {
        withDatabase { database, _ ->
            seedAthlete(database)
            val repository = ScoringRepository(database)
            val started = repository.start(RoundPack.WA_RECURVE_70M_72)

            val preview = repository.previewScorecardDeletion(started.session.id)
            assertTrue(preview.permanent)
            assertTrue(preview.detail.contains("cannot be restored"))

            repository.deleteScorecard(started.session.id)
            assertTrue(repository.retractedScorecards().isEmpty())
            assertTrue(repository.recent().isEmpty())
            assertThrows(IllegalStateException::class.java) {
                runBlocking { repository.snapshot(started.session.id) }
            }
        }
    }

    @Test
    fun anEarlierArrowCanBeCorrectedWithoutTouchingTheOthers() = runBlocking {
        withDatabase { database, _ ->
            seedAthlete(database)
            val repository = ScoringRepository(database)
            val card = repository.start(RoundPack.customPractice("fix", "Fix", 18, 40, 3, 2)).session.id
            listOf(10, 1, 8, 7).forEach { repository.recordNumeric(card, ArrowScore(it)) }
            val wrong = repository.snapshot(card).card.arrows[1].id
            repository.replaceArrow(card, wrong, ArrowScore(9))
            val fixed = repository.snapshot(card)
            assertEquals(listOf(10, 9, 8, 7), fixed.card.arrows.map { it.score.points })
            assertEquals(34, fixed.session.total)
            repository.recordNumeric(card, ArrowScore(6))
            assertEquals(5, repository.snapshot(card).card.arrows.size)

            repository.finish(card)
            assertThrows(IllegalStateException::class.java) {
                runBlocking { repository.replaceArrow(card, fixed.card.arrows[0].id, ArrowScore(5)) }
            }
        }
    }

    @Test
    fun aRoundFinishedLateKeepsTheDayItWasShot() = runBlocking {
        withDatabase { database, _ ->
            seedAthlete(database)
            val repository = ScoringRepository(database)
            val card = repository.start(RoundPack.customPractice("late", "Late", 18, 40, 1, 1)).session.id
            repository.recordNumeric(card, ArrowScore(9))
            assertEquals(1, repository.openCard()?.arrows)
            val shotAt = database.scoringDao().activeArrows(card).single().createdAt
            Thread.sleep(20)
            assertEquals(shotAt, repository.finish(card).first.session.completedAt)
            assertNull(repository.openCard())
        }
    }

    @Test
    fun aFilmedSessionAroundTheRoundIsOfferedOnceItIsNotTakenOrLinked() = runBlocking {
        withDatabase { database, _ ->
            seedAthlete(database)
            val repository = ScoringRepository(database)
            val started = repository.start(RoundPack.customPractice("filmed", "Filmed", 18, 40, 1, 1)).session
            repository.recordNumeric(started.id, ArrowScore(9))
            fun filmed(id: String, minutesBefore: Int) =
                SessionEntity(id, "athlete-test", started.startedAt - minutesBefore * 60_000L, 38.0, 18)
            database.sessionDao().insert(filmed("yesterday", 24 * 60))
            repository.finish(started.id)
            assertNull(repository.likelySameSession(started.id))

            database.sessionDao().insert(filmed("just-before", 10))
            assertEquals("just-before", repository.likelySameSession(started.id)?.id)
            repository.setLinkedFormSession(started.id, "just-before")
            assertNull(repository.likelySameSession(started.id))
        }
    }

    private suspend fun withDatabase(block: suspend (AppDatabase, String) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "scoring-repository-${System.nanoTime()}.db"
        context.deleteDatabase(name)
        val database = openDatabase(name)
        try {
            block(database, name)
        } finally {
            runCatching { database.close() }
            context.deleteDatabase(name)
        }
    }

    private fun openDatabase(name: String): AppDatabase =
        Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
            name,
        ).allowMainThreadQueries().build()

    private suspend fun seedAthlete(database: AppDatabase) {
        database.athleteDao().upsert(AthleteEntity("athlete-test", "Archer", 65.0))
    }
}
