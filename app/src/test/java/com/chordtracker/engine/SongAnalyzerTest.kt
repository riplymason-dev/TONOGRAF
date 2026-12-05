package com.chordtracker.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** Синтетическая песня: щипковая гитара (Karplus–Strong), бас и барабаны, с интро, куплетами, припевами. */
private object Synth {
    val SH = mapOf(
        "C" to intArrayOf(-1, 3, 2, 0, 1, 0), "Am" to intArrayOf(-1, 0, 2, 2, 1, 0), "F" to intArrayOf(1, 3, 3, 2, 1, 1),
        "G" to intArrayOf(3, 2, 0, 0, 0, 3), "Dm" to intArrayOf(-1, -1, 0, 2, 3, 1), "Em" to intArrayOf(0, 2, 2, 0, 0, 0),
    )
    val ROOT = mapOf("C" to 0, "Am" to 9, "F" to 5, "G" to 7, "Dm" to 2, "Em" to 4)
    val PARTS = listOf(
        Triple(SectionKind.INTRO, listOf("Am", "Am", "F", "F"), 0.45),
        Triple(SectionKind.VERSE, listOf("Am", "F", "C", "G", "Am", "F", "C", "G"), 0.7),
        Triple(SectionKind.CHORUS, listOf("F", "G", "C", "Am", "F", "G", "C", "C"), 1.0),
        Triple(SectionKind.VERSE, listOf("Am", "F", "C", "G", "Am", "F", "C", "G"), 0.7),
        Triple(SectionKind.CHORUS, listOf("F", "G", "C", "Am", "F", "G", "C", "C"), 1.0),
        Triple(SectionKind.INTERLUDE, listOf("Dm", "Em", "F", "G"), 0.6),
        Triple(SectionKind.CHORUS, listOf("F", "G", "C", "Am", "F", "G", "C", "C"), 1.0),
        Triple(SectionKind.OUTRO, listOf("Am", "Am", "Am", "Am"), 0.4),
    )

    fun make(sr: Int, bpm: Double, lead: Double): FloatArray {
        val beat = 60 / bpm; val bar = 4 * beat
        val nBars = PARTS.sumOf { it.second.size }
        val x = FloatArray(((lead + nBars * bar + 2) * sr).toInt())
        var seed = 11L
        fun rnd(): Double { seed = (seed * 16807) % 2147483647; return seed / 2147483647.0 * 2 - 1 }
        val tun = intArrayOf(40, 45, 50, 55, 59, 64)
        fun pluck(midi: Int, t0: Double, len: Double, amp: Double) {
            val hz = 440 * 2.0.pow((midi - 69) / 12.0); val p = max(2, (sr / hz).roundToInt())
            val buf = DoubleArray(p) { rnd() * amp }; val pos = (t0 * sr).toInt(); val l = min((len * sr).toInt(), x.size - pos)
            for (i in 0 until l) { val j = i % p; x[pos + i] += (buf[j] * (if (i > l - 300) (l - i) / 300.0 else 1.0)).toFloat(); buf[j] = 0.996 * 0.5 * (buf[j] + buf[(j + 1) % p]) }
        }
        fun kick(t: Double) { val p = (t * sr).toInt(); for (i in 0 until (sr * 0.25).toInt()) { if (p + i >= x.size) break; val tt = i.toDouble() / sr; x[p + i] += (0.9 * exp(-tt * 18) * sin(2 * PI * (50 + 60 * exp(-tt * 40)) * tt)).toFloat() } }
        fun noise(t: Double, amp: Double, dec: Double, len: Double) { val p = (t * sr).toInt(); var lp = 0.0; for (i in 0 until (sr * len).toInt()) { if (p + i >= x.size) break; val r = rnd(); x[p + i] += (amp * exp(-i.toDouble() / sr * dec) * (r - lp * 0.3)).toFloat(); lp = r } }
        var b = 0
        for ((_, chords, lv) in PARTS) for (ch in chords) {
            val t = lead + b * bar; val fr = SH.getValue(ch); val root = ROOT.getValue(ch)
            val strums = if (lv >= 1) listOf(0.0, 1.0, 1.5, 2.0, 2.5, 3.0, 3.5) else if (lv >= 0.6) listOf(0.0, 1.5, 2.0, 3.0) else listOf(0.0, 2.0)
            strums.forEachIndexed { k, s ->
                val down = k % 2 == 0
                fr.forEachIndexed { si, f -> if (f >= 0) { val o = if (down) si else 5 - si; pluck(tun[si] + f, t + s * beat + o * 0.01, beat * 1.6, (if (k == 0) 0.3 else 0.18) * lv) } }
            }
            if (lv >= 0.6) {
                pluck(28 + (root + 8) % 12, t, beat * 1.9, 0.5 * lv); pluck(28 + (root + 8) % 12, t + 2 * beat, beat * 1.9, 0.45 * lv)
                for (q in 0 until 4) if (q % 2 == 0) kick(t + q * beat) else noise(t + q * beat, 0.35 * lv, 22.0, 0.18)
                for (q in 0 until 8) noise(t + q * beat / 2, 0.06 * lv, 90.0, 0.04)
            }
            b++
        }
        val pk = x.maxOf { abs(it) }; for (i in x.indices) x[i] = x[i] / pk * 0.9f
        return x
    }
}

class SongAnalyzerTest {
    /** Сдвиг строя на cents (запись «не в 440»): ускоряем звук пересэмплированием. */
    private fun detune(x: FloatArray, cents: Double): FloatArray {
        val r = 2.0.pow(cents / 1200); val n = (x.size / r).toInt()
        return FloatArray(n) { i -> val p = i * r; val i0 = p.toInt(); val f = (p - i0).toFloat(); x[i0] * (1 - f) + (if (i0 + 1 < x.size) x[i0 + 1] else 0f) * f }
    }

    private fun check(bpm: Double, lead: Double, cents: Double = 0.0) {
        val r = SongAnalyzer.analyze(detune(Synth.make(SongAnalyzer.SAMPLE_RATE, bpm, lead), cents))
        assertEquals(bpm * 2.0.pow(cents / 1200), r.bpm, 1.5)
        assertEquals(Synth.PARTS.map { it.first }, r.sections.map { it.kind })
        // аккорды по тактам: сравниваем главный аккорд каждого такта, допускаем 2 ошибки на песню
        val truth = Synth.PARTS.flatMap { it.second }
        val got = r.bars.filter { b -> b.chords.any { it != null } }.map { b -> b.chords.filterNotNull().groupingBy { it.name }.eachCount().maxBy { it.value }.key }
        val errors = truth.indices.count { it >= got.size || got[it] != truth[it] }
        assertTrue("ошибок в тактах: $errors\n$got", errors <= 2)
    }

    @Test fun song100bpm() = check(100.0, 0.5)
    @Test fun song87bpm() = check(87.0, 1.3)
    @Test fun song126bpm() = check(126.0, 0.2)
    @Test fun detunedUp30cents() = check(100.0, 0.5, 30.0)
    @Test fun detunedDown45cents() = check(87.0, 1.3, -45.0)
}
