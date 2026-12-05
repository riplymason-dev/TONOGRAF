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

class SongAnalyzerTest {
    /** Сдвиг строя на cents (запись «не в 440»): ускоряем звук пересэмплированием. */
    private fun detune(x: FloatArray, cents: Double): FloatArray {
        val r = 2.0.pow(cents / 1200); val n = (x.size / r).toInt()
        return FloatArray(n) { i -> val p = i * r; val i0 = p.toInt(); val f = (p - i0).toFloat(); x[i0] * (1 - f) + (if (i0 + 1 < x.size) x[i0 + 1] else 0f) * f }
    }

    private fun check(bpm: Double, lead: Double, cents: Double = 0.0) {
        val r = SongAnalyzer.analyze(detune(DemoSong.make(SongAnalyzer.SAMPLE_RATE, bpm, lead), cents))
        assertEquals(bpm * 2.0.pow(cents / 1200), r.bpm, 1.5)
        assertEquals(DemoSong.PARTS.map { it.first }, r.sections.map { it.kind })
        // аккорды по тактам: сравниваем главный аккорд каждого такта, допускаем 2 ошибки на песню
        val truth = DemoSong.PARTS.flatMap { it.second }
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
