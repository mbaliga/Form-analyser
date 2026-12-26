package xyz.mdhv.formanalyser.app.domain

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import java.time.Period
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.data.AppPrefs
import xyz.mdhv.formanalyser.app.data.AthleteDetailEntity
import xyz.mdhv.formanalyser.app.data.AthleteEntity
import xyz.mdhv.formanalyser.app.data.InjuryEntity
import xyz.mdhv.formanalyser.app.data.PlannedSessionEntity
import xyz.mdhv.formanalyser.app.data.Repository
import xyz.mdhv.formanalyser.app.data.RigEntity

/** What entry and medical forms keep asking for. The ids are stored, so they never change. */
enum class DetailField(val id: String, val label: String, val group: String) {
    FULL_NAME("full_name", "Full name", "You"),
    BIRTH_DATE("birth_date", "Date of birth", "You"),
    CATEGORY("category", "Category you enter, such as women or U18", "You"),
    WEIGHT("weight", "Weight or weight class", "You"),
    COUNTRY("country", "Country or region", "You"),
    EMAIL("email", "Email", "Contact"),
    PHONE("phone", "Phone", "Contact"),
    ADDRESS("address", "Address", "Contact"),
    EMERGENCY_NAME("emergency_name", "Who to call in an emergency", "In an emergency"),
    EMERGENCY_PHONE("emergency_phone", "Their phone", "In an emergency"),
    BLOOD("blood", "Blood group", "Medical"),
    ALLERGIES("allergies", "Allergies", "Medical"),
    CONDITIONS("conditions", "Conditions", "Medical"),
    MEDICINES("medicines", "Regular medicines", "Medical"),
    DOCTOR("doctor", "Doctor", "Medical"),
    INSURANCE("insurance", "Insurance", "Medical"),
}

enum class FormKind { ENTRY, MEDICAL }

/** One answer. [value] is null when nothing is saved for it. */
data class FormLine(val label: String, val value: String?)

class FormsViewModel(app: Application) : AndroidViewModel(app) {
    data class State(
        val athlete: AthleteEntity,
        val sports: List<Sport>,
        /** By field id. */
        val saved: Map<String, String>,
        val competitions: List<PlannedSessionEntity>,
        val rig: RigEntity?,
        val injuries: List<InjuryEntity>,
        val today: LocalDate,
    )

    private val repo = Repository(app)
    private val prefs = AppPrefs(app)
    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state

    fun load() {
        viewModelScope.launch { _state.value = withContext(Dispatchers.IO) { read() } }
    }

    private suspend fun read(): State? {
        val athlete = repo.currentAthlete() ?: return null
        val today = LocalDate.now()
        return State(
            athlete, prefs.sports.first(),
            repo.log.details(athlete.id).associate { it.field to it.value },
            repo.log.planned(athlete.id).filter { it.isCompetition && LocalDate.parse(it.date) >= today },
            repo.activeRig(athlete.id),
            repo.body.activeInjuries(athlete.id) + repo.body.recoveringInjuries(athlete.id),
            today,
        )
    }

    /** Saves every answer in [answers], by field id. A blank one is removed. */
    fun save(answers: Map<String, String>, saved: () -> Unit) {
        viewModelScope.launch {
            _state.value = withContext(Dispatchers.IO) {
                val athlete = repo.currentAthlete() ?: return@withContext null
                answers.forEach { (field, typed) ->
                    val value = typed.trim()
                    repo.log.deleteDetail(athlete.id, field)
                    if (value.isNotEmpty()) {
                        repo.log.saveDetail(AthleteDetailEntity("${athlete.id}:$field", athlete.id, field, value, System.currentTimeMillis()))
                    }
                }
                read()
            }
            saved()
        }
    }

    companion object {
        fun licenceField(sport: Sport) = "licence:${sport.id}"

        internal fun long(date: LocalDate): String = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))

        private fun State.birthDate(): LocalDate? =
            saved[DetailField.BIRTH_DATE.id]?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

        private fun State.line(field: DetailField, label: String = field.label) = FormLine(label, saved[field.id])

        /** "Athlete" is what the app calls someone who gave no name. */
        internal fun State.name(): String? =
            saved[DetailField.FULL_NAME.id] ?: athlete.displayName.takeUnless { it.isBlank() || it == "Athlete" }

        internal fun lines(state: State, kind: FormKind, competition: PlannedSessionEntity?): List<FormLine> = with(state) {
            val born = birthDate()
            val who = listOf(FormLine("Full name", name()), FormLine("Date of birth", born?.let(::long)))
            val emergency = listOf(
                line(DetailField.EMERGENCY_NAME, "Emergency contact"),
                line(DetailField.EMERGENCY_PHONE, "Emergency phone"),
            )
            when (kind) {
                FormKind.ENTRY -> {
                    val sport = Sport.fromId(competition?.sportId) ?: sports.firstOrNull()
                    val day = competition?.let { LocalDate.parse(it.date) }
                    listOfNotNull(
                        competition?.let { FormLine("Competition", it.title) },
                        day?.let { FormLine("Date", long(it)) },
                        competition?.place?.let { FormLine("Place", it) },
                        sport?.let { FormLine("Sport", it.label) },
                    ) + who + listOfNotNull(
                        if (born != null && day != null) FormLine("Age on the day", Period.between(born, day).years.toString()) else null,
                        line(DetailField.CATEGORY, "Category"),
                        line(DetailField.WEIGHT).takeIf { sport == Sport.MUAY_THAI || it.value != null },
                        sport?.let { FormLine("Licence or member number", saved[licenceField(it)]) },
                        rig?.takeIf { sport == Sport.ARCHERY }?.let { FormLine("Bow", it.bowType.lowercase().replaceFirstChar(Char::uppercase)) },
                        // Only archers are asked for it, and it is the hand that draws the bow.
                        FormLine("Shoots", if (athlete.handedness == "LH") "Left-handed" else "Right-handed").takeIf { sport == Sport.ARCHERY },
                        FormLine("Club", athlete.club?.ifBlank { null }),
                        line(DetailField.COUNTRY),
                        line(DetailField.EMAIL), line(DetailField.PHONE), line(DetailField.ADDRESS),
                    ) + emergency
                }
                FormKind.MEDICAL -> who + emergency + listOf(
                    line(DetailField.BLOOD), line(DetailField.ALLERGIES), line(DetailField.CONDITIONS), line(DetailField.MEDICINES),
                    FormLine(INJURIES, injuries.joinToString("; ") { injury(it) }.ifEmpty { null }),
                    line(DetailField.DOCTOR), line(DetailField.INSURANCE),
                )
            }
        }

        private fun injury(it: InjuryEntity): String =
            JsonLists.decode(it.regionsJson).joinToString { r -> xyz.mdhv.formanalyser.app.ui.bodyRegionDisplayName(r).lowercase() }
                .ifEmpty { "injury" } + ", ${it.status.lowercase()} since ${long(LocalDate.parse(it.onset))}"

        const val INJURIES = "Injuries now"

        /** Health questions without an answer. Whoever reads the form must not take silence for "none". */
        internal fun unanswered(lines: List<FormLine>): List<String> {
            val asked = listOf(DetailField.ALLERGIES, DetailField.CONDITIONS, DetailField.MEDICINES).map { it.label }
            return lines.filter { it.value == null && it.label in asked }.map { it.label.lowercase() }
        }

        /** The answers there are, a line each, and the health questions left open. */
        internal fun text(lines: List<FormLine>, open: List<String> = emptyList()): String =
            (lines.filter { it.value != null }.map { "${it.label}: ${it.value}" } +
                listOfNotNull(open.takeIf { it.isNotEmpty() }?.let { "Not answered: " + it.joinToString() })).joinToString("\n")
    }
}
