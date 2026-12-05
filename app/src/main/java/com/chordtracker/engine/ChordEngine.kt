package com.chordtracker.engine

import kotlin.math.sqrt

enum class ChordType(val suffix: String, val ru: String, val intervals: IntArray, val prior: Double) {
    MAJ("", "мажор", intArrayOf(0, 4, 7), 0.0),
    MIN("m", "минор", intArrayOf(0, 3, 7), 0.0),
    DOM7("7", "доминантсептаккорд", intArrayOf(0, 4, 7, 10), -0.015),
    MAJ7("maj7", "большой мажорный септаккорд", intArrayOf(0, 4, 7, 11), -0.02),
    MIN7("m7", "малый минорный септаккорд", intArrayOf(0, 3, 7, 10), -0.015),
    SUS2("sus2", "с задержанием секунды", intArrayOf(0, 2, 7), -0.03),
    SUS4("sus4", "с задержанием кварты", intArrayOf(0, 5, 7), -0.03),
    DIM("dim", "уменьшённый", intArrayOf(0, 3, 6), -0.03),
    AUG("aug", "увеличенный", intArrayOf(0, 4, 8), -0.03);
}

data class Chord(val root: Int, val type: ChordType) {
    val name: String get() = ChordEngine.NOTES[root] + type.suffix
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
    private const val BASS_BONUS = 0.04

    val chords: List<Chord> = (0 until 12).flatMap { r -> ChordType.values().map { Chord(r, it) } }

    private val templates: Map<Chord, DoubleArray> = chords.associateWith { c ->
        val v = DoubleArray(12)
        for (i in c.type.intervals) for ((o, w) in HARM) v[(c.root + i + o) % 12] += w
        val n = sqrt(v.sumOf { it * it })
        for (k in 0 until 12) v[k] /= n
        v
    }

    fun rank(chroma: DoubleArray, bass: Int): List<Pair<Chord, Double>> =
        chords.map { c ->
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
 * Live smoothing for the microphone mode: exponential averaging of chroma,
 * faster reaction on a strum (onset), and a new chord is accepted only after
 * it wins two frames in a row (or one very confident frame right after a strum).
 * Feed one frame every ~100 ms.
 */
class ChordTracker(private val gate: Double = 0.004) {
    private val ema = DoubleArray(12)
    private var level = 0.0
    private var bass = -1
    private var cand: Chord? = null
    private var count = 0
    var current: Chord? = null
        private set

    fun reset() { ema.fill(0.0); level = 0.0; bass = -1; cand = null; count = 0; current = null }

    fun push(f: Frame): TrackState {
        val onset = f.rms > level * 1.8 + gate
        level = level * 0.8 + f.rms * 0.2
        if (f.rms < gate) {
            cand = null; count = 0
            return TrackState(TrackStateKind.SILENCE, current, emptyList(), 0.0, ema.copyOf(), false)
        }
        val a = if (onset) 0.85 else 0.35
        for (i in 0 until 12) ema[i] = ema[i] * (1 - a) + f.chroma[i] * a
        if (f.bass >= 0) bass = f.bass
        val ranked = ChordEngine.rank(ema, bass)
        val (best, score) = ranked[0]
        if (score < ChordEngine.CONFIDENT)
            return TrackState(TrackStateKind.UNSURE, current, ranked, score, ema.copyOf(), false)
        val before = current
        if (best == current) count = 0
        else if (best == cand) {
            count++
            if (count >= 2 || (score > 0.9 && onset)) { current = best; count = 0 }
        } else { cand = best; count = 1 }
        return TrackState(TrackStateKind.OK, current, ranked, score, ema.copyOf(), current != before)
    }
}
