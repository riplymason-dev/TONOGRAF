package com.chordtracker.ui.live

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import com.chordtracker.ui.theme.chordColor
import androidx.compose.ui.graphics.Color
import com.chordtracker.ui.common.ChordSheet

/**
 * Режим «Слушаю»: один крупный аккорд, без процентов, вариантов и подписей.
 * Все блоки фиксированного размера, поэтому экран не прыгает. Аппликатура — по нажатию на аккорд.
 */
@Composable
fun LiveScreen(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val listener = remember { LiveListener(scope) }
    val ui by listener.ui.collectAsState()
    var denied by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<Chord?>(null) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> denied = !ok; if (ok) listener.start() }
    fun toggle() {
        if (ui.listening) { listener.stop(); return }
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listener.start()
        else askMic.launch(Manifest.permission.RECORD_AUDIO)
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) listener.stop() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); listener.stop() }
    }
    // экран не гаснет, пока слушаем
    val view = LocalView.current
    DisposableEffect(ui.listening) { view.keepScreenOn = ui.listening; onDispose { view.keepScreenOn = false } }

    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxSize().padding(horizontal = 16.dp).padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // статус: фиксированная высота
        Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            val a by animateFloatAsState(if (ui.listening && ui.sound) 1f else 0.25f, label = "dot")
            Box(Modifier.size(10.dp).alpha(if (ui.listening) a else 0.25f).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            Text(if (ui.listening) "Слушаю" else "Микрофон выключен", color = muted, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
        }
        // аккорд: фиксированная область, текст не меняет размер
        Box(
            Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp).clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surface).clickable(enabled = ui.chord != null) { sheet = ui.chord },
            contentAlignment = Alignment.Center,
        ) {
            Text(ui.chord?.name ?: "—", fontSize = 104.sp, lineHeight = 108.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false,
                color = if (ui.chord == null) muted else MaterialTheme.colorScheme.onSurface)
            Text(
                when { ui.error != null -> ui.error!!; denied -> "Нужен доступ к микрофону"; ui.chord != null -> "Нажмите, чтобы увидеть аппликатуру"; ui.listening -> "Сыграйте аккорд"; else -> "Нажмите «Слушать»" },
                color = muted, fontSize = 14.sp, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
            )
        }
        // сыгранная последовательность: сетка по 4 в строке, цвет по аккорду (как в листе тактов)
        Text("Сыграно", color = muted, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp))
        val last = ui.history.takeLast(12)
        val rows = (last.size + 3) / 4
        Column(Modifier.fillMaxWidth().height(3 * 44.dp + 2 * 3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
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
        Button(onClick = ::toggle, modifier = Modifier.fillMaxWidth().height(60.dp), shape = RoundedCornerShape(18.dp)) {
            Icon(if (ui.listening) Icons.Filled.Stop else Icons.Filled.Mic, null)
            Text(if (ui.listening) "Остановить" else "Слушать", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
        }
    }
    sheet?.let { ChordSheet(it) { sheet = null } }
}
