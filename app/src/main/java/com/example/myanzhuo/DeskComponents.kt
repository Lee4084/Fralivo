package com.example.myanzhuo

import android.view.Gravity
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

internal val DeskBusy = compositionLocalOf { false }
internal val CardShape = RoundedCornerShape(24.dp)
internal val PreviewShape = RoundedCornerShape(14.dp)

internal enum class Glyph(val path: String) {
    BACK("M19 12H5m7 7-7-7 7-7"),
    TOOLS("M3 6h18M3 12h18M3 18h18M8 4v4m8 2v4m-5 2v4"),
    PROJECTS("M3 7h7l2 2h9v11H3zM3 7V5h7l2 2h8"),
    SETTINGS("M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8M10 3h4l1 3 3 1 3-1 2 4-2 2v2l2 2-2 4-3-1-3 1-1 2h-4l-1-2-3-1-3 1-2-4 2-2v-2l-2-2 2-4 3 1 3-1z"),
    CAPTIONS("M3 5h18v14H3zM7 10h4m-4 4h4m3-4h3m-3 4h3"),
    VIDEO("M3 4h18v16H3zM7 4v16m10-16v16M7 12h10"),
    PHOTO("M3 4h18v16H3zM3 16l5-5 4 5 3-3 6 6m-5-12h.1"),
    CROP("M7 3v14h14M3 7h14v14"),
    ROTATE("M3 5v6h6M4 11a8 8 0 1 1 2 7"),
    RESTORE("M3 4v6h6M4 10a8 8 0 1 1 3 9m5-11v4l3 2"),
    MORE("M5 12h.1m7 0h.1m7 0h.1"),
    PROFILE("M12 12a4 4 0 1 0 0-8a4 4 0 1 0 0 8M4 21v-2a5 5 0 0 1 5-5h6a5 5 0 0 1 5 5v2");

    val vector by lazy { PathParser().parsePathString(path).toPath() }
}

@Composable
internal fun DeskIcon(glyph: Glyph, modifier: Modifier = Modifier, color: Color = LocalContentColor.current) {
    Canvas(modifier.size(22.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            drawPath(glyph.vector, color, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun DeskIconButton(glyph: Glyph, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled && !DeskBusy.current,
        modifier = Modifier.semantics { contentDescription = label }) { DeskIcon(glyph) }
}

@Composable
internal fun Paper(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = CardShape, color = Color.Transparent,
        shadowElevation = 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.colorScheme.surface))).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun Action(
    label: String, modifier: Modifier = Modifier.fillMaxWidth(), primary: Boolean = false,
    enabled: Boolean = true, ignoreBusy: Boolean = false, onClick: () -> Unit
) {
    val target = modifier.heightIn(min = 48.dp)
    val active = enabled && (ignoreBusy || !DeskBusy.current)
    if (primary) Button(onClick, target.clip(CardShape).background(
        Brush.linearGradient(if (active) listOf(Color(0xFFB44D69), Color(0xFF98415F), Color(0xFF7F355F))
        else listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surfaceVariant))),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color.White),
        enabled = active, shape = CardShape,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) { Text(label) }
    else OutlinedButton(onClick, target, enabled = active, shape = PreviewShape,
        colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) { Text(label) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Choices(options: List<String>, selected: String, onSelect: (String) -> Unit, enabled: (String) -> Boolean = { true }) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (value in options) {
            FilterChip(
                selected = value == selected, onClick = { onSelect(value) }, label = { Text(value) },
                enabled = enabled(value) && !DeskBusy.current,
                modifier = Modifier.heightIn(min = 48.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    }
}

@Composable
internal fun Section(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })

@Composable
internal fun Muted(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun Status(text: String, error: Boolean = false, success: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val background = if (error) colors.errorContainer else if (success) colors.secondaryContainer else colors.surfaceVariant
    val foreground = if (error) colors.onErrorContainer else if (success) colors.onSecondaryContainer else colors.onSurface
    Surface(shape = PreviewShape, color = background, contentColor = foreground,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
    }
}

@Composable
internal fun Meter(text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Text(text, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
internal fun DeskDialog(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setGravity(Gravity.BOTTOM) }
        BoxWithConstraints(Modifier.fillMaxWidth().imePadding(), contentAlignment = Alignment.BottomCenter) {
            Surface(
                modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(max = maxHeight * .94f)
                    .semantics { paneTitle = title },
                color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
            ) {
                Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Section(title)
                    content()
                }
            }
        }
    }
}

@Composable
internal fun Confirm(
    title: String, message: String, positive: String, negative: String = "Cancel",
    cancel: () -> Unit, recovery: @Composable () -> Unit = {}, proceed: () -> Unit
) {
    DeskDialog(title, cancel) {
        Text(message)
        recovery()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action(negative, Modifier.weight(1f), onClick = cancel)
            Action(positive, Modifier.weight(1f), primary = true, onClick = proceed)
        }
    }
}

@Composable
internal fun Unsaved(keep: () -> Unit, discard: () -> Unit, apply: () -> Unit) {
    DeskDialog("Apply changes?", keep) {
        Text("Apply your changes or return to the last saved version.")
        Action("Apply", primary = true, onClick = apply)
        Action("Discard", onClick = discard)
        Action("Keep editing", onClick = keep)
    }
}
