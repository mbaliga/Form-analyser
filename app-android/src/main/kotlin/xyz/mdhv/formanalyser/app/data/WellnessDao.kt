package xyz.mdhv.formanalyser.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface WellnessDao {
    // --- check-ins + soreness ---
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertCheckin(c: CheckinEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSoreness(rows: List<SorenessEntity>)

    /** The newest check-in that answered energy, sleep or soreness, which an after-session one never does. */
    @Query(
        "SELECT ts FROM checkin WHERE athleteId = :athleteId AND deletedAt IS NULL AND skipped = 0 AND " +
            "(energy IS NOT NULL OR sleep IS NOT NULL OR id IN (SELECT checkinId FROM soreness)) ORDER BY ts DESC LIMIT 1"
    )
    suspend fun latestAnsweredAt(athleteId: String): Long?

    @Query(
        "SELECT note FROM checkin WHERE athleteId = :athleteId AND deletedAt IS NULL AND note IS NOT NULL ORDER BY ts DESC LIMIT 1"
    )
    suspend fun latestNote(athleteId: String): String?

    @Query(
        "SELECT * FROM checkin WHERE athleteId = :athleteId AND ts >= :fromTs AND deletedAt IS NULL ORDER BY ts ASC"
    )
    suspend fun checkinsSince(athleteId: String, fromTs: Long): List<CheckinEntity>

    @Query("SELECT regionId FROM soreness WHERE checkinId = :checkinId")
    suspend fun sorenessFor(checkinId: String): List<String>

    @Query("SELECT * FROM checkin WHERE id = :id")
    suspend fun checkinById(id: String): CheckinEntity?

    // Retraction, not deletion — a check-in feeds readiness, the streak, the calendar dots and,
    // through sessions.postCheckinId, the load model. Id-addressed reads stay unfiltered so a
    // retracted row can still be found and restored.
    @Query("UPDATE checkin SET deletedAt = :at WHERE id = :id")
    suspend fun retractCheckin(id: String, at: Long)

    @Query("UPDATE checkin SET deletedAt = NULL WHERE id = :id")
    suspend fun restoreCheckin(id: String)

    @Query(
        "SELECT * FROM checkin WHERE athleteId = :athleteId AND deletedAt IS NOT NULL ORDER BY deletedAt DESC"
    )
    suspend fun retractedCheckins(athleteId: String): List<CheckinEntity>

    // --- rest days ---
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertRestDay(r: RestDayEntity)

    @Query("SELECT * FROM rest_day") suspend fun allRestDays(): List<RestDayEntity>

    // --- hiatus ---
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertHiatus(h: HiatusEntity)

    @Query("SELECT * FROM hiatus WHERE endDate IS NULL LIMIT 1")
    suspend fun openHiatus(): HiatusEntity?

    @Query("SELECT * FROM hiatus") suspend fun allHiatuses(): List<HiatusEntity>

    @Query("UPDATE hiatus SET endDate = :endDate WHERE id = :id")
    suspend fun endHiatus(id: String, endDate: String)

    // --- private-class life layer ---
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertMood(m: MoodEntity)

    @Query("SELECT * FROM mood_entry ORDER BY ts DESC LIMIT :limit")
    suspend fun recentMoods(limit: Int): List<MoodEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertLifeEvent(e: LifeEventEntity)

    @Query("SELECT * FROM life_event ORDER BY startDate DESC")
    suspend fun allLifeEvents(): List<LifeEventEntity>

    @Query("SELECT * FROM life_event WHERE endDate IS NULL OR endDate >= :today")
    suspend fun activeLifeEvents(today: String): List<LifeEventEntity>

    @Query("UPDATE life_event SET endDate = :endDate WHERE id = :id")
    suspend fun endLifeEvent(id: String, endDate: String)

    // Nothing else points at these rows and no trend is built on them, so taking one back removes it.
    @Query("DELETE FROM life_event WHERE id = :id") suspend fun deleteLifeEvent(id: String)

    @Query("DELETE FROM mood_entry WHERE id = :id") suspend fun deleteMood(id: String)

    @Query("DELETE FROM cycle_entry WHERE id = :id") suspend fun deleteCycle(id: String)

    @Query("DELETE FROM medication_entry WHERE id = :id") suspend fun deleteMedication(id: String)

    @Query("DELETE FROM rest_day WHERE date = :date") suspend fun deleteRestDay(date: String)

    @Query("DELETE FROM event WHERE id = :id") suspend fun deleteEvent(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertCycle(c: CycleEntity)

    @Query("SELECT * FROM cycle_entry ORDER BY startDate ASC")
    suspend fun allCycles(): List<CycleEntity>

    // --- medical class ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMedication(m: MedicationEntity)

    @Query("SELECT * FROM medication_entry ORDER BY ts DESC")
    suspend fun allMedications(): List<MedicationEntity>

    /** What was actually taken since [fromTs]. An old or skipped dose is not a current medication. */
    @Query("SELECT DISTINCT name FROM medication_entry WHERE taken = 1 AND ts >= :fromTs ORDER BY name")
    suspend fun medicationNames(fromTs: Long): List<String>

    // --- events ---
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertEvent(e: EventEntity)

    /** When the camera was put somewhere new, oldest first; see [Repository.baselineShots]. */
    @Query("SELECT ts FROM event WHERE icon = 'camera_spot' ORDER BY ts")
    suspend fun cameraSpots(): List<Long>

    /** What the calendar shows, so without the camera notes. */
    @Query("SELECT * FROM event WHERE icon IS NOT 'camera_spot' ORDER BY ts DESC LIMIT :limit")
    suspend fun recentEvents(limit: Int): List<EventEntity>
}
