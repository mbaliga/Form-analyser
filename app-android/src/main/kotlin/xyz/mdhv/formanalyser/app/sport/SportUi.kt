package xyz.mdhv.formanalyser.app.sport

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import xyz.mdhv.formanalyser.app.ui.theme.HapticCue
import xyz.mdhv.formanalyser.app.ui.theme.Hyle
import xyz.mdhv.formanalyser.app.ui.theme.rememberHaptics

/** The current time, moving only while [ticking]. */
@Composable
internal fun rememberNow(ticking: Boolean): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(ticking) {
        now = System.currentTimeMillis()
        while (ticking) {
            delay(200)
            now = System.currentTimeMillis()
        }
    }
    return now
}

@Composable
internal fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}

/** Words set apart by space, wrapping onto as many lines as they need. The chosen one is underlined. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Choices(
    options: List<T>,
    selected: T?,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    onSelect: (T) -> Unit,
) {
    FlowRow(modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        options.forEach { option ->
            ChoiceWord(
                label(option),
                option == selected,
                Modifier.selectable(option == selected, role = Role.RadioButton) { onSelect(option) },
            )
        }
    }
}

/** The same, for choices that can be combined. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> MultiChoices(
    options: List<T>,
    selected: Set<T>,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    onToggle: (T) -> Unit,
) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        options.forEach { option ->
            ChoiceWord(
                label(option),
                option in selected,
                Modifier.toggleable(option in selected, role = Role.Checkbox) { onToggle(option) },
            )
        }
    }
}

@Composable
private fun ChoiceWord(text: String, chosen: Boolean, modifier: Modifier) {
    Box(modifier.heightIn(min = 48.dp).widthIn(min = 40.dp), contentAlignment = Alignment.CenterStart) {
        Text(
            text,
            color = if (chosen) Hyle.OnBackground else Hyle.OnSurfaceDim,
            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
            textDecoration = if (chosen) TextDecoration.Underline else null,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** A label with its explanation tucked behind an info icon. */
@Composable
internal fun Label(text: String, tip: String? = null) {
    var open by rememberSaveable(text) { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 32.dp)) {
            Text(text, color = Hyle.OnSurfaceDim, style = MaterialTheme.typography.bodyMedium)
            if (tip != null) {
                IconButton(onClick = { open = !open }) {
                    Icon(
                        Icons.Filled.Info,
                        contentDescription = if (open) "Hide the note on $text" else "About $text",
                        tint = Hyle.InkFaint,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        if (tip != null && open) {
            Text(
                tip,
                color = Hyle.OnSurfaceDim,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
    }
}

@Composable
internal fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, modifier.heightIn(min = 56.dp), enabled = enabled, shape = CircleShape) {
        Text(text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun QuietButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick, modifier.heightIn(min = 48.dp), enabled = enabled) {
        Text(text, color = if (enabled) Hyle.OnBackground else Hyle.InkFaint, textAlign = TextAlign.Center)
    }
}

/** A number meant to be read from across a room. Digits keep their width so it does not jitter. */
@Composable
internal fun BigFigure(text: String, spoken: String, modifier: Modifier = Modifier, size: Int = 72) {
    Text(
        text,
        modifier = modifier.semantics { contentDescription = spoken },
        color = Hyle.OnBackground,
        fontSize = size.sp,
        lineHeight = (size * 1.1f).sp,
        fontWeight = FontWeight.Light,
        style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"),
        maxLines = 1,
        softWrap = false,
    )
}

internal enum class Bell(val tone: Int, val millis: Int) {
    START(ToneGenerator.TONE_DTMF_9, 600),
    WARNING(ToneGenerator.TONE_PROP_BEEP2, 300),
    STOP(ToneGenerator.TONE_DTMF_3, 1000),
}

/** Rings on the media volume and buzzes. Silent when the phone has no free tone channel. */
@Composable
internal fun rememberBell(): (Bell) -> Unit {
    val haptics = rememberHaptics()
    val tones = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, ToneGenerator.MAX_VOLUME) }.getOrNull() }
    DisposableEffect(tones) { onDispose { tones?.release() } }
    return { bell ->
        haptics(HapticCue.BELL)
        runCatching { tones?.startTone(bell.tone, bell.millis) }
    }
}
