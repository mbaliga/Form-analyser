package xyz.mdhv.formanalyser.app.sport

import java.util.Locale
import xyz.mdhv.crocodyl.movement.MovementKind
import xyz.mdhv.crocodyl.session.MovementReview
import xyz.mdhv.crocodyl.session.Sport

/** Words for the movement reviews. They say what was seen and never whether it was good. */
object MovementText {
    fun kindFor(sport: Sport): MovementKind? = when (sport) {
        Sport.FENCING -> MovementKind.FOOTWORK
        Sport.MUAY_THAI -> MovementKind.SHADOWBOXING
        Sport.CLIMBING -> MovementKind.CLIMB
        Sport.ARCHERY -> null
    }

    fun title(kind: MovementKind): String = when (kind) {
        MovementKind.FOOTWORK -> "Footwork"
        MovementKind.SHADOWBOXING -> "Shadowboxing"
        MovementKind.CLIMB -> "Climb"
    }

    fun setUp(kind: MovementKind): String = when (kind) {
        MovementKind.FOOTWORK -> "Stand the phone at hip height, side-on to your line, far enough back to see your feet in a full lunge."
        MovementKind.SHADOWBOXING -> "Stand the phone at chest height with your whole body in view, and stay facing it as much as you can."
        MovementKind.CLIMB -> "Stand the phone behind you, far enough back to see the whole climb. It must not move while filming."
    }

    fun limits(kind: MovementKind): String = when (kind) {
        MovementKind.FOOTWORK ->
            "It counts lunges and measures your stance and front knee from the side. It cannot see the blade, a touch or right of way."
        MovementKind.SHADOWBOXING ->
            "It sees how long your hands stay at shoulder height or above, not whether they cover your chin, and how high your legs go. Punches are too fast for a phone camera to count, " +
                "and it cannot measure power."
        MovementKind.CLIMB ->
            "It follows your hips: how long they rest and how direct their path is, from leaving the ground to your highest point. A traverse is measured from start to stop. It cannot see how good a hold is or how hard you grip."
    }

    /** Name and value for each metric, in reading order, with the last review of the same kind beside it. */
    fun lines(review: MovementReview, before: MovementReview? = null): List<Pair<String, String>> =
        ORDER.mapNotNull { (key, name) ->
            val now = review.metrics[key] ?: return@mapNotNull null
            val then = before?.metrics?.get(key)
            name to value(key, now) + (then?.let { "  /  last time ${value(key, it)}" } ?: "")
        }

    private val ORDER = listOf(
        "lunges" to "Lunges",
        "lunge_width" to "Lunge width",
        "lunge_spread_pct" to "Lunge width varies by",
        "recovery_s" to "Back in guard after",
        "guard_width" to "Guard width",
        "guard_front_knee_deg" to "Front knee in guard",
        "lunge_front_knee_deg" to "Front knee in the lunge",
        "left_hand_up_pct" to "Left hand at shoulder height or above",
        "right_hand_up_pct" to "Right hand at shoulder height or above",
        "left_hand_rest" to "Left hand rests at",
        "right_hand_rest" to "Right hand rests at",
        "left_leg_lifts" to "Left leg above the hips",
        "right_leg_lifts" to "Right leg above the hips",
        "highest_lift" to "Highest lift",
        "still_pct" to "Hips still",
        "longest_still_s" to "Longest stop",
        "path_ratio" to "Hip path",
    )

    internal fun value(key: String, v: Double): String = when {
        key == "highest_lift" -> when {
            v < .35 -> "Hip height"
            v < .8 -> "Rib height"
            else -> "Shoulder height"
        }
        key.endsWith("_hand_rest") -> when {
            v > .2 -> "Chin height or above"
            v > -.1 -> "Shoulder height"
            v > -.6 -> "Chest height"
            else -> "Waist height"
        }
        key == "lunge_spread_pct" -> "${Math.round(v)}%"
        key == "path_ratio" -> "${decimal(v)} × the straight line"
        key.endsWith("_pct") -> "${Math.round(v)}% of the time"
        key.endsWith("_deg") -> "${Math.round(v)}°"
        key.endsWith("_s") -> "${decimal(v)} s"
        key.endsWith("_width") -> "${decimal(v)} leg lengths"
        else -> Math.round(v).toString()
    }

    private fun decimal(v: Double) = String.format(Locale.getDefault(), "%.1f", v)
}
