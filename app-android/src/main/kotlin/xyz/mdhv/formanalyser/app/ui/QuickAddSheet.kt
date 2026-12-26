package xyz.mdhv.formanalyser.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.ui.components.records
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleListRow

data class QuickAddAction(
    val title: String,
    val subtitle: String,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickAddSheet(
    sports: List<Sport>,
    onSport: (Sport) -> Unit,
    onDismiss: () -> Unit,
    onPractice: () -> Unit,
    onScore: () -> Unit,
    onWellness: () -> Unit,
    onEquipment: () -> Unit,
    onGoal: () -> Unit,
    onPlan: () -> Unit,
    onPlanDay: () -> Unit,
    onEventOrNote: () -> Unit,
    onImport: () -> Unit,
) {
    val actions = buildList {
        sports.filter { it != Sport.ARCHERY }.forEach { sport ->
            add(QuickAddAction(sport.label, sport.records, { onSport(sport) }))
        }
        if (Sport.ARCHERY in sports) {
            add(QuickAddAction("Film your form", "Uses the setup from last time", onPractice))
            add(QuickAddAction("Score a round", "Type arrows, plot them, or photograph the end", onScore))
            add(QuickAddAction("Archery practice", "Time the whole session", { onSport(Sport.ARCHERY) }))
            add(QuickAddAction("Equipment change", "Rig and tuning", onEquipment))
        }
        add(QuickAddAction("Wellness", "Sleep, energy, soreness", onWellness))
        add(QuickAddAction("Water or exercise", "What you drank, and training beside your sport", onWellness))
        add(QuickAddAction("Rest day", "Keeps your rhythm going", onWellness))
        add(QuickAddAction("Goal", "Set a target against your own history", onGoal))
        add(QuickAddAction("Training plan", "What the next weeks are for", onPlan))
        add(QuickAddAction("Practice or competition", "Put a day to come in the calendar", onPlanDay))
        add(QuickAddAction("Event or note", "Travel, a busy week", onEventOrNote))
        add(QuickAddAction("Import", "Bring in a Crocodyl file", onImport))
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Quick Add", color = Hyle.OnBackground)
            actions.forEach { a ->
                HyleListRow(
                    title = a.title,
                    subtitle = a.subtitle,
                    onClick =
                        if (a.enabled)
                            ({
                                a.onClick()
                                onDismiss()
                            })
                        else null,
                )
            }
        }
    }
}
