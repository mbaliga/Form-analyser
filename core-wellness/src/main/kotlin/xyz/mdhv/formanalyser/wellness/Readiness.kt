package xyz.mdhv.formanalyser.wellness

import xyz.mdhv.formanalyser.wellness.WellnessConstants as K

/** [NO_DATA] is the absence of an answer, never a good sign. */
enum class ReadinessLevel { QUIET, REST_ADVISED, CAUTION, READY, NO_DATA }

/** An ACTIVE injury as the readiness cascade sees it (v3, Phase 3). */
data class InjurySummary(val regions: List<String>, val severity: Int)

/**
 * Inputs to the readiness cascade. An absent input fires no warning, but without a recent answer
 * for both energy and sleep the cascade won't say "ready" either.
 */
data class ReadinessInput(
    val hiatusActive: Boolean = false,
    val acwr: Double? = null,
    val energy: Int? = null,
    val sleep: Int? = null,
    val sorenessRegionCount: Int = 0,
    val activeLifeEventMaxImpact: Int? = null,
    /** Since the newest check-in that answered anything, however old. */
    val latestCheckinAgeHours: Double? = null,
    /** v3 additive — ACTIVE injuries only. Reasons, never lockouts. */
    val activeInjuries: List<InjurySummary> = emptyList(),
)

data class ReadinessResult(val level: ReadinessLevel, val reasons: List<String>)

/**
 * Readiness v2 (Phase 2 §A5) — a deterministic precedence cascade. The first section with a firing
 * clause sets the level; every firing clause contributes a reason. Life-event impact emits a
 * *context* reason ("high-stress window"), never event content. v3 (Phase 3) adds injuries as an
 * additive input. Missing data never crashes the cascade, and never reads as a good answer.
 */
object Readiness {
    private data class Fired(val level: ReadinessLevel, val reason: String)

    fun assess(input: ReadinessInput): ReadinessResult {
        val fired = mutableListOf<Fired>()

        if (input.hiatusActive) fired += Fired(ReadinessLevel.QUIET, "On pause")

        input.energy?.let { if (it <= K.ENERGY_REST) fired += Fired(ReadinessLevel.REST_ADVISED, "Very low energy") }
        input.activeInjuries.filter { it.severity >= 3 }.forEach {
            fired += Fired(ReadinessLevel.REST_ADVISED, "Active injury (severity 3): ${it.regions.joinToString()}")
        }
        input.activeInjuries.filter { it.severity == 2 }.forEach {
            fired += Fired(ReadinessLevel.CAUTION, "Active injury: ${it.regions.joinToString()}")
        }

        input.acwr?.let {
            // Worth knowing, but not on its own a reason to rest; see LoadRatio.
            if (it >= K.ACWR_SWEET_HI) fired += Fired(ReadinessLevel.CAUTION, LoadRatio.phrase(it))
        }
        input.sleep?.let { if (it <= K.SLEEP_CAUTION) fired += Fired(ReadinessLevel.CAUTION, "Poor sleep") }
        input.energy?.let { if (it == K.ENERGY_CAUTION) fired += Fired(ReadinessLevel.CAUTION, "Low energy") }
        if (input.sorenessRegionCount >= K.SORENESS_CAUTION) fired += Fired(ReadinessLevel.CAUTION, "Soreness in ${input.sorenessRegionCount} regions")
        input.activeLifeEventMaxImpact?.let { if (it >= K.LIFE_IMPACT_CAUTION) fired += Fired(ReadinessLevel.CAUTION, "high-stress window") }

        val missing = when {
            input.energy != null && input.sleep != null -> null
            input.latestCheckinAgeHours != null && input.latestCheckinAgeHours > K.STALENESS_H -> "No recent check-in"
            input.energy != null -> "Sleep not answered"
            input.sleep != null -> "Energy not answered"
            else -> "Energy and sleep not answered"
        }
        if (fired.isEmpty()) {
            return if (missing != null) ReadinessResult(ReadinessLevel.NO_DATA, listOf(missing))
            else ReadinessResult(ReadinessLevel.READY, listOf("Energy, sleep and soreness look fine"))
        }

        val level = fired.minBy { it.level.ordinal }.level
        return ReadinessResult(level, fired.map { it.reason } + listOfNotNull(missing.takeIf { level != ReadinessLevel.QUIET }))
    }
}
