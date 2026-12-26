package xyz.mdhv.formanalyser.app.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.data.ExerciseLogEntity
import xyz.mdhv.formanalyser.app.data.Repository
import xyz.mdhv.formanalyser.app.data.SportSessionEntity
import xyz.mdhv.formanalyser.wellness.Acwr
import xyz.mdhv.formanalyser.wellness.AcwrSeries
import xyz.mdhv.formanalyser.wellness.CheckinAnswers
import xyz.mdhv.formanalyser.wellness.CheckinEvidence
import xyz.mdhv.formanalyser.wellness.DailyLoad
import xyz.mdhv.formanalyser.wellness.DayFacts
import xyz.mdhv.formanalyser.wellness.InjurySummary
import xyz.mdhv.formanalyser.wellness.LoadModel
import xyz.mdhv.formanalyser.wellness.Readiness
import xyz.mdhv.formanalyser.wellness.ReadinessInput
import xyz.mdhv.formanalyser.wellness.ReadinessResult
import xyz.mdhv.formanalyser.wellness.SessionLoad
import xyz.mdhv.formanalyser.wellness.SportDay
import xyz.mdhv.formanalyser.wellness.StreakEngine
import xyz.mdhv.formanalyser.wellness.StreakState
import xyz.mdhv.formanalyser.wellness.WellnessConstants
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** JSON helpers for the string-list columns (tags, regions, schedules). */
object JsonLists {
    private val json = Json { ignoreUnknownKeys = true }
    private val ser = ListSerializer(String.serializer())
    fun encode(list: List<String>): String = json.encodeToString(ser, list)
    fun decode(s: String?): List<String> =
        if (s.isNullOrBlank()) emptyList() else runCatching { json.decodeFromString(ser, s) }.getOrElse { emptyList() }
}

/**
 * Assembles core-wellness inputs (load, ACWR, streak, readiness) from the database. All the math
 * lives in core-wellness; this is IO + mapping. Suspend functions — call from Dispatchers.IO.
 */
class WellnessAssembler(private val repo: Repository) {

    private fun epochToDate(ms: Long): LocalDate =
        Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

    suspend fun dailyLoads(athleteId: String): List<DailyLoad> = LoadModel.dailyLoads(sessionLoads(athleteId))

    private suspend fun sessionLoads(athleteId: String): List<SessionLoad> {
        val sessions = repo.trainedSessions(athleteId)
        val practices = repo.allSportSessions(athleteId)
        val rounds = repo.scoredRounds(athleteId)
        val filmedIds = sessions.mapTo(HashSet()) { it.id }
        val (linked, ownRounds) = rounds.partition { it.linkedSessionId in filmedIds }
        val linkedArrows = linked.groupBy({ it.linkedSessionId }, { it.arrows }).mapValues { it.value.sum() }
        val drawLengthMm = repo.currentAthlete()?.drawLengthMm
        val rigs = repo.rigsOnce(athleteId).associateBy { it.id }
        return sessions.map { s ->
            // The same count as Progress; see TrainingVolume.
            val arrows = maxOf(s.arrowsActual ?: repo.shotCount(s.id), linkedArrows[s.id] ?: 0).takeIf { it > 0 }
            val post = s.postCheckinId?.let { repo.wellness.checkinById(it) }?.takeIf { it.deletedAt == null }
            SessionLoad(
                date = epochToDate(s.startedAtEpochMs),
                arrows = arrows,
                // A bow whose weight was filled in later had it then too.
                sessionPoundageLbs = s.drawWeightLbs.takeIf { it > 0.0 }
                    ?: rigs[s.rigId]?.let { Tuning.effectivePoundage(it, drawLengthMm, s.startedAtEpochMs)?.lbs },
                durationMin = s.durationS?.let { it / 60.0 },
                // Effort for this time is already in the practice it was filmed during.
                rpe = post?.rpe.takeUnless { coveredByPractice(s.startedAtEpochMs, practices) },
                effortCountedElsewhere = coveredByPractice(s.startedAtEpochMs, practices),
            )
        } + ownRounds.map { r ->
            SessionLoad(
                date = epochToDate(r.atMs),
                arrows = r.arrows,
                sessionPoundageLbs = rigs[r.rigId]?.let { Tuning.effectivePoundage(it, drawLengthMm, r.atMs)?.lbs },
            )
        } + practices.map(::practiceLoad) + repo.log.exercise(athleteId).map(::exerciseLoad)
    }

    private fun practiceLoad(p: SportSessionEntity) = SessionLoad(
        date = epochToDate(p.startedAtEpochMs),
        arrows = null,
        sessionPoundageLbs = null,
        durationMin = p.durationSeconds / 60.0,
        rpe = p.perceivedEffortRpe?.toDouble(),
        usesBow = false,
        archery = p.sportId == Sport.ARCHERY.id,
    )

    private fun exerciseLoad(e: ExerciseLogEntity) = SessionLoad(
        date = epochToDate(e.ts),
        arrows = null,
        sessionPoundageLbs = null,
        durationMin = e.minutes.toDouble(),
        rpe = e.effort.toDouble(),
        usesBow = false,
    )

    suspend fun acwr(athleteId: String, today: LocalDate = LocalDate.now()): AcwrSeries =
        Acwr.compute(LoadModel.dailyLoads(LoadModel.arrowSessions(sessionLoads(athleteId))), today)

    /** The sRPE secondary lane (Acwr.computeSrpe) over the same daily loads -- see the Load view's
     * sRPE lane. Kept as its own call (rather than folding into [acwr]) so a screen that only
     * wants the shot-load ratio never pays for or depends on the sRPE one. */
    suspend fun srpeAcwr(athleteId: String, today: LocalDate = LocalDate.now()): AcwrSeries =
        Acwr.computeSrpe(LoadModel.dailyLoads(LoadModel.effortSessions(sessionLoads(athleteId))), today)

    /**
     * This week against the weeks before, or null until there is enough history. The higher of two
     * measures: arrows shot, and effort times minutes, which counts every sport. A rise in either is
     * worth knowing, and neither hides the other.
     */
    suspend fun loadRatio(athleteId: String, today: LocalDate = LocalDate.now()): Double? {
        val sessions = sessionLoads(athleteId)
        val arrows = LoadModel.dailyLoads(LoadModel.arrowSessions(sessions))
        val effort = LoadModel.dailyLoads(LoadModel.effortSessions(sessions))
        fun AcwrSeries.settled() = if (warmupComplete) latest?.acwr else null
        return listOfNotNull(Acwr.compute(arrows, today).settled(), Acwr.computeSrpe(effort, today).settled()).maxOrNull()
    }

    /** Every day with training of any kind on it: filmed, timed, scored, or exercise beside the sport. */
    suspend fun trainingDays(athleteId: String): Set<LocalDate> =
        sportDays(athleteId).mapTo(HashSet()) { it.date }.apply {
            repo.log.exercise(athleteId).forEach { add(epochToDate(it.ts)) }
        }

    /** The days a sport was trained, with the sport. */
    suspend fun sportDays(athleteId: String): Set<SportDay> =
        ((repo.trainedSessions(athleteId).map { it.startedAtEpochMs } + repo.scoredRounds(athleteId).map { it.atMs })
            .map { SportDay(epochToDate(it), Sport.ARCHERY.id) } +
                repo.allSportSessions(athleteId).map { SportDay(epochToDate(it.startedAtEpochMs), it.sportId) })
            .toSet()

    /** One point for each archery session, filmed or scored, counted the way Progress counts them. */
    suspend fun arrowVolume(athleteId: String): List<TrainingVolume.Point> = TrainingVolume.points(
        repo.trainedSessions(athleteId).map {
            TrainingVolume.Capture(it.id, it.startedAtEpochMs, it.arrowsActual ?: repo.shotCount(it.id))
        },
        repo.scoredRounds(athleteId).map { TrainingVolume.Card(it.atMs, it.linkedSessionId, it.arrows) },
    )

    suspend fun streak(athleteId: String, plannedRestCsv: String, today: LocalDate = LocalDate.now()): StreakState {
        val sessionDays = trainingDays(athleteId)
        val restDays = repo.wellness.allRestDays().associateBy { LocalDate.parse(it.date) }
        val checkinDays = repo.wellness.checkinsSince(athleteId, 0L).map { epochToDate(it.ts) }.toSet()
        val hiatuses = repo.wellness.allHiatuses().map {
            LocalDate.parse(it.startDate) to (it.endDate?.let(LocalDate::parse) ?: today)
        }
        val planned = plannedRestCsv.split(',').mapNotNull { code ->
            when (code.trim().uppercase()) {
                "MO" -> java.time.DayOfWeek.MONDAY; "TU" -> java.time.DayOfWeek.TUESDAY
                "WE" -> java.time.DayOfWeek.WEDNESDAY; "TH" -> java.time.DayOfWeek.THURSDAY
                "FR" -> java.time.DayOfWeek.FRIDAY; "SA" -> java.time.DayOfWeek.SATURDAY
                "SU" -> java.time.DayOfWeek.SUNDAY; else -> null
            }
        }.toSet()

        val firstDay = listOfNotNull(
            sessionDays.minOrNull(),
            restDays.keys.minOrNull(),
            checkinDays.minOrNull(),
        ).minOrNull() ?: return StreakState(0, 0, null, provisionalToday = false)
        val start = maxOf(firstDay, today.minusDays(365))

        fun factsFor(d: LocalDate) = DayFacts(
            date = d,
            session = d in sessionDays,
            restLogged = restDays.containsKey(d),
            plannedRest = d.dayOfWeek in planned,
            anyCheckin = d in checkinDays,
            hiatus = hiatuses.any { (s, e) -> !d.isBefore(s) && !d.isAfter(e) },
        )

        val completed = generateSequence(start) { it.plusDays(1) }
            .takeWhile { it.isBefore(today) }
            .map(::factsFor)
            .toList()
        return StreakEngine.evaluate(completed, today = factsFor(today))
    }

    /** What the recent check-ins say together, with skipped and after-session ones hiding nothing. */
    suspend fun checkinEvidence(athleteId: String, nowMs: Long = System.currentTimeMillis()): CheckinEvidence {
        val from = nowMs - WellnessConstants.STALENESS_H * 3_600_000L
        val answers = repo.wellness.checkinsSince(athleteId, from).filterNot { it.skipped }.map {
            CheckinAnswers(it.ts, it.energy, it.sleep, repo.wellness.sorenessFor(it.id).toSet())
        }
        return CheckinEvidence.from(answers, nowMs, dayStart(nowMs))
    }

    private fun dayStart(ms: Long): Long =
        epochToDate(ms).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /**
     * [withPrivate] false leaves out what comes from entries that never leave this phone, for a
     * caller that may send the result on. [ratio] lets a caller that also shows the ratio (the home-screen readiness widget) pass what
     * [loadRatio] gave it, instead of reading every session's load twice.
     */
    suspend fun readiness(
        athleteId: String,
        today: LocalDate = LocalDate.now(),
        nowMs: Long = System.currentTimeMillis(),
        withPrivate: Boolean = true,
        ratio: suspend () -> Double? = { loadRatio(athleteId, today) },
    ): ReadinessResult {
        // A pause that came from a life event is as private as the event.
        val hiatus = repo.wellness.openHiatus()?.let { withPrivate || it.lifeEventId == null } ?: false
        val acwrVal = ratio()
        val checkin = checkinEvidence(athleteId, nowMs)
        val lifeImpact = if (withPrivate) repo.wellness.activeLifeEvents(today.toString()).maxOfOrNull { it.impact } else null
        val injuries = repo.body.activeInjuries(athleteId).map {
            InjurySummary(regions = JsonLists.decode(it.regionsJson), severity = it.severity)
        }
        val recovering = repo.body.recoveringInjuries(athleteId).map {
            InjurySummary(regions = JsonLists.decode(it.regionsJson), severity = it.severity)
        }
        // The newest rating of each region counts, so logging that it eased clears it.
        val pain = repo.body.painSince(athleteId, nowMs - WellnessConstants.STALENESS_H * 3_600_000L)
            .sortedBy { it.ts }.associate { it.regionId to it.intensity }.filterValues { it > 0 }
        return Readiness.assess(
            ReadinessInput(
                hiatusActive = hiatus,
                acwr = acwrVal,
                energy = checkin.energy,
                sleep = checkin.sleep,
                sorenessRegionCount = checkin.soreRegions.size,
                activeLifeEventMaxImpact = lifeImpact,
                latestCheckinAgeHours = repo.wellness.latestAnsweredAt(athleteId)?.let { (nowMs - it) / 3_600_000.0 },
                activeInjuries = injuries,
                recoveringInjuries = recovering,
                recentPain = pain,
            ),
        )
    }

    companion object {
        /** True when a rated archery practice was running at [startedAtMs]. */
        internal fun coveredByPractice(startedAtMs: Long, practices: List<SportSessionEntity>): Boolean =
            practices.any {
                it.sportId == Sport.ARCHERY.id && it.perceivedEffortRpe != null &&
                    startedAtMs in it.startedAtEpochMs..(it.startedAtEpochMs + it.durationSeconds * 1000L)
            }
    }
}
