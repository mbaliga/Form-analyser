package xyz.mdhv.formanalyser.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.SportSessionActivity
import xyz.mdhv.formanalyser.app.sport.SportSummary
import xyz.mdhv.formanalyser.app.domain.HomeViewModel
import xyz.mdhv.formanalyser.app.domain.Practice
import xyz.mdhv.formanalyser.app.ui.components.CrocodylHero
import xyz.mdhv.formanalyser.app.ui.components.EquipmentAtelierCard
import xyz.mdhv.formanalyser.app.ui.components.SportRow
import xyz.mdhv.formanalyser.app.ui.theme.*
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date

@Composable
fun HomeScreen(
    vm: HomeViewModel,
    onStartSession: () -> Unit,
    onScore: () -> Unit,
    onOpenReview: (String) -> Unit,
    onOpenCard: (String) -> Unit,
    onAllPractice: () -> Unit,
    onCalendar: () -> Unit,
    onManageRigs: () -> Unit,
    onLog: () -> Unit,
    onCoach: () -> Unit,
) {
    // Sport sessions run in their own screen, so coming back has to pick up what was saved there.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.load() }
    val sports = vm.sports.collectAsState().value ?: return
    val running by vm.running.collectAsState()
    val recentSport by vm.recentSport.collectAsState()
    val recentRounds by vm.recentRounds.collectAsState()
    val athlete by vm.athlete.collectAsState()
    val activeRig by vm.activeRig.collectAsState()
    val recent by vm.recent.collectAsState()
    val readiness by vm.readiness.collectAsState()
    val streak by vm.streak.collectAsState()
    val coming by vm.coming.collectAsState()
    val openCard by vm.openCard.collectAsState()
    val quiet = readiness?.level == xyz.mdhv.formanalyser.wellness.ReadinessLevel.QUIET
    val readinessLabel =
        when (readiness?.level) {
            xyz.mdhv.formanalyser.wellness.ReadinessLevel.READY -> "Ready to train"
            xyz.mdhv.formanalyser.wellness.ReadinessLevel.CAUTION -> "Something to weigh today"
            xyz.mdhv.formanalyser.wellness.ReadinessLevel.REST_ADVISED -> "Good reasons to go easy"
            else -> if (quiet) "On pause" else "Check in to see readiness"
        }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (Sport.ARCHERY in sports) item {
            val rigName = vm.rigLabel() ?: activeRig?.name ?: "No rig yet"
            CrocodylHero(
                readinessLabel = readinessLabel,
                readinessDetail = readiness?.reasons?.firstOrNull()?.let(::plainRegions)
                    ?: athlete?.club
                    ?: "Log sleep, energy and soreness for a useful training signal.",
                ready = readiness?.level == xyz.mdhv.formanalyser.wellness.ReadinessLevel.READY,
                streak = streak?.length,
                rigName = rigName,
                onManageRigs = onManageRigs,
                onStartSession = onStartSession,
                onScore = onScore,
            )
        }
        else item {
            val reason = readiness?.reasons?.firstOrNull()?.let(::plainRegions)
            Column(Modifier.padding(top = 20.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HomeSectionLabel("CROCODYL  /  ${sports.first().label.uppercase()}")
                Text("Find your rhythm.", style = MaterialTheme.typography.headlineMedium, color = Hyle.OnBackground)
                Text(reason?.let { "$readinessLabel / $it" } ?: readinessLabel, color = Hyle.OnSurfaceDim)
                streak?.length?.takeIf { it > 0 }?.let { Text("$it day rhythm", color = Hyle.OnSurfaceDim) }
            }
        }
        sports.filter { it != Sport.ARCHERY }.forEach { sport ->
            item(sport.id) { SportRow(sport, sport in running) }
        }
        if (coming.isNotEmpty()) {
            item { HomeSectionLabel("COMING UP") }
            items(coming, { it.id }) { plan ->
                HyleListRow(
                    plan.title,
                    subtitle = listOfNotNull(
                        planWhen(plan, LocalDate.now()).replaceFirstChar(Char::uppercase),
                        Sport.fromId(plan.sportId)?.label,
                        plan.place,
                    ).joinToString(" / ") + "  >",
                    onClick = onCalendar,
                )
            }
        }
        item { HomeSectionLabel("YOUR PRACTICE") }
        openCard?.let { card ->
            item("open-card") {
                HyleListRow(
                    card.name,
                    subtitle = if (card.arrows >= card.planned) "Every arrow is in. Finish it to count it  >"
                        else "${card.arrows} of ${card.planned} arrows  >",
                    onClick = { onOpenCard(card.id) },
                )
            }
        }
        item {
            val rows = recent.map { Practice.Filmed(it) } +
                recentSport.map { Practice.Played(it) } +
                recentRounds.map { Practice.Scored(it) }
            if (rows.isEmpty()) {
                Text("Your sessions will show up here.", color = Hyle.OnSurfaceDim)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rows.sortedByDescending { it.atMs }.take(4).forEach { PracticeRow(it, onOpenReview, onOpenCard) }
                    TextButton(onClick = onAllPractice) { Text("All practice  >") }
                }
            }
        }
        if (Sport.ARCHERY in sports) {
            item { SportRow(Sport.ARCHERY, Sport.ARCHERY in running, "Time a whole practice") }
            item { HomeSectionLabel("EQUIPMENT ATELIER") }
            item { EquipmentAtelierCard() }
        }
        item {
            OutlinedButton(onClick = onLog, modifier = Modifier.fillMaxWidth()) {
                Text("+ Log wellness, rest, more")
            }
        }
        item {
            HyleListRow(
                "Coach",
                subtitle = "What your own numbers say",
                onClick = onCoach,
            )
        }
    }
}

/** One session, round or bout, opening what was recorded where there is something to open. */
@Composable
private fun PracticeRow(row: Practice, onOpenReview: (String) -> Unit, onOpenCard: (String) -> Unit, dated: Boolean = false) {
    val context = LocalContext.current
    val day = if (dated) DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(row.atMs)) else null
    when (row) {
        is Practice.Filmed -> HyleListRow(
            "Session · ${row.session.distanceMeters} m",
            subtitle = listOfNotNull(day, "Review session  >").joinToString(" / "),
            onClick = { onOpenReview(row.session.id) },
        )
        is Practice.Scored -> HyleListRow(
            row.round.name,
            subtitle = listOfNotNull(day, "${row.round.total} points", "${row.round.arrows} arrows").joinToString(" / "),
            onClick = { onOpenCard(row.round.id) },
        )
        is Practice.Played -> HyleListRow(
            row.session.summary,
            subtitle = listOfNotNull(
                day,
                Sport.fromId(row.session.sportId)?.label,
                SportSummary.minutes(row.session.durationSeconds),
            ).joinToString(" / "),
            onClick = Sport.fromId(row.session.sportId)?.let { sport ->
                { context.startActivity(SportSessionActivity.intent(context, sport, row.session.id)) }
            },
        )
    }
}

/** Everything ever recorded, so nothing is out of reach once newer things push it off Home. */
@Composable
fun PracticeScreen(vm: HomeViewModel, onOpenReview: (String) -> Unit, onOpenCard: (String) -> Unit) {
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.loadPractice() }
    val rows = vm.practice.collectAsState().value ?: return
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (rows.isEmpty()) item { Text("Your sessions will show up here.", color = Hyle.OnSurfaceDim) }
        items(rows) { PracticeRow(it, onOpenReview, onOpenCard, dated = true) }
    }
}

@Composable
private fun HomeSectionLabel(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.labelMedium,
        color = Hyle.RadiumGreen,
        letterSpacing = 1.5.sp,
    )
}
