package com.chordtracker.ui.live

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.min
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chordtracker.engine.Chord
import com.chordtracker.engine.ChordType
import com.chordtracker.ui.common.ChordDiagram
import com.chordtracker.engine.Fingerings
import com.chordtracker.ui.common.Gloss
import com.chordtracker.ui.common.BackPill
import com.chordtracker.ui.common.GlossyRoundButton
import com.chordtracker.ui.common.panel
import com.chordtracker.ui.theme.chordColor
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Экран «Микрофон». Кнопка ON AIR начинает запись, «Стоп» заканчивает её: запись сразу сохраняется
 * в «Мои песни» и раскладывается по тактам, как обычная песня. Во время записи крупно виден текущий аккорд
 * и сетка сыгранных. Все блоки фиксированного размера, экран не прокручивается и не прыгает.
 */
private val OnAirGreen = Color(0xFF2E9D44)
private val MicOffRed = Color(0xFFD93025)

@Composable
fun LiveScreen(onBack: () -> Unit, onSave: (name: String, samples: ShortArray, sampleRate: Int) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val listener = remember { LiveListener(scope) }
    val ui by listener.ui.collectAsState()
    var denied by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Chord?>(null) } // аккорд, выбранный в последовательности
    var variant by remember { mutableIntStateOf(0) }
    var naming by remember { mutableStateOf<String?>(null) } // окно названия записи
    var leaving by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(0) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> denied = !ok; if (ok) listener.start() }
    fun startIfAllowed() {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listener.start()
        else askMic.launch(Manifest.permission.RECORD_AUDIO)
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) listener.stop()
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); listener.stop() }
    }
    LaunchedEffect(Unit) { while (true) { seconds = listener.recordedSeconds().toInt(); delay(500) } }
    val view = LocalView.current
    DisposableEffect(ui.listening) { view.keepScreenOn = ui.listening; onDispose { view.keepScreenOn = false } }

    val hasRecording = seconds >= 3
    fun defaultName() = "Запись " + SimpleDateFormat("d MMM, HH:mm", Locale("ru")).format(Date())
    fun save(name: String) {
        listener.stop()
        onSave(name.trim().ifEmpty { defaultName() }, listener.takeRecording(), 22050)
    }
    fun discard() { listener.stop(); listener.takeRecording() }
    // «Стоп»: запись останавливается и сразу предлагается дать ей название
    fun stop() { listener.stop(); if (hasRecording) naming = defaultName() else discard() }
    fun exit() { if (hasRecording) { listener.stop(); leaving = true; naming = defaultName() } else onBack() }
    BackHandler(onBack = ::exit)

    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        // шапка: назад, табличка ON AIR и таймер; фиксированная высота
        val onAir = ui.listening
        Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            // крупная кнопка «Назад», в неё легко попасть пальцем
            BackPill(::exit)
            Spacer(Modifier.weight(1f))
            // индикатор состояния: красный перечёркнутый микрофон или зелёный пульсирующий
            val pulse = rememberInfiniteTransition(label = "pulse")
            val glow by pulse.animateFloat(0.35f, 0f, infiniteRepeatable(tween(1100), RepeatMode.Restart), label = "glow")
            val ring by pulse.animateFloat(1f, 1.45f, infiniteRepeatable(tween(1100), RepeatMode.Restart), label = "ring")
            Row(Modifier.width(186.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(end = 10.dp)) {
                    Text(if (onAir) "ON AIR" else "Микрофон", fontSize = 14.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp,
                        color = if (onAir) OnAirGreen else MaterialTheme.colorScheme.onSurface, maxLines = 1)
                    Text(if (onAir) "идёт запись · %d:%02d".format(seconds / 60, seconds % 60) else "выключен",
                        fontSize = 13.sp, color = muted, maxLines = 1)
                }
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    if (onAir) Box(Modifier.size(40.dp).graphicsLayer { scaleX = ring; scaleY = ring; alpha = glow * 2.5f }
                        .clip(CircleShape).background(OnAirGreen))
                    Box(Modifier.size(40.dp).clip(CircleShape).background(if (onAir) OnAirGreen else MicOffRed), contentAlignment = Alignment.Center) {
                        Icon(if (onAir) Icons.Filled.Mic else Icons.Filled.MicOff, null, tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                }
            }
        }
        // аккорд и его аппликатура прямо в большом окне; размеры фиксированы
        val shown = picked ?: ui.chord
        val shapes = remember(shown) { shown?.let { Fingerings.forChord(it) }.orEmpty() }
        LaunchedEffect(shown) { variant = 0 }
        val chordBox: @Composable (Modifier) -> Unit = { mod ->
            Column(
                mod.panel(RoundedCornerShape(28.dp))
                    .clickable(enabled = picked != null) { picked = null }.padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // во время игры только название, крупно; аппликатура — когда аккорд выбран в последовательности
                BoxWithConstraints(Modifier.fillMaxWidth().weight(if (picked != null) 0.4f else 1f), contentAlignment = Alignment.Center) {
                    FitText(shown?.label ?: "—", maxWidth * 0.68f, maxHeight * 0.8f,
                        if (shown == null) muted else MaterialTheme.colorScheme.onSurface)
                }
                if (picked != null) Box(Modifier.weight(0.6f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (shapes.isNotEmpty()) ChordDiagram(shapes[variant % shapes.size].frets,
                        Modifier.fillMaxHeight().clickable(enabled = shapes.size > 1) { variant++ })
                }
                Text(
                    when {
                        ui.error != null -> ui.error!!
                        denied -> "Нужен доступ к микрофону"
                        picked != null && shapes.size > 1 -> "Схема: другая аппликатура. Окно: назад к игре"
                        picked != null -> "Нажмите на окно, чтобы вернуться к игре"
                        ui.history.isNotEmpty() -> "Нажмите на аккорд ниже, чтобы увидеть аппликатуру"
                        onAir -> "Играйте"
                        else -> "Микрофон выключен"
                    },
                    color = muted, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.padding(top = 6.dp),
                )
            }

        }
        val sequence: @Composable () -> Unit = {
            // сыгранное: сетка по 4 в строке, цвет по аккорду, фиксированная высота
            Text("Последовательность аккордов", color = muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
            val last = ui.history.takeLast(12)
            val rows = (last.size + 3) / 4
            Column(Modifier.fillMaxWidth().height(138.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                for (r in maxOf(0, rows - 3) until rows) {
                    Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        for (k in 0 until 4) {
                            val h = last.getOrNull(r * 4 + k)
                            if (h == null) Spacer(Modifier.weight(1f))
                            else Box(
                                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(6.dp))
                                    .background(chordColor(h.chord.root, h.chord.type == ChordType.MIN || h.chord.type == ChordType.MIN7))
                                    .clickable { picked = h.chord }.padding(horizontal = 8.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) { Text(h.chord.label, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
                        }
                    }
                }
            }

        }
        val startStop: @Composable (Dp) -> Unit = { bs ->
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (!onAir) GlossyRoundButton(
                    size = bs, face = Gloss.Green, faceDark = Gloss.GreenDark, icon = Icons.Filled.Mic, label = "СТАРТ",
                    description = "Начать запись", onClick = ::startIfAllowed,
                ) else GlossyRoundButton(
                    size = bs, face = Gloss.Red, faceDark = Gloss.RedDark, icon = Icons.Filled.Stop, label = "СТОП",
                    description = "Остановить и сохранить", onClick = ::stop,
                )
            }
            Text(if (onAir) "Нажмите, чтобы остановить запись" else "Нажмите, чтобы начать запись", color = muted, fontSize = 14.sp,
                textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        }
        // в портрете всё столбиком; при повороте телефона окно аккорда слева, остальное справа
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            if (maxWidth > maxHeight) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                chordBox(Modifier.weight(1f).fillMaxHeight().padding(bottom = 4.dp))
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    sequence()
                    Spacer(Modifier.weight(1f))
                    startStop(84.dp)
                }
            } else Column(Modifier.fillMaxSize()) {
                chordBox(Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp))
                sequence()
                Spacer(Modifier.height(12.dp))
                startStop(132.dp)
            }
        }
    }
    naming?.let { n ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Название записи") },
            text = {
                Column {
                    OutlinedTextField(n, { naming = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Например, «Звезда по имени Солнце»") })
                    Text("Запись сохранится в «Мои песни» и разложится по тактам.", fontSize = 13.sp, color = muted, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = { TextButton(onClick = { naming = null; save(n) }) { Text("Сохранить") } },
            dismissButton = { TextButton(onClick = { naming = null; discard(); if (leaving) onBack() }) { Text("Не сохранять") } },
        )
    }
}

/** Название аккорда максимально крупно, но не шире [w] и не выше [h]: G и Cadd9 одинаково удобно читать. */
@Composable
private fun FitText(text: String, w: Dp, h: Dp, color: Color) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val base = TextStyle(fontSize = 100.sp, lineHeight = 100.sp, fontWeight = FontWeight.ExtraBold)
    val size = remember(text, w, h) {
        val r = measurer.measure(text, base, maxLines = 1, softWrap = false)
        val k = with(density) { min(w.toPx() / r.size.width, h.toPx() / r.size.height) }
        (100f * k).coerceIn(24f, 220f)
    }
    Text(text, style = base.copy(fontSize = size.sp, lineHeight = size.sp), color = color, maxLines = 1, softWrap = false)
}
