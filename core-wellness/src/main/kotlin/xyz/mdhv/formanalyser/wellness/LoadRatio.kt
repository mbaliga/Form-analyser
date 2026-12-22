package xyz.mdhv.formanalyser.wellness

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The acute:chronic ratio in plain words. It compares this week with the weeks before and nothing
 * more: whether any ratio predicts injury is disputed (Impellizzeri et al. 2020), so the app never
 * calls one safe, ideal or dangerous.
 */
object LoadRatio {
    /** For example "Training 35% above your usual". */
    fun phrase(ratio: Double): String {
        val percent = ((ratio - 1) * 100).roundToInt()
        return when {
            abs(percent) < 10 -> "Training about as much as usual"
            percent > 0 -> "Training $percent% above your usual"
            else -> "Training ${-percent}% below your usual"
        }
    }
}
