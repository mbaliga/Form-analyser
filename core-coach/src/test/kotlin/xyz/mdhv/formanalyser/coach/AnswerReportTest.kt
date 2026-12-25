package xyz.mdhv.formanalyser.coach

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AnswerReportTest {
    private val report =
        AnswerReport(ReportReason.UNSAFE, "  Told me to train through pain ", CoachIntent.INJURY_AWARE_ADVICE, "gpt-6-luna", "0.7.0", "Keep going.")

    @Test
    fun `the mail names the reason, note, task, model, app and answer`() {
        assertContains(report.subject, "Unsafe advice")
        for (part in listOf("Note: Told me to train through pain\n", "INJURY_AWARE_ADVICE", "gpt-6-luna", "0.7.0", "Keep going.")) {
            assertContains(report.body, part)
        }
    }

    @Test
    fun `an empty note leaves no line`() {
        assertFalse("Note:" in report.copy(note = " ").body)
    }

    @Test
    fun `a very long answer is cut and says so`() {
        val body = report.copy(answer = "a".repeat(AnswerReport.MAX_ANSWER + 1)).body
        assertTrue(body.endsWith("(cut here)"))
        assertEquals(AnswerReport.MAX_ANSWER, body.substringAfter("The answer:\n").count { it == 'a' })
    }
}
