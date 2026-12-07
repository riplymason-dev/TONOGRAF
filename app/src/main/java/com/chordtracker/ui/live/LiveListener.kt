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
    val sound: Boolean = false,          // слышен ли звук (для индикатора «слушаю»)
    val chord: Chord? = null,            // последний уверенно распознанный аккорд, держится до смены
    val history: List<HistoryItem> = emptyList(),
    val error: String? = null,
)

/**
 * Reads the microphone with AudioRecord (44.1 kHz mono float), runs Chroma + ChordTracker
 * on an 8192-sample window every 2206 samples (50 ms) and publishes [LiveUi].
 * Caller must hold RECORD_AUDIO before [start].
 */
class LiveListener(private val scope: CoroutineScope) {
    private val _ui = MutableStateFlow(LiveUi())
    val ui: StateFlow<LiveUi> = _ui.asStateFlow()
    private var job: Job? = null

    // запись звука во время прослушивания (22 050 Гц, 16 бит), чтобы сохранить её как песню
    private val recLock = Any()
    private var rec = ShortArray(22050 * 60)
    private var recLen = 0
    private val maxRec = 22050 * 60 * 10

    /** Секунд записано с последнего сброса. */
    fun recordedSeconds(): Double = synchronized(recLock) { recLen / 22050.0 }

    /** Забрать запись и начать новую. */
    fun takeRecording(): ShortArray = synchronized(recLock) { val r = rec.copyOf(recLen); recLen = 0; _ui.value = _ui.value.copy(history = emptyList(), chord = null); r }

    private fun append(hop: FloatArray) = synchronized(recLock) {
        var i = 0
        while (i + 1 < hop.size && recLen < maxRec) {
            if (recLen == rec.size) rec = rec.copyOf(minOf(maxRec, rec.size * 2))
            rec[recLen++] = (((hop[i] + hop[i + 1]) * 0.5f).coerceIn(-1f, 1f) * 32767).toInt().toShort()
            i += 2
        }
    }

    companion object {
        const val SR = 44100
        const val HOP = 2206 // 50 мс: быстрее реагирует на смену аккорда
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (job != null) return
        job = scope.launch(Dispatchers.Default) {
            val minBuf = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            // сначала «сырой» микрофон без обработки (UNPROCESSED): шумодав телефона гасит тянущиеся
            // звуки струн как «шум». Если телефон его не даёт — VOICE_RECOGNITION с минимальной обработкой.
            fun open(src: Int): AudioRecord? = try {
                AudioRecord(src, SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, maxOf(minBuf, HOP * 4 * 4))
                    .let { if (it.state == AudioRecord.STATE_INITIALIZED) it else { it.release(); null } }
            } catch (e: Exception) { null }
            val rec = open(MediaRecorder.AudioSource.UNPROCESSED) ?: open(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            if (rec == null) {
                _ui.value = _ui.value.copy(listening = false, error = "Не удалось открыть микрофон")
                job = null; return@launch
            }
            // выключаем шумодав, автоусиление и эхоподавление, если телефон включил их сам
            runCatching { android.media.audiofx.NoiseSuppressor.create(rec.audioSessionId)?.enabled = false }
            runCatching { android.media.audiofx.AutomaticGainControl.create(rec.audioSessionId)?.enabled = false }
            runCatching { android.media.audiofx.AcousticEchoCanceler.create(rec.audioSessionId)?.enabled = false }
            val tracker = ChordTracker(hopMs = HOP * 1000 / SR)
            val window = FloatArray(Chroma.FRAME)
            val hop = FloatArray(HOP)
            val t0 = System.currentTimeMillis()
            var lastOk = t0
            _ui.value = _ui.value.copy(listening = true, error = null)
            rec.startRecording()
            try {
                while (isActive) {
                    var got = 0
                    while (got < HOP && isActive) {
                        val r = rec.read(hop, got, HOP - got, AudioRecord.READ_BLOCKING)
                        if (r < 0) throw IllegalStateException("AudioRecord error $r")
                        got += r
                    }
                    append(hop)
                    // slide the window left by HOP and append the new samples
                    System.arraycopy(window, HOP, window, 0, Chroma.FRAME - HOP)
                    System.arraycopy(hop, 0, window, Chroma.FRAME - HOP, HOP)
                    val st = tracker.push(Chroma.analyzeFrame(window, SR))
                    // 2 с без уверенного аккорда (тишина, разговор) — окно гаснет, старый аккорд не висит
                    val now = System.currentTimeMillis()
                    if (st.kind == TrackStateKind.OK) lastOk = now
                    else if (tracker.current != null && now - lastOk > 2000) { tracker.reset() }
                    val prev = _ui.value
                    val hist = if (st.changed && st.current != null)
                        (prev.history + HistoryItem(st.current!!, System.currentTimeMillis() - t0)).takeLast(50)
                    else prev.history
                    val next = prev.copy(sound = st.kind != TrackStateKind.SILENCE, chord = tracker.current, history = hist, error = null)
                    if (next != prev) _ui.value = next
                }
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(error = "Микрофон перестал отвечать")
            } finally {
                rec.stop(); rec.release()
                _ui.value = _ui.value.copy(listening = false, sound = false, chord = null)
                job = null
            }
        }
    }

    fun stop() { job?.cancel() }
}
