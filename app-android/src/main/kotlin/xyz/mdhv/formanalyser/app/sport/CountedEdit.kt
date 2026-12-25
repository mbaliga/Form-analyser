package xyz.mdhv.formanalyser.app.sport

import xyz.mdhv.crocodyl.session.TouchRecord
import java.util.UUID
import androidx.compose.runtime.remember
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import xyz.mdhv.crocodyl.bouldering.Ascent
import xyz.mdhv.crocodyl.bouldering.ClimbDiscipline
import xyz.mdhv.crocodyl.bouldering.GradeScale
import xyz.mdhv.crocodyl.fencing.BoutFormat
import xyz.mdhv.crocodyl.fencing.FencingWeapon
import xyz.mdhv.crocodyl.muaythai.MuayThaiRoundFocus
import xyz.mdhv.crocodyl.muaythai.Technique
import xyz.mdhv.crocodyl.session.BoutRecord
import xyz.mdhv.crocodyl.session.ClimbRecord
import xyz.mdhv.crocodyl.session.RoundRecord
import xyz.mdhv.crocodyl.session.SessionDocument
import xyz.mdhv.formanalyser.app.ui.theme.HyleStepper

/** What was counted in a session. A wrong tap in any of it can be put right, during and after. */
internal data class Counted(
    val bouts: List<BoutRecord>,
    val rounds: List<RoundRecord>,
    val climbs: List<ClimbRecord>,
) {
    val isEmpty get() = bouts.isEmpty() && rounds.isEmpty() && climbs.isEmpty()
}

internal val LiveSession.counted get() = Counted(bouts, rounds, climbs)
internal val SessionDocument.counted get() = Counted(bouts, rounds, climbs)

/** Rounds taken out were never meant, so they are not missing from the plan either. */
private fun planned(before: Int, had: Int, has: Int) = if (has == 0) 0 else (before - (had - has)).coerceAtLeast(has)

internal fun LiveSession.with(c: Counted) =
    copy(bouts = c.bouts, rounds = c.rounds, climbs = c.climbs, plannedRounds = if (plannedRounds == 0) 0 else planned(plannedRounds, rounds.size, c.rounds.size))

internal fun SessionDocument.with(c: Counted) =
    copy(bouts = c.bouts, rounds = c.rounds, climbs = c.climbs, plannedRounds = if (plannedRounds == 0) 0 else planned(plannedRounds, rounds.size, c.rounds.size))

/** Touches that a lowered score no longer has room for were taps by mistake, and the last ones go first. */
private fun List<TouchRecord>.upTo(mine: Int, theirs: Int): List<TouchRecord> {
    var me = 0
    var them = 0
    return filter { t ->
        val both = t.scorer == "both"
        val forMe = both || t.scorer == "me"
        val forThem = both || t.scorer == "them"
        val fits = (!forMe || me < mine) && (!forThem || them < theirs)
        if (fits && forMe) me++
        if (fits && forThem) them++
        fits
    }
}

/** A corrected score decides who won, unless the bout was stopped before either reached its target. Level stays level, or with whoever had priority. */
internal fun BoutRecord.corrected(mine: Int, theirs: Int): BoutRecord {
    if (mine == myScore && theirs == theirScore) return this
    val target = BoutFormat.fromId(format)?.target
    val won = when {
        winner == null && target != null && maxOf(mine, theirs) < target -> null
        mine == theirs -> winner.takeIf { target != null }
        mine > theirs -> "me"
        else -> "them"
    }
    return copy(myScore = mine, theirScore = theirs, winner = won, touches = touches.upTo(mine, theirs))
}

/** A flash or onsight takes one try, so it goes when there were more. */
internal fun ClimbRecord.corrected(grade: String, attempts: Int, result: String, ascent: Ascent?): ClimbRecord =
    copy(
        grade = grade.trim().ifBlank { this.grade },
        attempts = attempts,
        result = result,
        ascent = ascent?.takeIf { result == "sent" && !(it.firstTry && attempts > 1) }?.id,
    )

private fun <T> List<T>.swap(at: Int, new: T?): List<T> =
    if (new == null) filterIndexed { i, _ -> i != at } else mapIndexed { i, old -> if (i == at) new else old }

/** The counted things as lines. Tapping one opens it to be corrected or removed. */
@Composable
internal fun Records(counted: Counted, canAdd: Boolean = false, onChange: (Counted) -> Unit) {
    if (counted.isEmpty) return
    var bout by rememberSaveable { mutableStateOf<Int?>(null) }
    var round by rememberSaveable { mutableStateOf<Int?>(null) }
    var climb by rememberSaveable { mutableStateOf<Int?>(null) }
    var adding by rememberSaveable { mutableStateOf<String?>(null) }
    Column {
        counted.bouts.forEachIndexed { i, b ->
            val weapon = FencingWeapon.fromId(b.weapon)?.displayName ?: b.weapon
            Fact("$weapon ${b.myScore} : ${b.theirScore}", SportSummary.boutResult(b), Modifier.opens { bout = i })
        }
        counted.rounds.forEachIndexed { i, r ->
            val focus = MuayThaiRoundFocus.entries.firstOrNull { it.id == r.focus }?.label ?: r.focus
            val techniques = r.techniques.mapNotNull { Technique.fromId(it)?.label?.lowercase() }
            val planned = r.plannedS?.takeIf { it > r.workS }?.let { " of ${SportSummary.clock(it * 1000L)}" } ?: ""
            Fact(
                "Round ${i + 1}  ${SportSummary.clock(r.workS * 1000L)}$planned",
                (listOf(focus) + techniques).joinToString(", "),
                Modifier.opens { round = i },
            )
        }
        counted.climbs.forEachIndexed { i, c ->
            Fact(listOfNotNull(c.name, c.grade).joinToString(" "), SportSummary.climbResult(c), Modifier.opens { climb = i })
        }
    }
    // One that was forgotten starts as another of the last one's kind.
    if (canAdd) Row {
        if (counted.bouts.isNotEmpty()) QuietButton("Add a bout") { adding = "bout" }
        if (counted.rounds.isNotEmpty()) QuietButton("Add a round") { adding = "round" }
        if (counted.climbs.isNotEmpty()) QuietButton("Add a climb") { adding = "climb" }
    }
    val stop = { adding = null }
    when (adding) {
        "bout" -> counted.bouts.lastOrNull()?.let { last ->
            val blank = BoutRecord(remember { UUID.randomUUID().toString() }, last.weapon, last.format, last.fenced, 0, 0)
            BoutDialog(blank, stop, adds = true) { new -> new?.let { onChange(counted.copy(bouts = counted.bouts + it)) } }
        }
        "round" -> counted.rounds.lastOrNull()?.let { last ->
            RoundDialog(counted.rounds.size + 1, last.copy(techniques = emptyList()), stop, adds = true) { new ->
                new?.let { onChange(counted.copy(rounds = counted.rounds + it)) }
            }
        }
        "climb" -> counted.climbs.lastOrNull()?.let { last ->
            val blank = last.copy(id = remember { UUID.randomUUID().toString() }, attempts = 1, result = "sent", ascent = null, name = null)
            ClimbDialog(blank, stop, adds = true) { new -> new?.let { onChange(counted.copy(climbs = counted.climbs + it)) } }
        }
    }
    bout?.let { i -> counted.bouts.getOrNull(i)?.let { b ->
        BoutDialog(b, { bout = null }) { onChange(counted.copy(bouts = counted.bouts.swap(i, it))) }
    } }
    round?.let { i -> counted.rounds.getOrNull(i)?.let { r ->
        RoundDialog(i + 1, r, { round = null }) { onChange(counted.copy(rounds = counted.rounds.swap(i, it))) }
    } }
    climb?.let { i -> counted.climbs.getOrNull(i)?.let { c ->
        ClimbDialog(c, { climb = null }) { onChange(counted.copy(climbs = counted.climbs.swap(i, it))) }
    } }
}

private fun Modifier.opens(onClick: () -> Unit) = clickable(onClickLabel = "Correct", onClick = onClick).heightIn(min = 48.dp)

/** Save, or take it out altogether. */
@Composable
private fun CorrectDialog(
    title: String,
    onClose: () -> Unit,
    onRemove: (() -> Unit)?,
    onSave: () -> Unit,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { content() } },
        confirmButton = { QuietButton("Save") { onSave(); onClose() } },
        dismissButton = { onRemove?.let { QuietButton("Remove") { it(); onClose() } } ?: QuietButton("Cancel", onClick = onClose) },
    )
}

@Composable
private fun BoutDialog(b: BoutRecord, onClose: () -> Unit, adds: Boolean = false, onResult: (BoutRecord?) -> Unit) {
    var mine by rememberSaveable { mutableIntStateOf(b.myScore) }
    var theirs by rememberSaveable { mutableIntStateOf(b.theirScore) }
    CorrectDialog(if (adds) "Add a bout" else "Correct this bout", onClose, { onResult(null) }.takeUnless { adds }, { onResult(b.corrected(mine, theirs)) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (b.fenced) "You" else "Left", Modifier.weight(1f))
            HyleStepper(mine, { mine = it }, 0..99)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (b.fenced) b.opponent ?: "Opponent" else "Right", Modifier.weight(1f))
            HyleStepper(theirs, { theirs = it }, 0..99)
        }
    }
}

@Composable
private fun RoundDialog(number: Int, r: RoundRecord, onClose: () -> Unit, adds: Boolean = false, onResult: (RoundRecord?) -> Unit) {
    var focus by rememberSaveable { mutableStateOf(r.focus) }
    var techniques by rememberSaveable { mutableStateOf(r.techniques) }
    CorrectDialog(if (adds) "Add round $number" else "Correct round $number", onClose, { onResult(null) }.takeUnless { adds }, { onResult(r.copy(focus = focus, techniques = techniques)) }) {
        Label("Focus")
        Choices(MuayThaiRoundFocus.entries, MuayThaiRoundFocus.entries.firstOrNull { it.id == focus }, { it.label }) { focus = it.id }
        Label("Worked on")
        MultiChoices(Technique.entries, techniques.mapNotNull(Technique::fromId).toSet(), { it.label }) {
            techniques = if (it.id in techniques) techniques - it.id else techniques + it.id
        }
    }
}

@Composable
private fun ClimbDialog(c: ClimbRecord, onClose: () -> Unit, adds: Boolean = false, onResult: (ClimbRecord?) -> Unit) {
    val discipline = ClimbDiscipline.fromId(c.discipline) ?: ClimbDiscipline.BOULDER
    val scale = GradeScale.fromId(c.gradeSystem) ?: GradeScale.OWN
    var grade by rememberSaveable { mutableStateOf(c.grade) }
    var attempts by rememberSaveable { mutableIntStateOf(c.attempts) }
    var result by rememberSaveable { mutableStateOf(c.result) }
    var ascentId by rememberSaveable { mutableStateOf(c.ascent) }
    CorrectDialog(
        if (adds) "Add a climb" else "Correct this climb", onClose, { onResult(null) }.takeUnless { adds },
        { onResult(c.corrected(grade, attempts, result, Ascent.fromId(ascentId))) },
    ) {
        Label("Grade")
        if (scale == GradeScale.OWN) OutlinedTextField(grade, { grade = it.take(24) }, singleLine = true)
        else GradeStrip(scale, grade) { grade = it }
        Label("Attempts")
        HyleStepper(attempts, { attempts = it }, 1..999)
        Label("Result")
        val results = listOfNotNull("sent", "zone".takeIf { discipline == ClimbDiscipline.BOULDER }, "not_sent")
        Choices(results, result, { if (it == "sent") "Sent" else if (it == "zone") "Zone" else "Not sent" }) { result = it }
        val styles = discipline.ascents.filter { !it.firstTry || attempts == 1 }
        if (result == "sent" && styles.size > 1) {
            Label("How it went")
            Choices(styles, Ascent.fromId(ascentId), { it.label }) { ascentId = it.id }
        }
    }
}
