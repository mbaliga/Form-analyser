package xyz.mdhv.formanalyser.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import xyz.mdhv.formanalyser.app.BuildConfig
import xyz.mdhv.formanalyser.app.domain.CoachAskState
import xyz.mdhv.formanalyser.app.domain.CoachViewModel
import xyz.mdhv.formanalyser.app.sport.Choices
import xyz.mdhv.formanalyser.app.sport.Label
import xyz.mdhv.formanalyser.app.sport.MainButton
import xyz.mdhv.formanalyser.app.sport.QuietButton
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleEmptyState
import xyz.mdhv.formanalyser.app.ui.theme.HyleSectionHeader
import xyz.mdhv.formanalyser.coach.AnswerReport
import xyz.mdhv.formanalyser.coach.CoachInsight
import xyz.mdhv.formanalyser.coach.CoachIntent
import xyz.mdhv.formanalyser.coach.CoachModel
import xyz.mdhv.formanalyser.coach.CostEstimate
import xyz.mdhv.formanalyser.coach.CostEstimator
import xyz.mdhv.formanalyser.coach.InsightSeverity
import xyz.mdhv.formanalyser.coach.ModelKind
import xyz.mdhv.formanalyser.coach.ReportReason
import xyz.mdhv.formanalyser.coach.UsageSnapshot
import xyz.mdhv.formanalyser.coach.WithheldFact

/**
 * The coach surface. The always-on half is [CoachViewModel.insights]: the offline rule coach, ranked
 * WARNING, ADVICE, INFO. The optional half asks a language model over the same facts, online with the
 * athlete's own key or on this phone with a file they installed. Before the first question to an
 * online provider the athlete reads exactly what it will be given and agrees.
 *
 * [onOpenKeySettings] routes to the screen where a key or a model file is added.
 */
@Composable
fun CoachScreen(vm: CoachViewModel, onOpenKeySettings: () -> Unit) {
    LaunchedEffect(Unit) { vm.load() }

    val loaded by vm.loaded.collectAsState()
    val insights by vm.insights.collectAsState()
    val models by vm.models.collectAsState()

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Coach", style = MaterialTheme.typography.headlineMedium, color = Hyle.OnBackground)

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

        if (loaded) {
            HyleSectionHeader("Ask the coach")
            if (models.isEmpty()) {
                Text(
                    "Questions go to an AI model you choose: online with your own key, or on this phone.",
                    color = Hyle.OnSurfaceDim,
                )
                MainButton("Set up a model", onClick = onOpenKeySettings)
            } else {
                AskSection(vm, models, onOpenKeySettings)
            }
        }
    }
}

@Composable
private fun AskSection(vm: CoachViewModel, models: List<CoachModel>, onOpenKeySettings: () -> Unit) {
    val intent by vm.intent.collectAsState()
    val intents by vm.intents.collectAsState()
    val model by vm.model.collectAsState()
    val medicalDefault by vm.medicalDefault.collectAsState()
    val ask by vm.ask.collectAsState()

    // Null until the athlete touches the switch, so the Settings default applies until then.
    var medicalChoice by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val medicalGrant = medicalChoice ?: medicalDefault
    val streaming = ask is CoachAskState.Streaming

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Label(
            "About",
            "Technique appears once a filmed archery session differs from your baseline. Mark eight good shots in a " +
                "session's review to make one.",
        )
        Choices(intents, intent, ::intentLabel) { vm.setIntent(it) }
        Label("Answered by", "An online model sees the facts you agree to send. A model on this phone sends nothing.")
        Choices(models, model, CoachModel::shortName) { vm.setModel(it) }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                Label(
                    "Share health facts",
                    "Today's readiness with its reasons, your injuries, and medication taken in the last four weeks. A model on " +
                        "this phone reads readiness and injuries either way. Life events, moods and your cycle never go online.",
                )
            }
            Switch(checked = medicalGrant, onCheckedChange = { medicalChoice = it })
        }
        if (model.kind == ModelKind.CLOUD && !medicalGrant && intent in HEALTH_QUESTIONS) {
            Text("This question needs your health facts, so the answer will be thin without them.", color = Hyle.OnSurfaceDim)
        }
        // Loading covers the wait for the first word, when there is nothing yet to stop.
        MainButton(
            if (streaming) "Stop" else "Ask",
            Modifier.fillMaxWidth(),
            enabled = ask != CoachAskState.Loading,
        ) {
            if (streaming) vm.cancelAsk() else vm.ask(intent, model, medicalGrant)
        }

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
            is CoachAskState.NeedsKey -> {
                Text("${s.model.displayName} needs a key.", color = Hyle.OnSurfaceDim)
                QuietButton("Add a key", onClick = onOpenKeySettings)
            }
            is CoachAskState.NeedsConsent ->
                ConsentDialog(s, onSend = { vm.allowAndAsk(s) }, onDismiss = vm::clearAsk)
            is CoachAskState.Streaming ->
                Answer(s.model, s.text.ifEmpty { "…" }, s.withheld, footer = null)
            is CoachAskState.Ready ->
                Answer(
                    s.model,
                    s.text,
                    s.withheld,
                    footer = usageFooter(s.model, s.usage),
                    truncated = s.truncated,
                    onReported = { vm.reported() },
                    report = { reason, note ->
                        AnswerReport(reason, note, s.task, s.model.id, BuildConfig.VERSION_NAME, s.text)
                    },
                )
            CoachAskState.Reported ->
                Text(
                    "Answer hidden. Your report is in your mail app, and it goes when you send it.",
                    color = Hyle.OnSurfaceDim,
                )
            is CoachAskState.Error ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("That didn't work", color = Hyle.Danger, fontWeight = FontWeight.SemiBold)
                    Text(s.message, color = Hyle.OnSurfaceDim)
                    if (s.partialText.isNotBlank()) {
                        Text("This much arrived first:", color = Hyle.OnSurfaceDim)
                        Text(s.partialText, color = Hyle.OnBackground)
                    }
                    WithheldSection(s.withheld)
                }
        }
    }
}

private val HEALTH_QUESTIONS = setOf(CoachIntent.READINESS_EXPLAINER, CoachIntent.INJURY_AWARE_ADVICE)

/** Shown once per online provider, before anything is sent to it. The facts are the ones it will get. */
@Composable
private fun ConsentDialog(consent: CoachAskState.NeedsConsent, onSend: () -> Unit, onDismiss: () -> Unit) {
    val company = consent.model.provider.company
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Send these facts to $company?") },
        text = {
            Column(
                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "They go from this phone straight to $company with your key, to write the answer. " +
                        "$company's own terms cover what it keeps. Later questions send your facts as they " +
                        "stand then, without asking again. You can take this back in Settings, AI coach.",
                )
                Text(consent.factsheet, color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onSend) { Text("Send and ask") } },
        dismissButton = { TextButton(onDismiss) { Text("Not now") } },
    )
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

/** One answer, with who wrote it, what they were not told, and a way to report it. */
@Composable
private fun Answer(
    model: CoachModel,
    body: String,
    withheld: List<WithheldFact>,
    footer: String?,
    truncated: Boolean = false,
    onReported: () -> Unit = {},
    report: ((ReportReason, String) -> AnswerReport)? = null,
) {
    var reporting by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SelectionContainer {
            Text(body, color = Hyle.OnBackground, style = MaterialTheme.typography.bodyLarge)
        }
        if (truncated) {
            Text("This answer is incomplete.", color = Hyle.Warning, style = MaterialTheme.typography.labelMedium)
        }
        Text(
            "Written by ${model.shortName()}, an AI model. It can be wrong.",
            color = Hyle.OnSurfaceDim,
            style = MaterialTheme.typography.labelMedium,
        )
        if (footer != null) {
            Text(footer, color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.labelMedium)
        }
        WithheldSection(withheld)
        if (report != null) QuietButton("Report this answer") { reporting = true }
    }
    if (reporting && report != null) {
        ReportDialog(report, onDismiss = { reporting = false }) {
            reporting = false
            onReported()
        }
    }
}

/**
 * Asks what was wrong, then hands a written report to the athlete's mail app. There is no Crocodyl
 * server for it to go to, so nothing leaves until they send that mail.
 */
@Composable
private fun ReportDialog(
    report: (ReportReason, String) -> AnswerReport,
    onDismiss: () -> Unit,
    onHandedOver: () -> Unit,
) {
    val context = LocalContext.current
    var reason by rememberSaveable { mutableStateOf<ReportReason?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    var noMailApp by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("What was wrong?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choices(ReportReason.entries, reason, ReportReason::label) { reason = it }
                OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Anything to add") })
                Text(
                    if (noMailApp) "This phone has no mail app. The report is copied, so you can paste it anywhere."
                    else "Opens a mail to the developer with the answer in it. Read it before you send it.",
                    color = Hyle.OnSurfaceDim,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val written = report(checkNotNull(reason), note)
                    if (SupportMail.open(context, written.subject, written.body)) onHandedOver() else noMailApp = true
                },
                enabled = reason != null && !noMailApp,
            ) {
                Text("Write the mail")
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(if (noMailApp) "Close" else "Cancel") } },
    )
}

/**
 * "1,240 in / 380 out / ~$0.004 (est.)", or the honest equivalent when tokens or price aren't known.
 * [CostEstimator.format] already renders the on-device/"tokens only" cases; this only adds the raw
 * token counts in front when they're known, since the estimator's own output is cost-only.
 */
private fun usageFooter(model: CoachModel, usage: UsageSnapshot?): String {
    val u = usage ?: UsageSnapshot()
    val tokens = when {
        u.inputTokens != null && u.outputTokens != null -> "${u.inputTokens} in / ${u.outputTokens} out"
        u.inputTokens != null -> "${u.inputTokens} in"
        u.outputTokens != null -> "${u.outputTokens} out"
        else -> null
    }
    val estimate = CostEstimator.estimate(model, u)
    val cost = when (estimate) {
        is CostEstimate.Usd -> "${CostEstimator.format(estimate)} (est.)"
        else -> CostEstimator.format(estimate)
    }
    return if (tokens != null) "$tokens tokens / $cost" else cost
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
                            factName(w.key),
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

private fun factName(key: String): String =
    when (key) {
        "medication" -> "Medications"
        "mood" -> "Check-in note"
        "life_event" -> "Life events"
        "cycle" -> "Cycle"
        else -> key
    }

/** "On this phone" for the installed file: the app can't tell which Gemma it holds. */
internal fun CoachModel.shortName(): String = if (kind == ModelKind.ON_DEVICE) "On this phone" else displayName

private fun intentLabel(intent: CoachIntent): String =
    when (intent) {
        CoachIntent.SESSION_DEBRIEF -> "Recent training"
        CoachIntent.READINESS_EXPLAINER -> "Readiness"
        CoachIntent.INJURY_AWARE_ADVICE -> "Training around an injury"
        CoachIntent.FORM_CUE -> "Technique"
        CoachIntent.TUNING_SUGGESTION -> "Bow tuning"
    }
