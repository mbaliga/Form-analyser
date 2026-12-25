package xyz.mdhv.formanalyser.wellness

import xyz.mdhv.formanalyser.wellness.WellnessConstants as K

/** What one check-in answered. A skipped or after-session check-in answers none of it. */
data class CheckinAnswers(
    val atMs: Long,
    val energy: Int? = null,
    val sleep: Int? = null,
    val soreRegions: Set<String> = emptySet(),
) {
    val anyAnswer: Boolean get() = energy != null || sleep != null || soreRegions.isNotEmpty()
}

/**
 * What the recent check-ins say, taken together. The newest answer to each question counts, and a
 * check-in that didn't ask or wasn't answered never replaces one that was.
 */
data class CheckinEvidence(
    val energy: Int? = null,
    val sleep: Int? = null,
    val soreRegions: Set<String> = emptySet(),
    /** The newest check-in used, and the oldest: once that one is too old, the picture changes. */
    val newestAtMs: Long? = null,
    val oldestAtMs: Long? = null,
) {
    companion object {
        /** Energy and sleep describe one day, so only answers since [dayStartMs] speak for it. */
        fun from(checkins: List<CheckinAnswers>, nowMs: Long, dayStartMs: Long = Long.MIN_VALUE): CheckinEvidence {
            val recent = checkins
                .filter { it.anyAnswer && nowMs - it.atMs <= K.STALENESS_H * 3_600_000L }
                .sortedByDescending { it.atMs }
            val energy = recent.firstOrNull { it.energy != null && it.atMs >= dayStartMs }
            val sleep = recent.firstOrNull { it.sleep != null && it.atMs >= dayStartMs }
            // Leaving soreness blank only means "nothing hurts" when the rest was filled in.
            val lastFull = recent.indexOfFirst { it.energy != null && it.sleep != null }
            val sore = (if (lastFull < 0) recent else recent.take(lastFull + 1)).filter { it.soreRegions.isNotEmpty() }
            val used = (listOfNotNull(energy, sleep) + sore).map { it.atMs }
            return CheckinEvidence(
                energy = energy?.energy,
                sleep = sleep?.sleep,
                soreRegions = sore.flatMapTo(sortedSetOf()) { it.soreRegions },
                newestAtMs = used.maxOrNull(),
                oldestAtMs = used.minOrNull(),
            )
        }
    }
}
