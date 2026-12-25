package xyz.mdhv.formanalyser.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.mdhv.formanalyser.app.ai.*
import xyz.mdhv.formanalyser.app.ai.providers.*
import xyz.mdhv.formanalyser.app.sport.Label
import xyz.mdhv.formanalyser.app.sport.QuietButton
import xyz.mdhv.formanalyser.app.ui.theme.*
import xyz.mdhv.formanalyser.coach.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Settings, AI coach. Where the athlete saves a key for an online provider, takes back their
 * agreement to send it facts, installs a model file on this phone, and sets what a model may read.
 * The offline rule coach works without any of this. Which model answers is chosen on the Coach screen.
 *
 * [AiSettings] flows drive the settings. [KeyVault] is not a flow, so [keyVersion] re-reads it after a
 * key is saved or removed.
 */
@Composable
fun AiSettingsScreen() {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember { AiSettings(c) }
    val vault = remember { KeyVault(c) }
    val medical by settings.medicalGrantDefault.collectAsState(initial = false)
    val keepPrivate by settings.keepPrivate.collectAsState(initial = true)
    val allowed by settings.allowedProviders.collectAsState(initial = emptySet())
    var keyVersion by remember { mutableIntStateOf(0) }
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("AI coach", style = MaterialTheme.typography.headlineMedium, color = Hyle.OnBackground)
        Text(
            "Optional. Use your own key with an online provider, or a model file on this phone.",
            color = Hyle.OnSurfaceDim,
        )

        HyleSectionHeader("Online")
        Label(
            "Your keys",
            "A key comes from your own account with the provider, which bills you for what you ask. It is " +
                "stored encrypted on this phone and sent only to that provider.",
        )
        ONLINE.forEach { p ->
            ProviderRow(
                provider = p,
                hasKey = remember(p, keyVersion) { vault.hasKey(p) },
                allowed = p in allowed,
                onSave = { key ->
                    vault.setKey(p, key)
                    keyVersion++
                },
                onRemove = {
                    vault.clearKey(p)
                    keyVersion++
                    scope.launch { settings.setProviderAllowed(p, false) }
                },
                onDisallow = { scope.launch { settings.setProviderAllowed(p, false) } },
                check = { withContext(Dispatchers.IO) { ModelDiscovery.check(p, vault.getKey(p).orEmpty()) } },
            )
        }

        HyleSectionHeader("On this phone")
        PhoneModel(settings)

        HyleSectionHeader("What a model may read")
        ToggleRow("Health facts: readiness, injuries, medication", medical) { scope.launch { settings.setMedicalGrantDefault(it) } }
        ToggleRow("Check-in notes, on this phone only", !keepPrivate) { scope.launch { settings.setKeepPrivate(!it) } }

        Usage(settings)
    }
}

/** One provider: its name and state, opening onto the key field or what a saved key can do. */
@Composable
private fun ProviderRow(
    provider: Provider,
    hasKey: Boolean,
    allowed: Boolean,
    onSave: (String) -> Unit,
    onRemove: () -> Unit,
    onDisallow: () -> Unit,
    check: suspend () -> DiscoveryOutcome,
) {
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var open by rememberSaveable(provider) { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var result by remember(hasKey) { mutableStateOf<DiscoveryOutcome?>(null) }
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { open = !open },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(provider.company, color = Hyle.OnBackground)
            Text(if (hasKey) "Key saved" else "Add a key", color = Hyle.OnSurfaceDim)
        }
        if (open && !hasKey) {
            // Plain remember, not rememberSaveable: saved instance state is written to disk, and a key
            // must not be left lying there.
            var key by remember { mutableStateOf("") }
            OutlinedTextField(
                key,
                { key = it },
                Modifier.fillMaxWidth(),
                label = { Text("API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            )
            Row {
                QuietButton("Save", enabled = key.isNotBlank()) {
                    // A key copied from a wrapped line carries the line break, which no key contains.
                    onSave(key.filterNot { it.isWhitespace() || it.isISOControl() })
                    key = ""
                }
                QuietButton("Get a key from ${provider.company}") {
                    runCatching { uri.openUri(keyPage(provider)) }
                }
            }
        }
        if (open && hasKey) {
            Row {
                QuietButton(if (checking) "Testing…" else "Test the key", enabled = !checking) {
                    checking = true
                    scope.launch {
                        result = check()
                        checking = false
                    }
                }
                QuietButton("Remove", onClick = onRemove)
            }
            when (val r = result) {
                null -> Unit
                is DiscoveryOutcome.Unavailable -> Text("The key didn't work: ${r.error.message}", color = Hyle.Danger)
                is DiscoveryOutcome.Listed -> {
                    val (yes, no) = ModelRegistry.byProvider(provider).partition { it.id in r.ids }
                    if (yes.isNotEmpty()) {
                        Text("The key works with ${yes.joinToString { it.displayName }}.", color = Hyle.OnSurfaceDim)
                    }
                    if (no.isNotEmpty()) {
                        Text("It can't use ${no.joinToString { it.displayName }}.", color = Hyle.OnSurfaceDim)
                    }
                }
            }
            if (allowed) {
                QuietButton("Stop sending facts to ${provider.company}", onClick = onDisallow)
            } else {
                Text(
                    "Crocodyl asks you before the first question goes to ${provider.company}.",
                    color = Hyle.OnSurfaceDim,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun PhoneModel(settings: AiSettings) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val storedPath by settings.onDeviceModelPath.collectAsState(initial = null)
    // Trust the file, not just the preference: a weights file the athlete deleted (or that
    // landed truncated) must read as "not installed", because OnDeviceLlmClient refuses it
    // too. Reporting it as installed would leave them believing local coaching is available
    // while every request fails.
    val path = storedPath?.takeIf { ModelInstall.isInstalled(it) }
    var modelError by rememberSaveable { mutableStateOf<String?>(null) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null)
                scope.launch {
                    // Close the running engine before install() touches disk: the engine holds
                    // the previous weights open, and a replacement must be loaded fresh by the
                    // next ask rather than served stale (see OnDeviceEngineRegistry's KDoc).
                    OnDeviceEngineRegistry.closeActive()
                    val result =
                        withContext(Dispatchers.IO) {
                            runCatching { ModelInstall.install(c, uri) }
                        }
                    val installed = result.getOrNull()
                    if (installed != null) {
                        val previous = path
                        settings.setOnDeviceModelPath(installed)
                        if (previous != null && previous != installed) {
                            withContext(Dispatchers.IO) { ModelInstall.remove(c, previous) }
                        }
                        modelError = null
                    } else {
                        modelError = result.exceptionOrNull()?.message ?: "Model import failed."
                    }
                }
        }
    Label(
        path?.substringAfterLast('/') ?: "No model file",
        "A MediaPipe .task or .bin file, 1 MB to 4 GB. Crocodyl keeps its own copy, and nothing you ask it " +
            "leaves this phone.",
    )
    modelError?.let { Text(it, color = Hyle.Danger) }
    Row {
        QuietButton(if (path == null) "Install a file" else "Replace") { picker.launch(arrayOf("*/*")) }
        if (path != null) {
            QuietButton("Remove") {
                scope.launch {
                    OnDeviceEngineRegistry.closeActive()
                    withContext(Dispatchers.IO) { ModelInstall.remove(c, storedPath) }
                    settings.setOnDeviceModelPath(null)
                }
            }
        }
    }
}

/** What the questions so far cost, as far as the app can tell. Nothing before the first one. */
@Composable
private fun Usage(settings: AiSettings) {
    val scope = rememberCoroutineScope()
    val ledger by settings.usageLedger.collectAsState(initial = UsageLedger(sinceEpochMs = 0L))
    if (ledger.byModelId.isEmpty()) return
    HyleSectionHeader("Use")
    Label(
        "Since ${formatDate(ledger.sinceEpochMs)}",
        "Worked out from the providers' list prices. Your account with each provider shows what you are charged.",
    )
    ledger.byModelId.forEach { (modelId, totals) ->
        val model = ModelRegistry.byId(modelId)
        Text(
            "${model?.shortName() ?: modelId}: ${totals.asks} asked, " +
                "${totals.inputTokens + totals.outputTokens} tokens",
            color = Hyle.OnBackground,
        )
    }
    val aggregate = remember(ledger) { ledger.aggregate() }
    val cost = CostEstimator.format(CostEstimate.Usd(aggregate.knownUsd, aggregate.asOfIso ?: ""))
    Text(
        if (aggregate.unpricedAsks > 0) "About $cost, not counting ${aggregate.unpricedAsks} with no list price"
        else "About $cost",
        color = Hyle.OnBackground,
        fontWeight = FontWeight.SemiBold,
    )
    QuietButton("Start again from zero") { scope.launch { settings.resetUsageLedger() } }
}

private fun formatDate(epochMs: Long): String = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(epochMs))

@Composable
private fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Hyle.OnBackground, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked, onChange)
    }
}

private val ONLINE = listOf(Provider.ANTHROPIC, Provider.OPENAI, Provider.GOOGLE, Provider.DEEPSEEK)

/** Opened in the athlete's browser, never by the app itself. */
private fun keyPage(provider: Provider) =
    when (provider) {
        Provider.ANTHROPIC -> "https://platform.claude.com/settings/keys"
        Provider.OPENAI -> "https://platform.openai.com/api-keys"
        Provider.GOOGLE -> "https://aistudio.google.com/apikey"
        Provider.DEEPSEEK -> "https://platform.deepseek.com/api_keys"
        Provider.ON_DEVICE,
        Provider.OTHER -> error("$provider has no keys")
    }
