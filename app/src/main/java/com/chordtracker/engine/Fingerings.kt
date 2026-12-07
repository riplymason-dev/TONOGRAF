package com.chordtracker.engine

/**
 * A guitar voicing in standard tuning.
 * [frets]: 6 values from the 6th string (low E) to the 1st (high e); -1 = not played, 0 = open.
 */
class Fingering(val frets: IntArray, val label: String) {
    /** Fret shown at the top of a 5-fret diagram (1 = nut). */
    val baseFret: Int get() {
        val mx = frets.maxOrNull() ?: 0
        return if (mx <= 4) 1 else frets.filter { it > 0 }.minOrNull() ?: 1
    }
    /** Barre: lowest fret shared by 3+ strings, as (fret, fromString, toString) with string indexes 0..5, or null. */
    val barre: Triple<Int, Int, Int>? get() {
        val pos = frets.filter { it > 0 }
        if (pos.isEmpty()) return null
        val mn = pos.minOrNull()!!
        val idx = frets.indices.filter { frets[it] == mn }
        return if (idx.size >= 3 && (baseFret > 1 || mn == 1)) Triple(mn, idx.first(), idx.last()) else null
    }
}

object Fingerings {
    /** MIDI numbers of open strings, 6th to 1st. */
    val TUNING = intArrayOf(40, 45, 50, 55, 59, 64)

    private val OPEN = mapOf(
        "C" to "x32010", "C7" to "x32310", "Cmaj7" to "x32000",
        "D" to "xx0232", "Dm" to "xx0231", "D7" to "xx0212", "Dmaj7" to "xx0222", "Dm7" to "xx0211", "Dsus2" to "xx0230", "Dsus4" to "xx0233",
        "E" to "022100", "Em" to "022000", "E7" to "020100", "Em7" to "020000", "Emaj7" to "021100", "Esus4" to "022200",
        "G" to "320003", "G7" to "320001", "Gmaj7" to "320002",
        "A" to "x02220", "Am" to "x02210", "A7" to "x02020", "Am7" to "x02010", "Amaj7" to "x02120", "Asus2" to "x02200", "Asus4" to "x02230",
        "B7" to "x21202", "Fmaj7" to "xx3210",
    )
    private val N: Int? = null
    // movable shapes, offsets from the root fret; null = muted
    private val E_SHAPE = mapOf(
        ChordType.MAJ to arrayOf(0, 2, 2, 1, 0, 0), ChordType.MIN to arrayOf(0, 2, 2, 0, 0, 0),
        ChordType.DOM7 to arrayOf(0, 2, 0, 1, 0, 0), ChordType.MIN7 to arrayOf(0, 2, 0, 0, 0, 0),
        ChordType.MAJ7 to arrayOf(0, N, 1, 1, 0, N), ChordType.SUS4 to arrayOf(0, 2, 2, 2, 0, 0),
        ChordType.HDIM to arrayOf(0, N, 0, 0, -1, N), ChordType.DIM7 to arrayOf(0, N, -1, 0, -1, N),
    )
    private val A_SHAPE = mapOf(
        ChordType.MAJ to arrayOf(N, 0, 2, 2, 2, 0), ChordType.MIN to arrayOf(N, 0, 2, 2, 1, 0),
        ChordType.DOM7 to arrayOf(N, 0, 2, 0, 2, 0), ChordType.MIN7 to arrayOf(N, 0, 2, 0, 1, 0),
        ChordType.MAJ7 to arrayOf(N, 0, 2, 1, 2, 0), ChordType.SUS2 to arrayOf(N, 0, 2, 2, 0, 0),
        ChordType.SUS4 to arrayOf(N, 0, 2, 2, 3, 0), ChordType.DIM to arrayOf(N, 0, 1, 2, 1, N),
        ChordType.AUG to arrayOf(N, 0, -1, -2, -2, N), ChordType.HDIM to arrayOf(N, 0, 1, 0, 1, N),
        ChordType.DIM7 to arrayOf(N, 0, 1, -1, 1, N),
    )

    private fun shapeAt(sh: Array<out Int?>, f: Int) = IntArray(6) { sh[it]?.let { o -> f + o } ?: -1 }

    /** Voicings for a chord, easiest (lowest position) first. */
    fun forChord(c: Chord): List<Fingering> {
        val out = mutableListOf<Fingering>()
        OPEN[c.name]?.let { s -> out += Fingering(IntArray(6) { if (s[it] == 'x') -1 else s[it] - '0' }, "открытый") }
        val fe = Math.floorMod(c.root - 4, 12)
        val fa = Math.floorMod(c.root - 9, 12)
        E_SHAPE[c.type]?.let { out += Fingering(shapeAt(it, if (fe == 0) 12 else fe), "баррэ от 6-й струны") }
        A_SHAPE[c.type]?.let {
            var f = if (fa == 0) 12 else fa
            if (c.type == ChordType.AUG && f < 2) f += 12
            out += Fingering(shapeAt(it, f), "баррэ от 5-й струны")
        }
        return out.distinctBy { it.frets.toList() }.sortedBy { it.frets.maxOrNull() ?: 0 }
    }

    /** Note names under each string, null for muted strings. */
    fun noteNames(f: Fingering): List<String?> =
        f.frets.mapIndexed { i, x -> if (x < 0) null else ChordEngine.NOTES[(TUNING[i] + x) % 12] }
}
