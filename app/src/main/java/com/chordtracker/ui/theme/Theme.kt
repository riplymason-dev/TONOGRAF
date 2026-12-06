package com.chordtracker.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.chordtracker.engine.SectionKind

val Accent = Color(0xFFE0A84E) // латунь, как на эмблеме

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
    // приглушённые тона: различимы, но не режут глаз на тёмном фоне
    return Color.hsl((hue + 195f) % 360f, 0.30f, if (minor) 0.33f else 0.40f)
}

// Единая тёмная «графитовая» тема: в тон заставке, металлическим ободкам и латунной эмблеме.
private val Dark = darkColorScheme(
    primary = Accent, onPrimary = Color(0xFF1A1208),
    background = Color(0xFF121110), onBackground = Color(0xFFF2EDE6),
    surface = Color(0xFF1E1B18), onSurface = Color(0xFFF2EDE6),
    surfaceVariant = Color(0xFF2A2622), onSurfaceVariant = Color(0xFFA39A90),
    surfaceContainer = Color(0xFF1E1B18), surfaceContainerLow = Color(0xFF1E1B18), surfaceContainerHigh = Color(0xFF2A2622),
    surfaceContainerHighest = Color(0xFF34302B),
    outline = Color(0xFF4D4740), outlineVariant = Color(0xFF36312C),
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
    MaterialTheme(colorScheme = Dark, typography = Type) {
        // текст по умолчанию светлый: иначе без Surface он чёрный на тёмном фоне
        CompositionLocalProvider(LocalContentColor provides Dark.onBackground, content = content)
    }
}
