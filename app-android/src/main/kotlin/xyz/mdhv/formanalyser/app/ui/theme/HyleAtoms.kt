package xyz.mdhv.formanalyser.app.ui.theme

import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** A labelled segmented single-select control (identity = position + label, not hue). */
@Composable
fun <T> HyleSegmented(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Hyle.SurfaceVariant),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { opt ->
            val isSel = opt == selected
            Text(
                text = label(opt),
                color = if (isSel) Hyle.OnBackground else Hyle.OnSurfaceDim,
                fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isSel) Hyle.Accent.copy(alpha = 0.25f) else Hyle.SurfaceVariant)
                    .selectable(selected = isSel, role = Role.RadioButton) { onSelect(opt) }
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A stepper with 48dp targets. Value shown between −/+. */
@Composable
fun HyleStepper(
    value: Int,
    onChange: (Int) -> Unit,
    range: IntRange,
    modifier: Modifier = Modifier,
    step: Int = 1,
    suffix: String = "",
) {
    var typed by rememberSaveable { mutableStateOf<String?>(null) }
    typed?.let { text ->
        val number = text.toIntOrNull()?.takeIf { it in range }
        AlertDialog(
            onDismissRequest = { typed = null },
            text = {
                OutlinedTextField(
                    text,
                    { typed = it.filter(Char::isDigit).take(range.last.toString().length) },
                    label = { Text("${range.first} to ${range.last}$suffix") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = { number?.let(onChange); typed = null }, enabled = number != null) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { typed = null }) { Text("Cancel") } },
        )
    }
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IconButton(onClick = { if (value > range.first) onChange((value - step).coerceAtLeast(range.first)) }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Filled.Remove, contentDescription = "Decrease", tint = Hyle.Accent)
        }
        Text(
            "$value$suffix",
            color = Hyle.OnBackground,
            style = MaterialTheme.typography.titleLarge,
            // Steps bigger than one skip numbers, so the exact one can be typed.
            modifier = if (step == 1) Modifier else Modifier.clickable(onClickLabel = "Type it") { typed = value.toString() },
        )
        IconButton(onClick = { if (value < range.last) onChange((value + step).coerceAtMost(range.last)) }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Filled.Add, contentDescription = "Increase", tint = Hyle.Accent)
        }
    }
}

@Composable
fun HyleSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        color = Hyle.OnSurfaceDim,
        style = MaterialTheme.typography.labelMedium,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 8.dp),
    )
}

@Composable
fun HyleListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Hyle.Surface)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // The text takes what the buttons leave, never the other way round.
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = Hyle.OnBackground, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.labelMedium)
        }
        if (trailing != null) trailing()
    }
}

/** Chips in a row that goes on to the next line when a narrow phone or large text needs it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HyleChipFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

/** A 1 to 5 answer that says what each end means. */
@Composable
fun HyleFiveScale(label: String, value: Int?, low: String, high: String, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = Hyle.OnSurfaceDim)
        HyleSegmented(listOf(1, 2, 3, 4, 5), value ?: 0, { "$it" }, onSelect = onSelect)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(low, color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.labelSmall)
            Text(high, color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** The days of the week, by the two-letter codes plans are stored with. */
@Composable
fun HyleDayChips(selected: Set<String>, onToggle: (String) -> Unit) {
    HyleChipFlow {
        listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU").forEach { day ->
            FilterChip(selected = day in selected, onClick = { onToggle(day) }, label = { Text(day) })
        }
    }
}

@Composable
fun HyleEmptyState(icon: String, lines: List<String>, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, Hyle.SurfaceVariant, RoundedCornerShape(16.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(icon, style = MaterialTheme.typography.headlineMedium)
        lines.forEach { Text(it, color = Hyle.OnSurfaceDim) }
    }
}
