package xyz.mdhv.crocodyl.engine.sport

import xyz.mdhv.crocodyl.engine.model.Rep
import xyz.mdhv.crocodyl.engine.stats.linearFit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sqrt

/**
 * THE DIFFERENTIATOR (handoff §1.2, §3.5): tie each signal to actual on-target score.
 *
 * Given reps that have BOTH a feature vector and a logged outcome score, this fits each
 * feature against the score and reports the relationship — enabling statements like
 * "this much pin-drift costs you ~X points". This is sport-agnostic: it works for any
 * module that logs a ground-truth score per rep.
 *
 * Honesty guardrails baked in: a correlation is only reported for features with at least
 * [minSamples] scored reps and non-degenerate variance. Reps are compared within their own
 * session, because a different day, distance or camera position moves both the measurements and
 * the scores without one having anything to do with the other. And every result carries how
 * likely chance alone is to produce a link this strong in any of the features looked at.
 */
object SignalScoreCorrelation {

    fun correlate(reps: List<Rep>, minSamples: Int = MIN_SAMPLES): List<FeatureScoreRelation> {
        val scored = reps.filter { it.score != null }
        if (scored.size < minSamples) return emptyList()

        val featureNames = scored.flatMap { it.features.keys }.toSortedSet()
        val out = ArrayList<FeatureScoreRelation>(featureNames.size)
        for (name in featureNames) {
            val xs = ArrayList<Double>()
            val ys = ArrayList<Double>()
            var sessions = 0
            for (session in scored.filter { name in it.features }.groupBy { it.sessionId }.values) {
                if (session.size < 2) continue
                sessions += 1
                val meanX = session.sumOf { it.features.getValue(name) } / session.size
                val meanY = session.sumOf { it.score!! } / session.size
                session.forEach {
                    xs.add(it.features.getValue(name) - meanX)
                    ys.add(it.score!! - meanY)
                }
            }
            if (xs.size < minSamples) continue
            val fit = linearFit(xs, ys) ?: continue
            out.add(
                FeatureScoreRelation(
                    feature = name,
                    n = xs.size,
                    r = fit.r,
                    rSquared = fit.rSquared,
                    pointsPerUnit = fit.slope,
                    chance = min(1.0, chanceOf(fit.r, xs.size - sessions + 1) * featureNames.size),
                )
            )
        }
        // Strongest relationships first.
        return out.sortedByDescending { it.rSquared }
    }

    const val MIN_SAMPLES = 6

    /** Two-sided chance of a correlation at least this strong between unrelated things (Fisher z). */
    internal fun chanceOf(r: Double, n: Int): Double {
        if (n <= 4) return 1.0
        if (abs(r) >= 1.0) return 0.0
        val z = abs(0.5 * ln((1 + r) / (1 - r))) * sqrt(n - 3.0)
        // Abramowitz and Stegun 26.2.17, good to 7.5e-8.
        val t = 1 / (1 + 0.2316419 * z)
        val tail = t * (0.319381530 + t * (-0.356563782 + t * (1.781477937 + t * (-1.821255978 + t * 1.330274429))))
        return min(1.0, 2 * tail * exp(-z * z / 2) / sqrt(2 * Math.PI))
    }
}

/**
 * One feature's measured relationship to score.
 * @param pointsPerUnit OLS slope: change in score per +1 unit of the feature. Negative
 *        means "more of this feature loses points" (e.g. more drift -> lower score).
 * @param chance how likely unrelated numbers are to show a link this strong in at least one of
 *        the features looked at.
 */
data class FeatureScoreRelation(
    val feature: String,
    val n: Int,
    val r: Double,
    val rSquared: Double,
    val pointsPerUnit: Double,
    val chance: Double = 1.0,
) {
    /** Worth showing: enough shots, a link that matters, and one that chance rarely makes. */
    fun isTrustworthy(minN: Int = 20, minR2: Double = 0.1, maxChance: Double = 0.01): Boolean =
        n >= minN && rSquared >= minR2 && chance <= maxChance
}
