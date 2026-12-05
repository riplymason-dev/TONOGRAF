package com.chordtracker.ui.live

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.chordtracker.engine.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Colours come from the app theme (ChordScanTheme), so this screen matches the rest of the app
private object LiveColors {
    val bg: Color @Composable get() = MaterialTheme.colorScheme.background
    val panel: Color @Composable get() = MaterialTheme.colorScheme.surface
    val panel2: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
    val ink: Color @Composable get() = MaterialTheme.colorScheme.onBackground
    val muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val accent: Color @Composable get() = MaterialTheme.colorScheme.primary
    val onAccent: Color @Composable get() = MaterialTheme.colorScheme.onPrimary
    val nickel: Color @Composable get() = MaterialTheme.colorScheme.outline
}

/** Microphone mode: listens to the guitar and shows the chord and its fingering live. */
@Composable
fun LiveScreen(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val listener = remember { LiveListener(scope) }
    val ui by listener.ui.collectAsState()
    var denied by remember { mutableStateOf(false) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        denied = !ok; if (ok) listener.start()
    }
    fun toggle() {
        if (ui.listening) { listener.stop(); return }
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listener.start()
        else askMic.launch(Manifest.permission.RECORD_AUDIO)
    }
    // stop the microphone when the app goes to background
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) listener.stop() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); listener.stop() }
    }

    val chord = ui.chord
    val voicings = remember(chord) { chord?.let { Fingerings.forChord(it) } ?: emptyList() }
    var vi by remember(chord) { mutableIntStateOf(0) }
    val sure = ui.kind == TrackStateKind.OK
    val nameColor by animateColorAsState(if (sure) LiveColors.ink else LiveColors.muted, label = "name")

    Column(
        modifier.fillMaxSize().background(LiveColors.bg).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Слушаю гитару", color = LiveColors.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            StatusPill(ui.listening)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(chord?.name ?: "—", color = nameColor, fontSize = 88.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 88.sp)
                Text(chord?.type?.ru ?: "Сыграйте аккорд", color = LiveColors.muted, fontSize = 15.sp)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { ui.confidence }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                    color = LiveColors.accent, trackColor = LiveColors.panel2,
                )
                Text(
                    when (ui.kind) {
                        TrackStateKind.SILENCE -> if (ui.listening) "Тишина, сыграйте аккорд" else "Нажмите «Слушать»"
                        TrackStateKind.UNSURE -> "Не уверен, звучит неразборчиво"
                        TrackStateKind.OK -> "Уверенность ${(ui.confidence * 100).toInt()}%"
                    }, color = LiveColors.muted, fontSize = 13.sp
                )
            }
            ChromaRing(ui.chroma, chord, Modifier.size(120.dp))
        }
        Column(Modifier.clip(RoundedCornerShape(20.dp)).background(LiveColors.panel).padding(10.dp)) {
            ChordDiagram(voicings.getOrNull(vi), Modifier.fillMaxWidth().aspectRatio(1.2f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { if (voicings.isNotEmpty()) vi = (vi - 1 + voicings.size) % voicings.size }) { Text("‹") }
                Text(
                    voicings.getOrNull(vi)?.let { "${it.label} · ${vi + 1} из ${voicings.size}" } ?: "Нет аппликатуры",
                    Modifier.weight(1f), color = LiveColors.muted, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                OutlinedButton(onClick = { if (voicings.isNotEmpty()) vi = (vi + 1) % voicings.size }) { Text("›") }
            }
        }
        if (ui.alternatives.isNotEmpty() && ui.kind != TrackStateKind.SILENCE) {
            Text("Похожие варианты", color = LiveColors.muted, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ui.alternatives.forEach { (c, p) -> Chip("${c.name} ${(p * 100).toInt()}%") }
            }
        }
        if (ui.history.isNotEmpty()) {
            Text("Сыграно", color = LiveColors.muted, fontSize = 13.sp)
            val ls = rememberLazyListState()
            LaunchedEffect(ui.history.size) { ls.animateScrollToItem(ui.history.size - 1) }
            LazyRow(state = ls, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(ui.history) { h ->
                    val last = h === ui.history.last()
                    Column(Modifier.clip(RoundedCornerShape(12.dp)).background(if (last) LiveColors.accent.copy(alpha = .35f) else LiveColors.panel2).padding(horizontal = 12.dp, vertical = 4.dp)) {
                        Text(h.chord.name, color = LiveColors.ink, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                        val s = h.atMs / 1000
                        Text("%d:%02d".format(s / 60, s % 60), color = LiveColors.muted, fontSize = 13.sp)
                    }
                }
            }
        }
        Button(
            onClick = ::toggle, modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = LiveColors.accent, contentColor = LiveColors.onAccent)
        ) { Text(if (ui.listening) "Остановить" else "Слушать микрофон", fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
        val msg = when {
            denied -> "Без доступа к микрофону режим не работает. Разрешите его в настройках приложения."
            ui.error != null -> ui.error
            ui.listening -> "Держите телефон в 30–50 см от гитары."
            else -> null
        }
        if (msg != null) Text(msg, color = LiveColors.muted, fontSize = 14.sp)
    }
}

@Composable
private fun StatusPill(on: Boolean) {
    Row(
        Modifier.clip(RoundedCornerShape(99.dp)).background(if (on) LiveColors.accent.copy(alpha = .22f) else LiveColors.panel2).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (on) { Box(Modifier.size(8.dp).clip(CircleShape).background(LiveColors.accent)); Spacer(Modifier.width(6.dp)) }
        Text(if (on) "Микрофон" else "Пауза", color = if (on) LiveColors.ink else LiveColors.muted, fontSize = 13.sp)
    }
}

@Composable
private fun Chip(text: String) =
    Text(text, Modifier.clip(RoundedCornerShape(10.dp)).background(LiveColors.panel2).padding(horizontal = 10.dp, vertical = 4.dp),
        color = LiveColors.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)

/** 12 segments C..B clockwise from the top; chord tones in accent, length = energy. */
@Composable
fun ChromaRing(chroma: DoubleArray, chord: Chord?, modifier: Modifier = Modifier) {
    val tones = chord?.pitchClasses ?: emptySet()
    val accent = LiveColors.accent; val nickel = LiveColors.nickel; val inkArgb = LiveColors.ink.toArgb()
    Canvas(modifier) {
        val c = center; val r0 = size.minDimension * 0.2f; val span = size.minDimension * 0.25f
        for (i in 0 until 12) {
            val v = (chroma[i] * 1.4).coerceIn(0.0, 1.0).toFloat()
            val a = (i / 12f) * 2 * PI.toFloat() - PI.toFloat() / 2 + 0.13f
            val r1 = r0 + 3 + v * span
            val on = i in tones
            drawLine(
                if (on) accent else nickel.copy(alpha = 0.25f + v * 0.5f),
                Offset(c.x + r0 * cos(a), c.y + r0 * sin(a)), Offset(c.x + r1 * cos(a), c.y + r1 * sin(a)),
                strokeWidth = size.minDimension * 0.11f
            )
        }
        chord?.let {
            val p = android.graphics.Paint().apply {
                color = inkArgb; textSize = size.minDimension * 0.15f
                textAlign = android.graphics.Paint.Align.CENTER; isFakeBoldText = true; isAntiAlias = true
            }
            drawContext.canvas.nativeCanvas.drawText(ChordEngine.NOTES[it.root], c.x, c.y + p.textSize * 0.35f, p)
        }
    }
}

/** Classic vertical chord box: 6 strings, 5 frets, open/muted marks on top, note names below. */
@Composable
fun ChordDiagram(f: Fingering?, modifier: Modifier = Modifier) {
    val accent = LiveColors.accent; val nickel = LiveColors.nickel; val ink = LiveColors.ink
    val mutedArgb = LiveColors.muted.toArgb()
    Canvas(modifier) {
        if (f == null) return@Canvas
        val left = size.width * 0.15f; val top = size.height * 0.16f
        val w = size.width * 0.75f; val h = size.height * 0.66f
        val sx = w / 5; val sy = h / 5
        val base = f.baseFret
        val txt = android.graphics.Paint().apply { isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER; textSize = sy * 0.42f }
        drawRect(nickel, Offset(left - 1, top - (if (base == 1) 7f else 2f)), Size(w + 2, if (base == 1) 7f else 2f))
        for (i in 1..5) drawLine(nickel.copy(alpha = .55f), Offset(left, top + i * sy), Offset(left + w, top + i * sy), 2f)
        for (i in 0 until 6) drawLine(nickel, Offset(left + i * sx, top), Offset(left + i * sx, top + h), 2.6f - i * 0.3f)
        if (base > 1) {
            txt.color = mutedArgb; txt.textAlign = android.graphics.Paint.Align.RIGHT
            drawContext.canvas.nativeCanvas.drawText("$base", left - 14, top + sy * 0.65f, txt)
            txt.textAlign = android.graphics.Paint.Align.CENTER
        }
        val dot = sy * 0.3f
        f.barre?.let { (fret, a, b) ->
            val y = top + (fret - base + 0.5f) * sy
            drawRoundRect(accent, Offset(left + a * sx - dot, y - dot), Size((b - a) * sx + 2 * dot, 2 * dot), CornerRadius(dot, dot))
        }
        val names = Fingerings.noteNames(f)
        f.frets.forEachIndexed { i, x ->
            val cx = left + i * sx
            when {
                x < 0 -> { txt.color = mutedArgb; drawContext.canvas.nativeCanvas.drawText("×", cx, top - 16, txt) }
                x == 0 -> drawCircle(ink, dot * 0.55f, Offset(cx, top - 22), style = Stroke(2.5f))
                else -> drawCircle(accent, dot, Offset(cx, top + (x - base + 0.5f) * sy))
            }
            names[i]?.let { n -> txt.color = mutedArgb; drawContext.canvas.nativeCanvas.drawText(n, cx, top + h + sy * 0.6f, txt) }
        }
    }
}
