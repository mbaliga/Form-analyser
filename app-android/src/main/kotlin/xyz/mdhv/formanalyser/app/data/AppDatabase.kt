package xyz.mdhv.formanalyser.app.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File

/**
 * Raised when an existing database cannot be opened or migrated safely. The app must show the
 * athlete the preserved backup and obtain an explicit reset confirmation before replacing it.
 */
class DatabaseRecoveryRequired(
    val dbName: String,
    val backupPath: String?,
    cause: Throwable,
) : IllegalStateException("Crocodyl could not safely open $dbName", cause)

@Database(
    entities =
        [
            AthleteEntity::class,
            SessionEntity::class,
            RigEntity::class,
            ShotEntity::class,
            // Phase 2 — wellness + life layer
            CheckinEntity::class,
            SorenessEntity::class,
            RestDayEntity::class,
            HiatusEntity::class,
            MoodEntity::class,
            LifeEventEntity::class,
            CycleEntity::class,
            MedicationEntity::class,
            EventEntity::class,
            // Phase 3 — body layer
            PainLogEntity::class,
            InjuryEntity::class,
            PhysioPlanEntity::class,
            PhysioExerciseEntity::class,
            PhysioSessionEntity::class,
            DocumentEntity::class,
            ScoreSessionEntity::class,
            ScoreArrowEntity::class,
            ScoreOpponentEndEntity::class,
            GoalEntity::class,
            InterventionEntity::class,
            SessionDefaultEntity::class,
            SessionContextEntity::class,
            TrainingPlanEntity::class,
            ScoreCandidateEntity::class,
            ObserverScoreEventEntity::class,
            SportSessionEntity::class,
            CaptureMediaEntity::class,
            PlannedSessionEntity::class,
            WaterLogEntity::class,
            ExerciseLogEntity::class,
            AthleteDetailEntity::class,
        ],
    version = 13,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun athleteDao(): AthleteDao

    abstract fun sessionDao(): SessionDao

    abstract fun rigDao(): RigDao

    abstract fun shotDao(): ShotDao

    abstract fun captureMediaDao(): CaptureMediaDao

    abstract fun wellnessDao(): WellnessDao

    abstract fun bodyDao(): BodyDao

    abstract fun scoringDao(): ScoringDao

    abstract fun athleteFeatureDao(): AthleteFeatureDao

    abstract fun sportSessionDao(): SportSessionDao

    abstract fun athleteLogDao(): AthleteLogDao

    companion object {
        private const val DB_NAME = "form-analyser.db"
        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance
                ?: synchronized(this) {
                    instance ?: openResilient(context.applicationContext).also { instance = it }
                }

        /**
         * Test-only: drop the cached [instance] so the next [get] opens a fresh database.
         *
         * [get] is a process-wide singleton by design -- production code never calls this. Without
         * it, a Robolectric unit test that calls [get] (directly, or via [Repository]/
         * [ScoringRepository], which both do internally) shares whatever instance the FIRST test in
         * the same JVM/classloader session already built, pointed at that first test's own
         * Robolectric-provided `filesDir` -- the opposite of the isolation a test needs. Real app
         * code has no equivalent call because the app process really does want exactly one
         * [AppDatabase] for its whole lifetime (user-confirmed wipes go through [deleteForUserWipe]).
         */
        @VisibleForTesting
        fun resetForTests() {
            instance?.let { runCatching { it.close() } }
            instance = null
        }

        /** Delete the SQLite file as well as its journal sidecars after explicit user confirmation. */
        fun deleteForUserWipe(context: Context) =
            synchronized(this) {
                val app = context.applicationContext
                val failures = mutableListOf<Exception>()
                try {
                    instance?.close()
                } catch (error: Exception) {
                    failures += error
                } finally {
                    instance = null
                }

                val database = app.getDatabasePath(DB_NAME)
                try {
                    check(app.deleteDatabase(DB_NAME) || !database.exists()) {
                        "Could not delete the Crocodyl database"
                    }
                } catch (error: Exception) {
                    failures += error
                }
                listOf("-wal", "-shm", "-journal").forEach { suffix ->
                    val sidecar = File(database.parentFile, database.name + suffix)
                    try {
                        check(!sidecar.exists() || sidecar.delete()) {
                            "Could not delete database sidecar ${sidecar.name}"
                        }
                    } catch (error: Exception) {
                        failures += error
                    }
                }
                if (failures.isNotEmpty()) {
                    throw IllegalStateException(
                        "Could not fully close and delete the Crocodyl database",
                        failures.first(),
                    ).also { aggregate -> failures.drop(1).forEach(aggregate::addSuppressed) }
                }
            }

        private fun build(app: Context) =
            Room.databaseBuilder(app, AppDatabase::class.java, DB_NAME)
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13,
                )
                // No fallbackToDestructiveMigration: a missing migration path should surface as a
                // thrown exception into the catch below (and get backed up + recorded), not vanish
                // into Room's own silent wipe. See openResilient's kdoc for the full rationale.
                .build()

        /**
         * Open the database, forcing the (potentially migrating) SQLite open to happen *here* under
         * a guard instead of deep inside a coroutine where it would take the whole app down. The
         * app has been installed over itself across many incrementally-schema'd builds, so a legacy
         * DB with no clean migration path — or a migration that runs but throws, or fails Room's
         * post-migration validation — is a real possibility.
         *
         * A failed open never deletes or replaces the live database. Its bytes are copied to a
         * private recovery folder and the exception carries that path to the launch screen. Only
         * an explicit athlete action may reset the database, and only when the backup was verified.
         */
        private fun openResilient(app: Context): AppDatabase {
            val db = build(app)
            return try {
                db.openHelper.writableDatabase // triggers open + migrations now
                db
            } catch (t: Throwable) {
                runCatching { db.close() }
                val backup = DbRecovery.backUpBeforeReset(app, DB_NAME)
                throw DatabaseRecoveryRequired(DB_NAME, backup, t)
            }
        }

        /**
         * Replace an unopenable database after the athlete has seen the backup path and confirmed
         * the reset. A reset without a usable backup is rejected so a filesystem failure cannot
         * turn a recoverable migration problem into permanent data loss.
         */
        fun resetAfterConfirmation(context: Context, backupPath: String?): AppDatabase =
            synchronized(this) {
                val app = context.applicationContext
                check(DbRecovery.isUsableBackup(app, backupPath, DB_NAME)) {
                    "Cannot reset $DB_NAME without a verified recovery backup"
                }
                runCatching { instance?.close() }
                instance = null
                check(app.deleteDatabase(DB_NAME) || !app.getDatabasePath(DB_NAME).exists()) {
                    "Could not remove the failed $DB_NAME after the backup was preserved"
                }
                val fresh = build(app)
                try {
                    fresh.openHelper.writableDatabase
                    DbRecovery.markReset(app, backupPath)
                    instance = fresh
                    fresh
                } catch (t: Throwable) {
                    runCatching { fresh.close() }
                    throw DatabaseRecoveryRequired(DB_NAME, backupPath, t)
                }
            }

        /**
         * V1 → V2 (Phase 1): athlete profile columns, the rig table, session rig/handedness
         * columns, and a backfill giving every existing athlete a default active rig (tuning seeded
         * from their most recent session's draw weight) with sessions repointed to it. Column names
         * are camelCase to match Room's default derivation for the incumbent entities.
         */
        val MIGRATION_1_2 =
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "ALTER TABLE athletes ADD COLUMN handedness TEXT NOT NULL DEFAULT 'RH'"
                    )
                    db.execSQL("ALTER TABLE athletes ADD COLUMN drawLengthMm INTEGER")
                    db.execSQL(
                        "ALTER TABLE athletes ADD COLUMN avatarSeed INTEGER NOT NULL DEFAULT 0"
                    )
                    db.execSQL("ALTER TABLE athletes ADD COLUMN club TEXT")
                    db.execSQL("ALTER TABLE athletes ADD COLUMN pubkey TEXT")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `rig` (`id` TEXT NOT NULL, `athleteId` TEXT NOT NULL, `name` TEXT NOT NULL, `bowType` TEXT NOT NULL, `tuningJson` TEXT, `active` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_rig_athleteId` ON `rig` (`athleteId`)"
                    )
                    db.execSQL("ALTER TABLE sessions ADD COLUMN rigId TEXT")
                    db.execSQL("ALTER TABLE sessions ADD COLUMN handednessOverride TEXT")
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_sessions_rigId` ON `sessions` (`rigId`)"
                    )
                    db.execSQL(
                        "UPDATE athletes SET avatarSeed = (abs(random()) % 1000000000) + 1 WHERE avatarSeed = 0"
                    )
                    val ids = mutableListOf<String>()
                    db.query("SELECT id FROM athletes").use { c ->
                        while (c.moveToNext()) ids.add(c.getString(0))
                    }
                    val now = System.currentTimeMillis()
                    for (aid in ids) {
                        var marked: Double? = null
                        db.query(
                                "SELECT drawWeightLbs FROM sessions WHERE athleteId = ? ORDER BY startedAtEpochMs DESC LIMIT 1",
                                arrayOf<Any?>(aid),
                            )
                            .use { c ->
                                if (c.moveToFirst() && !c.isNull(0)) marked = c.getDouble(0)
                            }
                        val tuning = marked?.let { "{\"v\":0,\"markedLbs\":$it}" }
                        val rid = "rig_$aid"
                        db.execSQL(
                            "INSERT INTO rig (id, athleteId, name, bowType, tuningJson, active, createdAt) VALUES (?,?,?,?,?,1,?)",
                            arrayOf<Any?>(rid, aid, "My bow", "RECURVE", tuning, now),
                        )
                        db.execSQL(
                            "UPDATE sessions SET rigId = ? WHERE athleteId = ?",
                            arrayOf<Any?>(rid, aid),
                        )
                    }
                }
            }
        /**
         * V2 → V3 (Phase 2): wellness + life-layer tables and session check-in/duration columns.
         */
        val MIGRATION_2_3 =
            object : Migration(2, 3) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `checkin` (`id` TEXT NOT NULL, `athleteId` TEXT NOT NULL, `ts` INTEGER NOT NULL, `kind` TEXT NOT NULL, `skipped` INTEGER NOT NULL, `energy` INTEGER, `sleep` INTEGER, `motivation` INTEGER, `rpe` REAL, `feel` INTEGER, `note` TEXT, PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_checkin_athleteId` ON `checkin` (`athleteId`)"
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_checkin_ts` ON `checkin` (`ts`)")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `soreness` (`checkinId` TEXT NOT NULL, `regionId` TEXT NOT NULL, PRIMARY KEY(`checkinId`, `regionId`))"
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `rest_day` (`date` TEXT NOT NULL, `planned` INTEGER NOT NULL, `note` TEXT, PRIMARY KEY(`date`))"
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `hiatus` (`id` TEXT NOT NULL, `startDate` TEXT NOT NULL, `endDate` TEXT, `lifeEventId` TEXT, PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `mood_entry` (`id` TEXT NOT NULL, `ts` INTEGER NOT NULL, `mood` INTEGER NOT NULL, `tagsJson` TEXT NOT NULL, `note` TEXT, PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_mood_entry_ts` ON `mood_entry` (`ts`)"
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `life_event` (`id` TEXT NOT NULL, `startDate` TEXT NOT NULL, `endDate` TEXT, `category` TEXT NOT NULL, `impact` INTEGER NOT NULL, `title` TEXT NOT NULL, PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `cycle_entry` (`id` TEXT NOT NULL, `startDate` TEXT NOT NULL, `endDate` TEXT, `flow` INTEGER, `symptomsJson` TEXT NOT NULL, PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `medication_entry` (`id` TEXT NOT NULL, `ts` INTEGER NOT NULL, `name` TEXT NOT NULL, `dose` TEXT, `schedule` TEXT, `taken` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_medication_entry_ts` ON `medication_entry` (`ts`)"
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `event` (`id` TEXT NOT NULL, `ts` INTEGER NOT NULL, `title` TEXT NOT NULL, `icon` TEXT, `tagsJson` TEXT NOT NULL, PRIMARY KEY(`id`))"
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_event_ts` ON `event` (`ts`)")
                    db.execSQL("ALTER TABLE sessions ADD COLUMN preCheckinId TEXT")
                    db.execSQL("ALTER TABLE sessions ADD COLUMN postCheckinId TEXT")
                    db.execSQL("ALTER TABLE sessions ADD COLUMN durationAutoS INTEGER")
                    db.execSQL("ALTER TABLE sessions ADD COLUMN durationS INTEGER")
                    db.execSQL("ALTER TABLE sessions ADD COLUMN arrowsActual INTEGER")
                }
            }
        /** V3 → V4 (Phase 3): body layer — pain, injuries, physio, encrypted documents. */
        val MIGRATION_3_4 =
            object : Migration(3, 4) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `pain_log` (`id` TEXT NOT NULL, `athleteId` TEXT NOT NULL, `ts` INTEGER NOT NULL, `regionId` TEXT NOT NULL, `intensity` INTEGER NOT NULL, `tagsJson` TEXT NOT NULL, `injuryId` TEXT, PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_pain_log_athleteId` ON `pain_log` (`athleteId`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_pain_log_regionId` ON `pain_log` (`regionId`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_pain_log_ts` ON `pain_log` (`ts`)"
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `injury` (`id` TEXT NOT NULL, `athleteId` TEXT NOT NULL, `onset` TEXT NOT NULL, `regionsJson` TEXT NOT NULL, `severity` INTEGER NOT NULL, `mechanism` TEXT NOT NULL, `status` TEXT NOT NULL, `resolvedDate` TEXT, `notes` TEXT, PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_injury_athleteId` ON `injury` (`athleteId`)"
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `physio_plan` (`id` TEXT NOT NULL, `athleteId` TEXT NOT NULL, `title` TEXT NOT NULL, `targetRegionsJson` TEXT NOT NULL, `scheduleJson` TEXT NOT NULL, `startDate` TEXT NOT NULL, `endDate` TEXT, `source` TEXT NOT NULL, `notes` TEXT, PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_physio_plan_athleteId` ON `physio_plan` (`athleteId`)"
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `physio_exercise` (`id` TEXT NOT NULL, `planId` TEXT NOT NULL, `name` TEXT NOT NULL, `sets` INTEGER NOT NULL, `reps` INTEGER, `holdS` INTEGER, PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_physio_exercise_planId` ON `physio_exercise` (`planId`)"
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `physio_session` (`id` TEXT NOT NULL, `planId` TEXT NOT NULL, `ts` INTEGER NOT NULL, `completedJson` TEXT NOT NULL, `note` TEXT, PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_physio_session_planId` ON `physio_session` (`planId`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_physio_session_ts` ON `physio_session` (`ts`)"
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `document` (`id` TEXT NOT NULL, `athleteId` TEXT NOT NULL, `ts` INTEGER NOT NULL, `title` TEXT NOT NULL, `mime` TEXT NOT NULL, `encPath` TEXT NOT NULL, `sha256` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, `injuryId` TEXT, PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_document_athleteId` ON `document` (`athleteId`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_document_injuryId` ON `document` (`injuryId`)"
                    )
                }
            }
        /**
         * V4 → V5 (0.6.0): interruption-safe manual Recurve scoring — `score_session`,
         * `score_arrow` and `score_opponent_end`. Arrows are append-only: undo retracts (`active =
         * 0`) rather than deleting, so a scorecard keeps its full audit trail for later
         * correction/provenance work.
         */
        val MIGRATION_4_5 =
            object : Migration(4, 5) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `score_session` (`id` TEXT NOT NULL, `athleteId` TEXT NOT NULL, `rigId` TEXT, `linkedFormSessionId` TEXT, `roundId` TEXT NOT NULL, `roundName` TEXT NOT NULL, `distanceMeters` INTEGER NOT NULL, `targetFaceCm` INTEGER NOT NULL, `arrowsPerEnd` INTEGER NOT NULL, `endCount` INTEGER NOT NULL, `scoringKind` TEXT NOT NULL, `faceLayout` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `completedAt` INTEGER, `status` TEXT NOT NULL, `roundComplete` INTEGER NOT NULL, `total` INTEGER NOT NULL, `xCount` INTEGER NOT NULL, `athleteSetPoints` INTEGER, `opponentSetPoints` INTEGER, `shootOffWinner` TEXT, `pinned` INTEGER NOT NULL, `sightMark` TEXT, `venue` TEXT, `conditions` TEXT, `trainingIntent` TEXT, `privacyClass` TEXT NOT NULL, PRIMARY KEY(`id`))"
                    )
                    listOf(
                            "athleteId",
                            "rigId",
                            "startedAt",
                            "status",
                            "roundId",
                            "linkedFormSessionId",
                        )
                        .forEach { c ->
                            db.execSQL(
                                "CREATE INDEX IF NOT EXISTS `index_score_session_$c` ON `score_session` (`$c`)"
                            )
                        }
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `score_arrow` (`id` TEXT NOT NULL, `scoreSessionId` TEXT NOT NULL, `endIndex` INTEGER NOT NULL, `arrowIndex` INTEGER NOT NULL, `points` INTEGER NOT NULL, `isX` INTEGER NOT NULL, `plotX` REAL, `plotY` REAL, `plotFaceIndex` INTEGER, `source` TEXT NOT NULL, `authority` TEXT NOT NULL, `resolution` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `active` INTEGER NOT NULL, `retractedAt` INTEGER, `supersedesArrowId` TEXT, PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_score_arrow_scoreSessionId` ON `score_arrow` (`scoreSessionId`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_score_arrow_scoreSessionId_endIndex_arrowIndex_active` ON `score_arrow` (`scoreSessionId`,`endIndex`,`arrowIndex`,`active`)"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_score_arrow_supersedesArrowId` ON `score_arrow` (`supersedesArrowId`)"
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `score_opponent_end` (`scoreSessionId` TEXT NOT NULL, `endIndex` INTEGER NOT NULL, `total` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`scoreSessionId`,`endIndex`))"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_score_opponent_end_scoreSessionId` ON `score_opponent_end` (`scoreSessionId`)"
                    )
                }
            }
        /**
         * V5 → V6: the athlete-feature layer — `goal`, `intervention`, `training_plan`, the
         * `session_default`/`session_context` pair behind explainable Train autofill, and
         * `score_candidate`/`observer_score_event`, which hold *proposed* scores from End Scan and
         * Live Observer. Candidates are advisory only: nothing here may alter an authoritative
         * score until a human confirms it.
         */
        val MIGRATION_5_6 =
            object : Migration(5, 6) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `goal` (`id` TEXT NOT NULL,`athleteId` TEXT NOT NULL,`metric` TEXT NOT NULL,`title` TEXT NOT NULL,`targetValue` REAL NOT NULL,`unit` TEXT NOT NULL,`direction` TEXT NOT NULL,`aggregation` TEXT NOT NULL,`startAtMs` INTEGER NOT NULL,`targetAtMs` INTEGER,`baselineValue` REAL,`scopeKey` TEXT,`state` TEXT NOT NULL,`createdAtMs` INTEGER NOT NULL,`updatedAtMs` INTEGER NOT NULL,PRIMARY KEY(`id`))"
                    )
                    listOf("athleteId", "state", "targetAtMs").forEach { c ->
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_goal_$c` ON `goal` (`$c`)")
                    }
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `intervention` (`id` TEXT NOT NULL,`athleteId` TEXT NOT NULL,`atMs` INTEGER NOT NULL,`kind` TEXT NOT NULL,`title` TEXT NOT NULL,`note` TEXT,`rigId` TEXT,PRIMARY KEY(`id`))"
                    )
                    listOf("athleteId", "atMs", "kind").forEach { c ->
                        db.execSQL(
                            "CREATE INDEX IF NOT EXISTS `index_intervention_$c` ON `intervention` (`$c`)"
                        )
                    }
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `session_default` (`id` TEXT NOT NULL,`athleteId` TEXT NOT NULL,`disciplineId` TEXT,`rigId` TEXT,`venue` TEXT,`distanceMeters` INTEGER,`targetFaceCm` INTEGER,`arrowCount` INTEGER,`roundId` TEXT,`trainingIntent` TEXT,`pinnedFieldsCsv` TEXT NOT NULL,`updatedAtMs` INTEGER NOT NULL,PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE UNIQUE INDEX IF NOT EXISTS `index_session_default_athleteId` ON `session_default` (`athleteId`)"
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `session_context` (`sessionId` TEXT NOT NULL,`athleteId` TEXT NOT NULL,`disciplineId` TEXT NOT NULL,`rigId` TEXT,`venue` TEXT,`distanceMeters` INTEGER,`targetFaceCm` INTEGER,`arrowCountPlanned` INTEGER,`roundId` TEXT,`trainingIntent` TEXT,`startedAtMs` INTEGER NOT NULL,PRIMARY KEY(`sessionId`))"
                    )
                    listOf("athleteId", "startedAtMs", "rigId").forEach { c ->
                        db.execSQL(
                            "CREATE INDEX IF NOT EXISTS `index_session_context_$c` ON `session_context` (`$c`)"
                        )
                    }
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `training_plan` (`id` TEXT NOT NULL,`athleteId` TEXT NOT NULL,`title` TEXT NOT NULL,`phase` TEXT NOT NULL,`focus` TEXT NOT NULL,`startDate` TEXT NOT NULL,`endDate` TEXT,`weeklyArrowTarget` INTEGER,`intensity` TEXT NOT NULL,`recoveryNotes` TEXT,`state` TEXT NOT NULL,`createdAtMs` INTEGER NOT NULL,`updatedAtMs` INTEGER NOT NULL,PRIMARY KEY(`id`))"
                    )
                    listOf("athleteId", "state", "startDate").forEach { c ->
                        db.execSQL(
                            "CREATE INDEX IF NOT EXISTS `index_training_plan_$c` ON `training_plan` (`$c`)"
                        )
                    }
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `score_candidate` (`id` TEXT NOT NULL,`scoreSessionId` TEXT NOT NULL,`endIndex` INTEGER NOT NULL,`candidateIndex` INTEGER NOT NULL,`points` INTEGER NOT NULL,`isX` INTEGER NOT NULL,`plotX` REAL,`plotY` REAL,`plotFaceIndex` INTEGER,`confidence` REAL,`source` TEXT NOT NULL,`status` TEXT NOT NULL,`resolution` TEXT NOT NULL,`createdAtMs` INTEGER NOT NULL,`resolvedAtMs` INTEGER,PRIMARY KEY(`id`))"
                    )
                    listOf("scoreSessionId", "endIndex", "status").forEach { c ->
                        db.execSQL(
                            "CREATE INDEX IF NOT EXISTS `index_score_candidate_$c` ON `score_candidate` (`$c`)"
                        )
                    }
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `observer_score_event` (`id` TEXT NOT NULL,`scoreSessionId` TEXT NOT NULL,`atMs` INTEGER NOT NULL,`ring` INTEGER NOT NULL,`isX` INTEGER NOT NULL,`sector` TEXT,`inputMode` TEXT NOT NULL,`status` TEXT NOT NULL,`declaredText` TEXT,`resolution` TEXT NOT NULL,`correctionOfId` TEXT,PRIMARY KEY(`id`))"
                    )
                    listOf("scoreSessionId", "atMs", "status").forEach { c ->
                        db.execSQL(
                            "CREATE INDEX IF NOT EXISTS `index_observer_score_event_$c` ON `observer_score_event` (`$c`)"
                        )
                    }
                }
            }

        /**
         * V6 → V7: retraction instead of destruction.
         *
         * A capture session feeds the streak, the load series, the calendar grid and Progress's
         * volume and stability trends; a scorecard feeds `previousBest`, `bestPerRound`, the score
         * trend and the PB list. Hard-deleting either rewrites months of derived history with
         * nothing left on the device to explain why the numbers moved — which is exactly what
         * "never silently delete athlete history" forbids, even when the athlete asked. One
         * nullable timestamp per table keeps the bytes, makes every query that should ignore a
         * retracted row say so explicitly, and makes the decision reversible.
         *
         * Two ALTERs and no new table, deliberately. A tombstone ledger would carry human-readable
         * labels drawn from rows of different privacy classes, and [PrivacyRegistry] classifies by
         * table, so there would be no honest class to register it under. A column inherits its
         * row's class for free.
         *
         * `ALTER TABLE ADD COLUMN` with no NOT NULL and no default is the one shape SQLite performs
         * without rewriting the table, so this cannot fail part-way through on a large history.
         */
        val MIGRATION_6_7 =
            object : Migration(6, 7) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE `sessions` ADD COLUMN `deletedAt` INTEGER")
                    db.execSQL("ALTER TABLE `score_session` ADD COLUMN `deletedAt` INTEGER")
                }
            }

        /**
         * V7 → V8: the same retraction column on the three remaining tables an athlete can be
         * expected to want one row removed from.
         *
         * `checkin` feeds readiness, the streak, the calendar dots and — through `postCheckinId` →
         * `rpe` — the load model. `pain_log` feeds the eight-week body heat map and the region
         * signals the coach reads. `injury` feeds the atlas overlay, the Body tab badge, readiness,
         * the coach factsheet and the auto-link stamped on every subsequent pain entry, and both
         * `pain_log.injuryId` and `document.injuryId` point at it. Dropping any of those rows would
         * leave dangling references and derived numbers no one can account for.
         */
        val MIGRATION_7_8 =
            object : Migration(7, 8) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    listOf("checkin", "pain_log", "injury").forEach {
                        db.execSQL("ALTER TABLE `$it` ADD COLUMN `deletedAt` INTEGER")
                    }
                }
            }

        /** V8 → V9: add the shared, retractable manual training journal for non-archery sports. */
        val MIGRATION_8_9 =
            object : Migration(8, 9) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `sport_session` (`id` TEXT NOT NULL, `athleteId` TEXT NOT NULL, `sportId` TEXT NOT NULL, `startedAtEpochMs` INTEGER NOT NULL, `durationSeconds` INTEGER NOT NULL, `perceivedEffortRpe` INTEGER, `summary` TEXT NOT NULL, `detailsJson` TEXT NOT NULL, `featuresJson` TEXT NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`))"
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_sport_session_athleteId` ON `sport_session` (`athleteId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_sport_session_sportId` ON `sport_session` (`sportId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_sport_session_startedAtEpochMs` ON `sport_session` (`startedAtEpochMs`)")
                }
            }

        /** V9 → V10: durable shot phase timestamps and session-linked private raw video. */
        val MIGRATION_9_10 =
            object : Migration(9, 10) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE `shots` ADD COLUMN `drawStartS` REAL")
                    db.execSQL("ALTER TABLE `shots` ADD COLUMN `releaseS` REAL")
                    db.execSQL("ALTER TABLE `shots` ADD COLUMN `captureMediaId` TEXT")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `capture_media` (`id` TEXT NOT NULL, `sessionId` TEXT NOT NULL, `path` TEXT NOT NULL, `poseStartedAtMs` INTEGER NOT NULL, `videoStartedAtMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `sizeBytes` INTEGER NOT NULL, `createdAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_capture_media_sessionId` ON `capture_media` (`sessionId`)"
                    )
                }
            }

        /**
         * V10 -> V11: provenance for End Scan's detector.
         *
         * `score_candidate` has existed since v6 but nothing wrote to it until the End Scan detector
         * landed. The blueprint requires a machine proposal to record the version of the model that
         * produced it, and the need is concrete: every constant in `EndScan` is derived from target
         * geometry rather than measured against range photographs, so they will move once there are
         * photographs to check them against, and after that nothing else on the row would
         * distinguish a candidate the old detector proposed from one the new one did.
         *
         * No new table, so [PrivacyRegistry] is unchanged: a column inherits its row's class, and
         * `score_candidate` is already classified SHAREABLE. The nullable, defaultless
         * `ALTER TABLE ADD COLUMN` is the one shape SQLite performs without rewriting the table, the
         * same reason MIGRATION_6_7 uses it. Nothing backfills existing rows: inventing a version for a
         * row that predates the column would be a claim about provenance rather than a record of it.
         *
         * (crocodyl-status shipped this as its own "8 -> 9"; the chain already uses 8 -> 9 and 9 -> 10
         * for `sport_session` and `capture_media`, so it is re-expressed here as 10 -> 11.)
         */
        val MIGRATION_10_11 =
            object : Migration(10, 11) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE `score_candidate` ADD COLUMN `detectorVersion` TEXT")
                }
            }

        /**
         * V11 -> V12: documents become retractable instead of hard-deleted.
         *
         * An injury or physio document is a medical record. A medical file feeds no derived number
         * (no trend, readiness or personal best reads it), but the row is the only record the athlete
         * ever had that the file exists, and the injury-delete dialog already promises that documents
         * are kept. One tap used to delete the row and the vault ciphertext irreversibly; it now sets
         * this column, the row leaves every list and every export, and the ciphertext stays where it
         * is until the athlete erases it from Settings -> Data as a separate, confirmed step.
         *
         * The nullable, defaultless `ALTER TABLE ADD COLUMN` is the one shape SQLite performs without
         * rewriting the table, the same reason MIGRATION_6_7 uses it. Existing rows stay live (NULL):
         * the migration itself retracts nothing. Kept on one line so the export drift guard's
         * migration scraper parses it.
         */
        val MIGRATION_11_12 =
            object : Migration(11, 12) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE `document` ADD COLUMN `deletedAt` INTEGER")
                }
            }

        /** V12 -> V13: planned sessions and competitions, water, exercise, saved answers for forms, and when a physio plan really began. */
        val MIGRATION_12_13 =
            object : Migration(12, 13) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE `physio_plan` ADD COLUMN `beganDate` TEXT")
                    // Deleting a goal used to hide it only, although the question said delete.
                    db.execSQL("DELETE FROM `goal` WHERE `state` = 'ARCHIVED'")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `planned_session` (`id` TEXT NOT NULL, `athleteId` TEXT NOT NULL, `kind` TEXT NOT NULL, `sportId` TEXT NOT NULL, `date` TEXT NOT NULL, `title` TEXT NOT NULL, `place` TEXT, `note` TEXT, `seriesId` TEXT, `createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_planned_session_athleteId` ON `planned_session` (`athleteId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_planned_session_date` ON `planned_session` (`date`)")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `water_log` (`id` TEXT NOT NULL, `athleteId` TEXT NOT NULL, `ts` INTEGER NOT NULL, `ml` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_water_log_athleteId` ON `water_log` (`athleteId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_water_log_ts` ON `water_log` (`ts`)")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `exercise_log` (`id` TEXT NOT NULL, `athleteId` TEXT NOT NULL, `ts` INTEGER NOT NULL, `kind` TEXT NOT NULL, `minutes` INTEGER NOT NULL, `effort` INTEGER NOT NULL, `note` TEXT, PRIMARY KEY(`id`))"
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_exercise_log_athleteId` ON `exercise_log` (`athleteId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_exercise_log_ts` ON `exercise_log` (`ts`)")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `athlete_detail` (`id` TEXT NOT NULL, `athleteId` TEXT NOT NULL, `field` TEXT NOT NULL, `value` TEXT NOT NULL, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_athlete_detail_athleteId` ON `athlete_detail` (`athleteId`)")
                }
            }
    }
}
