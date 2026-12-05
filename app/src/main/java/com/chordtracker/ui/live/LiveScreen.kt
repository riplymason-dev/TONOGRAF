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
import androidx.compose.material.icons.filled.Save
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
 * Режим «Слушаю». Микрофон включается сам при открытии экрана и выключается при выходе — кнопок пауза/стоп нет.
 * Один крупный аккорд, сетка сыгранных аккордов и одна кнопка «Сохранить»: запись звука сохраняется
 * в «Мои песни» и разбирается по тактам, как обычная песня. Все блоки фиксированного размера.
 */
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
            if (e == Lifecycle.Event.ON_START && !denied) startIfAllowed()
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); listener.stop() }
    }
    LaunchedEffect(Unit) { while (true) { seconds = listener.recordedSeconds().toInt(); delay(500) } }
    val view = LocalView.current
    DisposableEffect(ui.listening) { view.keepScreenOn = ui.listening; onDispose { view.keepScreenOn = false } }

    val hasRecording = ui.history.isNotEmpty() && seconds >= 3
    fun save() {
        val name = "Запись " + SimpleDateFormat("d MMM, HH:mm", Locale("ru")).format(Date())
        listener.stop()
        onSave(name, listener.takeRecording(), 22050)
    }
    fun exit() { if (hasRecording) askSave = true else onBack() }
    BackHandler(onBack = ::exit)

    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        // шапка: назад + статус, фиксированная высота
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = ::exit) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
            Text("Слушаю", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Box(Modifier.size(10.dp).clip(CircleShape).background(if (ui.listening && ui.sound) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
            Text("%d:%02d".format(seconds / 60, seconds % 60), color = muted, fontSize = 14.sp, modifier = Modifier.width(52.dp), textAlign = TextAlign.End)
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
                when { ui.error != null -> ui.error!!; denied -> "Нужен доступ к микрофону"; ui.chord != null -> "Нажмите на аккорд, чтобы увидеть аппликатуру"; else -> "Играйте, я слушаю" },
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
        Button(onClick = ::save, enabled = hasRecording, modifier = Modifier.fillMaxWidth().height(60.dp), shape = RoundedCornerShape(18.dp)) {
            Icon(Icons.Filled.Save, null)
            Text("Сохранить в «Мои песни»", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
        }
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
