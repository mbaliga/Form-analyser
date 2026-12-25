package xyz.mdhv.formanalyser.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.domain.OnboardingStep
import xyz.mdhv.formanalyser.app.domain.OnboardingViewModel
import xyz.mdhv.formanalyser.app.domain.PoundageValidation
import xyz.mdhv.formanalyser.app.sport.MultiChoices
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleAvatar
import xyz.mdhv.formanalyser.app.ui.theme.HyleSegmented
import xyz.mdhv.formanalyser.app.ui.theme.HyleStepper
import xyz.mdhv.formanalyser.equipment.PoundageEstimator
import xyz.mdhv.formanalyser.model.BowType
import xyz.mdhv.formanalyser.model.Handedness

@Composable
fun OnboardingScreen(vm: OnboardingViewModel, onDone: () -> Unit) {
    val s by vm.state.collectAsState()
    val context = LocalContext.current
    val rangePhoto = remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(Unit) {
        if (rangePhoto.value == null) {
            rangePhoto.value = withContext(Dispatchers.IO) {
                runCatching {
                    context.assets.open("atelier/cinematic/recurve-training.jpg").use {
                        BitmapFactory.decodeStream(it)?.asImageBitmap()
                    }
                }.getOrNull()
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Hyle.Background)) {
        rangePhoto.value?.let { image ->
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (s.step == OnboardingStep.SPORTS) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Hyle.Background.copy(alpha = .72f),
                        .3f to Hyle.Background.copy(alpha = .54f),
                        .68f to Hyle.Background.copy(alpha = .68f),
                        1f to Hyle.Background.copy(alpha = .96f),
                    ),
                ),
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Hyle.Background.copy(alpha = .90f),
                        .48f to Hyle.Background.copy(alpha = .84f),
                        1f to Hyle.Background.copy(alpha = .94f),
                    ),
                ),
            )
        }
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
        // progress dots
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val at = s.steps.indexOf(s.step)
            // One dot until the sports are chosen, since they decide how many questions follow.
            for (i in if (s.sports.isEmpty()) listOf(0) else s.steps.indices) {
                Box(
                    Modifier.size(if (i == at) 10.dp else 7.dp).clip(CircleShape)
                        .background(if (i <= at) Hyle.Accent else Hyle.SurfaceVariant),
                )
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            when (s.step) {
                OnboardingStep.SPORTS -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "CROCODYL  /  YOUR TRAINING SPACE",
                        color = Hyle.RadiumGreen,
                        style = MaterialTheme.typography.labelSmall,
                        letterSpacing = 1.4.sp,
                    )
                    Title("What do you train?")
                    MultiChoices(Sport.entries, s.sports, { it.label }) { sport -> vm.update { it.toggled(sport) } }
                    Hint("Choose as many as you like. You can change this later in Settings.")
                }
                OnboardingStep.NAME -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Title("Your name")
                    OutlinedTextField(
                        value = s.name, onValueChange = { v -> vm.update { it.copy(name = v.take(40)) } },
                        label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        HyleAvatar(seed = s.avatarSeed, sizeDp = 72)
                        OutlinedButton(onClick = vm::shuffleAvatar) { Text("Shuffle avatar") }
                    }
                }
                OnboardingStep.DRAW_HAND -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Title("Which hand draws the string?")
                    HyleSegmented(
                        listOf(Handedness.RH, Handedness.LH), s.handedness,
                        { if (it == Handedness.RH) "Right-handed" else "Left-handed" },
                    ) { vm.update { st -> st.copy(handedness = it) } }
                    Hint("This is about your draw hand, not your writing hand. You can change it later, or override it for a single session.")
                }
                OnboardingStep.DRAW_LENGTH -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Title("Draw length")
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Switch(checked = s.drawLengthSet, onCheckedChange = { vm.update { st -> st.copy(drawLengthSet = it) } })
                        Text(if (s.drawLengthSet) "Set" else "Skip for now", color = Hyle.OnSurfaceDim)
                    }
                    if (s.drawLengthSet) {
                        HyleStepper(s.drawLengthMm, { vm.update { st -> st.copy(drawLengthMm = it) } }, 500..900, step = 5, suffix = " mm")
                    }
                    Hint("Best measured at full draw — nock groove to the grip pivot, plus 1¾″ (AMO). Skip if unsure.")
                }
                OnboardingStep.BOW -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Title("Your bow")
                    OutlinedTextField(s.rigName, { v -> vm.update { it.copy(rigName = v.take(40)) } }, label = { Text("Rig name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    HyleSegmented(listOf(BowType.RECURVE, BowType.BAREBOW, BowType.COMPOUND), s.bowType, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { vm.update { st -> st.copy(bowType = it) } }
                    if (s.bowType != BowType.COMPOUND) {
                        Text("Riser length", color = Hyle.OnSurfaceDim)
                        HyleSegmented(listOf(23, 25, 27), s.riserLengthIn, { "$it″" }) { vm.update { st -> st.copy(riserLengthIn = it) } }
                    }
                    NumberField(if (s.bowType == BowType.COMPOUND) "Peak weight (lbs)" else "Marked poundage (lbs)", s.markedLbsInput) { raw -> vm.update { it.copy(markedLbsInput = raw) } }
                    NumberField("On-the-fingers poundage (lbs, measured)", s.otfLbsInput) { raw -> vm.update { it.copy(otfLbsInput = raw) } }
                    if (!PoundageValidation.isValidInput(s.markedLbsInput) || !PoundageValidation.isValidInput(s.otfLbsInput)) {
                        Text("Poundage must be between 1 and 120 lbs, or left blank.", color = Hyle.Danger)
                    }
                    val marked = s.markedLbs
                    if (s.bowType != BowType.COMPOUND && s.otfLbs == null && marked != null && s.drawLengthSet) {
                        val est = PoundageEstimator.estimateOtfLbs(marked, s.riserLengthIn.toDouble(), s.drawLengthMm)
                        Hint("≈ ${"%.1f".format(est)} lbs on the fingers — convention estimate; limb bolts shift it ±10%. A measured value replaces this.")
                    }
                }
                OnboardingStep.CAMERA -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Title("Filming is up to you")
                    Hint(
                        "Crocodyl asks for the camera the first time you film yourself, and works everything out on this phone."
                    )
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (s.step != OnboardingStep.SPORTS) OutlinedButton(onClick = vm::back, modifier = Modifier.weight(1f)) { Text("Back") }
            Button(
                onClick = { if (s.isLast) vm.commit(onDone) else vm.next() },
                enabled = s.canProceed,
                modifier = Modifier.weight(1f),
            ) { Text(if (s.isLast) "Finish" else "Next") }
        }
        }
    }
}

@Composable private fun Title(t: String) = Text(t, style = MaterialTheme.typography.headlineMedium, color = Hyle.OnBackground)
@Composable private fun Hint(t: String) = Text(t, color = Hyle.OnSurfaceDim)

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { raw ->
            val cleaned = raw.replace(',', '.').filter { it.isDigit() || it == '.' }
            onChange(cleaned)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}
