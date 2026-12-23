package xyz.mdhv.formanalyser.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.data.AppPrefs
import xyz.mdhv.formanalyser.app.sport.MultiChoices
import xyz.mdhv.formanalyser.app.ui.components.SportRow
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.widget.WidgetRefresh

/** The Train tab for someone who does not shoot: pick a sport and start. */
@Composable
fun SportsScreen(sports: List<Sport>) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp).verticalScroll(rememberScrollState())) {
        sports.forEach { SportRow(it) }
    }
}

/** Settings > Sports. Decides what Home, Train and Quick Add offer; nothing recorded is removed. */
@Composable
fun SettingsSportsScreen(prefs: AppPrefs) {
    val sports by prefs.sports.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("What do you train?", style = MaterialTheme.typography.headlineMedium, color = Hyle.OnBackground)
        sports?.let { chosen ->
            MultiChoices(Sport.entries, chosen.toSet(), { it.label }) { sport ->
                val next = Sport.entries.filter { if (it == sport) it !in chosen else it in chosen }
                // The app has nothing to show for no sport at all, so the last one stays.
                if (next.isNotEmpty()) scope.launch {
                    prefs.setSports(next)
                    WidgetRefresh.onAppReady(context)
                }
            }
            Text(
                "This changes what Home offers. Sessions you already recorded stay.",
                color = Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
