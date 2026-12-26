package xyz.mdhv.formanalyser.app.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.data.AthleteEntity
import xyz.mdhv.formanalyser.app.data.InjuryEntity
import xyz.mdhv.formanalyser.app.data.PlannedSessionEntity

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FormsViewModelTest {
    private val open = PlannedSessionEntity("c", "a", "COMPETITION", "fencing", "2027-03-01", "City Open", "Main hall", createdAtMs = 1, updatedAtMs = 1)

    private fun state(saved: Map<String, String> = emptyMap(), name: String = "Athlete", injuries: List<InjuryEntity> = emptyList()) =
        FormsViewModel.State(
            AthleteEntity("a", name, 70.0, handedness = "LH", club = "River Club"), listOf(Sport.FENCING, Sport.MUAY_THAI),
            saved, listOf(open), null, injuries, LocalDate.of(2027, 1, 1),
        )

    private fun List<FormLine>.of(label: String) = single { it.label == label }.value

    @Test
    fun anEntryFormTakesTheCompetitionAndTheAgeOnItsDay() {
        val lines = FormsViewModel.lines(
            state(mapOf("full_name" to "Sam Lee", "birth_date" to "2008-03-02", "licence:fencing" to "F12")), FormKind.ENTRY, open,
        )
        assertEquals("City Open", lines.of("Competition"))
        assertEquals("Sam Lee", lines.of("Full name"))
        assertEquals("The day before the birthday", "18", lines.of("Age on the day"))
        assertEquals("F12", lines.of("Licence or member number"))
        assertTrue("A fencer was never asked for a hand", lines.none { it.label == "Shoots" || it.label == "Hand" })
        assertEquals("River Club", lines.of("Club"))
        assertNull(lines.of("Email"))
        assertTrue("Fencing asks for no weight", lines.none { it.label.startsWith("Weight") })
    }

    @Test
    fun aNameNobodyGaveIsMissingAndMissingAnswersAreLeftOut() {
        val lines = FormsViewModel.lines(state(mapOf("allergies" to "Peanuts")), FormKind.MEDICAL, null)
        assertNull(lines.of("Full name"))
        assertEquals("Allergies: Peanuts", FormsViewModel.text(lines))
        val open = FormsViewModel.unanswered(lines)
        assertEquals(2, open.size)
        assertEquals("Allergies: Peanuts\nNot answered: " + open.joinToString(), FormsViewModel.text(lines, open))
        assertEquals("Ada", FormsViewModel.lines(state(name = "Ada"), FormKind.MEDICAL, null).of("Full name"))
    }

    @Test
    fun aMedicalFormNamesTheInjuriesOfNow() {
        val injury = InjuryEntity("i", "a", "2026-12-01", "[\"knee_l\"]", 2, "ACUTE", "RECOVERING")
        val said = FormsViewModel.lines(state(injuries = listOf(injury)), FormKind.MEDICAL, null).of("Injuries now").orEmpty()
        assertTrue(said, said.contains("recovering since"))
    }

    @Test
    fun everyFieldIdIsItsOwn() {
        assertEquals(DetailField.entries.size, DetailField.entries.map { it.id }.toSet().size)
    }
}
