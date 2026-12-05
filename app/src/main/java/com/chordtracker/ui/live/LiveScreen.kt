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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chordtracker.engine.Chord
import com.chordtracker.engine.ChordType
import com.chordtracker.ui.common.ChordSheet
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
private val OnAirRed = Color(0xFFD93025)
private val StartGreen = Color(0xFF3CC254)
private val StartGreenDark = Color(0xFF0B5A1E)
private val StopRed = Color(0xFFF0433A)
private val StopRedDark = Color(0xFF7E0C0C)

/** Круглая объёмная кнопка: металлический ободок, глянцевая цветная середина, белые значок и подпись. */
@Composable
private fun GlossyRoundButton(
    face: Color, faceDark: Color, icon: ImageVector, label: String, description: String, onClick: () -> Unit,
    size: Dp = 132.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        Modifier.size(size)
            .shadow(if (pressed) 3.dp else 10.dp, CircleShape)
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClickLabel = description, onClick = onClick)
            .drawBehind {
                val r = this.size.minDimension / 2f
                // металлический ободок
                drawCircle(Brush.linearGradient(listOf(Color(0xFFF2F2F2), Color(0xFF8E8E8E), Color(0xFFDADADA), Color(0xFF5E5E5E)),
                    start = Offset(0f, 0f), end = Offset(this.size.width, this.size.height)), r)
                drawCircle(Brush.linearGradient(listOf(Color(0xFF6A6A6A), Color(0xFFE6E6E6)),
                    start = Offset(0f, 0f), end = Offset(this.size.width, this.size.height)), r * 0.86f)
                // цветная середина, при нажатии чуть темнее
                val f = if (pressed) faceDark else face
                drawCircle(Brush.radialGradient(listOf(f, lerp(f, faceDark, 0.55f), faceDark),
                    center = Offset(center.x, center.y - r * 0.25f), radius = r * 0.95f), r * 0.80f)
                // блик сверху
                drawOval(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0f)),
                    startY = center.y - r * 0.76f, endY = center.y),
                    topLeft = Offset(center.x - r * 0.56f, center.y - r * 0.76f), size = Size(r * 1.12f, r * 0.72f))
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * 0.3f))
            Text(label, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
        }
    }
}

@Composable
fun LiveScreen(onBack: () -> Unit, onSave: (name: String, samples: ShortArray, sampleRate: Int) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val listener = remember { LiveListener(scope) }
    val ui by listener.ui.collectAsState()
    var denied by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<Chord?>(null) }
    var askSave by remember { mutableStateOf(false) }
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
    fun save() {
        val name = "Запись " + SimpleDateFormat("d MMM, HH:mm", Locale("ru")).format(Date())
        listener.stop()
        onSave(name, listener.takeRecording(), 22050)
    }
    fun stop() { if (hasRecording) save() else { listener.stop(); listener.takeRecording() } }
    fun exit() { if (hasRecording) askSave = true else onBack() }
    BackHandler(onBack = ::exit)

    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        // шапка: назад, табличка ON AIR и таймер; фиксированная высота
        val onAir = ui.listening
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = ::exit) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
            Text("Микрофон", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Row(
                Modifier.clip(RoundedCornerShape(8.dp))
                    .background(if (onAir) OnAirRed else MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Mic, null, tint = if (onAir) Color.White else muted, modifier = Modifier.size(16.dp))
                Text("ON AIR", color = if (onAir) Color.White else muted, fontSize = 14.sp, fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp, modifier = Modifier.padding(start = 6.dp))
            }
            Text("%d:%02d".format(seconds / 60, seconds % 60), color = if (onAir) MaterialTheme.colorScheme.onSurface else muted,
                fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(56.dp), textAlign = TextAlign.End)
        }
        // аккорд: фиксированная область
        Box(
            Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp).clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surface).clickable(enabled = ui.chord != null) { sheet = ui.chord },
            contentAlignment = Alignment.Center,
        ) {
            Text(ui.chord?.name ?: "—", fontSize = 104.sp, lineHeight = 108.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false,
                color = if (ui.chord == null) muted else MaterialTheme.colorScheme.onSurface)
            Text(
                when { ui.error != null -> ui.error!!; denied -> "Нужен доступ к микрофону"; ui.chord != null -> "Нажмите на аккорд, чтобы увидеть аппликатуру"; onAir -> "Играйте"; else -> "Нажмите ON AIR и играйте" },
                color = muted, fontSize = 14.sp, textAlign = TextAlign.Center, maxLines = 1,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
            )
        }
        // сыгранное: сетка по 4 в строке, цвет по аккорду, фиксированная высота
        Text("Сыграно", color = muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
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
                                .clickable { sheet = h.chord }.padding(horizontal = 8.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) { Text(h.chord.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (!onAir) GlossyRoundButton(
                face = StartGreen, faceDark = StartGreenDark, icon = Icons.Filled.Mic, label = "ON AIR",
                description = "Начать запись", onClick = ::startIfAllowed,
            ) else GlossyRoundButton(
                face = StopRed, faceDark = StopRedDark, icon = Icons.Filled.Stop, label = "СТОП",
                description = "Остановить и сохранить", onClick = ::stop,
            )
        }
        Text("После «Стоп» запись сохранится в «Мои песни» и разложится по тактам.", color = muted, fontSize = 12.sp,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(18.dp))
    }
    sheet?.let { ChordSheet(it) { sheet = null } }
    if (askSave) AlertDialog(
        onDismissRequest = { askSave = false },
        title = { Text("Сохранить запись?") },
        text = { Text("Сыгранное сохранится в «Мои песни» и разложится по тактам.") },
        confirmButton = { TextButton(onClick = { askSave = false; save() }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = { askSave = false; listener.stop(); listener.takeRecording(); onBack() }) { Text("Не сохранять") } },
    )
}
