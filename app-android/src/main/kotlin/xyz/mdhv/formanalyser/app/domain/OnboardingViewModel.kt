package xyz.mdhv.formanalyser.app.domain

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.data.AppPrefs
import xyz.mdhv.formanalyser.app.data.AthleteEntity
import xyz.mdhv.formanalyser.app.data.Repository
import xyz.mdhv.formanalyser.app.data.RigEntity
import xyz.mdhv.formanalyser.model.BowType
import xyz.mdhv.formanalyser.model.Handedness
import java.util.UUID
import kotlin.random.Random

/** Only archers are asked about a bow. */
enum class OnboardingStep(val archeryOnly: Boolean = false) {
    SPORTS,
    NAME,
    DRAW_HAND(archeryOnly = true),
    DRAW_LENGTH(archeryOnly = true),
    BOW(archeryOnly = true),
    CAMERA,
}

data class OnboardingState(
    val step: OnboardingStep = OnboardingStep.SPORTS,
    val sports: Set<Sport> = emptySet(),
    val name: String = "",
    val avatarSeed: Long = Random.nextLong().let { if (it == 0L) 1L else it },
    val handedness: Handedness = Handedness.RH,
    val drawLengthMm: Int = 700,
    val drawLengthSet: Boolean = false,
    val rigName: String = "My bow",
    val bowType: BowType = BowType.RECURVE,
    val riserLengthIn: Int = 25,
    val markedLbsInput: String = "",
    val otfLbsInput: String = "",
) {
    val markedLbs: Double? get() = markedLbsInput.toDoubleOrNull()
    val otfLbs: Double? get() = otfLbsInput.toDoubleOrNull()
    val archer: Boolean get() = Sport.ARCHERY in sports
    val steps: List<OnboardingStep> get() = OnboardingStep.entries.filter { archer || !it.archeryOnly }
    val isLast: Boolean get() = step == steps.last()
    val canProceed: Boolean get() = when (step) {
        OnboardingStep.SPORTS -> sports.isNotEmpty()
        OnboardingStep.NAME -> name.trim().length in 1..40
        OnboardingStep.BOW -> PoundageValidation.isValidInput(markedLbsInput) && PoundageValidation.isValidInput(otfLbsInput)
        else -> true
    }

    fun moved(by: Int): OnboardingState = copy(step = steps.getOrElse(steps.indexOf(step) + by) { step })

    fun toggled(sport: Sport): OnboardingState = copy(sports = if (sport in sports) sports - sport else sports + sport)
}

class OnboardingViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repository(app)
    private val prefs = AppPrefs(app)

    private val _state = MutableStateFlow(OnboardingState())
    val state: StateFlow<OnboardingState> = _state

    fun update(transform: (OnboardingState) -> OnboardingState) { _state.value = transform(_state.value) }
    fun next() = update { it.moved(1) }
    fun back() = update { it.moved(-1) }
    fun shuffleAvatar() = update { it.copy(avatarSeed = Random.nextLong().let { s -> if (s == 0L) 1L else s }) }

    private var committing = false

    /** Atomic commit: athlete, chosen sports, a bow when there is one, onboarded flag. Then [onDone]. */
    fun commit(onDone: () -> Unit) {
        // A second tap while the first is saving would make a second athlete.
        if (committing) return
        committing = true
        val s = _state.value
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val athleteId = repo.currentAthlete()?.id ?: UUID.randomUUID().toString()
                repo.updateAthlete(
                    AthleteEntity(
                        id = athleteId,
                        displayName = s.name.trim().ifBlank { "Athlete" },
                        bodyMassKg = 70.0,
                        handedness = s.handedness.name,
                        drawLengthMm = if (s.drawLengthSet) s.drawLengthMm else null,
                        avatarSeed = s.avatarSeed,
                    ),
                )
                if (s.archer && repo.rigCount(athleteId) == 0) {
                    val tuning = TuningV0(
                        markedLbs = s.markedLbs,
                        riserLengthIn = if (s.bowType == BowType.COMPOUND) null else s.riserLengthIn.toDouble(),
                        otfLbs = s.otfLbs,
                    )
                    repo.upsertRig(
                        RigEntity(
                            id = UUID.randomUUID().toString(),
                            athleteId = athleteId,
                            name = s.rigName.ifBlank { "My bow" },
                            bowType = s.bowType.name,
                            tuningJson = Tuning.encode(tuning),
                            active = true,
                            createdAt = System.currentTimeMillis(),
                        ),
                    )
                }
                prefs.setSports(Sport.entries.filter { it in s.sports })
                prefs.setOnboarded(true)
            }
            onDone()
        }.invokeOnCompletion { committing = false }
    }
}
