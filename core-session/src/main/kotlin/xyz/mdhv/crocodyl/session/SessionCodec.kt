package xyz.mdhv.crocodyl.session

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object SessionCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    fun encode(document: SessionDocument): String =
        // The version must always be written, though it equals the default.
        JsonObject(
            json.parseToJsonElement(json.encodeToString(document)).jsonObject +
                ("schemaVersion" to JsonPrimitive(document.schemaVersion))
        ).toString()

    /** Reads both versions. Returns null when the text is not a session document at all. */
    fun decode(text: String): SessionDocument? = runCatching {
        val root = json.parseToJsonElement(text).jsonObject
        if (root.int("schemaVersion") == 1) fromVersion1(root)
        else json.decodeFromString<SessionDocument>(text)
    }.getOrNull()

    private fun fromVersion1(root: JsonObject): SessionDocument {
        val focus = root.text("focus") ?: "technique"
        return SessionDocument(
            rounds = root.items("rounds").map {
                RoundRecord(focus, it.int("workSeconds") ?: 0, it.int("restSeconds") ?: 0)
            },
            climbs = root.items("problems").mapIndexed { index, it ->
                val outcome = it.text("outcome")
                ClimbRecord(
                    id = it.text("id") ?: "v1-$index",
                    discipline = "boulder",
                    gradeSystem = it.text("gradeSystem") ?: "custom",
                    grade = it.text("gradeLabel") ?: "?",
                    wall = it.text("style") ?: "unknown",
                    attempts = (it.int("attempts") ?: 1).coerceAtLeast(1),
                    result = when (outcome) {
                        "top" -> "sent"
                        "zone" -> "zone"
                        else -> "not_sent"
                    },
                )
            },
        )
    }

    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.int(key: String) = this[key]?.jsonPrimitive?.intOrNull
    private fun JsonObject.items(key: String) = (this[key] as? JsonArray)?.map { it.jsonObject }.orEmpty()
}
