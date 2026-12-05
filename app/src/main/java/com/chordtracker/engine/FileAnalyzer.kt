package com.chordtracker.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Отрезок песни с одним аккордом. chord == null — тишина или нет аккорда. */
data class ChordSegment(val startSec: Double, val endSec: Double, val chord: Chord?)

data class SongAnalysis(
    val segments: List<ChordSegment>,
    val durationSec: Double,
    val keyRoot: Int,
    val keyMinor: Boolean,
)

/**
 * Анализ целой записи: окна FFT → спектр по нотам → хрома (бас и верх отдельно) →
 * сопоставление с шаблонами аккордов → сглаживание Витерби → склейка в отрезки.
 * Чистый Kotlin без Android, на вход — моно PCM с частотой [SAMPLE_RATE].
 * Это тот же алгоритм, что в веб-версии (проверен на синтетической гитаре).
 */
object FileAnalyzer {
    const val SAMPLE_RATE = 11025
    private const val N = 4096
    private const val HOP = 1024
    private const val MLO = 36   // C2
    private const val MHI = 88   // E6
    private const val BETA = 14.0
    private const val SWITCH_PENALTY = 3.2
    private const val MIN_SEGMENT_SEC = 0.45

    private class Template(val chord: Chord, val v: DoubleArray, val prior: Double)

    private val usedTypes = listOf(
        ChordType.MAJ to 0.0,
        ChordType.MIN to 0.0,
        ChordType.DOM7 to -0.04,
        ChordType.MIN7 to -0.04,
        ChordType.MAJ7 to -0.06,
    )

    private val templates: List<Template> by lazy {
        usedTypes.flatMap { (type, prior) ->
            (0 until 12).map { root ->
                val v = DoubleArray(12)
                type.intervals.forEachIndexed { i, iv -> v[(root + iv) % 12] = if (i > 0 && iv == 7) 0.9 else 1.0 }
                val n = sqrt(v.sumOf { it * it })
                for (i in 0 until 12) v[i] /= n
                Template(Chord(root, type), v, prior)
            }
        }
    }

    fun analyze(x: FloatArray, sr: Int = SAMPLE_RATE, progress: (Float) -> Unit = {}): SongAnalysis {
        val win = DoubleArray(N) { 0.5 - 0.5 * cos(2 * PI * it / N) }
        val nn = MHI - MLO + 1
        // Таблица: бин FFT → нота и вес
        val mapK = ArrayList<Int>(); val mapN = ArrayList<Int>(); val mapW = ArrayList<Double>()
        for (k in 1 until N / 2) {
            val f = k.toDouble() * sr / N
            if (f < 60 || f > 2200) continue
            val m = 69 + 12 * ln(f / 440) / ln(2.0)
            val n = m.roundToInt()
            if (n < MLO || n > MHI) continue
            val d = abs(m - n)
            if (d > 0.42) continue
            mapK += k; mapN += n - MLO; mapW += cos(d * PI / 1.2)
        }
        val nF = max(1, (x.size - N) / HOP + 1)
        val chroma = Array(nF) { DoubleArray(12) }
        val bass = Array(nF) { DoubleArray(12) }
        val energy = DoubleArray(nF)
        val re = DoubleArray(N); val im = DoubleArray(N)
        val ns = DoubleArray(nn); val wh = DoubleArray(nn)
        for (f in 0 until nF) {
            val o = f * HOP
            var e = 0.0
            for (i in 0 until N) {
                val s = if (o + i < x.size) x[o + i].toDouble() else 0.0
                re[i] = s * win[i]; im[i] = 0.0; e += s * s
            }
            energy[f] = sqrt(e / N)
            fft(re, im)
            ns.fill(0.0)
            for (j in mapK.indices) { val k = mapK[j]; ns[mapN[j]] += mapW[j] * hypot(re[k], im[k]) }
            for (n in 0 until nn) ns[n] = ln1p(10 * ns[n])
            for (n in 0 until nn) {
                var s = 0.0; var c = 0
                for (j in n - 7..n + 7) if (j in 0 until nn) { s += ns[j]; c++ }
                wh[n] = max(0.0, ns[n] - 0.9 * s / c)
            }
            for (n in 0 until nn) {
                val midi = n + MLO; val pc = midi % 12
                if (midi >= 48) chroma[f][pc] += wh[n]
                if (midi <= 59) bass[f][pc] += wh[n] * (if (midi <= 52) 1.0 else 0.6)
            }
            if (f % 200 == 0) progress(0.85f * f / nF)
        }
        val c = smooth(chroma, 3); val b = smooth(bass, 3)
        val maxE = energy.maxOrNull() ?: 0.0
        val t = templates; val nS = t.size + 1 // последний — «нет аккорда»
        val emis = DoubleArray(nF * nS)
        for (f in 0 until nF) {
            val cn = norm(c[f]).coerceAtLeast(1e-9); val bn = norm(b[f]).coerceAtLeast(1e-9)
            val quiet = energy[f] < maxE * 0.03 || cn < 1e-3
            for (s in t.indices) {
                val tp = t[s]
                var d = 0.0
                for (p in 0 until 12) d += tp.v[p] * c[f][p]
                d /= cn
                val bb = b[f][tp.chord.root] / bn
                emis[f * nS + s] = BETA * (d + 0.12 * bb + tp.prior) - (if (quiet) BETA else 0.0)
            }
            emis[f * nS + t.size] = BETA * (if (quiet) 1.2 else 0.45)
        }
        // Витерби с одинаковым штрафом за смену аккорда
        var prev = DoubleArray(nS) { emis[it] }; var cur = DoubleArray(nS)
        val bp = ShortArray(nF * nS)
        for (f in 1 until nF) {
            var best = Double.NEGATIVE_INFINITY; var bi = 0
            for (s in 0 until nS) if (prev[s] > best) { best = prev[s]; bi = s }
            val sw = best - SWITCH_PENALTY
            for (s in 0 until nS) {
                if (prev[s] >= sw) { cur[s] = prev[s]; bp[f * nS + s] = s.toShort() }
                else { cur[s] = sw; bp[f * nS + s] = bi.toShort() }
                cur[s] += emis[f * nS + s]
            }
            val tmp = prev; prev = cur; cur = tmp
        }
        var s = prev.indices.maxByOrNull { prev[it] } ?: 0
        val path = IntArray(nF)
        for (f in nF - 1 downTo 0) { path[f] = s; s = bp[f * nS + s].toInt() }
        progress(0.97f)

        val dt = HOP.toDouble() / sr; val off = N / 2.0 / sr
        val dur = x.size.toDouble() / sr
        data class Seg(val s: Int, var start: Double, var end: Double)
        val segs = ArrayList<Seg>()
        for (f in 0 until nF) {
            val tt = if (f == 0) 0.0 else off + f * dt - dt / 2
            if (segs.isEmpty() || segs.last().s != path[f]) segs += Seg(path[f], tt, 0.0)
        }
        for (i in segs.indices) segs[i].end = if (i + 1 < segs.size) segs[i + 1].start else dur
        var changed = true
        while (changed) {
            changed = false
            for (i in segs.indices) {
                val g = segs[i]
                if (g.end - g.start < MIN_SEGMENT_SEC && segs.size > 1) {
                    val l = segs.getOrNull(i - 1); val r = segs.getOrNull(i + 1)
                    if (l != null && (r == null || l.end - l.start >= r.end - r.start)) l.end = g.end else r!!.start = g.start
                    segs.removeAt(i); changed = true; break
                }
            }
            for (i in 1 until segs.size) if (segs[i].s == segs[i - 1].s) {
                segs[i - 1].end = segs[i].end; segs.removeAt(i); changed = true; break
            }
        }
        val out = segs.map { ChordSegment(it.start, it.end, if (it.s == t.size) null else t[it.s].chord) }

        // Тональность по профилям Крумхансла
        val maj = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
        val min = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.6, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)
        val tot = DoubleArray(12)
        for (v in c) { val n = norm(v).coerceAtLeast(1e-9); for (p in 0 until 12) tot[p] += v[p] / n }
        var kr = 0; var km = false; var kc = -2.0
        for (r in 0 until 12) {
            val a = corr(tot, DoubleArray(12) { maj[(it - r + 12) % 12] })
            val m = corr(tot, DoubleArray(12) { min[(it - r + 12) % 12] })
            if (a > kc) { kr = r; km = false; kc = a }
            if (m > kc) { kr = r; km = true; kc = m }
        }
        progress(1f)
        return SongAnalysis(out, dur, kr, km)
    }

    /** Простейший ресемплер: усреднение (антиалиасинг) + линейная интерполяция. */
    fun resample(x: FloatArray, from: Int, to: Int = SAMPLE_RATE): FloatArray {
        if (from == to) return x
        val ratio = from.toDouble() / to
        val r = max(1, ratio.toInt())
        val outLen = (x.size / ratio).toInt()
        val out = FloatArray(outLen)
        for (i in 0 until outLen) {
            val pos = i * ratio; val i0 = pos.toInt()
            var s = 0.0; var c = 0
            for (j in i0 until minOf(i0 + r, x.size)) { s += x[j]; c++ }
            out[i] = if (c > 0) (s / c).toFloat() else 0f
        }
        return out
    }

    private fun norm(v: DoubleArray) = sqrt(v.sumOf { it * it })

    private fun smooth(a: Array<DoubleArray>, r: Int) = Array(a.size) { i ->
        val o = DoubleArray(12); var c = 0
        for (j in i - r..i + r) if (j in a.indices) { for (p in 0 until 12) o[p] += a[j][p]; c++ }
        for (p in 0 until 12) o[p] /= c
        o
    }

    private fun corr(a: DoubleArray, b: DoubleArray): Double {
        val ma = a.average(); val mb = b.average()
        var n = 0.0; var da = 0.0; var db = 0.0
        for (i in 0 until 12) { n += (a[i] - ma) * (b[i] - mb); da += (a[i] - ma) * (a[i] - ma); db += (b[i] - mb) * (b[i] - mb) }
        return n / sqrt(da * db)
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var len = 2
        while (len <= n) {
            val a = -2 * PI / len; val wr = cos(a); val wi = sin(a)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val p = i + k; val q = p + len / 2
                    val tr = re[q] * cr - im[q] * ci; val ti = re[q] * ci + im[q] * cr
                    re[q] = re[p] - tr; im[q] = im[p] - ti; re[p] += tr; im[p] += ti
                    val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
