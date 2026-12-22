package xyz.mdhv.formanalyser.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import xyz.mdhv.formanalyser.app.domain.CoachAskState
import xyz.mdhv.formanalyser.app.domain.CoachViewModel
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleEmptyState
import xyz.mdhv.formanalyser.app.ui.theme.HyleSectionHeader
import xyz.mdhv.formanalyser.app.ui.theme.provenanceGlow
import xyz.mdhv.formanalyser.coach.CoachInsight
import xyz.mdhv.formanalyser.coach.CoachIntent
import xyz.mdhv.formanalyser.coach.InsightSeverity
import xyz.mdhv.formanalyser.coach.WithheldFact

/**
 * The coach surface. The always-on half is [CoachViewModel.insights]: the deterministic offline
 * rule coach, ranked WARNING → ADVICE → INFO. The optional half appears only when the athlete has
 * installed a language model on the phone (Settings → On-device model): a task picker, the grounded
 * answer, and a collapsible list of what the model was not shown.
 */
@Composable
fun CoachScreen(vm: CoachViewModel) {
    LaunchedEffect(Unit) { vm.load() }

    val loaded by vm.loaded.collectAsState()
    val insights by vm.insights.collectAsState()
    val modelFile by vm.modelFile.collectAsState()

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Coach", style = MaterialTheme.typography.headlineMedium, color = Hyle.OnBackground)

        // ── Offline rule coach ───────────────────────────────────────────────
        HyleSectionHeader("What your data says")
        if (insights.isEmpty()) {
            if (loaded) {
                HyleEmptyState(
                    "🧭",
                    listOf(
                        "Nothing flagged right now.",
                        "Log sessions and check-ins and insights show up here.",
                    ),
                )
            } else {
                HyleEmptyState("🧭", listOf("Reading your data…"))
            }
        } else {
            insights.forEach { InsightCard(it) }
        }

        if (modelFile != null) AskSection(vm)
    }
}

/** The optional half: one grounded question to the model installed on this phone. */
@Composable
private fun AskSection(vm: CoachViewModel) {
    val intent by vm.intent.collectAsState()
    val medicalDefault by vm.medicalDefault.collectAsState()
    val ask by vm.ask.collectAsState()

    // Null until the athlete touches the switch, so the Settings default applies until then.
    var medicalChoice by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val medicalGrant = medicalChoice ?: medicalDefault

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HyleSectionHeader("Ask the model on this phone")

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CoachIntent.entries.forEach { option ->
                SelectPill(
                    label = intentLabel(option),
                    selected = option == intent,
                    accent = Hyle.Accent,
                    onClick = { vm.setIntent(option) },
                )
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Include medications", color = Hyle.OnBackground)
            Switch(checked = medicalGrant, onCheckedChange = { medicalChoice = it })
        }

        Button(
            onClick = { vm.ask(intent, medicalGrant) },
            enabled = ask != CoachAskState.Loading,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Ask")
        }

        // ── Ask result ───────────────────────────────────────────────────────
        when (val s = ask) {
            CoachAskState.Idle -> Unit
            CoachAskState.Loading ->
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp),
                        color = Hyle.Accent,
                    )
                    Text("Thinking…", color = Hyle.OnSurfaceDim)
                }
            is CoachAskState.Ready ->
                ResponseCard(title = s.modelFile, body = s.text, withheld = s.withheld)
            is CoachAskState.Error ->
                Column(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, Hyle.Danger, RoundedCornerShape(16.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "Couldn't complete that",
                        color = Hyle.Danger,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(s.message, color = Hyle.OnSurfaceDim)
                    WithheldSection(s.withheld)
                }
        }
    }
}

// ── pieces ──────────────────────────────────────────────────────────────────

@Composable
private fun InsightCard(insight: CoachInsight) {
    val (glyph, color) =
        when (insight.severity) {
            InsightSeverity.WARNING -> "▲" to Hyle.Warning
            InsightSeverity.ADVICE -> "◆" to Hyle.Accent
            InsightSeverity.INFO -> "•" to Hyle.OnSurfaceDim
        }
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Hyle.Surface)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(glyph, color = color, fontWeight = FontWeight.SemiBold)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(plainRegions(insight.title), color = Hyle.OnBackground, fontWeight = FontWeight.SemiBold)
            Text(
                insight.detail,
                color = Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun ResponseCard(title: String, body: String, withheld: List<WithheldFact>) {
    Column(
        Modifier.fillMaxWidth()
            .provenanceGlow(color = Hyle.RadiumGreen, cornerRadiusDp = 16)
            .clip(RoundedCornerShape(16.dp))
            .background(Hyle.Surface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.labelMedium)
        Text(body, color = Hyle.OnBackground, style = MaterialTheme.typography.bodyLarge)
        Text(
            "Written by the model you installed. It can be wrong.",
            color = Hyle.OnSurfaceDim,
            style = MaterialTheme.typography.labelMedium,
        )
        WithheldSection(withheld)
    }
}

/** Collapsible list of what the model wasn't shown: the redaction's withheld facts, with reasons. */
@Composable
private fun WithheldSection(withheld: List<WithheldFact>) {
    if (withheld.isEmpty()) {
        Text(
            "The model saw every fact it could use.",
            color = Hyle.OnSurfaceDim,
            style = MaterialTheme.typography.labelMedium,
        )
        return
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            (if (expanded) "▾ " else "▸ ") + "What the model wasn't shown (${withheld.size})",
            color = Hyle.OnSurfaceDim,
            style = MaterialTheme.typography.labelMedium,
            modifier =
                Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 4.dp),
        )
        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                withheld.forEach { w ->
                    Column(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Hyle.SurfaceVariant)
                            .padding(10.dp)
                    ) {
                        Text(
                            "${w.key} · ${w.privacy}",
                            color = Hyle.OnBackground,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Text(
                            w.reason,
                            color = Hyle.OnSurfaceDim,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectPill(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Text(
        text = label,
        color = if (selected) Hyle.OnBackground else Hyle.OnSurfaceDim,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier =
            Modifier.clip(RoundedCornerShape(20.dp))
                .background(if (selected) accent.copy(alpha = 0.25f) else Hyle.SurfaceVariant)
                .clickable { onClick() }
                .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

private fun intentLabel(intent: CoachIntent): String =
    when (intent) {
        CoachIntent.SESSION_DEBRIEF -> "Debrief"
        CoachIntent.READINESS_EXPLAINER -> "Readiness"
        CoachIntent.INJURY_AWARE_ADVICE -> "Injury-aware"
        CoachIntent.FORM_CUE -> "Form cue"
        CoachIntent.TUNING_SUGGESTION -> "Tuning"
    }
