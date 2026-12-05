package com.chordtracker.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chordtracker.engine.Chord
import com.chordtracker.engine.Fingerings

/** Аппликатура аккорда по нажатию: одна схема, нажатие на неё — следующий вариант. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChordSheet(chord: Chord, onDismiss: () -> Unit) {
    val list = remember(chord) { Fingerings.forChord(chord) }
    var i by remember(chord) { mutableIntStateOf(0) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(chord.label, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold)
            if (list.isNotEmpty()) {
                ChordDiagram(list[i % list.size].frets, Modifier.width(200.dp).padding(top = 8.dp).clickable { i++ })
                if (list.size > 1) TextButton(onClick = { i++ }) { Text("Другой вариант (${i % list.size + 1} из ${list.size})") }
            }
        }
    }
}
