package xyz.mdhv.formanalyser.app.sport

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import xyz.mdhv.crocodyl.muaythai.MuayThaiRoundFocus
import xyz.mdhv.crocodyl.muaythai.RoundCue
import xyz.mdhv.crocodyl.muaythai.RoundPhase
import xyz.mdhv.crocodyl.muaythai.RoundPlan
import xyz.mdhv.crocodyl.muaythai.Technique
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleStepper

@Composable
internal fun MuayThaiTools(vm: SportSessionViewModel, live: LiveSession) {
    val rounds = live.timer
    if (rounds == null) RoundSetup(vm) else RoundScreen(vm, rounds)
}

@Composable
private fun RoundSetup(vm: SportSessionViewModel) {
    var preset by rememberSaveable { mutableIntStateOf(0) }
    var count by rememberSaveable { mutableIntStateOf(3) }
    var workS by rememberSaveable { mutableIntStateOf(180) }
    var restS by rememberSaveable { mutableIntStateOf(60) }
    var focus by rememberSaveable { mutableStateOf(MuayThaiRoundFocus.SHADOWBOXING) }
    val own = RoundPlan.PRESETS.size

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Label("Rounds × minutes / rest", "A bell marks the start, the last 10 seconds and the end of each round. Keep this screen open to hear it.")
        Choices((0..own).toList(), preset, { if (it == own) "Your own" else RoundPlan.PRESETS[it].label }) { preset = it }
        if (preset == own) {
            Label("Rounds")
            HyleStepper(count, { count = it }, 1..RoundPlan.MAX_ROUNDS)
            Label("Round length")
            HyleStepper(workS, { workS = it }, 30..900, step = 30, suffix = " s")
            Label("Rest")
            HyleStepper(restS, { restS = it }, 0..300, step = 15, suffix = " s")
        }
        Label("Working on")
        Choices(MuayThaiRoundFocus.entries, focus, { it.label }) { focus = it }
        MainButton("Start rounds", Modifier.fillMaxWidth().padding(top = 12.dp)) {
            vm.startRounds(if (preset == own) RoundPlan(count, workS, restS) else RoundPlan.PRESETS[preset], focus)
        }
    }
}

@Composable
private fun RoundScreen(vm: SportSessionViewModel, rounds: LiveRounds) {
    val timer = rounds.timer
    val now = rememberNow(timer.watch.isRunning)
    val moment = timer.moment(now)
    val bell = rememberBell()
    LaunchedEffect(timer) {
        // Starts from this moment, so reopening the screen never plays a bell from the past.
        var heard = timer.watch.elapsedMs(System.currentTimeMillis())
        while (timer.watch.isRunning) {
            delay(100)
            val at = timer.watch.elapsedMs(System.currentTimeMillis())
            when (timer.cueBetween(heard, at)) {
                RoundCue.START -> bell(Bell.START)
                RoundCue.WARNING -> bell(Bell.WARNING)
                RoundCue.STOP, RoundCue.DONE -> bell(Bell.STOP)
                null -> Unit
            }
            heard = at
        }
    }

    val stage = when (moment.phase) {
        RoundPhase.GET_READY -> "Get ready"
        RoundPhase.WORK -> rounds.focusOf(moment.round).label
        RoundPhase.REST -> "Rest"
        RoundPhase.DONE -> "Rounds done"
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Round ${moment.round} of ${timer.plan.rounds}  /  $stage", color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.bodyLarge)
        if (moment.phase != RoundPhase.DONE) {
            val left = SportSummary.countdown(moment.remainingMs)
            BigFigure(left, "$stage, $left left", size = 96)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MainButton(if (timer.watch.isRunning) "Pause" else "Resume", Modifier.weight(1f), onClick = vm::toggleTimer)
                QuietButton("Skip", Modifier.weight(1f)) {
                    // The jump lands past the bell that belongs there.
                    val at = System.currentTimeMillis()
                    bell(if (timer.skip(at).moment(at).phase == RoundPhase.WORK) Bell.START else Bell.STOP)
                    vm.skipPhase()
                }
                QuietButton("Stop", Modifier.weight(1f), onClick = vm::closeRounds)
            }
        } else {
            MainButton("Keep these rounds", Modifier.fillMaxWidth(), onClick = vm::closeRounds)
        }
        Column(Modifier.fillMaxWidth()) {
            if (moment.phase != RoundPhase.GET_READY) {
                Label("Round ${moment.round} was", "Tap what you worked on. This is your own note; nothing is counted from video.")
                val chosen = rounds.techniques[moment.round].orEmpty().mapNotNull(Technique::fromId).toSet()
                MultiChoices(Technique.entries, chosen, { it.label }) { vm.toggleTechnique(moment.round, it) }
            }
            if (moment.phase == RoundPhase.REST && moment.round < timer.plan.rounds) {
                Label("Next round")
                Choices(MuayThaiRoundFocus.entries, rounds.focusOf(moment.round + 1), { it.label }) {
                    vm.setRoundFocus(moment.round + 1, it)
                }
            }
        }
    }
}
