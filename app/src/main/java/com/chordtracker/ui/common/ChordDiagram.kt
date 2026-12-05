package com.chordtracker.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb

/**
 * Схема аккорда на грифе. frets: 6 значений от 6-й струны (низкая E) к 1-й;
 * -1 — не играть, 0 — открытая. Можно переиспользовать и на экране микрофона.
 */
@Composable
fun ChordDiagram(frets: IntArray, modifier: Modifier = Modifier) {
    val line = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    val mute = MaterialTheme.colorScheme.onSurfaceVariant
    val dot = MaterialTheme.colorScheme.primary
    Canvas(modifier.aspectRatio(122f / 150f)) {
        val sx = size.width / 122f; val sy = size.height / 150f
        fun X(i: Int) = (18 + i * 17) * sx
        fun Y(j: Float) = (34 + j * 22) * sy
        val pos = frets.filter { it > 0 }
        val mx = pos.maxOrNull() ?: 0; val mn = pos.minOrNull() ?: 1
        val base = if (mx <= 4) 1 else mn
        for (i in 0 until 6) drawLine(line, Offset(X(i), Y(0f)), Offset(X(i), Y(5f)), strokeWidth = (1.6f - i * .15f) * sx)
        for (j in 0..5) drawLine(line, Offset(X(0), Y(j.toFloat())), Offset(X(5), Y(j.toFloat())),
            strokeWidth = (if (j == 0 && base == 1) 5f else 1.2f) * sy)
        val paint = android.graphics.Paint().apply { color = mute.toArgb(); textSize = 12 * sy; isAntiAlias = true }
        if (base > 1) {
            paint.textAlign = android.graphics.Paint.Align.RIGHT
            drawContext.canvas.nativeCanvas.drawText("$base", X(0) - 6 * sx, Y(0f) + 15 * sy, paint)
        }
        val idx = frets.indices.filter { frets[it] == mn }
        if (pos.isNotEmpty() && idx.size >= 3 && frets[5] == mn && frets.drop(idx[0]).all { it >= mn }) {
            drawRoundRect(dot, Offset(X(idx[0]) - 7 * sx, Y((mn - base).toFloat()) + 4 * sy),
                Size(X(5) - X(idx[0]) + 14 * sx, 14 * sy), CornerRadius(7 * sx))
        }
        paint.textAlign = android.graphics.Paint.Align.CENTER; paint.textSize = 14 * sy
        frets.forEachIndexed { i, v ->
            when {
                v < 0 -> drawContext.canvas.nativeCanvas.drawText("×", X(i), Y(0f) - 8 * sy, paint)
                v == 0 -> drawCircle(mute, 4.5f * sx, Offset(X(i), Y(0f) - 12 * sy), style = Stroke(1.5f * sx))
                else -> drawCircle(dot, 7f * sx, Offset(X(i), Y((v - base).toFloat()) + 11 * sy))
            }
        }
    }
}
