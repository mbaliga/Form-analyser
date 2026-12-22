package xyz.mdhv.crocodyl.session

/**
 * The sports a session can belong to. [id] is stored in the database and in exports, so it never
 * changes; climbing keeps the id its first, bouldering-only journal used.
 */
enum class Sport(val id: String, val label: String) {
    ARCHERY("archery", "Archery"),
    FENCING("fencing", "Fencing"),
    MUAY_THAI("muay_thai", "Muay Thai"),
    CLIMBING("bouldering", "Climbing"),
    ;

    companion object {
        fun fromId(id: String?): Sport? = entries.firstOrNull { it.id == id }
    }
}

/**
 * The parts of a training session. Most of an evening is not bouts, so the parts are kept apart
 * instead of being recorded as one block.
 */
enum class SegmentKind(val id: String) {
    WARM_UP("warm_up"),
    DRILLS("drills"),
    CORE("core"),
    MAIN("main"),
    COOL_DOWN("cool_down"),
    ;

    fun label(sport: Sport): String = when (this) {
        WARM_UP -> "Warm-up"
        DRILLS -> "Drills"
        CORE -> "Core"
        COOL_DOWN -> "Cool-down"
        MAIN -> when (sport) {
            Sport.ARCHERY -> "Shooting"
            Sport.FENCING -> "Bouts"
            Sport.MUAY_THAI -> "Rounds"
            Sport.CLIMBING -> "Climbs"
        }
    }

    companion object {
        fun fromId(id: String?): SegmentKind? = entries.firstOrNull { it.id == id }
    }
}
