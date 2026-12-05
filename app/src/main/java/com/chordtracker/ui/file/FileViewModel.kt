package com.chordtracker.ui.file

import android.app.Application
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chordtracker.engine.AudioDecoder
import com.chordtracker.engine.FileAnalyzer
import com.chordtracker.engine.SongAnalysis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface FileUi {
    data object Empty : FileUi
    data class Loading(val progress: Float, val text: String) : FileUi
    data class Ready(val name: String, val analysis: SongAnalysis) : FileUi
    data class Error(val message: String) : FileUi
}

class FileViewModel(app: Application) : AndroidViewModel(app) {
    private val _ui = MutableStateFlow<FileUi>(FileUi.Empty)
    val ui: StateFlow<FileUi> = _ui
    private val _pos = MutableStateFlow(0.0)
    val position: StateFlow<Double> = _pos
    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing

    private var player: MediaPlayer? = null
    private var speed = 1f
    private var job: Job? = null

    init {
        viewModelScope.launch {
            while (isActive) {
                delay(40)
                player?.let { if (it.isPlaying) _pos.value = it.currentPosition / 1000.0 }
            }
        }
    }

    fun open(uri: Uri) {
        job?.cancel()
        releasePlayer()
        val ctx = getApplication<Application>()
        val name = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }?.substringBeforeLast('.') ?: "Песня"
        job = viewModelScope.launch {
            try {
                _ui.value = FileUi.Loading(0f, "Декодирую аудио…")
                val decoded = withContext(Dispatchers.Default) {
                    AudioDecoder.decode(ctx, uri) { p -> _ui.value = FileUi.Loading(0.35f * p, "Декодирую аудио… ${(p * 100).toInt()}%") }
                }
                val analysis = withContext(Dispatchers.Default) {
                    FileAnalyzer.analyze(decoded.samples) { p ->
                        _ui.value = FileUi.Loading(0.35f + 0.65f * p, "Распознаю аккорды… ${(p * 100).toInt()}%")
                    }
                }
                player = MediaPlayer().apply {
                    setDataSource(ctx, uri)
                    prepare()
                    setOnCompletionListener { _playing.value = false; _pos.value = duration / 1000.0 }
                }
                _pos.value = 0.0
                _ui.value = FileUi.Ready(name, analysis)
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _ui.value = FileUi.Error("Не получилось прочитать этот файл. Попробуйте MP3 или WAV. (${e.message ?: e.javaClass.simpleName})")
            }
        }
    }

    fun toggle() {
        val p = player ?: return
        if (p.isPlaying) { p.pause(); _playing.value = false }
        else {
            if (_pos.value >= p.duration / 1000.0 - 0.05) p.seekTo(0)
            applySpeed(p); p.start(); _playing.value = true
        }
    }

    fun seekTo(sec: Double) {
        val p = player ?: return
        p.seekTo((sec * 1000).toInt())
        _pos.value = sec
    }

    fun setSpeed(s: Float) { speed = s; player?.let { if (it.isPlaying) applySpeed(it) } }

    private fun applySpeed(p: MediaPlayer) {
        try { p.playbackParams = PlaybackParams().setSpeed(speed).setPitch(1f) } catch (_: Exception) {}
    }

    private fun releasePlayer() {
        player?.release(); player = null; _playing.value = false; _pos.value = 0.0
    }

    override fun onCleared() { releasePlayer() }
}
