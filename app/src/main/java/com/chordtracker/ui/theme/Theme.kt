package com.chordtracker.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Coral = Color(0xFFFF6A4D)
val Rosewood = Color(0xFF1E1512)
val Ivory = Color(0xFFF4EEE4)

private val Dark = darkColorScheme(
    primary = Coral, onPrimary = Rosewood,
    background = Rosewood, onBackground = Color(0xFFF3EBDD),
    surface = Color(0xFF2A1E19), onSurface = Color(0xFFF3EBDD),
    surfaceVariant = Color(0xFF3D2D26), onSurfaceVariant = Color(0xFFB3A291),
    outline = Color(0xFF3D2D26),
)
private val Light = lightColorScheme(
    primary = Coral, onPrimary = Rosewood,
    background = Ivory, onBackground = Color(0xFF1F1612),
    surface = Color(0xFFFFFAF2), onSurface = Color(0xFF1F1612),
    surfaceVariant = Color(0xFFE2D6C5), onSurfaceVariant = Color(0xFF7A6A5F),
    outline = Color(0xFFE2D6C5),
)

@Composable
fun AkkordnikTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
