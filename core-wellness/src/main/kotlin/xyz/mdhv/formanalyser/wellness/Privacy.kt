package xyz.mdhv.formanalyser.wellness

/** Data-model-wide privacy law (spec §3.5.4). */
enum class PrivacyClass {
    SHAREABLE,
    /** What the athlete wrote down about their body. Leaves only when picked for that export. */
    HEALTH,
    MEDICAL,
    PRIVATE,
}

/**
 * The single source of truth for each table's privacy class (Phase 2 §A7). Registered here in Phase
 * 2, enforced by the `core-exchange` consent filter in Phase 5. Later phases add entries
 * (additive). PrivacyRegistryTest.everyAndroidTableIsClassified scans the Room migration DDL and
 * fails if any table created there is missing from this map — the test that keeps future phases
 * honest. An unregistered table has no class for the consent filter to check, so it is a gap in the
 * privacy model, not a harmless omission.
 *
 * Canonical logical table names (spec §8). The app-layer reflection test reconciles these with the
 * actual Room `tableName`s and any historical plural names.
 */
object PrivacyRegistry {
    val byTable: Map<String, PrivacyClass> = buildMap {
        // Phase 0/1 — capture + identity + equipment stub
        put("athlete", PrivacyClass.SHAREABLE)
        put("session", PrivacyClass.SHAREABLE)
        put("shot", PrivacyClass.SHAREABLE)
        put("rig", PrivacyClass.SHAREABLE)
        // Contains a device-local file path and raw identifiable video; never leaves the device.
        put("capture_media", PrivacyClass.PRIVATE)
        // Phase 2 (0.6.0) — manual scoring, plus advisory End Scan / Live Observer candidates
        put("score_session", PrivacyClass.SHAREABLE)
        put("score_arrow", PrivacyClass.SHAREABLE)
        put("score_opponent_end", PrivacyClass.SHAREABLE)
        put("score_candidate", PrivacyClass.SHAREABLE)
        put("observer_score_event", PrivacyClass.SHAREABLE)
        // Athlete-feature layer — goals, interventions, plans, explainable Train defaults
        put("goal", PrivacyClass.SHAREABLE)
        put("intervention", PrivacyClass.SHAREABLE)
        put("training_plan", PrivacyClass.SHAREABLE)
        put("session_context", PrivacyClass.SHAREABLE)
        put("session_default", PrivacyClass.SHAREABLE)
        put("sport_session", PrivacyClass.SHAREABLE)
        put("planned_session", PrivacyClass.SHAREABLE)
        put("exercise_log", PrivacyClass.SHAREABLE)
        // Phase 2 — wellness + life layer
        put("checkin", PrivacyClass.HEALTH)
        put("soreness", PrivacyClass.HEALTH)
        put("water_log", PrivacyClass.HEALTH)
        put("rest_day", PrivacyClass.SHAREABLE)
        put("hiatus", PrivacyClass.SHAREABLE)
        put("event", PrivacyClass.SHAREABLE)
        put("mood_entry", PrivacyClass.PRIVATE)
        put("life_event", PrivacyClass.PRIVATE)
        put("cycle_entry", PrivacyClass.PRIVATE)
        put("medication_entry", PrivacyClass.MEDICAL)
        // Phase 3 — body layer
        put("pain_log", PrivacyClass.HEALTH)
        put("injury", PrivacyClass.HEALTH)
        put("physio_plan", PrivacyClass.HEALTH)
        put("physio_exercise", PrivacyClass.HEALTH)
        put("physio_session", PrivacyClass.HEALTH)
        put("document", PrivacyClass.MEDICAL)
        // Birth date, licence, emergency contact and the like, saved for filling in forms.
        put("athlete_detail", PrivacyClass.MEDICAL)
    }

    fun classOf(table: String) = byTable[table]

    /** Tables that must never appear in any export tier. */
    fun privateTables(): Set<String> = byTable.filterValues { it == PrivacyClass.PRIVATE }.keys

    /** Tables that leave only when the athlete picks them for that export. */
    fun grantableTables(): Set<String> =
        byTable.filterValues { it == PrivacyClass.MEDICAL || it == PrivacyClass.HEALTH }.keys

    /** Tables gated behind the per-item medical ceremony. */
    fun medicalTables(): Set<String> = byTable.filterValues { it == PrivacyClass.MEDICAL }.keys
}
