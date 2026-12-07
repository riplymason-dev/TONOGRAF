package com.chordtracker.engine

import kotlin.math.*

enum class ChordType(val suffix: String, val ru: String, val intervals: IntArray, val prior: Double) {
    MAJ("", "мажор", intArrayOf(0, 4, 7), 0.0),
    MIN("m", "минор", intArrayOf(0, 3, 7), 0.0),
    DOM7("7", "доминантсептаккорд", intArrayOf(0, 4, 7, 10), -0.015),
    MAJ7("maj7", "большой мажорный септаккорд", intArrayOf(0, 4, 7, 11), -0.05),
    MIN7("m7", "малый минорный септаккорд", intArrayOf(0, 3, 7, 10), -0.02),
    SUS2("sus2", "с задержанием секунды", intArrayOf(0, 2, 7), -0.03),
    SUS4("sus4", "с задержанием кварты", intArrayOf(0, 5, 7), -0.05),
    DIM("dim", "уменьшённый", intArrayOf(0, 3, 6), -0.03),
    AUG("aug", "увеличенный", intArrayOf(0, 4, 8), -0.04),
    // новые типы — только в конец (в сохранённых песнях хранится порядковый номер)
    HDIM("m7b5", "полууменьшённый", intArrayOf(0, 3, 6, 10), -0.04),
    DIM7("dim7", "уменьшённый септаккорд", intArrayOf(0, 3, 6, 9), -0.03);
}

data class Chord(val root: Int, val type: ChordType) {
    val name: String get() = ChordEngine.NOTES[root] + type.suffix
    /** Для показа: с музыкальными знаками, B♭m, F♯7. */
    val label: String get() = ChordEngine.NOTES[root].replace("#", "♯").replace(Regex("(?<=^[A-G])b"), "♭") + type.suffix
    val pitchClasses: Set<Int> get() = type.intervals.map { (root + it) % 12 }.toSet()
    fun transpose(semitones: Int) = Chord(Math.floorMod(root + semitones, 12), type)
}

/** Template matching of a chromagram against 108 chords (12 roots × 9 types). */
object ChordEngine {
    val NOTES = arrayOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")
    /** Below this score the result is treated as "unsure". */
    const val CONFIDENT = 0.72

    // harmonics 1..5 of a string land on pitch classes +0, +0, +7, +0, +4 with falling weight
    private val HARM = arrayOf(0 to 1.0, 0 to 0.6, 7 to 0.36, 0 to 0.22, 4 to 0.13)
    private const val BASS_BONUS = 0.10

    val chords: List<Chord> = (0 until 12).flatMap { r -> ChordType.values().map { Chord(r, it) } }

    private val templates: Map<Chord, DoubleArray> = chords.associateWith { c ->
        val v = DoubleArray(12)
        for (i in c.type.intervals) for ((o, w) in HARM) v[(c.root + i + o) % 12] += w
        val n = sqrt(v.sumOf { it * it })
        for (k in 0 until 12) v[k] /= n
        v
    }

    /** Простой словарь для живого режима: мажор, минор, септаккорд. Меньше похожих вариантов — меньше скачков. */
    val SIMPLE = setOf(ChordType.MAJ, ChordType.MIN, ChordType.DOM7)

    fun rank(chroma: DoubleArray, bass: Int, types: Set<ChordType>? = null): List<Pair<Chord, Double>> =
        chords.filter { types == null || it.type in types }.map { c ->
            val t = templates.getValue(c)
            var s = 0.0
            for (i in 0 until 12) s += t[i] * chroma[i]
            s += c.type.prior
            if (bass == c.root) s += BASS_BONUS
            c to s
        }.sortedByDescending { it.second }
}

enum class TrackStateKind { SILENCE, UNSURE, OK }

class TrackState(
    val kind: TrackStateKind,
    val current: Chord?,
    val ranked: List<Pair<Chord, Double>>,
    val score: Double,
    val chroma: DoubleArray,
    /** true on the frame where [current] changed */
    val changed: Boolean,
)

/**
 * Сглаживание для живого режима. Показывается один аккорд, и он меняется только когда новый
 * уверенно побеждает: 3 кадра подряд (~300 мс), или 2 кадра сразу после удара по струнам с явным
 * отрывом от второго места. Неуверенные кадры и тишина не меняют показанный аккорд.
 * Словарь по умолчанию — мажор, минор, септаккорд (редкие типы чаще всего и путаются).
 * Кадр подавать каждые ~100 мс.
 */
class ChordTracker(private val gate: Double = 0.004, private val types: Set<ChordType>? = LIVE_TYPES, hopMs: Int = 100) {
    // пороги во времени, а не в кадрах: работает при любом шаге
    private val need = maxOf(2, (110 + hopMs - 1) / hopMs)        // ~110 мс устойчивости
    private val needOnset = maxOf(1, (50 + hopMs - 1) / hopMs)    // ~50 мс сразу после удара по струнам
    private val onsetHold = maxOf(2, 300 / hopMs)
    private val aSlow = 1 - Math.pow(1 - 0.6, hopMs / 50.0)
    private val ema = DoubleArray(12)
    private var level = 0.0
    private var floor = -1.0
    private var bass = -1
    private var cand: Chord? = null
    private var count = 0
    private var onsetRecent = 0
    private val past = ArrayDeque<Frame>()
    var current: Chord? = null
        private set

    fun reset() { ema.fill(0.0); level = 0.0; floor = -1.0; bass = -1; cand = null; count = 0; current = null; onsetRecent = 0 }

    fun push(f: Frame): TrackState {
        // порог тишины подстраивается под шум комнаты и чувствительность микрофона
        floor = if (floor < 0) f.rms else if (f.rms < floor) floor * 0.7 + f.rms * 0.3 else floor * 0.995 + f.rms * 0.005
        val g = minOf(gate, maxOf(0.0006, floor * 2.5))
        val onset = f.rms > level * 1.6 + g
        level = level * 0.8 + f.rms * 0.2
        if (onset) onsetRecent = onsetHold else if (onsetRecent > 0) onsetRecent--
        if (f.rms < g) {
            cand = null; count = 0
            return TrackState(TrackStateKind.SILENCE, current, emptyList(), 0.0, ema.copyOf(), false)
        }
        // не аккорд: один голос (речь, пение, одиночная нота) или плавающая высота (речь скользит, струна стоит)
        past.addLast(f); if (past.size > lag + 1) past.removeFirst()
        val stable = if (past.size > lag) stability(f, past.first()) else 1.0
        if (f.mono > MONO_MAX || stable < STABLE_MIN) {
            cand = null; count = 0
            return TrackState(TrackStateKind.UNSURE, current, emptyList(), 0.0, ema.copyOf(), false)
        }
        val a = if (onset) 0.85 else aSlow
        for (i in 0 until 12) ema[i] = ema[i] * (1 - a) + f.chroma[i] * a
        if (f.bass >= 0) bass = f.bass
        val ranked = ChordEngine.rank(ema, bass, types)
        val (best, score) = ranked[0]
        val margin = score - (ranked.getOrNull(1)?.second ?: 0.0)
        if (score < CONF || margin < 0.012) {
            return TrackState(TrackStateKind.UNSURE, current, ranked, score, ema.copyOf(), false)
        }
        val before = current
        if (best == current) { cand = null; count = 0 }
        else {
            if (best == cand) count++ else { cand = best; count = 1 }
            if (count >= need || (count >= needOnset && onsetRecent > 0 && margin > 0.04)) { current = best; cand = null; count = 0 }
        }
        return TrackState(TrackStateKind.OK, current, ranked, score, ema.copyOf(), current != before)
    }

    private val lag = maxOf(1, 100 / hopMs)

    /** Доля веса пиков кадра, у которых есть пик той же высоты (±12 центов) 100 мс назад. */
    private fun stability(f: Frame, old: Frame): Double {
        var e = 0.0; var t = 0.0
        for (i in f.peaks.indices) {
            t += f.peakW[i]
            if (old.peaks.any { abs(1200 * ln(it / f.peaks[i]) / ln(2.0)) < 12 }) e += f.peakW[i]
        }
        return if (t > 0) e / t else 0.0
    }

    companion object {
        /** Словарь живого режима: подобран по калибровочному набору (maj7, m7, dim, m7b5, dim7, aug, sus4). */
        val LIVE_TYPES: Set<ChordType> = ChordEngine.SIMPLE + setOf(ChordType.MAJ7, ChordType.MIN7, ChordType.DIM, ChordType.HDIM, ChordType.DIM7, ChordType.AUG, ChordType.SUS4)
        var CONF = 0.68; var MONO_MAX = 0.85; var STABLE_MIN = 0.45 }
}
