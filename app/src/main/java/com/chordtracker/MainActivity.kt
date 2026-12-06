package com.chordtracker

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.material3.Text
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.animation.fadeIn
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chordtracker.ui.AppViewModel
import com.chordtracker.ui.Screen
import com.chordtracker.ui.home.BusyDialog
import com.chordtracker.ui.home.HomeScreen
import com.chordtracker.ui.live.LiveScreen
import com.chordtracker.ui.song.SongScreen
import com.chordtracker.ui.theme.ChordScanTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            ChordScanTheme {
                val screen by vm.screen.collectAsStateWithLifecycle()
                val busy by vm.busy.collectAsStateWithLifecycle()
                val songs by vm.library.collectAsStateWithLifecycle()
                val error by vm.error.collectAsStateWithLifecycle()
                val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importAndAnalyze) }
                var splash by rememberSaveable { mutableStateOf(true) }
                var about by rememberSaveable { mutableStateOf(false) }
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
                    when (screen) {
                        Screen.HOME -> Box(Modifier.navigationBarsPadding()) {
                            HomeScreen(songs, error, { picker.launch(arrayOf("audio/*", "video/*")) }, vm::openLive, vm::openDemo, vm::open, vm::delete, vm::rename) { about = true }
                        }
                        Screen.SONG -> { BackHandler(onBack = vm::goHome); SongScreen(vm) }
                        Screen.LIVE -> Box(Modifier.navigationBarsPadding()) {
                            LiveScreen(onBack = vm::goHome, onSave = vm::saveRecording)
                        }
                    }
                    busy?.let { BusyDialog(it, vm::cancelAnalysis) }
                }
                // «О программе»: та же заставка, эмблема выше, под ней текст; нажатие возвращает назад
                if (about) BackHandler { about = false }
                AnimatedVisibility(about, enter = fadeIn(tween(250)), exit = fadeOut(tween(250))) {
                    BrandScreen(about = true) { about = false }
                }
                // заставка: картинка пользователя на весь экран, плавно исчезает
                AnimatedVisibility(splash, enter = EnterTransition.None, exit = fadeOut(tween(1000))) {
                    IntroSplash { splash = false }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Файл, которым поделились из другого приложения или открыли через «Открыть с помощью». */
    private fun handleIntent(i: Intent?) {
        val uri: Uri? = when (i?.action) {
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
            Intent.ACTION_VIEW -> i.data
            else -> null
        }
        uri?.let(vm::importAndAnalyze)
    }
}

/** Заставка и экран «О программе»: эмблема на тёмном фоне, для «О программе» ещё описание и авторство. */
@Composable
private fun BrandScreen(about: Boolean, logoAlpha: Float = 1f, onTap: () -> Unit) {
    Column(
        Modifier.fillMaxSize()
            .background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0xFF2E2924), Color(0xFF0C0B0A))))
            .clickable(onClick = onTap).systemBarsPadding().padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top,
    ) {
        if (about) Spacer(Modifier.height(48.dp)) else Spacer(Modifier.weight(0.18f))
        Image(painterResource(R.drawable.logo_tonograf), "ТОНОГРАФ", contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth(0.86f).widthIn(max = 460.dp).aspectRatio(1320f / 765f).graphicsLayer { alpha = logoAlpha })
        if (!about) {
            Text("Распознавание гитарных аккордов по звуку", color = Color(0xFFE9E2D8), fontSize = 18.sp, lineHeight = 25.sp,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 20.dp).graphicsLayer { alpha = logoAlpha })
            Spacer(Modifier.weight(1f))
        }
        if (about) {
            Spacer(Modifier.weight(1f))
            Text(
                "ТОНОГРАФ определяет аккорды песни и раскладывает их по тактам, с куплетами и припевами.\n" +
                    "Работает без сети интернет.",
                color = Color(0xFFE9E2D8), fontSize = 16.sp, lineHeight = 23.sp, textAlign = TextAlign.Center,
            )
            Text("Версия ${BuildConfig.VERSION_NAME}", color = Color(0xFFA39A90), fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp))
            Spacer(Modifier.weight(1f))
            Text("2026 © ARTEZ WEB Custom", color = Color(0xFFE0A84E), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(28.dp))
        }
    }
}

/** Заставка: видео пользователя (без звука) на чёрном фоне, затем плавный уход на главный экран. Касание пропускает. */
@Composable
private fun IntroSplash(onDone: () -> Unit) {
    var finished by remember { mutableStateOf(false) }
    fun done() { if (!finished) { finished = true; onDone() } }
    LaunchedEffect(Unit) { delay(8000); done() } // страховка, если видео не запустится
    Box(Modifier.fillMaxSize().background(Color.Black).clickable { done() }, contentAlignment = Alignment.Center) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { c ->
                android.widget.VideoView(c).apply {
                    setVideoURI(android.net.Uri.parse("android.resource://${c.packageName}/${R.raw.intro_video}"))
                    setOnPreparedListener { mp -> mp.setVolume(0f, 0f); start() }
                    setOnCompletionListener { done() }
                    setOnErrorListener { _, _, _ -> done(); true }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
