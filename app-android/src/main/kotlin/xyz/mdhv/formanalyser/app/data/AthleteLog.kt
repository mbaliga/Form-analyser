package xyz.mdhv.formanalyser.app.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/** A practice or a competition on a day to come. Whether it was done is read from what was recorded that day. */
@Entity(tableName = "planned_session", indices = [Index("athleteId"), Index("date")])
data class PlannedSessionEntity(
    @PrimaryKey val id: String,
    val athleteId: String,
    val kind: String, // PRACTICE | COMPETITION
    val sportId: String,
    val date: String, // ISO LocalDate
    val title: String,
    val place: String? = null,
    val note: String? = null,
    /** Shared by the practices that were planned as one weekly row. */
    val seriesId: String? = null,
    val createdAtMs: Long,
    val updatedAtMs: Long,
) {
    val isCompetition get() = kind == COMPETITION

    companion object {
        const val PRACTICE = "PRACTICE"
        const val COMPETITION = "COMPETITION"
    }
}

@Entity(tableName = "water_log", indices = [Index("athleteId"), Index("ts")])
data class WaterLogEntity(
    @PrimaryKey val id: String,
    val athleteId: String,
    val ts: Long,
    val ml: Int,
)

/** Training beside the sport itself: strength, running, mobility. */
@Entity(tableName = "exercise_log", indices = [Index("athleteId"), Index("ts")])
data class ExerciseLogEntity(
    @PrimaryKey val id: String,
    val athleteId: String,
    val ts: Long,
    val kind: String,
    val minutes: Int,
    val effort: Int, // 1..10
    val note: String? = null,
)

/** One saved answer for entry and medical forms, such as a licence number. MEDICAL class. */
@Entity(tableName = "athlete_detail", indices = [Index("athleteId")])
data class AthleteDetailEntity(
    @PrimaryKey val id: String,
    val athleteId: String,
    val field: String,
    val value: String,
    val updatedAtMs: Long,
)

@Dao
interface AthleteLogDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun savePlanned(rows: List<PlannedSessionEntity>)

    @Query("SELECT * FROM planned_session WHERE athleteId = :athleteId ORDER BY date, createdAtMs")
    suspend fun planned(athleteId: String): List<PlannedSessionEntity>

    @Query("DELETE FROM planned_session WHERE id = :id") suspend fun deletePlanned(id: String)

    @Query("DELETE FROM planned_session WHERE seriesId = :seriesId AND date >= :from")
    suspend fun deleteSeriesFrom(seriesId: String, from: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveWater(row: WaterLogEntity)

    @Query("SELECT * FROM water_log WHERE athleteId = :athleteId AND ts >= :from ORDER BY ts DESC")
    suspend fun waterSince(athleteId: String, from: Long): List<WaterLogEntity>

    @Query("DELETE FROM water_log WHERE id = :id") suspend fun deleteWater(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveExercise(row: ExerciseLogEntity)

    @Query("SELECT * FROM exercise_log WHERE athleteId = :athleteId ORDER BY ts DESC")
    suspend fun exercise(athleteId: String): List<ExerciseLogEntity>

    @Query("DELETE FROM exercise_log WHERE id = :id") suspend fun deleteExercise(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveDetail(row: AthleteDetailEntity)

    /** Oldest first, so the newest answer wins where an added export brought a second one. */
    @Query("SELECT * FROM athlete_detail WHERE athleteId = :athleteId ORDER BY updatedAtMs")
    suspend fun details(athleteId: String): List<AthleteDetailEntity>

    @Query("DELETE FROM athlete_detail WHERE athleteId = :athleteId AND field = :field")
    suspend fun deleteDetail(athleteId: String, field: String)
}
