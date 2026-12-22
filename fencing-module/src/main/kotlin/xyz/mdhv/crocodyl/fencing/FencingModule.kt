package xyz.mdhv.crocodyl.fencing

import xyz.mdhv.crocodyl.engine.model.FeatureVector
import xyz.mdhv.crocodyl.engine.sport.FeatureExtractor
import xyz.mdhv.crocodyl.engine.sport.RepSegmenter
import xyz.mdhv.crocodyl.engine.sport.ScoringRubric
import xyz.mdhv.crocodyl.engine.sport.SportModule

/**
 * The three weapons, with the target and priority conventions of the FIE technical rules
 * (t.77.1 foil, t.91 épée, t.97.1 sabre).
 */
enum class FencingWeapon(
    val id: String,
    val displayName: String,
    val targetSummary: String,
    val priorityRule: String,
    val equipmentSummary: String,
    val actions: List<TouchAction>,
    val zones: List<TouchZone>,
) {
    SABRE(
        "sabre", "Sabre", "Everything above the hips except the hands", "Right of way",
        "Electric sabre, conductive jacket, cuff and mask",
        TouchAction.WITH_PRIORITY,
        listOf(TouchZone.HEAD, TouchZone.CHEST, TouchZone.FLANK, TouchZone.ARM, TouchZone.BACK),
    ),
    FOIL(
        "foil", "Foil", "Torso", "Right of way",
        "Electric foil, lamé jacket and conductive mask bib",
        TouchAction.WITH_PRIORITY,
        listOf(TouchZone.CHEST, TouchZone.BELLY, TouchZone.FLANK, TouchZone.BACK),
    ),
    EPEE(
        "epee", "Épée", "Whole body", "None: both can score at once",
        "Electric épée, no conductive jacket",
        TouchAction.WITHOUT_PRIORITY,
        listOf(TouchZone.HAND, TouchZone.ARM, TouchZone.BODY, TouchZone.HEAD, TouchZone.LEG, TouchZone.FOOT),
    ),
    ;

    /** Only épée scores both fencers on simultaneous hits (t.92). */
    val allowsDouble: Boolean get() = this == EPEE

    companion object {
        fun fromId(id: String?): FencingWeapon? = entries.firstOrNull { it.id == id }
    }
}

/** How a touch was scored, as the fencer or referee names it. Never inferred from video. */
enum class TouchAction(val id: String, val label: String) {
    ATTACK("attack", "Attack"),
    ON_PREPARATION("on_preparation", "On preparation"),
    RIPOSTE("riposte", "Riposte"),
    COUNTER_ATTACK("counter_attack", "Counter-attack"),
    REMISE("remise", "Remise"),
    POINT_IN_LINE("point_in_line", "Point in line"),
    ;

    companion object {
        val WITH_PRIORITY = entries.toList()
        /** Preparation and point in line only matter where priority decides the touch. */
        val WITHOUT_PRIORITY = listOf(ATTACK, COUNTER_ATTACK, RIPOSTE, REMISE)

        fun fromId(id: String?): TouchAction? = entries.firstOrNull { it.id == id }
    }
}

enum class TouchZone(val id: String, val label: String) {
    HAND("hand", "Hand"),
    ARM("arm", "Arm"),
    HEAD("head", "Head"),
    CHEST("chest", "Chest"),
    BELLY("belly", "Belly"),
    FLANK("flank", "Flank"),
    BACK("back", "Back"),
    BODY("body", "Body"),
    LEG("leg", "Leg"),
    FOOT("foot", "Foot"),
    ;

    companion object {
        fun fromId(id: String?): TouchZone? = entries.firstOrNull { it.id == id }
    }
}

enum class FencerSide {
    LEFT,
    RIGHT,
    ;

    val other: FencerSide get() = if (this == LEFT) RIGHT else LEFT
}

/** A placeholder exchange produced by a future pose/video or piste-signal adapter. */
data class FencingExchange(
    val id: String,
    val durationMs: Long,
    val features: FeatureVector = emptyMap(),
    val detectedPoint: FencerSide? = null,
)

object FencingModule : SportModule<List<FencingExchange>, FencingExchange> {
    override val sportId: String = "fencing"
    override val segmenter: RepSegmenter<List<FencingExchange>, FencingExchange> =
        RepSegmenter { it }
    override val extractor: FeatureExtractor<FencingExchange> = object : FeatureExtractor<FencingExchange> {
        override val featureNames: List<String> = listOf(
            "exchange_duration_ms",
            "left_initiated",
            "right_initiated",
        )

        override fun extract(rep: FencingExchange): FeatureVector = buildMap {
            put("exchange_duration_ms", rep.durationMs.toDouble())
            put("left_initiated", if (rep.detectedPoint == FencerSide.LEFT) 1.0 else 0.0)
            put("right_initiated", if (rep.detectedPoint == FencerSide.RIGHT) 1.0 else 0.0)
            putAll(rep.features)
        }
    }
    override val scoring: ScoringRubric = object : ScoringRubric {
        override val maxScore: Double = 1.0
        override fun isValid(score: Double): Boolean = score == 0.0 || score == 1.0
    }
    override val deviationWeights: Map<String, Double> = mapOf(
        "exchange_duration_ms" to 0.7,
        "left_initiated" to 1.0,
        "right_initiated" to 1.0,
    )
}
