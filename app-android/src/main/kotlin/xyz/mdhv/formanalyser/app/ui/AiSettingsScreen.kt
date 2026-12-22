package xyz.mdhv.formanalyser.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.mdhv.formanalyser.app.ai.AiSettings
import xyz.mdhv.formanalyser.app.ai.ModelInstall
import xyz.mdhv.formanalyser.app.ai.OnDeviceEngineRegistry
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleSectionHeader

/**
 * Settings → On-device model. Installs or removes a language model file that runs on the phone, and
 * sets what it may be shown. The offline rule coach works without any of this.
 */
@Composable
fun AiSettingsScreen() {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember { AiSettings(c) }
    val medical by settings.medicalGrantDefault.collectAsState(initial = false)
    val keepPrivate by settings.keepPrivate.collectAsState(initial = true)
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
    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("On-device model", style = MaterialTheme.typography.headlineMedium, color = Hyle.OnBackground)
        Text(
            "Optional. Add a language model file and the coach can answer in its own words, on this phone.",
            color = Hyle.OnSurfaceDim,
        )
        HyleSectionHeader("Model")
        Text(path?.substringAfterLast('/') ?: "No model installed", color = Hyle.OnBackground)
        Text(
            "A MediaPipe .task or .bin file, 1 MB to 4 GB. Crocodyl keeps its own copy.",
            color = Hyle.OnSurfaceDim,
            style = MaterialTheme.typography.bodySmall,
        )
        modelError?.let { Text(it, color = Hyle.Danger) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { picker.launch(arrayOf("*/*")) }) {
                Text(if (path == null) "Install model" else "Replace model")
            }
            if (path != null)
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            OnDeviceEngineRegistry.closeActive()
                            withContext(Dispatchers.IO) { ModelInstall.remove(c, storedPath) }
                            settings.setOnDeviceModelPath(null)
                        }
                    }
                ) {
                    Text("Remove")
                }
        }
        HyleSectionHeader("What it may read")
        ToggleRow("Medications", medical) { scope.launch { settings.setMedicalGrantDefault(it) } }
        ToggleRow("Mood notes", !keepPrivate) { scope.launch { settings.setKeepPrivate(!it) } }
    }
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Hyle.OnBackground)
        Switch(checked, onChange)
    }
}
