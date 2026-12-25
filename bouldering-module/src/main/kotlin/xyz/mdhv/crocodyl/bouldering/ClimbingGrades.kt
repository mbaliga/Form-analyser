package xyz.mdhv.crocodyl.bouldering

import xyz.mdhv.crocodyl.session.ClimbRecord

/** How the climber is protected. Decides which grade systems and ascent styles make sense. */
enum class ClimbDiscipline(val id: String, val label: String) {
    BOULDER("boulder", "Boulder"),
    TOP_ROPE("top_rope", "Top rope"),
    LEAD("lead", "Lead"),
    AUTO_BELAY("auto_belay", "Auto belay"),
    ;

    val roped: Boolean get() = this != BOULDER

    val gradeScales: List<GradeScale>
        get() = if (roped) listOf(GradeScale.FRENCH, GradeScale.YDS, GradeScale.OWN)
        else listOf(GradeScale.V, GradeScale.FONT, GradeScale.OWN)

    /** The styles a clean ascent can be claimed in. */
    val ascents: List<Ascent>
        get() = when (this) {
            BOULDER -> listOf(Ascent.FLASH, Ascent.REDPOINT)
            LEAD -> listOf(Ascent.ONSIGHT, Ascent.FLASH, Ascent.REDPOINT)
            TOP_ROPE, AUTO_BELAY -> listOf(Ascent.CLEAN)
        }

    companion object {
        fun fromId(id: String?): ClimbDiscipline? = entries.firstOrNull { it.id == id }
    }
}

enum class Ascent(val id: String, val label: String, val firstTry: Boolean) {
    /** First try with no information about the route. */
    ONSIGHT("onsight", "Onsight", true),
    /** First try, having seen it climbed or been told about it. */
    FLASH("flash", "Flash", true),
    REDPOINT("redpoint", "After practice", false),
    /** No falls or rests on the rope. */
    CLEAN("clean", "Clean", false),
    ;

    companion object {
        fun fromId(id: String?): Ascent? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Grades in order within one system. Systems are never converted into each other: the published
 * tables disagree, and a gym's own circuits fit none of them.
 */
enum class GradeScale(val id: String, val label: String, val grades: List<String>) {
    V("v_scale", "V", listOf("VB") + (0..17).map { "V$it" }),
    FONT(
        "font", "Font",
        listOf("3", "4", "4+", "5", "5+") + listOf("6", "7", "8").flatMap { n ->
            listOf("A", "B", "C").flatMap { l -> listOf("$n$l", "$n$l+") }
        } + "9A",
    ),
    FRENCH(
        "french", "French",
        listOf("3", "4a", "4b", "4c") + listOf("5", "6", "7", "8", "9").flatMap { n ->
            listOf("a", "b", "c").flatMap { l -> listOf("$n$l", "$n$l+") }
        }.dropLast(1),
    ),
    YDS(
        "yds", "YDS",
        (5..9).map { "5.$it" } + (10..15).flatMap { n -> listOf("a", "b", "c", "d").map { "5.$n$it" } },
    ),
    /** Colours, circuits, or any grade the user types. Has no order, so it has no hardest. */
    OWN("custom", "Own", emptyList()),
    ;

    fun rank(grade: String): Int? = grades.indexOf(grade).takeIf { it >= 0 }

    companion object {
        fun fromId(id: String?): GradeScale? = entries.firstOrNull { it.id == id }
    }
}

object ClimbStats {
    /** Attempts and sends at one grade. */
    data class GradeLine(val scale: GradeScale, val grade: String, val climbs: Int, val sent: Int, val attempts: Int)

    /** One named climb over every visit to it. */
    data class Project(
        val name: String,
        val scale: GradeScale,
        val grade: String,
        val visits: Int,
        val attempts: Int,
        /** Attempts up to and including the first send; null while it has not been sent. */
        val attemptsToSend: Int?,
        /** Which visit, counted from 0, the first send came in; null while it has not been sent. */
        val sentIn: Int?,
        val latest: ClimbRecord,
    )

    /** The same name on the same grade, whatever the capitals or spaces around it. */
    fun sameClimb(a: ClimbRecord, b: ClimbRecord): Boolean = key(a) != null && key(a) == key(b)

    private fun key(c: ClimbRecord): Triple<String, String, String>? =
        c.name?.trim()?.lowercase()?.ifEmpty { null }?.let { Triple(it, c.gradeSystem, c.grade) }

    /** Named climbs, the most recent first. [visits] holds one list of climbs per session, oldest first. */
    fun projects(visits: List<List<ClimbRecord>>): List<Project> {
        val seen = visits.flatMapIndexed { visit, climbs -> climbs.map { visit to it } }.filter { key(it.second) != null }
        return seen.groupBy { key(it.second)!! }.values
            .sortedByDescending { group -> seen.lastIndexOf(group.last()) }
            .map { group ->
                val climbs = group.map { it.second }
                val sentAt = climbs.indexOfFirst { it.result == "sent" }
                val latest = climbs.last()
                Project(
                    name = latest.name!!.trim(),
                    scale = GradeScale.fromId(latest.gradeSystem) ?: GradeScale.OWN,
                    grade = latest.grade,
                    visits = group.map { it.first }.distinct().size,
                    attempts = climbs.sumOf { it.attempts },
                    attemptsToSend = if (sentAt < 0) null else climbs.take(sentAt + 1).sumOf { it.attempts },
                    sentIn = group.getOrNull(sentAt)?.first,
                    latest = latest,
                )
            }
    }

    /**
     * Average attempts a send took at each grade, counting earlier visits to a named climb. A second
     * send of the same climb says nothing about how long it took, so only the first one counts.
     * Climbs first sent before visit [since] are left out; the attempts of those visits still count.
     */
    fun attemptsToSend(visits: List<List<ClimbRecord>>, since: Int = 0): Map<Pair<GradeScale, String>, Double> {
        val named = projects(visits).filter { p -> p.sentIn?.let { it >= since } ?: false }.mapNotNull { p -> p.attemptsToSend?.let { (p.scale to p.grade) to it } }
        val unnamed = visits.drop(since).flatten().filter { key(it) == null && it.result == "sent" }
            .map { ((GradeScale.fromId(it.gradeSystem) ?: GradeScale.OWN) to it.grade) to it.attempts }
        return (named + unnamed).groupBy({ it.first }, { it.second }).mapValues { it.value.average() }
    }

    /** The hardest climb sent on each scale. Boulders and ropes use different scales, so never mix. */
    fun hardestSent(climbs: List<ClimbRecord>): Map<GradeScale, String> =
        climbs.filter { it.result == "sent" }
            .mapNotNull { c ->
                val scale = GradeScale.fromId(c.gradeSystem) ?: return@mapNotNull null
                scale.rank(c.grade)?.let { Triple(scale, c.grade, it) }
            }
            .groupBy { it.first }
            .mapValues { (_, sent) -> sent.maxBy { it.third }.second }

    /** One line per grade, hardest first within each scale; unordered grades by how often climbed. */
    fun byGrade(climbs: List<ClimbRecord>): List<GradeLine> =
        climbs.groupBy { (GradeScale.fromId(it.gradeSystem) ?: GradeScale.OWN) to it.grade }
            .map { (key, group) ->
                GradeLine(key.first, key.second, group.size, group.count { it.result == "sent" }, group.sumOf { it.attempts })
            }
            .sortedWith(
                compareBy<GradeLine> { it.scale.ordinal }
                    .thenByDescending { it.scale.rank(it.grade) ?: -1 }
                    .thenByDescending { it.climbs }
                    .thenBy { it.grade }
            )
}
