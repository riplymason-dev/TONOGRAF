package com.chordtracker.ui.common

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.Modifier
import com.chordtracker.engine.Chord

/** Крупное название аккорда: знак ♭/♯ меньше и чуть выше, как в нотах (B♭m, F♯7). */
@Composable
fun ChordName(chord: Chord?, fontSize: TextUnit, color: Color, modifier: Modifier = Modifier) {
    val text = buildAnnotatedString {
        if (chord == null) { append("—"); return@buildAnnotatedString }
        val l = chord.label
        append(l.substring(0, 1))
        var rest = l.substring(1)
        if (rest.startsWith("♭") || rest.startsWith("♯")) {
            withStyle(SpanStyle(fontSize = fontSize * 0.62f, baselineShift = BaselineShift(0.55f))) { append(rest.substring(0, 1)) }
            rest = rest.substring(1)
        }
        append(rest)
    }
    Text(text, modifier = modifier, color = color, fontSize = fontSize, lineHeight = fontSize * 1.1f,
        fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
}
