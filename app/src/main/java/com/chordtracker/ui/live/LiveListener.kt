package com.chordtracker.ui.live

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.chordtracker.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class HistoryItem(val chord: Chord, val atMs: Long)

data class LiveUi(
    val listening: Boolean = false,
    val kind: TrackStateKind = TrackStateKind.SILENCE,
    val chord: Chord? = null,
    val confidence: Float = 0f,          // 0..1, mapped from score 0.6..1.0
    val chroma: DoubleArray = DoubleArray(12),
    val alternatives: List<Pair<Chord, Float>> = emptyList(),
    val history: List<HistoryItem> = emptyList(),
    val error: String? = null,
)

/**
 * Reads the microphone with AudioRecord (44.1 kHz mono float), runs Chroma + ChordTracker
 * on an 8192-sample window every 4410 samples (100 ms) and publishes [LiveUi].
 * Caller must hold RECORD_AUDIO before [start].
 */
class LiveListener(private val scope: CoroutineScope) {
    private val _ui = MutableStateFlow(LiveUi())
    val ui: StateFlow<LiveUi> = _ui.asStateFlow()
    private var job: Job? = null

    companion object {
        const val SR = 44100
        const val HOP = 4410
        private fun conf(score: Double) = ((score - 0.6) / 0.4).coerceIn(0.0, 1.0).toFloat()
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (job != null) return
        job = scope.launch(Dispatchers.Default) {
            val minBuf = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            val rec = try {
                // VOICE_RECOGNITION skips most of the phone's speech processing (AGC, noise suppression)
                AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SR, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_FLOAT, maxOf(minBuf, HOP * 4 * 4))
            } catch (e: Exception) { null }
            if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
                _ui.value = _ui.value.copy(listening = false, error = "Не удалось открыть микрофон")
                rec?.release(); job = null; return@launch
            }
            val tracker = ChordTracker()
            val window = FloatArray(Chroma.FRAME)
            val hop = FloatArray(HOP)
            val t0 = System.currentTimeMillis()
            _ui.value = LiveUi(listening = true)
            rec.startRecording()
            try {
                while (isActive) {
                    var got = 0
                    while (got < HOP && isActive) {
                        val r = rec.read(hop, got, HOP - got, AudioRecord.READ_BLOCKING)
                        if (r < 0) throw IllegalStateException("AudioRecord error $r")
                        got += r
                    }
                    // slide the window left by HOP and append the new samples
                    System.arraycopy(window, HOP, window, 0, Chroma.FRAME - HOP)
                    System.arraycopy(hop, 0, window, Chroma.FRAME - HOP, HOP)
                    val st = tracker.push(Chroma.analyzeFrame(window, SR))
                    val prev = _ui.value
                    val hist = if (st.changed && st.current != null)
                        (prev.history + HistoryItem(st.current!!, System.currentTimeMillis() - t0)).takeLast(50)
                    else prev.history
                    _ui.value = prev.copy(
                        kind = st.kind,
                        chord = st.current,
                        confidence = if (st.kind == TrackStateKind.SILENCE) 0f else conf(st.score),
                        chroma = st.chroma,
                        alternatives = st.ranked.drop(1).take(3).map { it.first to conf(it.second) },
                        history = hist,
                        error = null,
                    )
                }
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(error = "Микрофон перестал отвечать")
            } finally {
                rec.stop(); rec.release()
                _ui.value = _ui.value.copy(listening = false)
                job = null
            }
        }
    }

    fun stop() { job?.cancel() }
}
