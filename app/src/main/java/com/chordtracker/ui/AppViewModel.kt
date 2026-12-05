package com.chordtracker.ui

import android.app.Application
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chordtracker.data.SavedSong
import com.chordtracker.data.SongStore
import com.chordtracker.engine.AudioDecoder
import com.chordtracker.engine.DemoSong
import com.chordtracker.engine.SectionKind
import com.chordtracker.engine.SongAnalyzer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Screen { HOME, SONG, LIVE }

/** Ход анализа: шаг 0 — чтение звука, 1 — ритм, 2 — аккорды, 3 — части песни. */
data class Busy(val name: String, val progress: Float, val step: Int)

/** Настройки показа аккордов в открытой песне. */
data class ViewOptions(val transpose: Int = 0, val capo: Int = 0, val simplify: Boolean = false, val speed: Float = 1f)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = SongStore(app)

    val screen = MutableStateFlow(Screen.HOME)
    val library = MutableStateFlow<List<SavedSong>>(emptyList())
    val busy = MutableStateFlow<Busy?>(null)
    val error = MutableStateFlow<String?>(null)
    val song = MutableStateFlow<SavedSong?>(null)
    val options = MutableStateFlow(ViewOptions())
    val loopSection = MutableStateFlow(-1)
    val variants = MutableStateFlow<Map<String, Int>>(emptyMap())

    private val _pos = MutableStateFlow(0.0)
    val position: StateFlow<Double> = _pos
    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing

    private var player: MediaPlayer? = null
    private var job: Job? = null

    init {
        refresh()
        viewModelScope.launch {
            while (isActive) {
                delay(30)
                val p = player ?: continue
                if (!p.isPlaying) continue
                var t = p.currentPosition / 1000.0
                val s = song.value; val loop = loopSection.value
                if (s != null && loop in s.analysis.sections.indices) {
                    val sec = s.analysis.sections[loop]
                    val t0 = s.analysis.bars[sec.start].start; val t1 = s.analysis.bars[sec.end - 1].end
                    if (t >= t1 - 0.03 || t < t0 - 0.5) { p.seekTo((t0 * 1000).toInt()); t = t0 }
                }
                _pos.value = t
            }
        }
    }

    private fun refresh() { viewModelScope.launch { library.value = withContext(Dispatchers.IO) { store.list() } } }

    fun goHome() { pause(); screen.value = Screen.HOME; refresh() }
    fun openLive() { pause(); screen.value = Screen.LIVE }

    /** Копирует файл в папку приложения (чтобы песня открывалась и офлайн), разбирает и сохраняет. */
    fun importAndAnalyze(uri: Uri) {
        job?.cancel()
        val ctx = getApplication<Application>()
        val name = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }?.substringBeforeLast('.') ?: "Песня"
        analyzeInto(name) { file -> ctx.contentResolver.openInputStream(uri)!!.use { inp -> file.outputStream().use { inp.copyTo(it) } } }
    }

    /** Запись с микрофона: сохраняется как песня (WAV) и разбирается по тактам. */
    fun saveRecording(name: String, samples: ShortArray, sr: Int) = analyzeInto(name) { file ->
        val n = samples.size
        val bb = java.nio.ByteBuffer.allocate(44 + n * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(sr).putInt(sr * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(n * 2)
        for (v in samples) bb.putShort(v)
        file.writeBytes(bb.array())
    }

    /** Демо-песня, чтобы сразу увидеть такты и части без своего файла. */
    fun openDemo() = analyzeInto("Демо-песня") { file -> DemoSong.writeWav(file) }

    private fun analyzeInto(name: String, fill: (File) -> Unit) {
        job?.cancel()
        val ctx = getApplication<Application>()
        error.value = null
        job = viewModelScope.launch {
            val id = System.currentTimeMillis().toString()
            val file = File(store.audioDir, id)
            try {
                busy.value = Busy(name, 0f, 0)
                withContext(Dispatchers.IO) { fill(file) }
                val decoded = withContext(Dispatchers.Default) {
                    AudioDecoder.decode(ctx, Uri.fromFile(file)) { p -> busy.value = Busy(name, 0.3f * p, 0) }
                }
                val analysis = withContext(Dispatchers.Default) {
                    SongAnalyzer.analyze(decoded.samples) { p ->
                        busy.value = Busy(name, 0.3f + 0.7f * p, if (p < 0.6f) 1 else if (p < 0.86f) 2 else 3)
                    }
                }
                val saved = SavedSong(id, name, System.currentTimeMillis(), file, analysis, analysis.sections.map { it.kind })
                withContext(Dispatchers.IO) { store.save(saved) }
                busy.value = null
                open(saved)
            } catch (e: Throwable) {
                busy.value = null
                file.delete()
                if (e is CancellationException) throw e
                error.value = "Не получилось прочитать этот файл. Попробуйте MP3 или WAV."
            }
        }
    }

    fun cancelAnalysis() { job?.cancel(); busy.value = null }

    fun open(s: SavedSong) {
        releasePlayer()
        song.value = s; options.value = ViewOptions(); loopSection.value = -1; variants.value = emptyMap()
        player = runCatching {
            MediaPlayer().apply {
                setDataSource(s.audio.absolutePath); prepare()
                setOnCompletionListener { _playing.value = false }
            }
        }.getOrNull()
        if (player == null) error.value = "Аудиофайл этой песни не найден."
        _pos.value = 0.0
        screen.value = Screen.SONG
    }

    fun rename(s: SavedSong, name: String) {
        val n = name.trim(); if (n.isEmpty() || n == s.name) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.save(SavedSong(s.id, n, s.created, s.audio, s.analysis, s.kinds)) }
            refresh()
        }
    }

    fun delete(s: SavedSong) { viewModelScope.launch { withContext(Dispatchers.IO) { store.delete(s.id) }; refresh() } }

    fun setKind(section: Int, kind: SectionKind) {
        val s = song.value ?: return
        val k = s.kinds.toMutableList().also { it[section] = kind }
        val ns = SavedSong(s.id, s.name, s.created, s.audio, s.analysis, k)
        song.value = ns
        viewModelScope.launch(Dispatchers.IO) { store.save(ns) }
    }

    fun toggle() {
        val p = player ?: return
        if (p.isPlaying) pause() else {
            if (_pos.value >= p.duration / 1000.0 - 0.05) p.seekTo(0)
            applySpeed(p); p.start(); _playing.value = true
        }
    }

    fun pause() { player?.let { if (it.isPlaying) it.pause() }; _playing.value = false }

    fun seekTo(sec: Double) {
        val p = player ?: return
        val t = sec.coerceIn(0.0, p.duration / 1000.0)
        p.seekTo((t * 1000).toInt()); _pos.value = t
    }

    fun seekBar(i: Int) {
        val bars = song.value?.analysis?.bars ?: return
        seekTo(bars[i.coerceIn(0, bars.size - 1)].start + 0.005)
    }

    fun toggleLoop(section: Int) {
        val s = song.value ?: return
        loopSection.value = if (loopSection.value == section) -1 else section
        if (loopSection.value >= 0) {
            val sec = s.analysis.sections[section]; val t = _pos.value
            val bars = s.analysis.bars
            if (t < bars[sec.start].start || t >= bars[sec.end - 1].end) seekBar(sec.start)
        }
    }

    fun setOptions(o: ViewOptions) {
        val speedChanged = o.speed != options.value.speed
        options.value = o
        if (speedChanged) player?.let { if (it.isPlaying) applySpeed(it) }
    }

    fun nextVariant(name: String) { variants.value = variants.value + (name to ((variants.value[name] ?: 0) + 1)) }

    private fun applySpeed(p: MediaPlayer) {
        runCatching { p.playbackParams = PlaybackParams().setSpeed(options.value.speed).setPitch(1f) }
    }

    private fun releasePlayer() { player?.release(); player = null; _playing.value = false; _pos.value = 0.0 }

    override fun onCleared() { releasePlayer() }
}
