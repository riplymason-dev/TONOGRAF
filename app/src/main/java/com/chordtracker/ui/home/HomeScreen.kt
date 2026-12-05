package com.chordtracker.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chordtracker.data.SavedSong
import com.chordtracker.ui.Busy
import com.chordtracker.ui.song.fmt
import com.chordtracker.ui.theme.Accent
import com.chordtracker.ui.common.Gloss
import com.chordtracker.ui.common.GlossyRoundButton
import com.chordtracker.ui.common.panel
import com.chordtracker.ui.theme.color

@Composable
fun HomeScreen(
    songs: List<SavedSong>, error: String?,
    onOpenFile: () -> Unit, onLive: () -> Unit, onDemo: () -> Unit, onOpen: (SavedSong) -> Unit, onDelete: (SavedSong) -> Unit,
    onRename: (SavedSong, String) -> Unit, onAbout: () -> Unit,
) {
    var confirm by remember { mutableStateOf<SavedSong?>(null) }
    var renaming by remember { mutableStateOf<Pair<SavedSong, String>?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 20.dp, 16.dp, 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.chordtracker.R.drawable.emblem), "О программе", Modifier.size(56.dp).clickable(onClick = onAbout))
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(color = Color(0xFFF4EFE8))) { append("Chord") }
                    withStyle(SpanStyle(color = Accent)) { append("Scan") }
                }, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(start = 12.dp).weight(1f).clickable(onClick = onAbout))
                val act = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
                IconButton(onClick = { act?.finishAndRemoveTask(); android.os.Process.killProcess(android.os.Process.myPid()) }) {
                    Icon(Icons.AutoMirrored.Filled.ExitToApp, "Выйти", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                "Аккорды песни по тактам, с куплетами и припевами. Работает без интернета, файл не покидает телефон.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
            )
            Text("Версия ${com.chordtracker.BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item { BigAction(Icons.Filled.Add, "Открыть песню", "MP3, M4A, WAV, OGG, FLAC", Gloss.Brass, Gloss.BrassDark, onOpenFile) }
        item { BigAction(Icons.Filled.Mic, "Микрофон", "Сыграйте сами: аккорды и такты сохранятся", Gloss.Green, Gloss.GreenDark, onLive) }
        item {
            Row(
                Modifier.fillMaxWidth().panel(RoundedCornerShape(16.dp)).clickable(onClick = onDemo).padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Попробовать на демо-песне", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("такты и части", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (error != null) item { Text(error, color = Accent, fontWeight = FontWeight.SemiBold) }
        item { Text("Мои песни", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp, start = 2.dp)) }
        if (songs.isEmpty()) item {
            Text("Здесь появятся разобранные песни. Они хранятся на телефоне и открываются без интернета.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        }
        items(songs, key = { it.id }) { s ->
            Row(
                Modifier.fillMaxWidth().panel(RoundedCornerShape(18.dp))
                    .clickable { onOpen(s) }.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(s.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${fmt(s.analysis.durationSec)} · ${s.analysis.bpm.toInt()} уд/мин · ${s.analysis.bars.size} тактов",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.padding(top = 8.dp).fillMaxWidth().height(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        s.analysis.sections.forEachIndexed { i, sec ->
                            Box(Modifier.weight((sec.end - sec.start).coerceAtLeast(1).toFloat()).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(s.kinds[i].color()))
                        }
                    }
                }
                IconButton(onClick = { renaming = s to s.name }) { Icon(Icons.Outlined.Edit, "Переименовать", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                IconButton(onClick = { confirm = s }) { Icon(Icons.Outlined.Delete, "Удалить", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
    renaming?.let { (s, n) ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Название") },
            text = { OutlinedTextField(n, { renaming = s to it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { onRename(s, n); renaming = null }) { Text("Сохранить") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Отмена") } },
        )
    }
    confirm?.let { s ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Удалить «${s.name}»?") },
            text = { Text("Песня и её разбор будут удалены с телефона.") },
            confirmButton = { TextButton(onClick = { onDelete(s); confirm = null }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun BigAction(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, face: Color, faceDark: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().panel(RoundedCornerShape(22.dp)).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlossyRoundButton(face, faceDark, icon, null, title, onClick, size = 60.dp)
        Column(Modifier.padding(start = 16.dp)) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(sub, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Окно прогресса анализа с понятными шагами. */
@Composable
fun BusyDialog(b: Busy, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(b.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LinearProgressIndicator(progress = { b.progress }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), trackColor = MaterialTheme.colorScheme.surfaceVariant)
                listOf("Читаю звук", "Ищу ритм и такты", "Распознаю аккорды", "Нахожу куплеты и припевы").forEachIndexed { i, t ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                            when {
                                i < b.step -> Box(Modifier.size(14.dp).clip(CircleShape).background(Color(0xFF27B8A2)))
                                i == b.step -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                                else -> Box(Modifier.size(14.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
                            }
                        }
                        Text(t, Modifier.padding(start = 10.dp), fontWeight = if (i == b.step) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (i <= b.step) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onCancel) { Text("Отмена") } },
    )
}
