package com.chordtracker.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.chordtracker.engine.SectionKind

val Accent = Color(0xFFFF6A4D)

/** Цвета частей песни: одинаковые в светлой и тёмной теме. */
fun SectionKind.color(): Color = when (this) {
    SectionKind.INTRO -> Color(0xFF8E9BFF)
    SectionKind.VERSE -> Color(0xFF27B8A2)
    SectionKind.CHORUS -> Color(0xFFFF6A4D)
    SectionKind.INTERLUDE -> Color(0xFFE9A93A)
    SectionKind.BRIDGE -> Color(0xFFB48CFF)
    SectionKind.OUTRO -> Color(0xFF8A94A6)
}

private val Dark = darkColorScheme(
    primary = Accent, onPrimary = Color.White,
    background = Color(0xFF101214), onBackground = Color(0xFFEEF0F2),
    surface = Color(0xFF191C20), onSurface = Color(0xFFEEF0F2),
    surfaceVariant = Color(0xFF22262B), onSurfaceVariant = Color(0xFF8F96A0),
    surfaceContainer = Color(0xFF191C20), surfaceContainerLow = Color(0xFF191C20), surfaceContainerHigh = Color(0xFF22262B),
    outline = Color(0xFF3A4048), outlineVariant = Color(0xFF2A2F35),
    secondary = Color(0xFF27B8A2), onSecondary = Color.White,
)
private val Light = lightColorScheme(
    primary = Accent, onPrimary = Color.White,
    background = Color(0xFFF5F4F1), onBackground = Color(0xFF16181B),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF16181B),
    surfaceVariant = Color(0xFFEEECE7), onSurfaceVariant = Color(0xFF6B7079),
    surfaceContainer = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFFFFFF), surfaceContainerHigh = Color(0xFFEEECE7),
    outline = Color(0xFFC9C5BC), outlineVariant = Color(0xFFE2DFD8),
    secondary = Color(0xFF27B8A2), onSecondary = Color.White,
)

private val Type = Typography(
    headlineLarge = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
)

@Composable
fun ChordScanTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, typography = Type, content = content)
}
