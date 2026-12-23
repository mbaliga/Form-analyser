package xyz.mdhv.formanalyser.app.sport

import java.util.Locale
import xyz.mdhv.crocodyl.bouldering.ClimbStats
import xyz.mdhv.crocodyl.bouldering.GradeScale
import xyz.mdhv.crocodyl.fencing.FencingWeapon
import xyz.mdhv.crocodyl.movement.MovementKind
import xyz.mdhv.crocodyl.muaythai.MuayThaiRoundFocus
import xyz.mdhv.crocodyl.muaythai.Technique
import xyz.mdhv.crocodyl.session.BoutRecord
import xyz.mdhv.crocodyl.session.ClimbRecord
import xyz.mdhv.crocodyl.session.SessionDocument
import xyz.mdhv.crocodyl.session.Sport

/** What several sessions show together, as name and value lines. Counts and measurements, no ratings. */
object SportTrends {
    private const val GRADES_A_SCALE = 5
    private const val LAST = 5

    /** [sessions] are oldest first, and so are the [earlier] ones, which only say how long a send took. */
    fun lines(sport: Sport, sessions: List<SessionDocument>, earlier: List<SessionDocument> = emptyList()): List<Pair<String, String>> = when (sport) {
        Sport.FENCING -> bouts(sessions.flatMap { it.bouts }) +
            measured(sessions, MovementKind.FOOTWORK, "lunge_spread_pct", "Lunge width varies by") +
            measured(sessions, MovementKind.FOOTWORK, "lunge_front_knee_deg", "Front knee in the lunge") +
            measured(sessions, MovementKind.FOOTWORK, "recovery_s", "Back in guard after")
        Sport.MUAY_THAI -> rounds(sessions) +
            measured(sessions, MovementKind.SHADOWBOXING, "left_hand_up_pct", "Left hand up") +
            measured(sessions, MovementKind.SHADOWBOXING, "right_hand_up_pct", "Right hand up")
        Sport.CLIMBING -> climbs(sessions.map { it.climbs }, earlier.map { it.climbs })
        Sport.ARCHERY -> emptyList()
    }

    private fun bouts(all: List<BoutRecord>): List<Pair<String, String>> {
        val fenced = all.filter { it.fenced }
        val weapons = FencingWeapon.entries.filter { w -> fenced.any { it.weapon == w.id } }
        return weapons.flatMap { weapon ->
            val mine = fenced.filter { it.weapon == weapon.id }
            fun named(what: String) = if (weapons.size == 1) what else "${weapon.displayName} / ${what.lowercase()}"
            val won = mine.count { it.winner == "me" }
            val lost = mine.count { it.winner == "them" }
            listOf(
                weapon.displayName to "$won won, $lost lost / touches ${mine.sumOf { it.myScore }} to ${mine.sumOf { it.theirScore }}",
            ) + listOf(
                named("You score with") to SportSummary.actionsScored(mine, "me"),
                named("You land on") to SportSummary.zonesHit(mine, "me"),
                named("Scored against you") to SportSummary.actionsScored(mine, "them"),
                named("You are hit on") to SportSummary.zonesHit(mine, "them"),
            ).filter { it.second.isNotEmpty() }.map { (name, counts) -> name to top(counts) }
        }
    }

    private fun rounds(sessions: List<SessionDocument>): List<Pair<String, String>> {
        val rounds = sessions.flatMap { it.rounds }
        if (rounds.isEmpty()) return emptyList()
        val planned = sessions.sumOf { it.plannedRounds }
        val cutShort = rounds.count { r -> r.plannedS?.let { r.workS < it } ?: false }
        val focus = counted(rounds.mapNotNull { r -> MuayThaiRoundFocus.entries.firstOrNull { it.id == r.focus }?.label })
        val techniques = rounds.flatMap { it.techniques }.mapNotNull(Technique::fromId)
        return buildList {
            add(SportSummary.plural(rounds.size, "round") to SportSummary.minutes(rounds.sumOf { it.workS }))
            if (planned > 0) {
                // Sessions from before plans were kept have rounds but no plan, so they stay out.
                val done = sessions.filter { it.plannedRounds > 0 }.sumOf { it.rounds.size }
                add("Against the plan" to "$done of $planned rounds" + if (cutShort > 0) ", $cutShort cut short" else "")
            }
            add("Working on" to top(focus))
            if (techniques.isNotEmpty()) {
                add("Rounds with" to top(counted(techniques.map { it.label }), 5))
                val missing = Technique.entries - techniques.toSet()
                if (missing.isNotEmpty()) add("Not worked on" to missing.joinToString(", ") { it.label })
            }
        }
    }

    private fun climbs(visits: List<List<ClimbRecord>>, earlier: List<List<ClimbRecord>>): List<Pair<String, String>> {
        val toSend = ClimbStats.attemptsToSend(earlier + visits, since = earlier.size)
        return ClimbStats.byGrade(visits.flatten())
            // By scale, or a month of boulders would push every route off the list.
            .groupBy { it.scale }.values.flatMap { it.take(GRADES_A_SCALE) }
            .map { line ->
                val name = if (line.scale == GradeScale.OWN) line.grade else "${line.grade} ${line.scale.label}"
                val tries = toSend[line.scale to line.grade]
                    ?.let { "${number(it)} ${if (number(it) == "1") "attempt" else "attempts"} to send" }
                    ?: SportSummary.plural(line.attempts, "attempt")
                name to "${line.sent} of ${line.climbs} sent / $tries"
            }
    }

    /** Named climbs over all time, the most recent first. */
    fun projects(sessions: List<SessionDocument>): List<Pair<String, String>> =
        ClimbStats.projects(sessions.map { it.climbs }).map { p ->
            val visits = if (p.visits == 1) "1 visit" else "${p.visits} visits"
            "${p.name} ${p.grade}" to
                (p.attemptsToSend?.let { "Sent after ${SportSummary.plural(it, "attempt")} / $visits" }
                    ?: "${SportSummary.plural(p.attempts, "attempt")} / $visits")
        }

    /** The last few films of one kind, oldest first, so a change over time can be read off. */
    private fun measured(sessions: List<SessionDocument>, kind: MovementKind, key: String, name: String): List<Pair<String, String>> {
        val values = sessions.flatMap { it.reviews }.filter { it.kind == kind.id }.mapNotNull { it.metrics[key] }.takeLast(LAST)
        return if (values.size < 2) emptyList() else listOf(name to values.joinToString("  >  ") { MovementText.value(key, it) })
    }

    private fun counted(names: List<String>) = names.groupingBy { it }.eachCount().toList().sortedByDescending { it.second }

    private fun top(counts: List<Pair<String, Int>>, n: Int = 3) = counts.take(n).joinToString(", ") { "${it.first} ${it.second}" }

    private fun number(v: Double): String =
        if (v % 1.0 < .05 || v % 1.0 > .95) Math.round(v).toString() else String.format(Locale.getDefault(), "%.1f", v)
}
