package com.yogi.map

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** A saved place / survey point. */
class Pt(
    var id: Long, var name: String, var note: String, var cat: Int,
    var lat: Double, var lon: Double, var alt: Double, var time: Long, var photo: String = ""
)

/** One recorded GPS position. alt = NaN when unknown. */
class TP(val lat: Double, val lon: Double, val alt: Double, val t: Long)

/** A saved track (its points are in tracks/<id>.csv). */
class Trk(
    val id: Long, var name: String, var kind: Int, val start: Long, val end: Long,
    val dist: Double, val gain: Double, val moving: Long, val count: Int, var shown: Boolean,
    /** Project it was recorded in, or "". */ var project: String = ""
)

object Cat {
    val names = arrayOf("Red", "Orange", "Yellow", "Green", "Blue", "Purple", "Brown", "Grey")
    val colors = intArrayOf(0xFFFF3B30.toInt(), 0xFFFF9500.toInt(), 0xFFFFCC00.toInt(), 0xFF34C759.toInt(),
        0xFF007AFF.toInt(), 0xFFAF52DE.toInt(), 0xFFA2845E.toInt(), 0xFF8E8E93.toInt())
    fun color(i: Int) = colors[i.coerceIn(0, colors.size - 1)]
    fun name(i: Int): String {
        val custom = Store.str("cat$i")
        return if (custom.isNotBlank()) custom else names[i.coerceIn(0, names.size - 1)]
    }
    fun byName(s: String): Int {
        for (i in names.indices) if (name(i).equals(s.trim(), true) || names[i].equals(s.trim(), true)) return i
        return 4
    }
}

object Kind {
    val names = arrayOf("🚶 Walk", "🏃 Run", "🥾 Hike", "🚴 Cycle", "🚗 Drive")
    /** Walking kinds count towards health distance. */
    fun health(k: Int) = k in 0..2
}

object Db {
    private lateinit var dir: File
    val points = ArrayList<Pt>()
    val tracks = ArrayList<Trk>()

    fun init(ctx: Context) {
        if (::dir.isInitialized) return
        dir = ctx.filesDir
        File(dir, "tracks").mkdirs()
        File(dir, "photos").mkdirs()
        loadPoints(); loadTracks()
    }

    fun photoFile(name: String) = File(File(dir, "photos"), name)

    // ---------- points ----------
    private fun loadPoints() {
        points.clear()
        try {
            val a = JSONArray(File(dir, "points.json").readText())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                points.add(Pt(o.getLong("id"), o.optString("name"), o.optString("note"), o.optInt("cat", 0),
                    o.getDouble("lat"), o.getDouble("lon"), o.optDouble("alt", Double.NaN), o.optLong("time"), o.optString("photo")))
            }
        } catch (_: Exception) {}
    }

    fun savePoints() {
        val a = JSONArray()
        for (p in points) a.put(JSONObject().apply {
            put("id", p.id); put("name", p.name); put("note", p.note); put("cat", p.cat)
            put("lat", p.lat); put("lon", p.lon); if (!p.alt.isNaN()) put("alt", p.alt)
            put("time", p.time); put("photo", p.photo)
        })
        writeSafe(File(dir, "points.json"), a.toString())
    }

    fun newId(): Long {
        var id = System.currentTimeMillis()
        while (points.any { it.id == id } || tracks.any { it.id == id }) id++
        return id
    }

    fun deletePoint(p: Pt) {
        points.remove(p)
        if (p.photo.isNotBlank()) photoFile(p.photo).delete()
        savePoints()
    }

    // ---------- tracks ----------
    private fun loadTracks() {
        tracks.clear()
        try {
            val a = JSONArray(File(dir, "tracks.json").readText())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                tracks.add(Trk(o.getLong("id"), o.optString("name"), o.optInt("kind"), o.optLong("start"), o.optLong("end"),
                    o.optDouble("dist"), o.optDouble("gain"), o.optLong("moving"), o.optInt("count"), o.optBoolean("shown", false), o.optString("project")))
            }
        } catch (_: Exception) {}
    }

    fun saveTracks() {
        val a = JSONArray()
        for (t in tracks) a.put(JSONObject().apply {
            put("id", t.id); put("name", t.name); put("kind", t.kind); put("start", t.start); put("end", t.end)
            put("dist", t.dist); put("gain", t.gain); put("moving", t.moving); put("count", t.count); put("shown", t.shown); put("project", t.project)
        })
        writeSafe(File(dir, "tracks.json"), a.toString())
    }

    fun trackPoints(id: Long): List<TP> = readPts(File(File(dir, "tracks"), "$id.csv"))

    fun readPts(f: File): List<TP> {
        val out = ArrayList<TP>()
        try {
            f.forEachLine { l ->
                val s = l.split(',')
                if (s.size >= 4) out.add(TP(s[0].toDouble(), s[1].toDouble(), s[2].toDoubleOrNull() ?: Double.NaN, s[3].toLong()))
            }
        } catch (_: Exception) {}
        return out
    }

    fun ptLine(p: TP): String = String.format(Locale.US, "%.7f,%.7f,%s,%d\n", p.lat, p.lon,
        if (p.alt.isNaN()) "" else String.format(Locale.US, "%.1f", p.alt), p.t)

    /** Saves a track and returns it; null if too short to keep. */
    fun addTrack(name: String, kind: Int, pts: List<TP>, gainIn: Double = Double.NaN, movingIn: Long = -1, project: String = ""): Trk? {
        if (pts.size < 2) return null
        val id = newId()
        val sb = StringBuilder()
        for (p in pts) sb.append(ptLine(p))
        writeSafe(File(File(dir, "tracks"), "$id.csv"), sb.toString())
        var d = 0.0
        for (i in 1 until pts.size) d += Geo.distance(pts[i - 1].lat, pts[i - 1].lon, pts[i].lat, pts[i].lon)
        val gain = if (gainIn.isNaN()) Stats.gain(pts) else gainIn
        val moving = if (movingIn >= 0) movingIn else Stats.moving(pts)
        val t = Trk(id, name.ifBlank { "Track " + dateTime(pts[0].t) }, kind, pts.first().t, pts.last().t, d, gain, moving, pts.size, true, project)
        tracks.add(0, t)
        saveTracks()
        return t
    }

    fun deleteTrack(t: Trk) {
        tracks.remove(t)
        File(File(dir, "tracks"), "${t.id}.csv").delete()
        saveTracks()
    }

    /** The track being recorded, kept on disk so nothing is lost if the phone kills the app. */
    fun currentFile() = File(dir, "current.csv")

    private fun writeSafe(f: File, s: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(s)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }
}

object Stats {
    /** Elevation gain with a 4 m dead band, so GPS noise does not count as climbing. */
    fun gain(pts: List<TP>): Double {
        var g = 0.0
        var ref = Double.NaN
        for (p in pts) {
            if (p.alt.isNaN()) continue
            if (ref.isNaN()) { ref = p.alt; continue }
            if (p.alt > ref + 4) { g += p.alt - ref; ref = p.alt } else if (p.alt < ref - 4) ref = p.alt
        }
        return g
    }

    fun moving(pts: List<TP>): Long {
        var m = 0L
        for (i in 1 until pts.size) {
            val dt = pts[i].t - pts[i - 1].t
            if (dt <= 0 || dt > 120_000) continue
            val d = Geo.distance(pts[i - 1].lat, pts[i - 1].lon, pts[i].lat, pts[i].lon)
            if (d / (dt / 1000.0) > 0.5) m += dt
        }
        return m
    }
}

/** Daily health numbers: steps (step counter sensor) and metres walked in recorded tracks. */
object Health {
    private fun all(): JSONObject = Store.obj("health")

    // Steps and metres are added up in memory and written to storage at most every 30 s (and when the app pauses).
    private var pendSteps = 0L
    private var pendWalk = 0.0
    private var pendDay = ""
    private var lastFlush = 0L
    private var stepLast = Long.MIN_VALUE

    fun day(key: String): Pair<Long, Double> {
        val o = all().optJSONObject(key)
        var s = o?.optLong("s") ?: 0L
        var w = o?.optDouble("w", 0.0) ?: 0.0
        synchronized(this) { if (key == pendDay) { s += pendSteps; w += pendWalk } }
        return s to w
    }

    @Synchronized private fun add(steps: Long, walkM: Double) {
        val k = dayKey()
        if (pendDay.isNotEmpty() && pendDay != k) flush()
        pendDay = k; pendSteps += steps; pendWalk += walkM
        if (System.currentTimeMillis() - lastFlush > 30_000) flush()
    }

    /** Writes what was added up. Cheap when nothing is pending. */
    @Synchronized fun flush() {
        lastFlush = System.currentTimeMillis()
        if (stepLast != Long.MIN_VALUE) Store.setLong("step_last", stepLast)
        if (pendSteps == 0L && pendWalk == 0.0) return
        bump(pendDay.ifEmpty { dayKey() }, pendSteps, pendWalk)
        pendSteps = 0; pendWalk = 0.0
    }

    private fun bump(k: String, steps: Long, walkM: Double) {
        val a = all()
        val o = a.optJSONObject(k) ?: JSONObject()
        o.put("s", o.optLong("s") + steps)
        o.put("w", o.optDouble("w", 0.0) + walkM)
        a.put(k, o)
        // keep about 13 months
        if (a.length() > 400) {
            val keys = a.keys().asSequence().sorted().toList()
            for (old in keys.take(a.length() - 400)) a.remove(old)
        }
        Store.setObj("health", a)
    }

    fun addWalk(m: Double) { if (m > 0) add(0, m) }

    /** Called with the step counter's total since the phone started. */
    @Synchronized fun onStepCounter(total: Long) {
        val last = if (stepLast != Long.MIN_VALUE) stepLast else Store.long("step_last", -1)
        stepLast = total
        if (last < 0) { Store.setLong("step_last", total); return }   // first reading: only remember it
        val delta = if (total >= last) total - last else total         // phone was restarted
        if (delta in 1..100_000) add(delta, 0.0)
    }

    val strideM: Double get() = Store.int("stride", 70) / 100.0
    val weightKg: Int get() = Store.int("weight", 65)
    val goalKm: Double get() = Store.int("goal10", 30) / 10.0

    /** Best estimate of distance walked that day: steps × stride, or GPS tracks, whichever is larger. */
    fun distance(key: String): Double {
        val (s, w) = day(key)
        return maxOf(s * strideM, w)
    }

    /** About 0.55 kcal per kg per km of walking. */
    fun kcal(m: Double): Double = 0.55 * weightKg * m / 1000.0
}
