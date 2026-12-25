package xyz.mdhv.formanalyser.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface AthleteDao {
    /** Updates in place: replacing the row would move it behind any other and change who is current. */
    @Upsert suspend fun upsert(athlete: AthleteEntity)

    @Query("SELECT * FROM athletes ORDER BY rowid LIMIT 1") suspend fun firstOrNull(): AthleteEntity?
}

@Dao
interface SessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(session: SessionEntity)

    @Query(
        "SELECT * FROM sessions WHERE athleteId = :athleteId AND deletedAt IS NULL ORDER BY startedAtEpochMs DESC"
    )
    fun forAthlete(athleteId: String): Flow<List<SessionEntity>>

    @Query(
        "SELECT * FROM sessions WHERE athleteId = :athleteId AND deletedAt IS NULL ORDER BY startedAtEpochMs DESC LIMIT :limit"
    )
    suspend fun recent(athleteId: String, limit: Int): List<SessionEntity>

    @Query(
        "SELECT * FROM sessions WHERE athleteId = :athleteId AND deletedAt IS NULL ORDER BY startedAtEpochMs ASC"
    )
    suspend fun allForAthlete(athleteId: String): List<SessionEntity>

    @Query("SELECT * FROM sessions WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): SessionEntity?

    /** Retract a capture session: it leaves every athlete-wide query but stays on the device. */
    @Query("UPDATE sessions SET deletedAt = :at WHERE id = :id")
    suspend fun retract(id: String, at: Long)

    /** Undo a retraction from Settings → Data → Recently deleted. */
    @Query("UPDATE sessions SET deletedAt = NULL WHERE id = :id") suspend fun restore(id: String)

    @Query(
        "SELECT * FROM sessions WHERE athleteId = :athleteId AND deletedAt IS NOT NULL ORDER BY deletedAt DESC"
    )
    suspend fun retractedForAthlete(athleteId: String): List<SessionEntity>

    /**
     * Adds one filmed end. The arrow count is only touched once the athlete has confirmed one;
     * until then the shots themselves are counted.
     */
    @Query(
        "UPDATE sessions SET durationAutoS = COALESCE(durationAutoS, 0) + :seconds, " +
            "durationS = COALESCE(durationS, 0) + :seconds, arrowsActual = arrowsActual + :shots WHERE id = :sessionId"
    )
    suspend fun addEnd(sessionId: String, seconds: Int, shots: Int)

    @Query("UPDATE sessions SET arrowsActual = :arrows WHERE id = :sessionId")
    suspend fun setArrows(sessionId: String, arrows: Int)

    @Query(
        "UPDATE sessions SET postCheckinId = :postCheckinId, " +
            "durationS = :durationS, arrowsActual = :arrowsActual WHERE id = :sessionId"
    )
    suspend fun finishSession(
        sessionId: String,
        postCheckinId: String?,
        durationS: Int?,
        arrowsActual: Int?,
    )
}

@Dao
interface RigDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(rig: RigEntity)

    @Query("SELECT * FROM rig WHERE athleteId = :athleteId ORDER BY createdAt ASC")
    fun observeForAthlete(athleteId: String): Flow<List<RigEntity>>

    @Query("SELECT * FROM rig WHERE athleteId = :athleteId ORDER BY createdAt ASC")
    suspend fun forAthleteOnce(athleteId: String): List<RigEntity>

    @Query("SELECT * FROM rig WHERE athleteId = :athleteId AND active = 1 LIMIT 1")
    suspend fun activeForAthlete(athleteId: String): RigEntity?

    @Query("SELECT COUNT(*) FROM rig WHERE athleteId = :athleteId")
    suspend fun countForAthlete(athleteId: String): Int

    @Query("UPDATE rig SET active = 0 WHERE athleteId = :athleteId")
    suspend fun clearActive(athleteId: String)

    @Query("UPDATE rig SET active = 1 WHERE id = :rigId") suspend fun markActive(rigId: String)

    @androidx.room.Transaction
    suspend fun setActive(athleteId: String, rigId: String) {
        // Primary single-active guarantee (transactional): clear siblings, set the target.
        clearActive(athleteId)
        markActive(rigId)
    }

}

@Dao
interface ShotDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertAll(shots: List<ShotEntity>)

    @Upsert suspend fun upsert(shot: ShotEntity)

    @Query("SELECT * FROM shots WHERE sessionId = :sessionId ORDER BY indexInSession ASC")
    fun forSession(sessionId: String): Flow<List<ShotEntity>>

    @Query("SELECT * FROM shots WHERE sessionId = :sessionId ORDER BY indexInSession ASC")
    suspend fun forSessionOnce(sessionId: String): List<ShotEntity>

    /** The athlete's "good" shots from sessions started in a stretch of time: one camera spot. */
    @Query(
        "SELECT * FROM shots WHERE athleteId = :athleteId AND isBaseline = 1 AND sessionId IN " +
            "(SELECT id FROM sessions WHERE deletedAt IS NULL AND startedAtEpochMs >= :fromMs AND startedAtEpochMs < :untilMs)"
    )
    suspend fun baselineShots(athleteId: String, fromMs: Long, untilMs: Long): List<ShotEntity>

    /** All scored shots for the athlete — the basis for signal->score correlation. */
    @Query(
        "SELECT * FROM shots WHERE athleteId = :athleteId AND score IS NOT NULL " +
            "AND sessionId IN (SELECT id FROM sessions WHERE deletedAt IS NULL)"
    )
    suspend fun scoredShots(athleteId: String): List<ShotEntity>

    @Query("DELETE FROM shots WHERE id = :shotId") suspend fun delete(shotId: String)

    @Query("UPDATE shots SET score = :score WHERE id = :shotId")
    suspend fun setScore(shotId: String, score: Double?)

    @Query("UPDATE shots SET isBaseline = :isBaseline WHERE id = :shotId")
    suspend fun setBaseline(shotId: String, isBaseline: Boolean)

    @Query("SELECT COUNT(*) FROM shots WHERE sessionId = :sessionId")
    suspend fun countForSession(sessionId: String): Int
}

@Dao
interface CaptureMediaDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(media: CaptureMediaEntity)

    @Query("SELECT * FROM capture_media WHERE sessionId = :sessionId ORDER BY createdAtMs ASC")
    suspend fun forSession(sessionId: String): List<CaptureMediaEntity>

    @Query("SELECT * FROM capture_media ORDER BY createdAtMs DESC") suspend fun all(): List<CaptureMediaEntity>

    @Query("DELETE FROM capture_media WHERE id = :id") suspend fun delete(id: String)

    @Query("SELECT * FROM capture_media WHERE createdAtMs < :cutoffMs")
    suspend fun olderThan(cutoffMs: Long): List<CaptureMediaEntity>
}
