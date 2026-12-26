package xyz.mdhv.formanalyser.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.WeekFields
import java.util.Locale
import xyz.mdhv.crocodyl.session.Sport
import xyz.mdhv.formanalyser.app.domain.CalendarViewModel
import xyz.mdhv.formanalyser.app.domain.PlanViewModel
import xyz.mdhv.formanalyser.app.sport.Label
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.HyleSegmented
import xyz.mdhv.formanalyser.wellness.LoadRatio
import xyz.mdhv.formanalyser.wellness.WellnessConstants

private const val NEW = "new"

/** Calendar tab (Phase 2 §E): month grid + streak strip, with a Load view toggle. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarScreen(vm: CalendarViewModel, planVm: PlanViewModel, onForm: (String) -> Unit, onLog: () -> Unit) {
    // Sport sessions run in their own screen and a night can pass, so coming back reads it all again.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        vm.load()
        planVm.load()
    }
    val plans by planVm.plans.collectAsState()
    val asked by planVm.asked.collectAsState()
    // The id of the plan being changed, NEW for a new one, or null.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    // A plan that is open is finished first, so that nothing typed is lost.
    LaunchedEffect(asked, editing) {
        if (asked && editing == null) {
            editing = NEW
            planVm.started()
        }
    }
    val month by vm.month.collectAsState()
    val marks by vm.marks.collectAsState()
    val streak by vm.streak.collectAsState()
    val loads by vm.loads.collectAsState()
    val acwr by vm.acwr.collectAsState()
    val srpeAcwr by vm.srpeAcwr.collectAsState()
    var view by rememberSaveable { mutableStateOf("Calendar") }

    val known = plans
    if (editing != null && known != null) {
        val old = known.all.firstOrNull { it.id == editing }
        fun close() { editing = null }
        BackHandler(onBack = ::close)
        Column(
            Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            key(editing) { PlanForm(
                old,
                firstDay = maxOf(picked?.let(LocalDate::parse) ?: known.today, known.today),
                sports = known.sports.ifEmpty { Sport.entries },
                onSave = { draft -> planVm.save(draft, old, ::close) },
                onDelete = { laterToo -> old?.let { planVm.delete(it, laterToo, ::close) } },
                onClose = ::close,
                onForm = { old?.let { onForm(it.id) } },
            ) }
        }
        return
    }

    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                month.format(DateTimeFormatter.ofPattern("LLLL yyyy")),
                style = MaterialTheme.typography.headlineMedium,
                color = Hyle.OnBackground,
            )
            HyleSegmented(listOf("Calendar", "Load"), view, { it }) { view = it }
        }

        // Streak strip
        streak?.let { s ->
            val frozen = marks[LocalDate.now()]?.hiatus == true
            Text(
                buildString {
                    append("Streak ${s.length}")
                    if (s.patchedCount > 0) append("  ~${s.patchedCount}")
                    if (frozen) append("  · frozen")
                    if (s.provisionalToday) append("  · today counts")
                },
                color = if (frozen) Hyle.OnSurfaceDim else Hyle.RadiumGreen,
            )
            StreakStrip(marks)
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { vm.setMonth(month.minusMonths(1)) }) { Text("← prev") }
            TextButton(onClick = { vm.setMonth(month.plusMonths(1)) }) { Text("next →") }
            TextButton(onClick = onLog) { Text("+ Log") }
            // A tap before the plans are read still counts: the form opens as soon as they are.
            TextButton(onClick = { editing = NEW }) { Text("+ Plan") }
        }

        if (view == "Calendar") {
            MonthGrid(monthDays(month.atDay(1)), marks, known) { picked = it.toString() }
            picked?.let(LocalDate::parse)?.takeIf { YearMonth.from(it) == month }?.let { day ->
                Text(
                    day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)) + "  /  " + dayText(marks[day]),
                    color = Hyle.OnBackground,
                )
                known?.on(day)?.forEach { plan -> PlanRow(plan, known.today) { editing = it.id } }
            }
            Text(
                "● training   ◇ planned   ◆ competition   ◦ rest   · check-in   ✦ event   ░ hiatus",
                color = Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.labelMedium,
            )
            known?.let { ComingUp(it) { plan -> editing = plan.id } }
        } else {
            LoadView(
                loads,
                acwr?.let { if (it.warmupComplete) it.latest?.acwr else null },
                acwr,
                srpeAcwr?.let { if (it.warmupComplete) it.latest?.acwr else null },
                srpeAcwr,
            )
        }
    }
}

/** Seven explicit day glyphs make the streak understandable without relying on a number alone. */
@Composable
private fun StreakStrip(marks: Map<LocalDate, xyz.mdhv.formanalyser.app.domain.DayMarks>) {
    val today = LocalDate.now()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Last 7 days", color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.labelMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (6 downTo 0).forEach { age ->
                val date = today.minusDays(age.toLong())
                val mark = marks[date]
                val (glyph, meaning, color) = when {
                    mark?.hiatus == true -> Triple("░", "hiatus", Hyle.OnSurfaceDim)
                    mark?.session == true -> Triple("●", "training", Hyle.RadiumGreen)
                    mark?.rest == true -> Triple("◦", "rest", Hyle.OnSurfaceDim)
                    mark?.checkin == true -> Triple("·", "check-in", Hyle.Accent)
                    else -> Triple("○", "no logged activity", Hyle.OnSurfaceDim)
                }
                Column(
                    Modifier.weight(1f).semantics {
                        contentDescription = "$date, $meaning"
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        date.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, Locale.getDefault()),
                        color = Hyle.OnSurfaceDim,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Box(
                        Modifier.fillMaxWidth().height(30.dp).clip(RoundedCornerShape(8.dp))
                            .background(if (date == today) Hyle.Surface else Hyle.Background),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(glyph, color = color, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

private fun dayText(m: xyz.mdhv.formanalyser.app.domain.DayMarks?): String =
    listOfNotNull(
        "session".takeIf { m?.sport == true },
        m?.exercise?.joinToString(", ")?.ifEmpty { null },
        "rest day".takeIf { m?.rest == true },
        "check-in".takeIf { m?.checkin == true },
        m?.events?.joinToString(", ")?.ifEmpty { null },
        "on pause".takeIf { m?.hiatus == true },
    ).joinToString(", ").ifEmpty { "nothing logged" }

/** The first day of the week where this phone is set, as the weekly numbers use it. */
private fun weekStart(): DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek

private fun monthDays(first: LocalDate): List<LocalDate?> {
    val month = first.month
    val lead = (first.dayOfWeek.value - weekStart().value + 7) % 7
    val days = mutableListOf<LocalDate?>()
    repeat(lead) { days.add(null) }
    var d = first
    while (d.month == month) {
        days.add(d)
        d = d.plusDays(1)
    }
    return days
}

@Composable
private fun MonthGrid(
    days: List<LocalDate?>,
    marks: Map<LocalDate, xyz.mdhv.formanalyser.app.domain.DayMarks>,
    plans: PlanViewModel.Plans?,
    onDay: (LocalDate) -> Unit,
) {
    val today = LocalDate.now()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            (0L..6L).map(weekStart()::plus).forEach {
                Text(
                    it.name.take(1),
                    color = Hyle.OnSurfaceDim,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        days.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                week.forEach { d ->
                    val planned = d?.let { plans?.on(it) }.orEmpty()
                    Box(
                        Modifier.weight(1f)
                            .height(52.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .then(
                                if (d == null) Modifier
                                else Modifier.clickable { onDay(d) }.semantics { contentDescription =
                                        (listOf("$d", dayText(marks[d])) + planned.map { "planned: ${it.title}" }).joinToString(", ")
                                }
                            )
                            .background(
                                when {
                                    d == null -> Hyle.Background
                                    marks[d]?.hiatus == true ->
                                        Hyle.SurfaceVariant.copy(alpha = 0.6f)
                                    d == today -> Hyle.Surface
                                    else -> Hyle.Background
                                }
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (d != null) {
                            val m = marks[d]
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    "${d.dayOfMonth}",
                                    color = if (d == today) Hyle.Accent else Hyle.OnBackground,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                Text(
                                    buildString {
                                        if (m?.session == true) append("●")
                                        if (planned.any { it.isCompetition }) append("◆")
                                        // A practice that was done shows as done.
                                        else if (plans?.open(d) == true) append("◇")
                                        if (m?.rest == true) append("◦")
                                        if (m?.checkin == true) append("·")
                                        if (m?.event == true) append("✦")
                                    },
                                    color = Hyle.RadiumGreen,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }
                }
                // pad the final short week
                repeat(7 - week.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun LoadView(
    loads: List<xyz.mdhv.formanalyser.wellness.DailyLoad>,
    latestAcwr: Double?,
    arrows: xyz.mdhv.formanalyser.wellness.AcwrSeries?,
    latestSrpeAcwr: Double?,
    effort: xyz.mdhv.formanalyser.wellness.AcwrSeries?,
) {
    // Without a bow there are no arrows to wait for, so the count follows effort instead.
    val shoots = loads.any { it.shotLoad > 0 || !it.complete }
    val leading = if (shoots) arrows else effort
    if (leading?.warmupComplete != true) {
        Label(
            "Learning your usual training: ${leading?.warmupDaysElapsed ?: 0} of ${WellnessConstants.WARMUP_DAYS} days",
            if (shoots) "It compares arrows with your bow's weight. A round shot with a bow of unknown weight starts the count again."
            else "It compares how hard and how long you train. A session without an effort rating starts the count again, " +
                "because leaving it out would make the next ones look like a jump.",
        )
    } else if (shoots) {
        Text(
            latestAcwr?.let(LoadRatio::phrase) ?: "No arrows to compare yet",
            color = Hyle.OnBackground,
        )
    }
    // Weekly bars: shot-load summed per ISO week, last 8 weeks.
    val firstDay = WeekFields.of(Locale.getDefault()).dayOfWeek()
    val thisWeek = LocalDate.now().with(firstDay, 1)
    val firstWeek = loads.minOfOrNull { it.date }?.with(firstDay, 1)
    // A week off is an empty bar, not a missing one.
    val weekly = if (firstWeek == null) emptyList() else
        generateSequence(maxOf(firstWeek, thisWeek.minusWeeks(7))) { it.plusWeeks(1) }.takeWhile { !it.isAfter(thisWeek) }.map { week ->
            val wk = loads.filter { !it.date.isBefore(week) && it.date.isBefore(week.plusWeeks(1)) }
            WeeklyLoad(
                shotLoad = wk.sumOf { it.shotLoad },
                srpeLoad = wk.sumOf { it.srpeLoad },
                incompleteShotLoad = wk.any { !it.complete },
            )
        }.toList()
    if (weekly.isEmpty()) {
        Text("Your training weeks will show up here.", color = Hyle.OnSurfaceDim)
        return
    }
    if (shoots) LoadLane(
        weekly = weekly,
        value = { it.shotLoad },
        color = Hyle.Accent,
        hollow = { it.incompleteShotLoad },
        title = "Weekly shot load (arrows × kg). Hollow = missing poundage.",
    )
    // The sRPE secondary lane's ratio (Acwr.computeSrpe): a strain read the shot-load ratio cannot
    // see -- a long, gruelling holds/SPT session adds no arrows. Shown only once its own warm-up
    // is complete, so an immature ratio is never presented as a verdict.
    latestSrpeAcwr?.let {
        Text(
            LoadRatio.phrase(it) + ", by effort and time",
            color = Hyle.OnBackground,
        )
    }
    LoadLane(
        weekly = weekly,
        value = { it.srpeLoad },
        color = Hyle.RadiumGreen,
        hollow = { false },
        title = "Weekly effort: minutes × how hard it felt, every sport.",
    )
    if (weekly.all { it.srpeLoad == 0.0 }) {
        Text(
            "This fills in when you rate how hard a session was.",
            color = Hyle.OnSurfaceDim,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

private data class WeeklyLoad(
    val shotLoad: Double,
    val srpeLoad: Double,
    val incompleteShotLoad: Boolean,
)

@Composable
private fun LoadLane(
    weekly: List<WeeklyLoad>,
    value: (WeeklyLoad) -> Double,
    color: Color,
    hollow: (WeeklyLoad) -> Boolean,
    title: String,
) {
    val maxLoad = weekly.maxOf { value(it) }.coerceAtLeast(1.0)
    Canvas(Modifier.fillMaxWidth().height(140.dp)) {
        val n = weekly.size
        val barW = size.width / (n * 1.5f)
        weekly.forEachIndexed { i, load ->
            val h = (value(load) / maxLoad * size.height).toFloat()
            val x = i * size.width / n + (size.width / n - barW) / 2
            drawRect(
                color = if (hollow(load)) Hyle.SurfaceVariant else color,
                topLeft = Offset(x, size.height - h),
                size = androidx.compose.ui.geometry.Size(barW, h),
            )
        }
    }
    Text(title, color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.labelMedium)
}
