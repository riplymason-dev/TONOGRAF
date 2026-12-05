package com.chordtracker.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

class FileAnalyzerTest {
    @Test
    fun recognizesSyntheticProgression() {
        val sr = 44100
        val prog = listOf(Chord(0, ChordType.MAJ), Chord(7, ChordType.MAJ), Chord(9, ChordType.MIN),
            Chord(5, ChordType.MAJ), Chord(4, ChordType.DOM7), Chord(2, ChordType.MIN7))
        val x = FloatArray(sr * 2 * prog.size)
        val rnd = java.util.Random(1)
        prog.forEachIndexed { ci, c ->
            val midis = listOf(36 + c.root) + c.type.intervals.map { 48 + c.root + it } + c.type.intervals.map { 60 + c.root + it }
            for (md in midis) {
                val f = 440 * 2.0.pow((md - 69) / 12.0)
                for (h in 1..6) {
                    val a = 0.15 / h.toDouble().pow(1.3)
                    for (i in ci * 2 * sr until (ci + 1) * 2 * sr) {
                        val t = (i - ci * 2 * sr).toDouble() / sr
                        x[i] += (a * exp(-t * 1.5) * sin(2 * PI * f * h * t)).toFloat()
                    }
                }
            }
        }
        for (i in x.indices) x[i] += (0.1 * rnd.nextGaussian()).toFloat()
        val r = FileAnalyzer.analyze(FileAnalyzer.resample(x, sr))
        assertEquals(prog, r.segments.mapNotNull { it.chord })
    }
}
