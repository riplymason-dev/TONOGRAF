package com.chordtracker.data

import android.content.Context
import com.chordtracker.engine.Bar
import com.chordtracker.engine.Chord
import com.chordtracker.engine.ChordType
import com.chordtracker.engine.Section
import com.chordtracker.engine.SectionKind
import com.chordtracker.engine.SongAnalysis
import com.chordtracker.engine.SongAnalyzer
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Разобранная песня, сохранённая на устройстве: копия аудио + результат анализа + правки пользователя. */
class SavedSong(
    val id: String,
    val name: String,
    val created: Long,
    val audio: File,
    val analysis: SongAnalysis,
    val kinds: List<SectionKind>,
)

/** Хранилище в папке приложения: songs/<id>.json и audio/<id>. Работает без интернета. */
class SongStore(context: Context) {
    private val songsDir = File(context.filesDir, "songs").apply { mkdirs() }
    val audioDir = File(context.filesDir, "audio").apply { mkdirs() }

    fun list(): List<SavedSong> = songsDir.listFiles { f -> f.extension == "json" }.orEmpty()
        .mapNotNull { runCatching { read(it) }.getOrNull() }
        .sortedByDescending { it.created }

    fun save(s: SavedSong) {
        val a = s.analysis
        val o = JSONObject()
            .put("id", s.id).put("name", s.name).put("created", s.created).put("audio", s.audio.name)
            .put("duration", a.durationSec).put("bpm", a.bpm).put("keyRoot", a.keyRoot).put("keyMinor", a.keyMinor)
            .put("bars", JSONArray().apply {
                a.bars.forEach { b ->
                    put(JSONObject().put("s", b.start).put("e", b.end).put("en", b.energy)
                        .put("b", JSONArray().apply { b.beats.forEach { put(it) } })
                        .put("c", JSONArray().apply { b.chords.forEach { put(if (it == null) -1 else it.root * 100 + it.type.ordinal) } }))
                }
            })
            .put("sections", JSONArray().apply { a.sections.forEach { put(JSONObject().put("s", it.start).put("e", it.end).put("k", it.kind.name)) } })
            .put("kinds", JSONArray().apply { s.kinds.forEach { put(it.name) } })
        val tmp = File(songsDir, "${s.id}.json.tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(File(songsDir, "${s.id}.json"))
    }

    fun delete(id: String) {
        File(songsDir, "$id.json").delete()
        audioDir.listFiles { f -> f.name.startsWith(id) }?.forEach { it.delete() }
    }

    private fun read(f: File): SavedSong {
        val o = JSONObject(f.readText())
        val dur = o.getDouble("duration")
        val types = ChordType.entries
        val bars = o.getJSONArray("bars").let { arr ->
            (0 until arr.length()).map { i ->
                val b = arr.getJSONObject(i)
                val beats = b.getJSONArray("b").let { x -> DoubleArray(x.length()) { x.getDouble(it) } }
                val chords = b.getJSONArray("c").let { x -> (0 until x.length()).map { k -> val v = x.getInt(k); if (v < 0) null else Chord(v / 100, types[v % 100]) } }
                Bar(b.getDouble("s"), b.getDouble("e"), beats, chords, b.getDouble("en"))
            }
        }
        val sections = o.getJSONArray("sections").let { arr ->
            (0 until arr.length()).map { val s = arr.getJSONObject(it); Section(s.getInt("s"), s.getInt("e"), SectionKind.valueOf(s.getString("k"))) }
        }
        val kinds = o.optJSONArray("kinds")?.let { arr -> (0 until arr.length()).map { SectionKind.valueOf(arr.getString(it)) } }
            ?.takeIf { it.size == sections.size } ?: sections.map { it.kind }
        val analysis = SongAnalysis(dur, o.getDouble("bpm"), bars, sections, SongAnalyzer.segmentsOf(bars, dur), o.getInt("keyRoot"), o.getBoolean("keyMinor"))
        return SavedSong(o.getString("id"), o.getString("name"), o.getLong("created"), File(audioDir, o.getString("audio")), analysis, kinds)
    }
}
