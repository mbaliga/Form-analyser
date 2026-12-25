package xyz.mdhv.formanalyser.app.sport

import xyz.mdhv.formanalyser.app.ui.DeleteWithQuestion
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import xyz.mdhv.crocodyl.fencing.Bout
import xyz.mdhv.crocodyl.fencing.BoutEventType
import xyz.mdhv.crocodyl.fencing.BoutFormat
import xyz.mdhv.crocodyl.fencing.BoutPhase
import xyz.mdhv.crocodyl.fencing.BoutState
import xyz.mdhv.crocodyl.fencing.Card
import xyz.mdhv.crocodyl.fencing.FencerSide
import xyz.mdhv.crocodyl.fencing.FencingWeapon
import xyz.mdhv.crocodyl.fencing.TouchAction
import xyz.mdhv.crocodyl.fencing.TouchZone
import xyz.mdhv.formanalyser.app.ui.theme.Hyle

@Composable
internal fun FencingTools(vm: SportSessionViewModel, live: LiveSession, lastWeapon: String?) {
    val bout = live.bout
    if (bout == null) BoutSetup(vm, lastWeapon) else BoutScreen(vm, bout)
}

@Composable
private fun BoutSetup(vm: SportSessionViewModel, lastWeapon: String?) {
    var weaponId by rememberSaveable { mutableStateOf(lastWeapon ?: FencingWeapon.FOIL.id) }
    var format by rememberSaveable { mutableStateOf(BoutFormat.POOL) }
    var refereeing by rememberSaveable { mutableStateOf(false) }
    var onLeft by rememberSaveable { mutableStateOf(true) }
    var opponent by rememberSaveable { mutableStateOf("") }
    val weapon = FencingWeapon.fromId(weaponId) ?: FencingWeapon.FOIL

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Label("Weapon", "${weapon.displayName}. Target: ${weapon.targetSummary}. Priority: ${weapon.priorityRule}.")
        Choices(FencingWeapon.entries, weapon, { it.displayName }) { weaponId = it.id }
        Label(
            "Bout",
            "Pool is one period of 3 minutes to 5. Elimination is three periods of 3 minutes to 15; " +
                "sabre breaks when one side reaches 8. Open has no clock limit and no target.",
        )
        Choices(BoutFormat.entries, format, { it.label }) { format = it }
        Label("You are")
        Choices(listOf(false, true), refereeing, { if (it) "Refereeing" else "Fencing" }) { refereeing = it }
        if (!refereeing) {
            Label("Your side of the piste")
            Choices(listOf(true, false), onLeft, { if (it) "Left" else "Right" }) { onLeft = it }
            OutlinedTextField(
                opponent,
                { opponent = it.take(Bout.MAX_NAME) },
                label = { Text("Opponent (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
        }
        MainButton("Start bout", Modifier.fillMaxWidth().padding(top = 12.dp)) {
            val side = if (refereeing) null else if (onLeft) FencerSide.LEFT else FencerSide.RIGHT
            vm.startBout(weapon, format, side, if (refereeing) "" else opponent)
        }
    }
}

private fun nameOf(side: FencerSide, live: LiveBout): String = when {
    live.mySide == null -> if (side == FencerSide.LEFT) "Left" else "Right"
    live.mySide == side -> "You"
    else -> live.opponent.ifBlank { "Opponent" }
}

@Composable
private fun BoutScreen(vm: SportSessionViewModel, live: LiveBout) {
    val bout = live.bout
    val ticking = bout.state(System.currentTimeMillis()).let { it.phase == BoutPhase.FENCING || it.phase == BoutPhase.REST }
    val now = rememberNow(ticking)
    val state = bout.state(now)
    val bell = rememberBell()
    // Rings when time runs out, not again when the screen is reopened on a finished period.
    var rungFor by rememberSaveable(live.id) { mutableStateOf(if (state.periodOver) state.period else 0) }
    LaunchedEffect(state.periodOver, state.period, state.decider) {
        val mark = state.period + if (state.decider) DECIDER_MARK else 0
        if (state.periodOver && rungFor != mark) {
            rungFor = mark
            bell(Bell.STOP)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(phaseLine(state, bout, live, now), color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Side(FencerSide.LEFT, state, live, Modifier.weight(1f), Alignment.Start)
            val remaining = bout.remainingMs(state, now)
            val clock = if (remaining != null) SportSummary.countdown(remaining) else SportSummary.clock(state.watch.elapsedMs(now))
            BigFigure(clock, "Clock $clock", size = 30)
            Side(FencerSide.RIGHT, state, live, Modifier.weight(1f), Alignment.End)
        }
        when (state.phase) {
            BoutPhase.FINISHED -> {
                MainButton("Keep this bout", Modifier.fillMaxWidth(), onClick = vm::closeBout)
            }
            BoutPhase.NEEDS_PRIORITY -> {
                Label("Level at the end of time", "Lots give one fencer priority, then one more minute is fenced. If nobody scores, priority wins.")
                MainButton("Draw lots", Modifier.fillMaxWidth(), onClick = vm::drawPriority)
            }
            else -> Calls(vm, bout, state, live)
        }
        if (state.doubleIgnored) {
            Text("Both hit, but at this score it doesn't count. Fence on.", color = Hyle.OnSurfaceDim)
        }
        if (bout.events.lastOrNull()?.type == BoutEventType.TOUCH) NameTouch(vm, bout)
        CardsAndUndo(vm, bout, state, live)
    }
}

private const val DECIDER_MARK = 100

private fun phaseLine(state: BoutState, bout: Bout, live: LiveBout, now: Long): String {
    val period = when {
        state.decider -> "Priority ${state.priority?.let { nameOf(it, live) } ?: ""}"
        bout.format.periods > 1 -> "Period ${state.period} of ${bout.format.periods}"
        else -> null
    }
    val stage = when (state.phase) {
        BoutPhase.READY -> "Ready"
        BoutPhase.FENCING -> "Fencing"
        BoutPhase.HALTED -> if (state.periodOver) "Period over" else "Halt"
        BoutPhase.REST -> {
            val left = BoutFormat.REST_S * 1000L - (now - (state.restSinceMs ?: now))
            if (left > 0) "Rest ${SportSummary.countdown(left)}" else "Rest is over"
        }
        BoutPhase.NEEDS_PRIORITY -> "Time"
        BoutPhase.FINISHED -> state.winner?.let { w -> nameOf(w, live).let { if (it == "You") "You won" else "$it won" } } ?: "Bout over"
    }
    return listOfNotNull(bout.weapon.displayName, period, stage).joinToString("  /  ")
}

@Composable
private fun Side(side: FencerSide, state: BoutState, live: LiveBout, modifier: Modifier, align: Alignment.Horizontal) {
    val name = nameOf(side, live)
    Column(modifier, horizontalAlignment = align) {
        Text(name, color = Hyle.OnBackground, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        BigFigure(state.score(side).toString(), "$name ${state.score(side)}")
        val cards = state.cards(side)
        if (cards.isNotEmpty()) {
            Text(
                cards.joinToString(" ") { it.name.lowercase().replaceFirstChar(Char::uppercase) },
                color = Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun Calls(vm: SportSessionViewModel, bout: Bout, state: BoutState, live: LiveBout) {
    if (state.phraseOpen) {
        // A touch also stops the clock, so nobody has to press Halt first.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FencerSide.entries.forEach { side ->
                MainButton("${nameOf(side, live)} +1", Modifier.weight(1f)) { vm.bout { now -> touch(side, now) } }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            state.phase == BoutPhase.FENCING ->
                QuietButton("Halt", Modifier.weight(1f)) { vm.bout { now -> halt(now) } }
            state.periodOver -> {
                val label = if (state.decider || state.period >= bout.format.periods) "End of time" else "End period"
                MainButton(label, Modifier.weight(1f)) { vm.bout { now -> endPeriod(now) } }
            }
            state.phraseOpen -> QuietButton("Allez", Modifier.weight(1f)) { vm.bout { now -> allez(now) } }
            else -> MainButton("Allez", Modifier.weight(1f)) { vm.bout { now -> allez(now) } }
        }
        if (state.phraseOpen && bout.weapon.allowsDouble) {
            QuietButton("Both", Modifier.weight(1f)) { vm.bout { now -> double(now) } }
        }
        if (state.phraseOpen) QuietButton("No touch", Modifier.weight(1f)) { vm.bout { now -> noTouch(now) } }
    }
}

/** Optional: scoring never waits for it. */
@Composable
private fun NameTouch(vm: SportSessionViewModel, bout: Bout) {
    val touch = bout.events.last()
    val action = TouchAction.fromId(touch.action)
    val zone = TouchZone.fromId(touch.zone)
    Column(Modifier.padding(top = 8.dp)) {
        Label("How it was scored", "Optional. It builds your picture of which actions score. The phone does not judge the touch.")
        Choices(bout.weapon.actions, action, { it.label }) { chosen ->
            vm.bout { _ -> describeLastTouch(chosen.takeIf { it != action }, zone) }
        }
        Label("Where it landed")
        Choices(bout.weapon.zones, zone, { it.label }) { chosen ->
            vm.bout { _ -> describeLastTouch(action, chosen.takeIf { it != zone }) }
        }
    }
}

@Composable
private fun CardsAndUndo(vm: SportSessionViewModel, bout: Bout, state: BoutState, live: LiveBout) {
    var cardsOpen by rememberSaveable(live.id) { mutableStateOf(false) }
    var leaving by rememberSaveable(live.id) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        QuietButton("Undo", enabled = bout.canUndo) { vm.bout { _ -> undo() } }
        if (state.phase != BoutPhase.FINISHED) {
            QuietButton(if (cardsOpen) "Hide cards" else "Cards") { cardsOpen = !cardsOpen }
            QuietButton("End bout") { leaving = !leaving }
        } else {
            DeleteWithQuestion("this bout", label = "Discard") { vm.dropBout() }
        }
    }
    if (cardsOpen && state.phase != BoutPhase.FINISHED) {
        FencerSide.entries.forEach { side ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(nameOf(side, live), color = Hyle.OnSurfaceDim, modifier = Modifier.weight(1f), maxLines = 1)
                Card.entries.forEach { card ->
                    QuietButton(card.name.lowercase().replaceFirstChar(Char::uppercase)) {
                        vm.bout { now -> card(side, card, now) }
                        cardsOpen = false
                    }
                }
            }
        }
    }
    if (leaving && state.phase != BoutPhase.FINISHED) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (bout.events.isNotEmpty()) QuietButton("Keep as it stands", onClick = vm::closeBout)
            QuietButton("Discard bout", onClick = vm::dropBout)
        }
    }
}
