package com.example.myanzhuo.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val DeskInk = Color(0xFF29262E)
private val WarmCanvas = Color(0xFFF7F0EC)
private val WarmPaper = Color(0xFFFCF7F4)
private val WarmCard = Color(0xFFFFFCFA)
private val WarmSoft = Color(0xFFF4EAE8)
private val WarmMuted = Color(0xFF70666D)
private val WarmBorder = Color(0xFFE8D7D5)

private val light = lightColorScheme(
    primary = Color(0xFFA94862), onPrimary = Color.White,
    primaryContainer = Color(0xFFF2DEE3), onPrimaryContainer = DeskInk,
    background = WarmCanvas, onBackground = DeskInk,
    surface = WarmPaper, onSurface = DeskInk,
    surfaceVariant = WarmSoft, onSurfaceVariant = WarmMuted,
    surfaceContainerLow = WarmCard, surfaceContainer = WarmPaper,
    outline = WarmMuted, outlineVariant = WarmBorder,
    secondary = Color(0xFF23734D), onSecondaryContainer = Color(0xFF195B3B),
    secondaryContainer = Color(0xFFDFEEDC),
    error = Color(0xFFA72D12), onErrorContainer = Color(0xFF82210D),
    errorContainer = Color(0xFFFFE2D8)
)

private val dark = darkColorScheme(
    primary = Color(0xFFF4A7B5), onPrimary = Color(0xFF29262E),
    primaryContainer = Color(0xFF51404D), onPrimaryContainer = WarmSoft,
    background = Color(0xFF1C1A21), onBackground = WarmSoft,
    surface = Color(0xFF24212A), onSurface = WarmSoft,
    surfaceVariant = Color(0xFF39323D), onSurfaceVariant = Color(0xFFD7C5CF),
    surfaceContainerLow = Color(0xFF39323D), surfaceContainer = Color(0xFF24212A),
    outline = Color(0xFFB4A688), outlineVariant = Color(0xFF554453),
    secondary = Color(0xFF9BD7AA), onSecondaryContainer = Color(0xFFD1F5D8),
    secondaryContainer = Color(0xFF1D3B2C),
    error = Color(0xFFFFB5A0), onErrorContainer = Color(0xFFFFDBD3),
    errorContainer = Color(0xFF4B2217)
)

@Composable
fun MyAnzhuoTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalDeskDark provides darkTheme) {
        MaterialTheme(colorScheme = if (darkTheme) dark else light, typography = Typography, content = content)
    }
}

internal val LocalDeskDark = androidx.compose.runtime.compositionLocalOf { false }
