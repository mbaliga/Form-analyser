package xyz.mdhv.formanalyser.coach

/** What was wrong with an answer. */
enum class ReportReason(val label: String) {
    UNSAFE("Unsafe advice"),
    OFFENSIVE("Offensive"),
    WRONG("Wrong or made up"),
    OTHER("Something else"),
}

/**
 * A report about one answer from a language model, as the mail the athlete sends to the developer.
 *
 * There is no Crocodyl server, so the report leaves in the athlete's own mail app, where they read it
 * first. It holds the answer they are reporting and never the factsheet the model was given: the
 * answer can still repeat something from it, which is why the screen says to read the mail.
 */
data class AnswerReport(
    val reason: ReportReason,
    val note: String,
    val task: CoachIntent,
    val modelId: String,
    val appVersion: String,
    val answer: String,
) {
    val subject: String get() = "Crocodyl: report an AI answer (${reason.label})"

    val body: String
        get() = buildString {
            appendLine("What was wrong: ${reason.label}")
            if (note.isNotBlank()) appendLine("Note: ${note.trim()}")
            appendLine("Task: ${task.name}")
            appendLine("Model: $modelId")
            appendLine("App: $appVersion")
            appendLine()
            appendLine("The answer:")
            append(answer.take(MAX_ANSWER))
            if (answer.length > MAX_ANSWER) append("\n(cut here)")
        }

    companion object {
        /** Mail apps receive the text through an Android intent, which has a size limit. */
        const val MAX_ANSWER = 20_000
    }
}
