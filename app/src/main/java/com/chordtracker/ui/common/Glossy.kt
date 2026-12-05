package com.chordtracker.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Цвета глянцевых кнопок: пуск зелёный, стоп красный, основное действие латунное. */
object Gloss {
    val Green = Color(0xFF3CC254); val GreenDark = Color(0xFF0B5A1E)
    val Red = Color(0xFFF0433A); val RedDark = Color(0xFF7E0C0C)
    val Brass = Color(0xFFE6B45A); val BrassDark = Color(0xFF7A4E14)
}

/** Тонкий «металлический» кант для панелей, в тон ободку кнопок. */
private val Rim = Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color(0x14FFFFFF), Color(0x33000000)))
private val PanelFill = Brush.verticalGradient(listOf(Color(0xFF2A2622), Color(0xFF1C1916)))

/** Панель в общем стиле: мягкий вертикальный градиент и светлый кант сверху. */
fun Modifier.panel(shape: Shape): Modifier = this.clip(shape).background(PanelFill, shape).border(1.dp, Rim, shape)

/**
 * Круглая объёмная кнопка: металлический ободок, глянцевая цветная середина с бликом,
 * белые значок и (если задана) подпись.
 */
@Composable
fun GlossyRoundButton(
    face: Color, faceDark: Color, icon: ImageVector, label: String?, description: String,
    onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 132.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier.size(size)
            .shadow(if (pressed) size * 0.02f else size * 0.07f, CircleShape)
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClickLabel = description, onClick = onClick)
            .drawBehind {
                val r = this.size.minDimension / 2f
                val diag = Offset(this.size.width, this.size.height)
                drawCircle(Brush.linearGradient(listOf(Color(0xFFF2F2F2), Color(0xFF8E8E8E), Color(0xFFDADADA), Color(0xFF5E5E5E)), Offset.Zero, diag), r)
                drawCircle(Brush.linearGradient(listOf(Color(0xFF6A6A6A), Color(0xFFE6E6E6)), Offset.Zero, diag), r * 0.88f)
                val f = if (pressed) lerp(face, faceDark, 0.35f) else face
                drawCircle(Brush.radialGradient(listOf(f, lerp(f, faceDark, 0.55f), faceDark),
                    center = Offset(center.x, center.y - r * 0.25f), radius = r * 0.95f), r * 0.82f)
                drawOval(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0f)),
                    startY = center.y - r * 0.78f, endY = center.y),
                    topLeft = Offset(center.x - r * 0.58f, center.y - r * 0.78f), size = Size(r * 1.16f, r * 0.74f))
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * (if (label != null) 0.3f else 0.42f)))
            if (label != null) Text(label, color = Color.White, fontSize = (size.value * 0.13f).sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
        }
    }
}

/** Крупная контрастная кнопка «Назад»: латунная обводка и подпись, хорошо видна на тёмном фоне. */
@Composable
fun BackPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val brass = Color(0xFFE0A84E)
    androidx.compose.foundation.layout.Row(
        modifier.height(48.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
            .background(Color(0xFF2A2318))
            .border(2.dp, brass, androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
            .clickable(role = Role.Button, onClickLabel = "Назад", onClick = onClick)
            .padding(start = 12.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, null, tint = brass, modifier = Modifier.size(24.dp))
        Text("Назад", color = brass, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
    }
}
