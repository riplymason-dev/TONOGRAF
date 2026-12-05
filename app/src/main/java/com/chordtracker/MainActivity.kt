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
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            ChordScanTheme {
                val screen by vm.screen.collectAsStateWithLifecycle()
                val busy by vm.busy.collectAsStateWithLifecycle()
                val songs by vm.library.collectAsStateWithLifecycle()
                val error by vm.error.collectAsStateWithLifecycle()
                val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importAndAnalyze) }
                var splash by rememberSaveable { mutableStateOf(true) }
                LaunchedEffect(Unit) { delay(1600); splash = false }
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
                    when (screen) {
                        Screen.HOME -> Box(Modifier.navigationBarsPadding()) {
                            HomeScreen(songs, error, { picker.launch(arrayOf("audio/*", "video/*")) }, vm::openLive, vm::openDemo, vm::open, vm::delete)
                        }
                        Screen.SONG -> { BackHandler(onBack = vm::goHome); SongScreen(vm) }
                        Screen.LIVE -> {
                            BackHandler(onBack = vm::goHome)
                            Column(Modifier.navigationBarsPadding()) {
                                IconButton(onClick = vm::goHome, modifier = Modifier.padding(4.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
                                Box(Modifier.weight(1f)) { LiveScreen() }
                            }
                        }
                    }
                    busy?.let { BusyDialog(it, vm::cancelAnalysis) }
                }
                // заставка: картинка пользователя на весь экран, плавно исчезает
                AnimatedVisibility(splash, enter = EnterTransition.None, exit = fadeOut(tween(500))) {
                    Image(painterResource(R.drawable.splash), "ChordScan", contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().background(Color(0xFF1E120A)).clickable { splash = false })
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
