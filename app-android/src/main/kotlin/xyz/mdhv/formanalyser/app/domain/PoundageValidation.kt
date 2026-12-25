package xyz.mdhv.formanalyser.app.domain

/** Optional poundage is valid when absent, and no bow is drawn at less than 1 lb or more than 120. */
object PoundageValidation {
    fun isValid(value: Double?): Boolean = value == null || (value in 1.0..120.0)

    fun isValidInput(raw: String): Boolean {
        if (raw.isBlank()) return true
        val value = raw.toDoubleOrNull() ?: return false
        return value in 1.0..120.0
    }
}
