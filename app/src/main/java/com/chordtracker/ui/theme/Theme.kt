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

val Accent = Color(0xFFE8913A) // медь, как на эмблеме

/** Цвета частей песни: одинаковые в светлой и тёмной теме. */
fun SectionKind.color(): Color = when (this) {
    SectionKind.INTRO -> Color(0xFF8E9BFF)
    SectionKind.VERSE -> Color(0xFF27B8A2)
    SectionKind.CHORUS -> Color(0xFFFF6A4D)
    SectionKind.INTERLUDE -> Color(0xFFE9A93A)
    SectionKind.BRIDGE -> Color(0xFFB48CFF)
    SectionKind.OUTRO -> Color(0xFF8A94A6)
}

/**
 * Цвет аккорда для сетки тактов: оттенок по тонике (по квинтовому кругу, родственные аккорды рядом),
 * минор чуть темнее. Один и тот же аккорд всегда одного цвета.
 */
fun chordColor(root: Int, minor: Boolean): Color {
    val hue = ((root * 7) % 12) * 30f
    return Color.hsl((hue + 195f) % 360f, 0.62f, if (minor) 0.40f else 0.50f)
}

private val Dark = darkColorScheme(
    primary = Accent, onPrimary = Color.White,
    background = Color(0xFF15110E), onBackground = Color(0xFFF3ECE4),
    surface = Color(0xFF201A16), onSurface = Color(0xFFF3ECE4),
    surfaceVariant = Color(0xFF2B241F), onSurfaceVariant = Color(0xFF9E9389),
    surfaceContainer = Color(0xFF201A16), surfaceContainerLow = Color(0xFF201A16), surfaceContainerHigh = Color(0xFF2B241F),
    outline = Color(0xFF4A3F37), outlineVariant = Color(0xFF342B25),
    secondary = Color(0xFF27B8A2), onSecondary = Color.White,
)
private val Light = lightColorScheme(
    primary = Accent, onPrimary = Color.White,
    background = Color(0xFFF6F1EA), onBackground = Color(0xFF1C1612),
    surface = Color(0xFFFFFCF8), onSurface = Color(0xFF1C1612),
    surfaceVariant = Color(0xFFEFE7DC), onSurfaceVariant = Color(0xFF75695F),
    surfaceContainer = Color(0xFFFFFCF8), surfaceContainerLow = Color(0xFFFFFCF8), surfaceContainerHigh = Color(0xFFEFE7DC),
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
