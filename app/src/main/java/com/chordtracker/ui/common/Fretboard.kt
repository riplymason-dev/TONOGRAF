package com.chordtracker.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb

/**
 * Аппликатура на горизонтальном грифе, как на примере пользователя: струны горизонтально
 * (сверху 6-я, низкая E), порожек справа, лады идут влево. Баррэ — оранжевая полоса, пальцы — оранжевые точки.
 * frets: 6 значений от 6-й струны к 1-й; -1 — не играть, 0 — открытая.
 */
@Composable
fun FretboardDiagram(frets: IntArray, modifier: Modifier = Modifier) {
    val line = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
    val mute = MaterialTheme.colorScheme.onSurfaceVariant
    val dot = Color(0xFFF08A00)
    Canvas(modifier.aspectRatio(2.3f)) {
        val w = size.width; val h = size.height
        val top = h * 0.08f; val bottom = h * 0.86f
        val gap = (bottom - top) / 5f
        fun y(i: Int) = top + i * gap
        val left = w * 0.03f; val nut = w * 0.90f
        val cw = (nut - left) / 5f
        val pos = frets.filter { it > 0 }
        val mx = pos.maxOrNull() ?: 0; val mn = pos.minOrNull() ?: 1
        val base = if (mx <= 5) 1 else mn
        fun xc(f: Int) = nut - (f - base + 0.5f) * cw
        // струны
        for (i in 0 until 6) drawLine(line, Offset(left, y(i)), Offset(nut, y(i)), strokeWidth = (2.4f - i * 0.25f) * density)
        // лады
        for (j in 0..5) {
            val x = nut - j * cw
            if (j == 0) drawRect(if (base == 1) Color.White else line, Offset(x - (if (base == 1) 3f else 0.6f) * density, y(0)),
                Size((if (base == 1) 6f else 1.2f) * density, y(5) - y(0)))
            else drawLine(line, Offset(x, y(0)), Offset(x, y(5)), strokeWidth = 1.2f * density)
        }
        val paint = android.graphics.Paint().apply { color = mute.toArgb(); textSize = gap * 0.75f; isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER }
        if (base > 1) drawContext.canvas.nativeCanvas.drawText("$base", xc(base), h * 0.99f, paint)
        // баррэ
        val idx = frets.indices.filter { frets[it] == mn }
        val barre = pos.isNotEmpty() && idx.size >= 3 && frets.drop(idx[0]).all { it >= mn || it < 0 } && (base > 1 || mn >= 1) && frets[5] == mn
        if (barre) drawRoundRect(dot, Offset(xc(mn) - gap * 0.32f, y(idx[0]) - gap * 0.35f),
            Size(gap * 0.64f, y(5) - y(idx[0]) + gap * 0.7f), CornerRadius(gap * 0.32f))
        frets.forEachIndexed { i, v ->
            val xr = nut + (w - nut) * 0.55f
            when {
                v < 0 -> drawContext.canvas.nativeCanvas.drawText("×", xr, y(i) + gap * 0.27f, paint)
                v == 0 -> drawCircle(mute, gap * 0.24f, Offset(xr, y(i)), style = Stroke(1.6f * density))
                barre && v == mn -> {}
                else -> drawCircle(dot, gap * 0.34f, Offset(xc(v), y(i)))
            }
        }
    }
}
