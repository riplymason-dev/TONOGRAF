package com.chordtracker.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class SectionKind(val ru: String) {
    INTRO("Интро"), VERSE("Куплет"), CHORUS("Припев"), INTERLUDE("Проигрыш"), BRIDGE("Бридж"), OUTRO("Аутро")
}

/** Такт: 4 доли, у каждой доли свой аккорд (null — без аккорда). */
class Bar(val start: Double, val end: Double, val beats: DoubleArray, val chords: List<Chord?>, val energy: Double)

/** Часть песни: такты [start, end). */
data class Section(val start: Int, val end: Int, val kind: SectionKind)

data class ChordSegment(val startSec: Double, val endSec: Double, val chord: Chord?)

class SongAnalysis(
    val durationSec: Double,
    val bpm: Double,
    val bars: List<Bar>,
    val sections: List<Section>,
    val segments: List<ChordSegment>,
    val keyRoot: Int,
    val keyMinor: Boolean,
)

/**
 * Разбор записи целиком: хрома → вероятности аккордов → темп и доли → аккорды по долям
 * (Витерби с учётом сильных долей) → такты → части песни (повторы фраз + громкость).
 * Чистый Kotlin, на вход моно PCM [SAMPLE_RATE] Гц. Тот же алгоритм, что в веб-макете.
 */
object SongAnalyzer {
    const val SAMPLE_RATE = 11025

    private class Tpl(val chord: Chord, val v: DoubleArray, val prior: Double)
    // Словарь и штрафы подобраны по калибровочному набору: сложные типы со штрафом, чтобы не мешали простым.
    private val types = listOf(ChordType.MAJ to 0.0, ChordType.MIN to 0.0, ChordType.DOM7 to -0.04, ChordType.MAJ7 to -0.05,
        ChordType.MIN7 to -0.04, ChordType.DIM to -0.05, ChordType.HDIM to -0.05, ChordType.DIM7 to -0.05, ChordType.AUG to -0.06, ChordType.SUS4 to -0.06)
    private val T: List<Tpl> by lazy {
        types.flatMap { (ty, pr) ->
            (0 until 12).map { r ->
                val v = DoubleArray(12)
                ty.intervals.forEachIndexed { i, iv -> v[(r + iv) % 12] = if (i > 0 && iv == 7) 0.9 else 1.0 }
                val n = sqrt(v.sumOf { it * it }); for (i in 0 until 12) v[i] /= n
                Tpl(Chord(r, ty), v, pr)
            }
        }
    }
    private val NC get() = T.size
    /** Гармоники 1..8: сдвиг в полутонах и вес (для разложения спектра на ноты). */
    private val HARM: Array<Pair<Int, Double>> = Array(8) { k -> (12 * ln(k + 1.0) / ln(2.0)).roundToInt() to 0.75.pow(k) }

    private class Frames(val c: Array<DoubleArray>, val b: Array<DoubleArray>, val e: DoubleArray, val dt: Double, val t0: Double)
    private class Onset(val o: DoubleArray, val fps: Double, val t0: Double)

    fun analyze(x: FloatArray, sr: Int = SAMPLE_RATE, progress: (Float) -> Unit = {}): SongAnalysis {
        val dur = x.size.toDouble() / sr
        val f = chroma(x, sr) { progress(0.45f * it) }
        val on = onset(x, sr) { progress(0.45f + 0.15f * it) }
        val period = tempo(on)
        val bt = beats(on, period)
        progress(0.7f)
        val key = estimateKey(f.c)
        val dia = diatonic(key.first, key.second)
        val s = NC + 1
        val cs = smooth(f.c, 1); val bs = smooth(f.b, 1)
        val maxE = f.e.maxOrNull() ?: 0.0
        val nF = f.c.size
        val em = DoubleArray(nF * s)
        val beta = 14.0
        for (i in 0 until nF) {
            val cn = norm(cs[i]).coerceAtLeast(1e-9); val bn = norm(bs[i]).coerceAtLeast(1e-9)
            val quiet = f.e[i] < maxE * 0.03 || cn < 1e-3
            for (k in T.indices) {
                val t = T[k]; var d = 0.0
                for (p in 0 until 12) d += t.v[p] * cs[i][p]
                val bonus = if (t.chord.root * 100 + t.chord.type.ordinal in dia) 0.02 else 0.0
                em[i * s + k] = beta * (d / cn + 0.2 * bs[i][t.chord.root] / bn + t.prior + bonus) - (if (quiet) beta else 0.0)
            }
            em[i * s + NC] = beta * (if (quiet) 1.2 else 0.45)
        }
        val nb = bt.size
        val bEm = DoubleArray(nb * s); val bE = DoubleArray(nb); val bC = Array(nb) { DoubleArray(12) }
        for (i in 0 until nb) {
            val a = bt[i]; val b = if (i + 1 < nb) bt[i + 1] else dur
            var f0 = max(0, ceil((a - f.t0) / f.dt).toInt()); var f1 = min(nF - 1, floor((b - f.t0) / f.dt).toInt())
            if (f1 < f0) { f0 = ((a - f.t0) / f.dt).roundToInt().coerceIn(0, nF - 1); f1 = f0 }
            var e = 0.0
            for (fr in f0..f1) { for (k in 0 until s) bEm[i * s + k] += em[fr * s + k]; for (p in 0 until 12) bC[i][p] += cs[fr][p]; e += f.e[fr] }
            val k = f1 - f0 + 1
            for (q in 0 until s) bEm[i * s + q] *= 5.0 / k
            bE[i] = e / k
        }
        var path = viterbi(bEm, nb, s) { 9.0 }
        val ch4 = IntArray(4); for (i in 1 until nb) if (path[i] != path[i - 1]) ch4[i % 4]++
        val nr4 = DoubleArray(4); for (i in 0 until nb) nr4[i % 4] += bE[i]
        var phase = 0
        for (p in 1 until 4) if (ch4[p] + 1e-3 * nr4[p] > ch4[phase] + 1e-3 * nr4[phase]) phase = p
        path = viterbi(bEm, nb, s) { i -> when (((i - phase) % 4 + 4) % 4) { 0 -> 5.0; 2 -> 11.0; else -> 20.0 } }
        progress(0.85f)

        val beatLen = if (nb > 1) (bt.last() - bt.first()) / (nb - 1) else 0.5
        val bars = ArrayList<Bar>(); val seqs = ArrayList<IntArray>(); val chromas = ArrayList<DoubleArray>()
        var st = phase - 4 * ((phase + 3) / 4)
        while (st < nb) {
            val idx = IntArray(4) { st + it }
            val start = if (idx[0] >= 0) bt[idx[0]] else 0.0
            if (start >= dur) break
            val endIdx = idx[3] + 1
            val end = if (endIdx < nb) bt[endIdx] else min(dur, bt[nb - 1] + (endIdx - (nb - 1)) * beatLen)
            val seq = IntArray(4) { val k = idx[it]; if (k in 0 until nb) path[k] else if (k < 0) path[0] else NC }
            val beatsT = DoubleArray(4) { val k = idx[it]; (if (k in 0 until nb) bt[k] else if (k < 0) bt[0] + k * beatLen else dur).coerceAtLeast(0.0) }
            var e = 0.0; var c = 0; val ch = DoubleArray(12)
            for (k in idx) if (k in 0 until nb) { e += bE[k]; c++; for (p in 0 until 12) ch[p] += bC[k][p] }
            bars += Bar(max(0.0, start), min(dur, max(end, start + 0.01)), beatsT, seq.map { if (it == NC) null else T[it].chord }, if (c > 0) e / c else 0.0)
            seqs += seq; chromas += ch
            st += 4
        }
        val sections = findSections(bars, seqs, chromas)
        val segs = segmentsOf(bars, dur)
        progress(1f)
        return SongAnalysis(dur, 60 * on.fps / period, bars, sections, segs, key.first, key.second)
    }

    /** Отрезки «один аккорд» по долям тактов (для панели «сейчас / дальше»). */
    fun segmentsOf(bars: List<Bar>, dur: Double): List<ChordSegment> {
        val segs = ArrayList<ChordSegment>()
        var curC: Chord? = null; var curS = 0.0; var first = true
        for (b in bars) for (k in 0 until 4) {
            val c = b.chords[k]
            if (first || c != curC) { if (!first) segs += ChordSegment(curS, b.beats[k], curC); curC = c; curS = b.beats[k]; first = false }
        }
        if (!first) segs += ChordSegment(curS, dur, curC)
        return segs
    }

    // ---------- features ----------
    private fun chroma(x: FloatArray, sr: Int, prog: (Float) -> Unit): Frames {
        val n = 4096; val hop = 1024; val win = hann(n)
        val tuning = estimateTuning(x, sr); val ref = 440 * 2.0.pow(tuning / 12)
        val mlo = 28; val mhi = 88; val nn = mhi - mlo + 1
        val mk = ArrayList<Int>(); val mn = ArrayList<Int>(); val mw = ArrayList<Double>()
        for (k in 1 until n / 2) {
            val fr = k.toDouble() * sr / n; if (fr < 40 || fr > 2200) continue
            val m = 69 + 12 * ln(fr / ref) / ln(2.0); val note = m.roundToInt()
            if (note < mlo || note > mhi) continue
            val d = abs(m - note); if (d > 0.42) continue
            mk += k; mn += note - mlo; mw += cos(d * PI / 1.2)
        }
        val nF = max(1, (x.size - n) / hop + 1)
        val c = Array(nF) { DoubleArray(12) }; val b = Array(nF) { DoubleArray(12) }; val e = DoubleArray(nF)
        val re = DoubleArray(n); val im = DoubleArray(n); val ns = DoubleArray(nn)
        val nnA = DoubleArray(nn); val nnD = DoubleArray(nn); val nnR = DoubleArray(nn)
        for (f in 0 until nF) {
            val o = f * hop; var en = 0.0
            for (i in 0 until n) { val v = if (o + i < x.size) x[o + i].toDouble() else 0.0; re[i] = v * win[i]; im[i] = 0.0; en += v * v }
            e[f] = sqrt(en / n); fft(re, im); ns.fill(0.0)
            for (j in mk.indices) { val k = mk[j]; ns[mn[j]] += mw[j] * hypot(re[k], im[k]) }
            nnls(ns, nn, nnA, nnD, nnR)
            for (q in 0 until nn) ns[q] = ln1p(10 * ns[q])
            for (q in 0 until nn) {
                var s = 0.0; var cnt = 0
                for (j in q - 7..q + 7) if (j in 0 until nn) { s += ns[j]; cnt++ }
                val w = max(0.0, ns[q] - 0.9 * s / cnt); val midi = q + mlo; val pc = midi % 12
                if (midi >= 48) c[f][pc] += w
                if (midi <= 59) b[f][pc] += w * (if (midi <= 52) 1.0 else 0.6)
            }
            if (f % 300 == 0) prog(f.toFloat() / nF)
        }
        return Frames(c, b, e, hop.toDouble() / sr, n / 2.0 / sr)
    }

    /**
     * Строй записи: средний (по кругу) сдвиг спектральных пиков от сетки полутонов A=440, в полутонах (−0.5..0.5).
     * Песни часто записаны не точно в 440 Гц; без этой поправки ноты попадают между полутонами и аккорды путаются.
     */
    private fun estimateTuning(x: FloatArray, sr: Int): Double {
        val n = 4096; val win = hann(n); val re = DoubleArray(n); val im = DoubleArray(n); val mag = DoubleArray(n / 2)
        var cs = 0.0; var sn = 0.0
        val step = max(n, (x.size - n) / 150)
        var o = 0
        while (o + n <= x.size) {
            for (i in 0 until n) { re[i] = x[o + i] * win[i]; im[i] = 0.0 }
            fft(re, im); var mx = 0.0
            for (k in 0 until n / 2) { mag[k] = hypot(re[k], im[k]); if (mag[k] > mx) mx = mag[k] }
            for (k in 2 until n / 2 - 1) {
                val f0 = k.toDouble() * sr / n; if (f0 < 80 || f0 > 2000) continue
                val a = mag[k - 1]; val b = mag[k]; val c = mag[k + 1]
                if (b < a || b < c || b < mx * 0.05) continue
                val la = ln(a + 1e-12); val lb = ln(b); val lc = ln(c + 1e-12); val den = la - 2 * lb + lc
                val p = if (den < 0) 0.5 * (la - lc) / den else 0.0
                val m = 69 + 12 * ln((k + p) * sr / n / 440) / ln(2.0); val d = m - m.roundToInt()
                cs += b * cos(2 * PI * d); sn += b * sin(2 * PI * d)
            }
            o += step
        }
        return kotlin.math.atan2(sn, cs) / (2 * PI)
    }

    /** Активности нот: спектр раскладывается на гармонические профили нот (неотрицательно), обертоны убираются. */
    private fun nnls(y: DoubleArray, nn: Int, a: DoubleArray, dty: DoubleArray, r: DoubleArray) {
        for (j in 0 until nn) { var s = 0.0; for ((o, w) in HARM) { val m = j + o; if (m < nn) s += w * y[m] }; dty[j] = s; a[j] = y[j] }
        repeat(25) {
            r.fill(0.0)
            for (j in 0 until nn) { val v = a[j]; if (v == 0.0) continue; for ((o, w) in HARM) { val m = j + o; if (m < nn) r[m] += w * v } }
            for (j in 0 until nn) { var s = 0.0; for ((o, w) in HARM) { val m = j + o; if (m < nn) s += w * r[m] }; a[j] *= dty[j] / (s + 1e-12) }
        }
        for (j in 0 until nn) y[j] = a[j]
    }

    private fun onset(x: FloatArray, sr: Int, prog: (Float) -> Unit): Onset {
        val n = 1024; val hop = 256; val win = hann(n)
        val nF = max(1, (x.size - n) / hop + 1)
        val o = DoubleArray(nF); var prev = DoubleArray(n / 2); var cur = DoubleArray(n / 2)
        val re = DoubleArray(n); val im = DoubleArray(n)
        for (f in 0 until nF) {
            val s0 = f * hop
            for (i in 0 until n) { re[i] = (if (s0 + i < x.size) x[s0 + i].toDouble() else 0.0) * win[i]; im[i] = 0.0 }
            fft(re, im); var fl = 0.0
            for (k in 1 until n / 2) { cur[k] = ln1p(100 * hypot(re[k], im[k])); val d = cur[k] - prev[k]; if (d > 0 && f > 0) fl += d }
            o[f] = fl; val t = prev; prev = cur; cur = t
            if (f % 2000 == 0) prog(f.toFloat() / nF)
        }
        val w = (1.0 * sr / hop).roundToInt(); val cs = DoubleArray(nF + 1)
        for (i in 0 until nF) cs[i + 1] = cs[i] + o[i]
        val out = DoubleArray(nF); var acc = 0.0
        for (i in 0 until nF) { val a = max(0, i - w); val b = min(nF, i + w + 1); out[i] = max(0.0, o[i] - (cs[b] - cs[a]) / (b - a)); acc += out[i] * out[i] }
        val sd = sqrt(acc / nF).takeIf { it > 0 } ?: 1.0
        for (i in 0 until nF) out[i] /= sd
        return Onset(out, sr.toDouble() / hop, n / 2.0 / sr)
    }

    /** Период доли в кадрах огибающей атак. */
    private fun tempo(on: Onset): Double {
        val o = on.o; val n = o.size; val fps = on.fps
        val lmin = floor(fps * 60 / 200).toInt(); val lmax = ceil(fps * 60 / 55).toInt()
        val ac = DoubleArray(lmax * 2 + 2)
        for (l in 1 until ac.size) { var s = 0.0; for (i in l until n) s += o[i] * o[i - l]; ac[l] = if (n > l) s / (n - l) else 0.0 }
        var best = -1.0; var bl = lmin
        for (l in lmin..lmax) {
            val bpm = 60 * fps / l
            val w = exp(-0.5 * (ln(bpm / 120) / ln(2.0) / 0.6).pow(2))
            val sc = w * (ac[l] + 0.25 * ac[2 * l])
            if (sc > best) { best = sc; bl = l }
        }
        var p = bl.toDouble()
        if (bl > 1 && bl < ac.size - 1) { val a = ac[bl - 1]; val b = ac[bl]; val c = ac[bl + 1]; val d = a - 2 * b + c; if (d < 0) p = bl + 0.5 * (a - c) / d }
        return p
    }

    private fun beats(on: Onset, p: Double): DoubleArray {
        val o = on.o; val n = o.size; val score = DoubleArray(n); val back = IntArray(n) { -1 }; val alpha = 400.0
        for (t in 0 until n) {
            var best = -1e9; var bi = -1
            val lo = max(0, (t - 2 * p).roundToInt()); val hi = (t - p / 2).roundToInt()
            for (s in lo..hi) { if (s < 0) continue; val v = score[s] - alpha * ln((t - s) / p).pow(2); if (v > best) { best = v; bi = s } }
            score[t] = o[t] + (if (bi >= 0) max(0.0, best) else 0.0)
            back[t] = if (bi >= 0 && best > 0) bi else -1
        }
        var t = 0; var b = -1e9
        for (i in max(0, n - p.roundToInt()) until n) if (score[i] > b) { b = score[i]; t = i }
        val out = ArrayDeque<Int>()
        while (t >= 0) { out.addFirst(t); t = back[t] }
        while (out.first() - p >= 0) out.addFirst((out.first() - p).roundToInt())
        while (out.last() + p < n) out.addLast((out.last() + p).roundToInt())
        return DoubleArray(out.size) { on.t0 + out[it] / on.fps }
    }

    private fun viterbi(em: DoubleArray, nb: Int, s: Int, pen: (Int) -> Double): IntArray {
        var prev = DoubleArray(s) { em[it] }; var cur = DoubleArray(s); val bp = IntArray(nb * s)
        for (i in 1 until nb) {
            var best = Double.NEGATIVE_INFINITY; var bi = 0
            for (k in 0 until s) if (prev[k] > best) { best = prev[k]; bi = k }
            val sw = best - pen(i)
            for (k in 0 until s) { if (prev[k] >= sw) { cur[k] = prev[k]; bp[i * s + k] = k } else { cur[k] = sw; bp[i * s + k] = bi }; cur[k] += em[i * s + k] }
            val t = prev; prev = cur; cur = t
        }
        var k = prev.indices.maxByOrNull { prev[it] } ?: 0
        val path = IntArray(max(nb, 1))
        for (i in nb - 1 downTo 0) { path[i] = k; k = bp[i * s + k] }
        return path
    }

    // ---------- structure ----------
    private fun findSections(bars: List<Bar>, seqs: List<IntArray>, chromas: List<DoubleArray>): List<Section> {
        val n = bars.size
        val has = { i: Int -> bars[i].chords.any { it != null } }
        val s0 = (0 until n).firstOrNull(has) ?: return listOf(Section(0, n, SectionKind.VERSE))
        val e0 = (n - 1 downTo 0).first(has) + 1
        val feat = Array(n) { i ->
            val v = DoubleArray(60)
            for (k in 0 until 4) { val sq = seqs[i][k]; if (sq < NC) { val t = T[sq].v; for (p in 0 until 12) v[k * 12 + p] = t[p] } }
            val cn = norm(chromas[i]).takeIf { it > 0 } ?: 1.0
            for (p in 0 until 12) v[48 + p] = 0.8 * chromas[i][p] / cn
            val nn = norm(v).takeIf { it > 0 } ?: 1.0
            for (p in 0 until 60) v[p] /= nn
            v
        }
        fun sim(i: Int, j: Int): Double { var s = 0.0; for (p in 0 until 60) s += feat[i][p] * feat[j][p]; return s }
        val e = DoubleArray(n) { bars[it].energy }; val maxE = e.maxOrNull()?.takeIf { it > 0 } ?: 1.0
        val nov = DoubleArray(n + 1)
        for (i in 1 until n) {
            var s = 0.0; var c = 0
            for (a in 1..2) { if (i - a < 0 || i + a - 1 >= n) continue; s += 1 - sim(i - a, i + a - 1); c++ }
            nov[i] = (if (c > 0) s / c else 0.0) + 0.8 * abs(avg(e, i, i + 2) - avg(e, i - 2, i)) / maxE
        }
        var off = 0; var bo = -1.0
        for (o in 0 until 4) { var t = 0.0; var i = s0 + o; while (i < e0) { t += nov[i]; i += 4 }; if (t > bo + 1e-9) { bo = t; off = o } }
        val cuts = arrayListOf(s0); if (off > 0) cuts += s0 + off
        run { var i = s0 + off + 4; while (i < e0) { cuts += i; i += 4 } }
        cuts += e0
        class Ph(val start: Int, val end: Int) { var c = 0 }
        val ph = (0 until cuts.size - 1).filter { cuts[it + 1] > cuts[it] }.map { Ph(cuts[it], cuts[it + 1]) }
        fun pSim(a: Ph, b: Ph): Double {
            val la = a.end - a.start; val lb = b.end - b.start; val len = min(la, lb)
            var s = 0.0; for (k in 0 until len) s += sim(a.start + k, b.start + k); return s / max(la, lb)
        }
        val reps = ArrayList<Ph>()
        for (p in ph) {
            var best = -1.0; var bi = -1
            reps.forEachIndexed { i, r -> val v = pSim(r, p); if (v > best) { best = v; bi = i } }
            if (best > 0.8) p.c = bi else { p.c = reps.size; reps += p }
        }
        var ids = ph.map { it.c }; var units = ph.map { listOf(it) }; var next = reps.size
        repeat(3) {
            val cnt = HashMap<Pair<Int, Int>, Int>()
            for (i in 0 until ids.size - 1) if (ids[i] != ids[i + 1]) { val k = ids[i] to ids[i + 1]; cnt[k] = (cnt[k] ?: 0) + 1 }
            val best = cnt.entries.filter { (k, v) -> v >= 2 && k.first < reps.size && k.second < reps.size && pSim(reps[k.first], reps[k.second]) > 0.5 }
                .maxByOrNull { it.value } ?: return@repeat
            val (x, y) = best.key
            val ni = ArrayList<Int>(); val nu = ArrayList<List<Ph>>()
            var i = 0
            while (i < ids.size) {
                if (i + 1 < ids.size && ids[i] == x && ids[i + 1] == y && units[i].size + units[i + 1].size <= 4) { ni += next; nu += units[i] + units[i + 1]; i += 2 }
                else { ni += ids[i]; nu += units[i]; i++ }
            }
            ids = ni; units = nu; next++
        }
        class Sec(val id: Int, val start: Int, var end: Int) { var e = 0.0; var kind = SectionKind.VERSE }
        val secs = ArrayList<Sec>()
        ids.forEachIndexed { i, id ->
            val st = units[i].first().start; val en = units[i].last().end; val l = secs.lastOrNull()
            if (l != null && l.id == id && en - l.start <= 16) l.end = en else secs += Sec(id, st, en)
        }
        secs.forEach { it.e = avg(e, it.start, it.end) / maxE }
        val byId = secs.groupBy { it.id }
        data class Rep(val id: Int, val e: Double, val bars: Int, val first: Int)
        val rep = byId.values.filter { it.size >= 2 }.map { a -> Rep(a[0].id, a.sumOf { it.e } / a.size, a.sumOf { it.end - it.start }, a[0].start) }
            .sortedByDescending { it.bars }
        var chorus = -1; var verse = -1
        if (rep.size >= 2) {
            val p = rep[0]; val q = rep[1]
            if (abs(p.e - q.e) < 0.04) { if (p.first < q.first) { verse = p.id; chorus = q.id } else { verse = q.id; chorus = p.id } }
            else if (p.e > q.e) { chorus = p.id; verse = q.id } else { chorus = q.id; verse = p.id }
        } else if (rep.size == 1) verse = rep[0].id
        val firstMain = secs.indexOfFirst { it.id == verse || it.id == chorus }
        secs.forEachIndexed { i, s ->
            s.kind = when {
                s.id == chorus -> SectionKind.CHORUS
                s.id == verse -> SectionKind.VERSE
                (if (firstMain < 0) i == 0 else i < firstMain) -> SectionKind.INTRO
                i == secs.size - 1 && i > 0 && s.end - s.start <= 8 -> SectionKind.OUTRO
                s.end - s.start > 8 || (byId[s.id]!!.size < 2 && s.e > 0.85) -> SectionKind.BRIDGE
                else -> SectionKind.INTERLUDE
            }
        }
        val out = ArrayList<Section>()
        var lastId = -1
        secs.forEachIndexed { i, s ->
            val start = if (i == 0) 0 else s.start; val end = if (i == secs.size - 1) n else s.end
            val l = out.lastOrNull()
            if (l != null && l.kind == s.kind && (lastId == s.id || s.kind == SectionKind.INTRO || s.kind == SectionKind.OUTRO)) out[out.size - 1] = l.copy(end = end)
            else out += Section(start, end, s.kind)
            lastId = s.id
        }
        return out
    }

    // ---------- helpers ----------
    private fun estimateKey(c: Array<DoubleArray>): Pair<Int, Boolean> {
        val maj = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
        val mi = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.6, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)
        val tot = DoubleArray(12)
        for (v in c) { val n = norm(v).takeIf { it > 0 } ?: 1.0; for (p in 0 until 12) tot[p] += v[p] / n }
        var kr = 0; var km = false; var kc = -2.0
        for (r in 0 until 12) {
            val a = corr(tot, DoubleArray(12) { maj[(it - r + 12) % 12] }); val m = corr(tot, DoubleArray(12) { mi[(it - r + 12) % 12] })
            if (a > kc) { kr = r; km = false; kc = a }; if (m > kc) { kr = r; km = true; kc = m }
        }
        return kr to km
    }

    /** Аккорды тональности (плюс мажорная доминанта в миноре), как root*100 + ordinal типа. */
    private fun diatonic(root: Int, minor: Boolean): Set<Int> {
        val r = if (minor) (root + 3) % 12 else root
        val set = HashSet<Int>()
        fun add(o: Int, vararg ts: ChordType) = ts.forEach { set += ((r + o) % 12) * 100 + it.ordinal }
        add(0, ChordType.MAJ, ChordType.MAJ7); add(2, ChordType.MIN, ChordType.MIN7); add(4, ChordType.MIN, ChordType.MIN7)
        add(5, ChordType.MAJ, ChordType.MAJ7); add(7, ChordType.MAJ, ChordType.DOM7); add(9, ChordType.MIN, ChordType.MIN7)
        if (minor) add(4, ChordType.MAJ, ChordType.DOM7)
        return set
    }

    /** Ресемплер: усреднение (антиалиасинг) + выборка с шагом. */
    fun resample(x: FloatArray, from: Int, to: Int = SAMPLE_RATE): FloatArray {
        if (from == to) return x
        val ratio = from.toDouble() / to; val r = max(1, ratio.toInt()); val outLen = (x.size / ratio).toInt()
        return FloatArray(outLen) { i ->
            val i0 = (i * ratio).toInt(); var s = 0.0; var c = 0
            for (j in i0 until min(i0 + r, x.size)) { s += x[j]; c++ }
            if (c > 0) (s / c).toFloat() else 0f
        }
    }

    private fun hann(n: Int) = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }
    private fun norm(v: DoubleArray) = sqrt(v.sumOf { it * it })
    private fun avg(a: DoubleArray, i0: Int, j0: Int): Double { val i = max(0, i0); val j = min(a.size, j0); var s = 0.0; for (k in i until j) s += a[k]; return if (j > i) s / (j - i) else 0.0 }
    private fun smooth(a: Array<DoubleArray>, r: Int) = Array(a.size) { i ->
        val o = DoubleArray(12); var c = 0
        for (j in i - r..i + r) if (j in a.indices) { for (p in 0 until 12) o[p] += a[j][p]; c++ }
        for (p in 0 until 12) o[p] /= c; o
    }
    private fun corr(a: DoubleArray, b: DoubleArray): Double {
        val ma = a.average(); val mb = b.average(); var n = 0.0; var da = 0.0; var db = 0.0
        for (i in 0 until 12) { n += (a[i] - ma) * (b[i] - mb); da += (a[i] - ma).pow(2); db += (b[i] - mb).pow(2) }
        return n / sqrt(da * db)
    }
    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size; var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var len = 2
        while (len <= n) {
            val a = -2 * PI / len; val wr = cos(a); val wi = sin(a); var i = 0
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
