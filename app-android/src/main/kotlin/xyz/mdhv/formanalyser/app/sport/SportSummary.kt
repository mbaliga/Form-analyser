package xyz.mdhv.formanalyser.app.sport

import xyz.mdhv.crocodyl.bouldering.Ascent
import xyz.mdhv.crocodyl.bouldering.BoulderStyle
import xyz.mdhv.crocodyl.bouldering.ClimbDiscipline
import xyz.mdhv.crocodyl.bouldering.ClimbStats
import xyz.mdhv.crocodyl.fencing.BoutFormat
import xyz.mdhv.crocodyl.fencing.FencingWeapon
import xyz.mdhv.crocodyl.fencing.TouchAction
import xyz.mdhv.crocodyl.fencing.TouchZone
import xyz.mdhv.crocodyl.muaythai.MuayThaiRoundFocus
import xyz.mdhv.crocodyl.session.BoutRecord
import xyz.mdhv.crocodyl.session.ClimbRecord
import xyz.mdhv.crocodyl.session.SessionDocument
import xyz.mdhv.crocodyl.session.Sport

/** Plain counts of what was recorded. Nothing here rates the athlete. */
object SportSummary {
    /** One line for lists, for example "3 bouts, 2 won / Épée". */
    fun line(sport: Sport, document: SessionDocument, durationS: Int): String {
        val main = when (sport) {
            Sport.FENCING -> bouts(document)
            Sport.MUAY_THAI -> rounds(document)
            Sport.CLIMBING -> climbs(document)
            Sport.ARCHERY -> null
        }
        return main ?: "${sport.label} / ${minutes(durationS)}"
    }

    private fun bouts(d: SessionDocument): String? {
        if (d.bouts.isEmpty()) return null
        val fenced = d.bouts.filter { it.fenced }
        val weapons = d.bouts.map { it.weapon }.distinct().mapNotNull { FencingWeapon.fromId(it)?.displayName }
        val count =
            if (fenced.isEmpty()) "${plural(d.bouts.size, "bout")} refereed"
            else {
                val decided = fenced.count { it.winner != null }
                plural(fenced.size, "bout") + if (decided > 0) ", ${fenced.count { it.winner == "me" }} won" else ""
            }
        return (listOf(count) + weapons).joinToString(" / ")
    }

    private fun rounds(d: SessionDocument): String? {
        if (d.rounds.isEmpty()) return null
        val focus = d.rounds.groupingBy { it.focus }.eachCount().maxBy { it.value }.key
        val label = MuayThaiRoundFocus.entries.firstOrNull { it.id == focus }?.label
        return listOfNotNull(plural(d.rounds.size, "round"), minutes(d.rounds.sumOf { it.workS }), label).joinToString(" / ")
    }

    private fun climbs(d: SessionDocument): String? {
        if (d.climbs.isEmpty()) return null
        val sent = d.climbs.count { it.result == "sent" }
        val hardest = ClimbStats.hardestSent(d.climbs).values.joinToString(", ").ifEmpty { null }
        return listOfNotNull("${plural(d.climbs.size, "climb")}, $sent sent", hardest?.let { "Hardest $it" }).joinToString(" / ")
    }

    /** Share of my touches scored by each action, most used first. Touches left unnamed are not guessed. */
    fun actionsScored(bouts: List<BoutRecord>, by: String): List<Pair<String, Int>> =
        bouts.filter { it.fenced }.flatMap { it.touches }
            .filter { it.scorer == by }
            .mapNotNull { TouchAction.fromId(it.action)?.label }
            .groupingBy { it }.eachCount().toList().sortedByDescending { it.second }

    fun zonesHit(bouts: List<BoutRecord>, by: String): List<Pair<String, Int>> =
        bouts.filter { it.fenced }.flatMap { it.touches }
            .filter { it.scorer == by }
            .mapNotNull { TouchZone.fromId(it.zone)?.label }
            .groupingBy { it }.eachCount().toList().sortedByDescending { it.second }

    /** Who and how it ended, for example "Sam / Won". */
    fun boutResult(b: BoutRecord): String {
        if (!b.fenced) return "Refereed"
        val result = when {
            b.winner == "me" -> "Won"
            b.winner == "them" -> "Lost"
            BoutFormat.fromId(b.format)?.target == null -> "Level"
            else -> "Stopped early"
        }
        return listOfNotNull(b.opponent, result).joinToString(" / ")
    }

    fun climbResult(c: ClimbRecord): String {
        val ascent = Ascent.fromId(c.ascent)?.takeIf { it != Ascent.CLEAN }?.label?.lowercase()
        val result = when (c.result) {
            "sent" -> "Sent" + (ascent?.let { ", $it" } ?: "")
            "zone" -> "Zone"
            else -> "Not sent"
        }
        val where = listOfNotNull(
            ClimbDiscipline.fromId(c.discipline)?.takeIf { it.roped }?.label,
            BoulderStyle.entries.firstOrNull { it.id == c.wall && it != BoulderStyle.UNKNOWN }?.label,
        )
        return (listOf(result, plural(c.attempts, "attempt")) + where).joinToString(" / ")
    }

    /** Numbers stored beside the document for the engine and for exports. */
    fun features(document: SessionDocument): Map<String, Double> = buildMap {
        document.segments.groupBy { it.kind }.forEach { (kind, parts) ->
            put("segment_${kind}_s", parts.sumOf { it.durationS }.toDouble())
        }
        if (document.bouts.isNotEmpty()) {
            val fenced = document.bouts.filter { it.fenced }
            put("bouts", fenced.size.toDouble())
            put("bouts_won", fenced.count { it.winner == "me" }.toDouble())
            put("touches_scored", fenced.sumOf { it.myScore }.toDouble())
            put("touches_received", fenced.sumOf { it.theirScore }.toDouble())
        }
        if (document.rounds.isNotEmpty()) {
            put("rounds", document.rounds.size.toDouble())
            put("round_work_s", document.rounds.sumOf { it.workS }.toDouble())
        }
        if (document.climbs.isNotEmpty()) {
            put("climbs", document.climbs.size.toDouble())
            put("climbs_sent", document.climbs.count { it.result == "sent" }.toDouble())
            put("climb_attempts", document.climbs.sumOf { it.attempts }.toDouble())
        }
    }

    fun minutes(seconds: Int): String {
        val m = (seconds + 30) / 60
        return if (m < 60) "$m min" else "${m / 60} h ${(m % 60).toString().padStart(2, '0')}"
    }

    fun plural(n: Int, noun: String): String = if (n == 1) "1 $noun" else "$n ${noun}s"

    fun clock(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val mm = (s % 3600 / 60).toString().padStart(if (s >= 3600) 2 else 1, '0')
        val ss = (s % 60).toString().padStart(2, '0')
        return if (s >= 3600) "${s / 3600}:$mm:$ss" else "$mm:$ss"
    }

    /** A countdown reads zero only when it is over. */
    fun countdown(ms: Long): String = clock((ms + 999) / 1000 * 1000)
}
