package com.chordtracker.ui.song

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chordtracker.data.SavedSong
import com.chordtracker.engine.Chord
import com.chordtracker.engine.ChordEngine
import com.chordtracker.engine.ChordType
import com.chordtracker.engine.Fingerings
import com.chordtracker.engine.SectionKind
import com.chordtracker.ui.AppViewModel
import com.chordtracker.ui.ViewOptions
import com.chordtracker.ui.common.Gloss
import com.chordtracker.ui.common.GlossyRoundButton
import com.chordtracker.ui.common.panel
import com.chordtracker.ui.common.ChordDiagram
import com.chordtracker.ui.theme.Accent
import com.chordtracker.ui.theme.color
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max

fun fmt(t: Double): String { val s = max(0, t.toInt()); return "${s / 60}:${(s % 60).toString().padStart(2, '0')}" }

/** Аккорд для показа: транспонирование, каподастр, упрощение. */
fun ViewOptions.show(c: Chord?): Chord? {
    c ?: return null
    val t = if (!simplify) c.type else when (c.type) {
        ChordType.MIN7 -> ChordType.MIN
        ChordType.DOM7, ChordType.MAJ7 -> ChordType.MAJ
        else -> c.type
    }
    return Chord(Math.floorMod(c.root + transpose - capo, 12), t)
}

fun sectionLabels(kinds: List<SectionKind>): List<String> {
    val total = kinds.groupingBy { it }.eachCount(); val n = HashMap<SectionKind, Int>()
    return kinds.map { k ->
        n[k] = (n[k] ?: 0) + 1
        k.ru + if ((k == SectionKind.VERSE || k == SectionKind.CHORUS) && (total[k] ?: 0) > 1) " ${n[k]}" else ""
    }
}

private fun <T> bsearch(list: List<T>, t: Double, start: (T) -> Double): Int {
    var lo = 0; var hi = list.size - 1
    while (lo < hi) { val m = (lo + hi + 1) / 2; if (start(list[m]) <= t) lo = m else hi = m - 1 }
    return lo
}

/** Ячейка такта: группы одинаковых долей. */
private class Cell(val chord: Chord?, val beats: Int, val showName: Boolean)
private sealed interface Item { data class Header(val sec: Int) : Item; data class Line(val sec: Int, val from: Int, val to: Int) : Item }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongScreen(vm: AppViewModel) {
    val song = vm.song.collectAsStateWithLifecycle().value ?: return
    val opts by vm.options.collectAsStateWithLifecycle()
    val loop by vm.loopSection.collectAsStateWithLifecycle()
    val variants by vm.variants.collectAsStateWithLifecycle()
    val playing by vm.playing.collectAsStateWithLifecycle()
    val posState = vm.position.collectAsStateWithLifecycle()
    val a = song.analysis
    val labels = remember(song.kinds) { sectionLabels(song.kinds) }
    val secOf = remember(song) { IntArray(a.bars.size).also { arr -> a.sections.forEachIndexed { i, s -> for (b in s.start until s.end) arr[b] = i } } }
    val items = remember(song) {
        buildList {
            a.sections.forEachIndexed { si, s ->
                add(Item.Header(si))
                var b = s.start
                while (b < s.end) { add(Item.Line(si, b, minOf(b + 4, s.end))); b += 4 }
            }
        }
    }
    val itemOfBar = remember(items) { IntArray(a.bars.size).also { arr -> items.forEachIndexed { i, it -> if (it is Item.Line) for (b in it.from until it.to) arr[b] = i } } }
    // ячейки тактов: группы одинаковых долей; название пишется только там, где аккорд меняется
    val cells = remember(song, opts) {
        var prev: String? = null
        a.bars.map { bar ->
            val g = ArrayList<Cell>()
            bar.chords.forEach { c ->
                val d = opts.show(c)
                if (g.isNotEmpty() && g.last().chord?.name == d?.name) g[g.size - 1] = Cell(d, g.last().beats + 1, g.last().showName)
                else { g += Cell(d, 1, d != null && d.name != prev); prev = d?.name ?: prev }
            }
            g
        }
    }
    fun shape(c: Chord): IntArray? { val l = Fingerings.forChord(c); return if (l.isEmpty()) null else l[(variants[c.name] ?: 0) % l.size].frets }

    val curBar by remember(song) { derivedStateOf { bsearch(a.bars, posState.value) { it.start } } }
    val curSeg by remember(song) { derivedStateOf { bsearch(a.segments, posState.value) { it.startSec } } }
    val beat by remember(song) { derivedStateOf { val b = a.bars[curBar]; (0 until 4).lastOrNull { b.beats[it] <= posState.value } ?: 0 } }

    var tab by remember { mutableIntStateOf(0) }
    var settings by remember { mutableStateOf(false) }
    var kindFor by remember { mutableIntStateOf(-1) }
    var chordSheet by remember { mutableStateOf<Chord?>(null) }
    // экран не гаснет во время воспроизведения
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(playing) { view.keepScreenOn = playing; onDispose { view.keepScreenOn = false } }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // шапка
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = vm::goHome) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
            Text(song.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(onClick = { settings = true }) { Icon(Icons.Filled.Tune, "Настройки") }
        }
        // сейчас / дальше
        val seg = a.segments[curSeg]
        val cur = opts.show(seg.chord)
        val next = opts.show(a.segments.drop(curSeg + 1).firstOrNull { it.chord != null }?.chord)
        val sec = secOf[curBar]
        // крупно текущий аккорд, рядом следующий; аппликатура — по нажатию. Размеры фиксированы, ничего не прыгает.
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 10.dp).height(104.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(
                Modifier.weight(1f).fillMaxHeight().panel(RoundedCornerShape(20.dp))
                    .clickable(enabled = cur != null) { chordSheet = cur }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(cur?.name ?: "—", fontSize = 48.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 50.sp, maxLines = 1, softWrap = false)
                Row(Modifier.padding(top = 6.dp).height(22.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(labels[sec], color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        modifier = Modifier.clip(CircleShape).background(song.kinds[sec].color()).padding(horizontal = 9.dp, vertical = 2.dp))
                    Spacer(Modifier.width(8.dp))
                    repeat(4) { i -> Box(Modifier.padding(end = 5.dp).size(9.dp).clip(CircleShape).background(if (i == beat) Accent else MaterialTheme.colorScheme.outlineVariant)) }
                }
            }
            Column(
                Modifier.width(96.dp).fillMaxHeight().panel(RoundedCornerShape(20.dp))
                    .clickable(enabled = next != null) { chordSheet = next }.padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Text("дальше", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(next?.name ?: "—", fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
        }
        // вкладки
        Row(Modifier.padding(horizontal = 14.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(3.dp)) {
            listOf("Такты", "Аппликатуры").forEachIndexed { i, t ->
                val on = tab == i
                Box(
                    Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(9.dp)).background(if (on) MaterialTheme.colorScheme.surface else Color.Transparent).clickable { tab = i },
                    contentAlignment = Alignment.Center,
                ) { Text(t, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (tab == 0) {
                val list = rememberLazyListState()
                val dragged by list.interactionSource.collectIsDraggedAsState()
                var manual by remember { mutableStateOf(false) }
                LaunchedEffect(dragged) { if (dragged) manual = true else if (manual) { delay(6000); manual = false } }
                val target = itemOfBar[curBar]
                LaunchedEffect(target, manual) {
                    if (manual) return@LaunchedEffect
                    val info = list.layoutInfo
                    val desired = (info.viewportEndOffset - info.viewportStartOffset) * 0.3f
                    val vis = info.visibleItemsInfo.firstOrNull { it.index == target }
                    if (vis != null) { val d = vis.offset - desired; if (abs(d) > 4) list.animateScrollBy(d) }
                    else list.scrollToItem(max(0, target - 1))
                }
                LazyColumn(state = list, contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 24.dp)) {
                    items(items.size, key = { i -> items[i].let { if (it is Item.Header) "h${it.sec}" else "l${(it as Item.Line).from}" } }) { i ->
                        val it = items[i]; val sec0 = if (it is Item.Header) it.sec else (it as Item.Line).sec
                        val col = song.kinds[sec0].color()
                        val tint = col.copy(alpha = 0.10f).compositeOver(MaterialTheme.colorScheme.surface)
                        val s = a.sections[sec0]
                        val isFirst = it is Item.Header; val isLast = it is Item.Line && it.to == s.end
                        val shape = RoundedCornerShape(if (isFirst) 18.dp else 0.dp, if (isFirst) 18.dp else 0.dp, if (isLast) 18.dp else 0.dp, if (isLast) 18.dp else 0.dp)
                        Column(Modifier.fillMaxWidth().padding(bottom = if (isLast) 14.dp else 0.dp).clip(shape).background(tint).padding(horizontal = 10.dp).padding(top = if (isFirst) 10.dp else 0.dp, bottom = if (isLast) 10.dp else 6.dp)) {
                            if (it is Item.Header) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 2.dp)) {
                                    Text(labels[sec0], color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.clip(CircleShape).background(col).clickable { kindFor = sec0 }.padding(horizontal = 12.dp, vertical = 5.dp))
                                    val n = s.end - s.start
                                    Text("$n ${plural(n, "такт", "такта", "тактов")}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 8.dp).weight(1f))
                                    val on = loop == sec0
                                    Row(
                                        Modifier.clip(RoundedCornerShape(10.dp)).background(if (on) col else Color.Transparent).clickable { vm.toggleLoop(sec0) }.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val c = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                        Icon(Icons.Filled.Repeat, null, tint = c, modifier = Modifier.size(16.dp))
                                        Text("Повтор", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c, modifier = Modifier.padding(start = 4.dp))
                                    }
                                }
                            } else if (it is Item.Line) {
                                val isCurLine by remember(it) { derivedStateOf { curBar in it.from until it.to } }
                                Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(bottom = 3.dp)) {
                                    for (b in it.from until it.to) {
                                        BarCell(cells[b], isCurLine && curBar == b,
                                            { val bar = a.bars[b]; ((posState.value - bar.start) / (bar.end - bar.start)).toFloat().coerceIn(0f, 1f) },
                                            Modifier.weight(1f)) { vm.seekBar(b) }
                                    }
                                    repeat(4 - (it.to - it.from)) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
                val targetVisible by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.any { it.index == itemOfBar[curBar] } } }
                if (manual && !targetVisible) {
                    Button(onClick = { manual = false }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color(0xFF1A1208))) {
                        Text("К текущему такту")
                    }
                }
            } else {
                val uniq = remember(song, opts) { a.bars.flatMap { it.chords }.mapNotNull { opts.show(it) }.distinctBy { it.name } }
                LazyVerticalGrid(GridCells.Adaptive(96.dp), contentPadding = PaddingValues(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(uniq, key = { it.name }) { c ->
                        Column(
                            Modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface).clickable { vm.nextVariant(c.name) }.padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(c.name, fontWeight = FontWeight.Bold)
                            shape(c)?.let { ChordDiagram(it, Modifier.width(80.dp)) }
                        }
                    }
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        Text("Нажмите на схему, чтобы увидеть другую аппликатуру.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        PlayerBar(song, posState, playing, opts, vm, secOf, curBar)
    }

    if (settings) SettingsSheet(song, opts, vm::setOptions) { settings = false }
    chordSheet?.let { com.chordtracker.ui.common.ChordSheet(it) { chordSheet = null } }
    if (kindFor >= 0) KindSheet(song.kinds[kindFor], { vm.setKind(kindFor, it); kindFor = -1 }) { kindFor = -1 }
}

private fun plural(n: Int, a: String, b: String, c: String): String {
    val m = n % 10; val h = n % 100
    return if (m == 1 && h != 11) a else if (m in 2..4 && (h < 12 || h > 14)) b else c
}

/** Такт как в нотной сетке: закрашен цветом аккорда, название только при смене аккорда. */
@Composable
private fun BarCell(cells: List<Cell>, current: Boolean, progress: () -> Float, modifier: Modifier, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    val empty = MaterialTheme.colorScheme.surfaceVariant
    Box(
        modifier.height(52.dp).clip(RoundedCornerShape(6.dp))
            .drawWithContent {
                drawContent()
                if (current) {
                    drawRect(Color.White.copy(alpha = 0.85f), Offset(0f, size.height - 5.dp.toPx()), Size(size.width * progress(), 5.dp.toPx()))
                    drawRoundRect(ink, Offset(1.5.dp.toPx(), 1.5.dp.toPx()), Size(size.width - 3.dp.toPx(), size.height - 3.dp.toPx()),
                        CornerRadius(5.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                }
            }
            .clickable(onClick = onClick),
    ) {
        Row(Modifier.fillMaxSize()) {
            cells.forEachIndexed { i, c ->
                if (i > 0) Spacer(Modifier.width(2.dp))
                val bg = c.chord?.let { com.chordtracker.ui.theme.chordColor(it.root, it.type == ChordType.MIN || it.type == ChordType.MIN7) } ?: empty
                Box(Modifier.weight(c.beats.toFloat()).fillMaxHeight().background(bg).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) {
                    if (c.showName && c.chord != null)
                        Text(c.chord.name, fontSize = if (cells.size > 2) 14.sp else 20.sp, fontWeight = FontWeight.Bold, color = Color.White,
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
                }
            }
        }
    }
}

@Composable
private fun PlayerBar(song: SavedSong, pos: State<Double>, playing: Boolean, opts: ViewOptions, vm: AppViewModel, secOf: IntArray, curBar: Int) {
    val a = song.analysis
    var drag by remember { mutableStateOf<Float?>(null) }
    val ink = MaterialTheme.colorScheme.onSurface
    Column(
        Modifier.fillMaxWidth().panel(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
            .navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        val kinds = song.kinds
        Canvas(
            Modifier.fillMaxWidth().height(30.dp)
                .pointerInput(song) { detectTapGestures { o -> vm.seekTo(o.x / size.width * a.durationSec) } }
                .pointerInput(song) {
                    detectHorizontalDragGestures(
                        onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = { drag?.let { vm.seekTo(it * a.durationSec) }; drag = null },
                        onDragCancel = { drag = null },
                    ) { ch, _ -> drag = (ch.position.x / size.width).coerceIn(0f, 1f) }
                },
        ) {
            val w = size.width
            a.sections.forEachIndexed { i, s ->
                val x0 = (a.bars[s.start].start / a.durationSec * w).toFloat() + 1f
                val x1 = (a.bars[s.end - 1].end / a.durationSec * w).toFloat() - 1f
                drawRoundRect(kinds[i].color(), Offset(x0, 11.dp.toPx()), Size(max(1f, x1 - x0), 8.dp.toPx()), CornerRadius(2.dp.toPx()))
            }
            val p = drag ?: (pos.value / a.durationSec).toFloat()
            drawRoundRect(ink, Offset(p * w - 2.dp.toPx(), 3.dp.toPx()), Size(4.dp.toPx(), 24.dp.toPx()), CornerRadius(2.dp.toPx()))
        }
        val sec by remember { derivedStateOf { (drag?.let { it * a.durationSec } ?: pos.value).toInt() } }
        Row(Modifier.fillMaxWidth()) {
            Text(fmt(sec.toDouble()), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(fmt(a.durationSec), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("♩ ${a.bpm.toInt()}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            IconButton(onClick = {
                val b = a.bars[curBar]
                vm.seekBar(if (pos.value - b.start > 0.6) curBar else curBar - 1)
            }) { Icon(Icons.Filled.SkipPrevious, "Предыдущий такт") }
            GlossyRoundButton(
                if (playing) Gloss.Red else Gloss.Green, if (playing) Gloss.RedDark else Gloss.GreenDark,
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, if (playing) "Пауза" else "Играть",
                vm::toggle, Modifier.padding(horizontal = 10.dp), size = 64.dp,
            )
            IconButton(onClick = { vm.seekBar(curBar + 1) }) { Icon(Icons.Filled.SkipNext, "Следующий такт") }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                TextButton(onClick = {
                    val l = listOf(1f, 0.75f, 0.5f, 1.25f); vm.setOptions(opts.copy(speed = l[(l.indexOf(opts.speed) + 1) % l.size]))
                }) { Text("${(opts.speed * 100).toInt()}%", color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(song: SavedSong, o: ViewOptions, set: (ViewOptions) -> Unit, close: () -> Unit) {
    ModalBottomSheet(onDismissRequest = close, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 24.dp)) {
            val k = song.analysis
            Stepper("Тональность", "оценка: ${ChordEngine.NOTES[Math.floorMod(k.keyRoot + o.transpose, 12)]}${if (k.keyMinor) "m" else ""}",
                (if (o.transpose > 0) "+" else "") + o.transpose, { set(o.copy(transpose = maxOf(-11, o.transpose - 1))) }, { set(o.copy(transpose = minOf(11, o.transpose + 1))) })
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Stepper("Каподастр", if (o.capo > 0) "показаны формы с каподастром" else "аккорды как звучат",
                if (o.capo == 0) "нет" else "${o.capo} лад", { set(o.copy(capo = maxOf(0, o.capo - 1))) }, { set(o.copy(capo = minOf(9, o.capo + 1))) })
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Скорость", Modifier.weight(1f))
                Row(Modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(3.dp)) {
                    listOf(0.5f, 0.75f, 1f, 1.25f).forEach { v ->
                        val on = o.speed == v
                        Box(Modifier.clip(RoundedCornerShape(9.dp)).background(if (on) MaterialTheme.colorScheme.surface else Color.Transparent)
                            .clickable { set(o.copy(speed = v)) }.padding(horizontal = 10.dp, vertical = 9.dp)) {
                            Text("${(v * 100).toInt()}%", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable { set(o.copy(simplify = !o.simplify)) }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Без септаккордов")
                    Text("Am7 → Am, G7 → G", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(o.simplify, { set(o.copy(simplify = it)) }, colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF27B8A2)))
            }
        }
    }
}

@Composable
private fun Stepper(title: String, sub: String, value: String, minus: () -> Unit, plus: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(sub, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FilledTonalButton(onClick = minus, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(44.dp), shape = RoundedCornerShape(12.dp)) { Text("−", fontSize = 20.sp) }
        Text(value, fontWeight = FontWeight.Bold, modifier = Modifier.width(64.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        FilledTonalButton(onClick = plus, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(44.dp), shape = RoundedCornerShape(12.dp)) { Text("+", fontSize = 20.sp) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun KindSheet(current: SectionKind, pick: (SectionKind) -> Unit, close: () -> Unit) {
    ModalBottomSheet(onDismissRequest = close, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 28.dp)) {
            Text("Что это за часть?", style = MaterialTheme.typography.titleMedium)
            Text("Части определяются автоматически. Если ошиблись, выберите правильную.", fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionKind.entries.forEach { k ->
                    val on = k == current
                    Text(k.ru, fontWeight = FontWeight.SemiBold, color = if (on) Color.White else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (on) k.color() else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { pick(k) }.padding(horizontal = 16.dp, vertical = 12.dp))
                }
            }
        }
    }
}
