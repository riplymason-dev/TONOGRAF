package com.chordtracker.ui.file

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.chordtracker.engine.Chord
import com.chordtracker.engine.ChordEngine
import com.chordtracker.engine.ChordSegment
import com.chordtracker.engine.ChordType
import com.chordtracker.engine.Fingerings
import com.chordtracker.ui.common.ChordDiagram

private fun fmt(t: Double): String { val s = maxOf(0, t.toInt()); return "${s / 60}:${(s % 60).toString().padStart(2, '0')}" }

/** Настройки отображения: транспонирование, каподастр, упрощение. */
private data class View(val tr: Int, val capo: Int, val simplify: Boolean) {
    fun show(c: Chord?): Chord? {
        c ?: return null
        val t = if (!simplify) c.type else when (c.type) {
            ChordType.MIN7 -> ChordType.MIN
            ChordType.DOM7, ChordType.MAJ7 -> ChordType.MAJ
            else -> c.type
        }
        return Chord(((c.root + tr - capo) % 12 + 12) % 12, t)
    }
}

private fun segAt(segs: List<ChordSegment>, t: Double): Int {
    var lo = 0; var hi = segs.size - 1
    while (lo < hi) { val m = (lo + hi + 1) / 2; if (segs[m].startSec <= t) lo = m else hi = m - 1 }
    return lo
}

@Composable
fun FileScreen(vm: FileViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::open) }
    val pick = { picker.launch(arrayOf("audio/*", "video/*")) }

    when (val s = ui) {
        FileUi.Empty, is FileUi.Error, is FileUi.Loading -> StartPane(s, pick)
        is FileUi.Ready -> SongPane(s, vm, pick)
    }
}

@Composable
private fun StartPane(s: FileUi, pick: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Аккордник", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        ChordDiagram(intArrayOf(-1, 0, 2, 2, 1, 0), Modifier.width(140.dp))
        Spacer(Modifier.height(16.dp))
        Text("Узнайте аккорды любой песни", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Выберите аудиофайл. Анализ идёт прямо на телефоне, файл никуда не отправляется.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp),
        )
        when (s) {
            is FileUi.Loading -> {
                LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape))
                Text(s.text, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> {
                Button(onClick = pick, modifier = Modifier.height(52.dp)) { Text("Выбрать песню", fontSize = 17.sp) }
                if (s is FileUi.Error) Text(s.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 14.dp))
            }
        }
    }
}

@Composable
private fun SongPane(s: FileUi.Ready, vm: FileViewModel, pick: () -> Unit) {
    val segs = s.analysis.segments
    val pos by vm.position.collectAsStateWithLifecycle()
    val playing by vm.playing.collectAsStateWithLifecycle()
    var tr by rememberSaveable(s) { mutableIntStateOf(0) }
    var capo by rememberSaveable(s) { mutableIntStateOf(0) }
    var simplify by rememberSaveable(s) { mutableStateOf(false) }
    var speed by rememberSaveable(s) { mutableFloatStateOf(1f) }
    val variants = remember(s) { mutableStateMapOf<String, Int>() }
    val view = View(tr, capo, simplify)
    fun shape(c: Chord): IntArray? {
        val list = Fingerings.forChord(c); if (list.isEmpty()) return null
        return list[(variants[c.name] ?: 0) % list.size].frets
    }
    val idx = segAt(segs, pos)
    val cur = segs.getOrNull(idx)
    val next = segs.drop(idx + 1).firstOrNull { it.chord != null }
    val list = rememberLazyListState()
    val perRow = 4
    val firstChipRow = 4
    LaunchedEffect(idx, playing) {
        if (!playing) return@LaunchedEffect
        val row = firstChipRow + idx / perRow
        val vis = list.layoutInfo.visibleItemsInfo.map { it.index }
        if (row !in vis) list.animateScrollToItem(maxOf(0, row - 1))
    }

    LazyColumn(state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Аккордник", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(s.name, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(onClick = pick) { Text("Другой файл") }
            }
        }
        item {
            Card(shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                Column(Modifier.padding(16.dp)) {
                    val cd = view.show(cur?.chord); val nd = view.show(next?.chord)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Column(Modifier.weight(1f)) {
                            Text("Сейчас", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(cd?.name ?: "—", fontSize = 64.sp, fontWeight = FontWeight.Black, lineHeight = 66.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Дальше", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(nd?.name ?: "—", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            if (next != null) Text("через ${"%.1f".format(maxOf(0.0, next.startSec - pos))} с", fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val frac = cur?.let { ((pos - it.startSec) / (it.endSec - it.startSec)).toFloat().coerceIn(0f, 1f) } ?: 0f
                    LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp).height(6.dp).clip(CircleShape))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Column(Modifier.weight(1f)) {
                            val f = cd?.let(::shape)
                            if (f != null) ChordDiagram(f, Modifier.fillMaxWidth())
                            else Text("без аккорда", Modifier.padding(vertical = 40.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (cd != null && Fingerings.forChord(cd).size > 1)
                                TextButton(onClick = { variants[cd.name] = (variants[cd.name] ?: 0) + 1 }) { Text("Другая аппликатура") }
                        }
                        Box(Modifier.weight(0.62f)) { nd?.let(::shape)?.let { ChordDiagram(it, Modifier.fillMaxWidth()) } }
                    }
                    // Плеер
                    var dragging by remember { mutableStateOf<Float?>(null) }
                    val dur = s.analysis.durationSec
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilledIconButton(onClick = vm::toggle, modifier = Modifier.size(56.dp)) {
                            Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Пауза" else "Играть")
                        }
                        Slider(
                            value = dragging ?: (pos / dur).toFloat().coerceIn(0f, 1f),
                            onValueChange = { dragging = it },
                            onValueChangeFinished = { dragging?.let { vm.seekTo(it * dur) }; dragging = null },
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        )
                        Text("${fmt(dragging?.let { it * dur } ?: pos)} / ${fmt(dur)}", fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // Настройки
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Тон", Modifier.weight(1f))
                        OutlinedButton(onClick = { tr = maxOf(-11, tr - 1) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(44.dp)) { Text("−", fontSize = 20.sp) }
                        Text(if (tr > 0) "+$tr" else "$tr", fontWeight = FontWeight.Bold, modifier = Modifier.width(36.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        OutlinedButton(onClick = { tr = minOf(11, tr + 1) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(44.dp)) { Text("+", fontSize = 20.sp) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Каподастр", Modifier.weight(1f))
                        var open by remember { mutableStateOf(false) }
                        Box {
                            OutlinedButton(onClick = { open = true }) { Text(if (capo == 0) "нет" else "$capo лад") }
                            DropdownMenu(open, { open = false }) {
                                (0..9).forEach { c -> DropdownMenuItem(text = { Text(if (c == 0) "нет" else "$c лад") }, onClick = { capo = c; open = false }) }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Скорость", Modifier.weight(1f))
                        listOf(0.5f, 0.75f, 1f).forEach { sp ->
                            FilterChip(selected = speed == sp, onClick = { speed = sp; vm.setSpeed(sp) }, label = { Text("${sp}×".replace(".0×", "×")) })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Без септаккордов", Modifier.weight(1f))
                        Switch(simplify, { simplify = it })
                    }
                    val k = s.analysis
                    Text(
                        "Тональность: ${ChordEngine.NOTES[(k.keyRoot + tr + 12) % 12]}${if (k.keyMinor) "m" else ""} (оценка)" +
                            if (capo > 0) ". Каподастр на $capo ладу: показаны формы аккордов." else "",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item { Spacer(Modifier.height(0.dp)) }
        item { Text("Ход аккордов", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        val rows = segs.indices.chunked(perRow)
        items(rows.size) { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rows[r].forEach { i ->
                    val g = segs[i]; val on = i == idx
                    val d = view.show(g.chord)
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                            .clickable { vm.seekTo(g.startSec + 0.01) }.padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        val ink = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        Text(d?.name ?: "—", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = ink, maxLines = 1)
                        Text(fmt(g.startSec), fontSize = 13.sp, color = if (on) ink else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                repeat(perRow - rows[r].size) { Spacer(Modifier.weight(1f)) }
            }
        }
        item { Text("Аппликатуры", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp)) }
        val uniq = segs.mapNotNull { view.show(it.chord) }.distinctBy { it.name }.chunked(3)
        items(uniq.size) { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                uniq[r].forEach { c ->
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface)
                            .clickable { variants[c.name] = (variants[c.name] ?: 0) + 1 }.padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(c.name, fontWeight = FontWeight.Bold)
                        shape(c)?.let { ChordDiagram(it, Modifier.fillMaxWidth()) }
                    }
                }
                repeat(3 - uniq[r].size) { Spacer(Modifier.weight(1f)) }
            }
        }
        item {
            Text(
                "Распознавание автоматическое: лучше всего работает на песнях с явной гитарой или клавишными. " +
                    "Нажмите на аккорд в ходе, чтобы перейти к этому месту, на схему — чтобы сменить аппликатуру.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
