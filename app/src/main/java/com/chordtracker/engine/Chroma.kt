package com.chordtracker.engine

import kotlin.math.*

/** One analysed audio frame: loudness, 12-bin chroma (unit length, index 0 = C) and bass pitch class (-1 if none). */
class Frame(val rms: Double, val chroma: DoubleArray, val bass: Int,
            /** Доля звука, объяснимая одним голосом (основной тон + обертоны): речь и одиночная нота ≈ 1, аккорд заметно меньше. */
            val mono: Double = 0.0,
            /** Частоты сильных пиков — для проверки устойчивости высоты между кадрами. */
            val peaks: DoubleArray = DoubleArray(0), val peakW: DoubleArray = DoubleArray(0))

/**
 * Turns a window of mono PCM into a chromagram.
 * Window 8192 samples (~0.19 s at 44.1 kHz), Hann, FFT, peak picking 60–2000 Hz,
 * each peak folded to its nearest semitone. Pure Kotlin, no Android dependencies.
 */
object Chroma {
    const val FRAME = 8192
    var MAX_DEV = 0.25
    var MONO_TOL = 8.0

    private val hann = DoubleArray(FRAME) { 0.5 - 0.5 * cos(2 * PI * it / (FRAME - 1)) }

    fun analyzeFrame(x: FloatArray, sampleRate: Int, offset: Int = 0, n: Int = FRAME): Frame {
        require(n == FRAME) { "frame size must be $FRAME" }
        val re = DoubleArray(n); val im = DoubleArray(n)
        var sum = 0.0
        for (i in 0 until n) {
            val v = x[offset + i].toDouble()
            sum += v * v
            re[i] = v * hann[i]
        }
        val rms = sqrt(sum / n)
        fft(re, im)
        val half = n / 2
        val mag = DoubleArray(half) { hypot(re[it], im[it]) }
        val lo = max(1, floor(60.0 * n / sampleRate).toInt())
        val hi = min(half - 2, ceil(2000.0 * n / sampleRate).toInt())
        var mx = 0.0
        for (k in lo..hi) if (mag[k] > mx) mx = mag[k]
        // пики спектра: частота и сила
        val pf = ArrayList<Double>(); val pm = ArrayList<Double>()
        if (mx > 0) for (k in lo..hi) {
            val m = mag[k]
            if (m < mx * 0.03 || m < mag[k - 1] || m < mag[k + 1]) continue
            val a = mag[k - 1]; val c = mag[k + 1]
            val den = a - 2 * m + c
            val d = 0.5 * (a - c) / (if (den == 0.0) 1e-12 else den)
            pf.add((k + d) * sampleRate / n); pm.add(m)
        }
        // строй инструмента по сильным пикам (круговое среднее отклонений): гитара может быть
        // подстроена не точно по 440 Гц. После поправки отбрасываем всё, что дальше 25 центов
        // от полутона, — так уходят 7-я и 11-я гармоники, из-за которых простые аккорды казались септаккордами.
        var cs = 0.0; var sn = 0.0
        for (i in pf.indices) {
            val midi = 69 + 12 * ln(pf[i] / 440) / ln(2.0)
            val w = pm[i] / mx
            cs += w * cos(2 * PI * midi); sn += w * sin(2 * PI * midi)
        }
        val tune = if (cs == 0.0 && sn == 0.0) 0.0 else atan2(sn, cs) / (2 * PI)
        val chroma = DoubleArray(12)
        var bass = -1; var bassF = Double.MAX_VALUE
        for (i in pf.indices) {
            val f = pf[i]; val m = pm[i]
            val midi = 69 + 12 * ln(f / 440) / ln(2.0) - tune
            val near = midi.roundToInt()
            val dev = abs(midi - near)
            if (dev > MAX_DEV) continue
            val w = sqrt(m / mx) * (1 - 2 * dev) * (if (f > 800) 800 / f else 1.0)
            val pc = Math.floorMod(near, 12)
            chroma[pc] += w
            if (f < 330 && m > mx * 0.15 && f < bassF) { bassF = f; bass = pc }
        }
        val len = sqrt(chroma.sumOf { it * it })
        if (len > 0) for (i in 0 until 12) chroma[i] /= len
        // одноголосость: сколько веса пиков объясняет один основной тон (один из сильных пиков ниже 500 Гц)
        val order = pf.indices.sortedByDescending { pm[it] }.take(14)
        val sf = DoubleArray(order.size) { pf[order[it]] }
        val sw = DoubleArray(order.size) { sqrt(pm[order[it]] / mx) }
        val total = sw.sum()
        var mono = 0.0
        if (total > 0) for (c in sf.indices) {
            val f0 = sf[c]; if (f0 > 500 || f0 < 60) continue
            var e = 0.0
            for (k in sf.indices) {
                val r = sf[k] / f0; val h = r.roundToInt()
                if (h >= 1 && abs(1200 * ln(r / h) / ln(2.0)) < MONO_TOL) e += sw[k]
            }
            if (e / total > mono) mono = e / total
        }
        return Frame(rms, chroma, bass, mono, sf, sw)
    }

    /** In-place iterative radix-2 FFT. */
    fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var b = n shr 1
            while (j and b != 0) { j = j xor b; b = b shr 1 }
            j = j xor b
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang); val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val p = i + k; val q = p + len / 2
                    val tr = re[q] * cr - im[q] * ci
                    val ti = re[q] * ci + im[q] * cr
                    re[q] = re[p] - tr; im[q] = im[p] - ti
                    re[p] += tr; im[p] += ti
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr; cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
