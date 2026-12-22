package xyz.mdhv.formanalyser.coach

import kotlin.math.roundToInt
import xyz.mdhv.formanalyser.wellness.LoadRatio
import xyz.mdhv.formanalyser.wellness.WellnessConstants as K

/** How loud an insight is. WARNING outranks ADVICE outranks INFO. */
enum class InsightSeverity { INFO, ADVICE, WARNING }

/**
 * A structured coaching insight. [code] is a stable machine key (for i18n / dedupe / testing);
 * [title]/[detail] are the human copy.
 */
data class CoachInsight(
    val code: String,
    val severity: InsightSeverity,
    val title: String,
    val detail: String,
)

/**
 * The deterministic, no-network default coach. It reads [CoachFacts] and emits structured
 * [CoachInsight]s from fixed rules. This is both the offline experience (works with no key, no
 * connectivity) and the test oracle the LLM-backed coach is checked against.
 *
 * Pure function of its input — no clocks, no randomness. Insights come out ordered by severity
 * (WARNING → ADVICE → INFO), ties broken by evaluation order, so output is fully deterministic.
 */
object RuleCoach {

    fun insights(facts: CoachFacts): List<CoachInsight> {
        val out = ArrayList<CoachInsight>()

        // 1. More training than usual. Said as a fact, because no ratio is shown to be a safe limit.
        facts.acwr?.let { a ->
            if (a > K.ACWR_SWEET_HI) {
                out += CoachInsight(
                    if (a > K.ACWR_CAUTION_HI) "acwr_spike" else "acwr_climbing",
                    InsightSeverity.ADVICE,
                    "More training than usual",
                    "${LoadRatio.phrase(a)}, going by the last few weeks. Worth knowing when you plan the next few days.",
                )
            }
        }

        // 2. Injuries the athlete logged. The app cannot judge one, so it sends them to someone who can.
        facts.activeInjuries.filter { it.severity >= 3 }.forEach { inj ->
            val where = inj.regions.joinToString(", ")
            out += CoachInsight(
                "injury_protect_severe",
                InsightSeverity.WARNING,
                "Severe injury: $where",
                "You logged this as severe. Crocodyl cannot judge an injury, so ask a clinician before you train on it.",
            )
        }
        facts.activeInjuries.filter { it.severity == 2 }.forEach { inj ->
            val where = inj.regions.joinToString(", ")
            out += CoachInsight(
                "injury_protect",
                InsightSeverity.ADVICE,
                "Injury: $where",
                "You logged this as moderate. If it does not settle, or training makes it worse, ask a clinician.",
            )
        }

        // 3. Stale check-in → prompt one.
        facts.checkinAgeHours?.let { h ->
            if (h > K.STALENESS_H) {
                out += CoachInsight(
                    "checkin_stale",
                    InsightSeverity.ADVICE,
                    "Log a check-in",
                    "Your last check-in was ${daysAgo(h)}. Readiness only knows what you log.",
                )
            }
        }

        // 4. Provisional streak → lock it in with a check-in.
        facts.streak?.let { s ->
            if (s.provisionalToday) {
                out += CoachInsight(
                    "streak_provisional",
                    InsightSeverity.INFO,
                    "Today keeps your streak alive",
                    "Your ${s.length}-day streak counts today provisionally. Log a session or check-in to lock it in.",
                )
            }
        }

        // Stable sort: severity descending, ties keep insertion (evaluation) order.
        return out.sortedByDescending { it.severity.ordinal }
    }

    private fun daysAgo(hours: Double): String {
        val days = (hours / 24).roundToInt().coerceAtLeast(1)
        return if (days == 1) "about a day ago" else "about $days days ago"
    }
}
