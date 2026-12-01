package com.example.myanzhuo.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val DeskInk = Color(0xFF171816)
private val WarmCanvas = Color(0xFFF5C91F)
private val WarmPaper = Color(0xFFFFF8E7)
private val WarmCard = Color(0xFFFFFDF6)
private val WarmSoft = Color(0xFFF8F0DC)
private val WarmMuted = Color(0xFF6F6958)
private val WarmBorder = Color(0xFFE6D9B7)

private val light = lightColorScheme(
    primary = Color(0xFFFF4B24), onPrimary = DeskInk,
    primaryContainer = WarmCanvas, onPrimaryContainer = DeskInk,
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
    primary = Color(0xFFFF603C), onPrimary = DeskInk,
    primaryContainer = Color(0xFF4E3916), onPrimaryContainer = WarmSoft,
    background = DeskInk, onBackground = WarmSoft,
    surface = Color(0xFF211F1B), onSurface = WarmSoft,
    surfaceVariant = Color(0xFF29271F), onSurfaceVariant = Color(0xFFD0C5AC),
    surfaceContainerLow = Color(0xFF29271F), surfaceContainer = Color(0xFF211F1B),
    outline = Color(0xFFB4A688), outlineVariant = Color(0xFF494333),
    secondary = Color(0xFF9BD7AA), onSecondaryContainer = Color(0xFFD1F5D8),
    secondaryContainer = Color(0xFF1D3B2C),
    error = Color(0xFFFFB5A0), onErrorContainer = Color(0xFFFFDBD3),
    errorContainer = Color(0xFF4B2217)
)

@Composable
fun MyAnzhuoTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) dark else light, typography = Typography, content = content)
}
