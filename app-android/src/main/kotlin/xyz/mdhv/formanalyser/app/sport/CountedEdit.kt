package xyz.mdhv.formanalyser.app.sport

import xyz.mdhv.crocodyl.session.Sport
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
import xyz.mdhv.crocodyl.session.MovementReview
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

/** A film carries its climb's name and grade, so a corrected grade reaches it too. */
private fun List<MovementReview>.renamed(before: List<ClimbRecord>, after: List<ClimbRecord>): List<MovementReview> {
    val names = after.mapNotNull { it.filmLabel() }.toSet()
    val new = before.mapNotNull { old ->
        val was = old.filmLabel()?.takeIf { it !in names }
        val now = after.firstOrNull { it.id == old.id }?.filmLabel()
        if (was != null && now != null) was to now else null
    }.toMap()
    return if (new.isEmpty()) this else map { r -> new[r.label]?.let { r.copy(label = it) } ?: r }
}

private fun ClimbRecord.filmLabel() = filmLabel(name, grade)

internal fun LiveSession.with(c: Counted) =
    copy(bouts = c.bouts, rounds = c.rounds, climbs = c.climbs, reviews = reviews.renamed(climbs, c.climbs), plannedRounds = if (plannedRounds == 0) 0 else planned(plannedRounds, rounds.size, c.rounds.size))

internal fun SessionDocument.with(c: Counted) =
    copy(bouts = c.bouts, rounds = c.rounds, climbs = c.climbs, reviews = reviews.renamed(climbs, c.climbs), plannedRounds = if (plannedRounds == 0) 0 else planned(plannedRounds, rounds.size, c.rounds.size))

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

/** A corrected score decides who won, unless the bout was not [decided]: stopped before either reached its target. Level stays level, or with whoever had priority. */
internal fun BoutRecord.corrected(mine: Int, theirs: Int, decided: Boolean = winner != null): BoutRecord {
    if (mine == myScore && theirs == theirScore && (mine == theirs || decided == (winner != null))) return this
    val target = BoutFormat.fromId(format)?.target
    val won = when {
        !decided && target != null && maxOf(mine, theirs) < target -> null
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

/** One that was forgotten starts as another of the last one's kind. */
private fun Counted.newBout(): BoutRecord {
    val last = bouts.lastOrNull()
    return BoutRecord(
        UUID.randomUUID().toString(), last?.weapon ?: FencingWeapon.entries.first().id, last?.format ?: BoutFormat.POOL.id,
        last?.fenced ?: true, 0, 0,
    )
}

private fun Counted.newRound() =
    RoundRecord(rounds.lastOrNull()?.focus ?: MuayThaiRoundFocus.entries.first().id, rounds.lastOrNull()?.workS ?: 180, rounds.lastOrNull()?.restS ?: 60)

private fun Counted.newClimb(): ClimbRecord {
    val last = climbs.lastOrNull()
    val discipline = ClimbDiscipline.fromId(last?.discipline) ?: ClimbDiscipline.BOULDER
    return ClimbRecord(
        UUID.randomUUID().toString(), discipline.id, last?.gradeSystem ?: discipline.gradeScales.first().id, last?.grade.orEmpty(), result = "sent",
    )
}

/** The counted things as lines. Tapping one opens it to be corrected or removed. */
@Composable
internal fun Records(counted: Counted, addsTo: Sport? = null, onChange: (Counted) -> Unit) {
    if (counted.isEmpty && addsTo == null) return
    var bout by rememberSaveable { mutableStateOf<Int?>(null) }
    var round by rememberSaveable { mutableStateOf<Int?>(null) }
    var climb by rememberSaveable { mutableStateOf<Int?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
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
    val close = { adding = false }
    when (addsTo) {
        Sport.FENCING -> {
            QuietButton("Add a bout") { adding = true }
            if (adding) BoutDialog(counted.newBout(), close, adds = true) { new ->
                new?.let { onChange(counted.copy(bouts = counted.bouts + it)) }
            }
        }
        Sport.MUAY_THAI -> {
            QuietButton("Add a round") { adding = true }
            if (adding) RoundDialog(counted.rounds.size + 1, counted.newRound(), close, adds = true) { new ->
                new?.let { onChange(counted.copy(rounds = counted.rounds + it)) }
            }
        }
        Sport.CLIMBING -> {
            QuietButton("Add a climb") { adding = true }
            if (adding) ClimbDialog(counted.newClimb(), close, adds = true) { new ->
                new?.let { onChange(counted.copy(climbs = counted.climbs + it)) }
            }
        }
        else -> Unit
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
    canSave: Boolean = true,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { content() } },
        confirmButton = { QuietButton("Save", enabled = canSave) { onSave(); onClose() } },
        dismissButton = { onRemove?.let { QuietButton("Remove") { it(); onClose() } } ?: QuietButton("Cancel", onClick = onClose) },
    )
}

@Composable
private fun BoutDialog(b: BoutRecord, onClose: () -> Unit, adds: Boolean = false, onResult: (BoutRecord?) -> Unit) {
    var mine by rememberSaveable { mutableIntStateOf(b.myScore) }
    var theirs by rememberSaveable { mutableIntStateOf(b.theirScore) }
    var weapon by rememberSaveable { mutableStateOf(b.weapon) }
    var format by rememberSaveable { mutableStateOf(b.format) }
    var decided by rememberSaveable { mutableStateOf(adds || b.winner != null) }
    val target = BoutFormat.fromId(format)?.target
    CorrectDialog(
        if (adds) "Add a bout" else "Correct this bout", onClose, { onResult(null) }.takeUnless { adds },
        { onResult(b.copy(weapon = weapon, format = format).corrected(mine, theirs, decided)) },
    ) {
        if (adds) {
            Choices(FencingWeapon.entries, FencingWeapon.fromId(weapon), { it.displayName }) { weapon = it.id }
            Choices(BoutFormat.entries, BoutFormat.fromId(format), { it.label }) { format = it.id }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (b.fenced) "You" else "Left", Modifier.weight(1f))
            HyleStepper(mine, { mine = it }, 0..99)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (b.fenced) b.opponent ?: "Opponent" else "Right", Modifier.weight(1f))
            HyleStepper(theirs, { theirs = it }, 0..99)
        }
        if (target != null && mine != theirs && maxOf(mine, theirs) < target) {
            Label("How it ended")
            Choices(listOf(true, false), decided, { if (it) "Time ran out" else "Stopped early" }) { decided = it }
        }
    }
}

@Composable
private fun RoundDialog(number: Int, r: RoundRecord, onClose: () -> Unit, adds: Boolean = false, onResult: (RoundRecord?) -> Unit) {
    var focus by rememberSaveable { mutableStateOf(r.focus) }
    var techniques by rememberSaveable { mutableStateOf(r.techniques) }
    var workS by rememberSaveable { mutableIntStateOf(r.workS) }
    CorrectDialog(
        if (adds) "Add round $number" else "Correct round $number", onClose, { onResult(null) }.takeUnless { adds },
        { onResult(r.copy(focus = focus, techniques = techniques, workS = workS)) },
    ) {
        if (adds) {
            Label("Length")
            HyleStepper(workS, { workS = it }, 30..900, step = 30, suffix = " s")
        }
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
    var disciplineId by rememberSaveable { mutableStateOf(c.discipline) }
    var scaleId by rememberSaveable { mutableStateOf(c.gradeSystem) }
    val discipline = ClimbDiscipline.fromId(disciplineId) ?: ClimbDiscipline.BOULDER
    val scale = GradeScale.fromId(scaleId)?.takeIf { !adds || it in discipline.gradeScales } ?: if (adds) discipline.gradeScales.first() else GradeScale.OWN
    var grade by rememberSaveable { mutableStateOf(c.grade) }
    var attempts by rememberSaveable { mutableIntStateOf(c.attempts) }
    var result by rememberSaveable { mutableStateOf(c.result) }
    var ascentId by rememberSaveable { mutableStateOf(c.ascent) }
    CorrectDialog(
        if (adds) "Add a climb" else "Correct this climb", onClose, { onResult(null) }.takeUnless { adds },
        { onResult(c.copy(discipline = discipline.id, gradeSystem = scale.id).corrected(grade, attempts, result, Ascent.fromId(ascentId))) },
        canSave = !adds || (if (scale == GradeScale.OWN) grade.isNotBlank() else scale.rank(grade) != null),
    ) {
        if (adds) {
            Choices(ClimbDiscipline.entries, discipline, { it.label }) { disciplineId = it.id }
            Choices(discipline.gradeScales, scale, { it.label }) {
                if (it != scale) grade = ""
                scaleId = it.id
            }
        }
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
