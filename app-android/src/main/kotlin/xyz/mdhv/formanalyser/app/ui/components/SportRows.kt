package xyz.mdhv.formanalyser.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.SportSessionActivity
import xyz.mdhv.formanalyser.app.ui.theme.Hyle

/** What each sport's session screen records, in a few words. */
val Sport.records: String
    get() = when (this) {
        Sport.ARCHERY -> "Warm-up, shooting and cool-down time"
        Sport.FENCING -> "Foil, épée, sabre / bouts and touches"
        Sport.MUAY_THAI -> "Round timer / techniques and effort"
        Sport.CLIMBING -> "Boulders and routes / attempts and sends"
    }

/** Opens a sport's session screen. A running session says so. */
@Composable
fun SportRow(sport: Sport, running: Boolean = false, detail: String = sport.records) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .clickable(role = Role.Button) { context.startActivity(SportSessionActivity.intent(context, sport)) }
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(sport.label, color = Hyle.OnBackground, style = MaterialTheme.typography.titleLarge)
            Text(
                if (running) "Session under way" else detail,
                color = if (running) Hyle.RadiumGreen else Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(">", color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.titleLarge)
    }
}
