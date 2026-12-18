package com.yogi.map

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** GPX, KML and CSV export and import. */
object Files {
    private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private val isoIn = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private fun t(ms: Long) = synchronized(iso) { iso.format(Date(ms)) }
    private fun parseT(s: String): Long = try { synchronized(isoIn) { isoIn.parse(s.trim().take(19))?.time ?: 0L } } catch (_: Exception) { 0L }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun f(v: Double) = String.format(Locale.US, "%.7f", v)
    private fun e(v: Double) = String.format(Locale.US, "%.1f", v)

    // ---------------- export ----------------
    fun gpx(points: List<Pt>, tracks: List<Pair<Trk, List<TP>>>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"${Brand.name}\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        for (p in points) {
            sb.append("<wpt lat=\"${f(p.lat)}\" lon=\"${f(p.lon)}\">")
            if (!p.alt.isNaN()) sb.append("<ele>${e(p.alt)}</ele>")
            if (p.time > 0) sb.append("<time>${t(p.time)}</time>")
            sb.append("<name>${esc(p.name)}</name>")
            if (p.note.isNotBlank()) sb.append("<desc>${esc(p.note)}</desc>")
            sb.append("<type>${esc(Cat.name(p.cat))}</type></wpt>\n")
        }
        for ((trk, pts) in tracks) {
            sb.append("<trk><name>${esc(trk.name)}</name><type>${esc(Kind.names[trk.kind.coerceIn(0, Kind.names.size - 1)].substringAfter(' '))}</type><trkseg>\n")
            for (p in pts) {
                sb.append("<trkpt lat=\"${f(p.lat)}\" lon=\"${f(p.lon)}\">")
                if (!p.alt.isNaN()) sb.append("<ele>${e(p.alt)}</ele>")
                sb.append("<time>${t(p.t)}</time></trkpt>\n")
            }
            sb.append("</trkseg></trk>\n")
        }
        sb.append("</gpx>\n")
        return sb.toString()
    }

    private fun kmlColor(argb: Int): String {
        // KML colours are aabbggrr
        val a = (argb ushr 24) and 0xFF; val r = (argb shr 16) and 0xFF; val g = (argb shr 8) and 0xFF; val b = argb and 0xFF
        return String.format("%02x%02x%02x%02x", a, b, g, r)
    }

    fun kml(points: List<Pt>, tracks: List<Pair<Trk, List<TP>>>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document><name>${Brand.name}</name>\n")
        for (i in Cat.colors.indices) {
            sb.append("<Style id=\"c$i\"><IconStyle><color>${kmlColor(Cat.colors[i])}</color></IconStyle></Style>\n")
        }
        sb.append("<Style id=\"trk\"><LineStyle><color>ffff7a00</color><width>4</width></LineStyle></Style>\n")
        for (p in points) {
            sb.append("<Placemark><name>${esc(p.name)}</name>")
            if (p.note.isNotBlank()) sb.append("<description>${esc(p.note)}</description>")
            sb.append("<styleUrl>#c${p.cat}</styleUrl><Point><coordinates>${f(p.lon)},${f(p.lat)}")
            if (!p.alt.isNaN()) sb.append(",${e(p.alt)}")
            sb.append("</coordinates></Point></Placemark>\n")
        }
        for ((trk, pts) in tracks) {
            sb.append("<Placemark><name>${esc(trk.name)}</name><styleUrl>#trk</styleUrl><LineString><tessellate>1</tessellate><coordinates>\n")
            for (p in pts) sb.append("${f(p.lon)},${f(p.lat)}${if (p.alt.isNaN()) "" else "," + e(p.alt)}\n")
            sb.append("</coordinates></LineString></Placemark>\n")
        }
        sb.append("</Document></kml>\n")
        return sb.toString()
    }

    private fun csvQ(s: String) = if (s.contains(',') || s.contains('"') || s.contains('\n')) "\"" + s.replace("\"", "\"\"") + "\"" else s

    fun csv(points: List<Pt>): String {
        val sb = StringBuilder("name,latitude,longitude,elevation_m,category,note,time,utm\n")
        for (p in points) {
            sb.append(csvQ(p.name)).append(',').append(f(p.lat)).append(',').append(f(p.lon)).append(',')
                .append(if (p.alt.isNaN()) "" else e(p.alt)).append(',').append(csvQ(Cat.name(p.cat))).append(',')
                .append(csvQ(p.note)).append(',').append(if (p.time > 0) t(p.time) else "").append(',')
                .append(csvQ(Geo.utm(p.lat, p.lon))).append('\n')
        }
        return sb.toString()
    }

    // ---------------- import ----------------
    class Result(val points: List<Pt>, val tracks: List<Pair<String, List<TP>>>)

    fun parse(raw: String): Result {
        val text = raw.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        val head = text.take(2000).lowercase(Locale.US)
        return when {
            head.contains("<gpx") -> parseGpx(text)
            head.contains("<kml") -> parseKml(text)
            else -> parseCsv(text)
        }
    }

    private fun local(n: String?) = (n ?: "").substringAfter(':').lowercase(Locale.US)

    private fun parseGpx(text: String): Result {
        val pts = ArrayList<Pt>()
        val trks = ArrayList<Pair<String, List<TP>>>()
        val xp = Xml.newPullParser()
        xp.setInput(StringReader(text))
        var inPoint = ""   // wpt / trkpt / rtept
        var lat = 0.0; var lon = 0.0; var ele = Double.NaN; var time = 0L; var name = ""; var desc = ""; var type = ""
        var trkName = ""; var cur = ArrayList<TP>()
        var inTrk = false
        var ev = xp.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                when (val n = local(xp.name)) {
                    "wpt", "trkpt", "rtept" -> {
                        inPoint = n
                        lat = xp.getAttributeValue(null, "lat")?.toDoubleOrNull() ?: 0.0
                        lon = xp.getAttributeValue(null, "lon")?.toDoubleOrNull() ?: 0.0
                        ele = Double.NaN; time = 0L; name = ""; desc = ""; type = ""
                    }
                    "trk", "rte" -> { inTrk = true; trkName = ""; cur = ArrayList() }
                    "ele" -> if (inPoint.isNotEmpty()) ele = xp.nextText().trim().toDoubleOrNull() ?: Double.NaN
                    "time" -> if (inPoint.isNotEmpty()) time = parseT(xp.nextText())
                    "name" -> { val s = xp.nextText().trim(); if (inPoint.isNotEmpty()) name = s else if (inTrk) trkName = s }
                    "desc", "cmt" -> if (inPoint.isNotEmpty()) { val s = xp.nextText().trim(); if (desc.isEmpty()) desc = s }
                    "type", "sym" -> if (inPoint == "wpt") { val s = xp.nextText().trim(); if (type.isEmpty()) type = s }
                }
            } else if (ev == XmlPullParser.END_TAG) {
                when (local(xp.name)) {
                    "wpt" -> { pts.add(Pt(0, name.ifBlank { "Point" }, desc, if (type.isBlank()) 4 else Cat.byName(type), lat, lon, ele, time)); inPoint = "" }
                    "trkpt", "rtept" -> { cur.add(TP(lat, lon, ele, time)); inPoint = "" }
                    "trk", "rte" -> { if (cur.size > 1) trks.add(trkName to cur); inTrk = false }
                }
            }
            ev = xp.next()
        }
        return Result(pts, trks)
    }

    private fun parseKml(text: String): Result {
        val pts = ArrayList<Pt>()
        val trks = ArrayList<Pair<String, List<TP>>>()
        val xp = Xml.newPullParser()
        xp.setInput(StringReader(text))
        var name = ""; var desc = ""
        var inPm = false; var geom = ""
        var coords = ""
        var ev = xp.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                when (local(xp.name)) {
                    "placemark" -> { inPm = true; name = ""; desc = ""; geom = ""; coords = "" }
                    "name" -> if (inPm) name = xp.nextText().trim()
                    "description" -> if (inPm) desc = xp.nextText().trim()
                    "point" -> geom = "point"
                    "linestring" -> geom = "line"
                    "coordinates" -> if (inPm) coords = xp.nextText().trim()
                }
            } else if (ev == XmlPullParser.END_TAG && local(xp.name) == "placemark") {
                val tuples = coords.split(Regex("\\s+")).mapNotNull { tup ->
                    val s = tup.split(',')
                    val lo = s.getOrNull(0)?.toDoubleOrNull(); val la = s.getOrNull(1)?.toDoubleOrNull()
                    if (lo == null || la == null) null else TP(la, lo, s.getOrNull(2)?.toDoubleOrNull() ?: Double.NaN, 0)
                }
                if (geom == "point" && tuples.isNotEmpty()) {
                    val p = tuples[0]
                    pts.add(Pt(0, name.ifBlank { "Point" }, desc.replace(Regex("<[^>]*>"), " ").trim(), 4, p.lat, p.lon, p.alt, 0))
                } else if (tuples.size > 1) trks.add(name to tuples)
                inPm = false
            }
            ev = xp.next()
        }
        return Result(pts, trks)
    }

    private fun splitCsv(line: String, sep: Char): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var q = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (q) {
                if (c == '"') { if (i + 1 < line.length && line[i + 1] == '"') { sb.append('"'); i++ } else q = false } else sb.append(c)
            } else when (c) {
                '"' -> q = true
                sep -> { out.add(sb.toString().trim()); sb.setLength(0) }
                else -> sb.append(c)
            }
            i++
        }
        out.add(sb.toString().trim())
        return out
    }

    private fun parseCsv(text: String): Result {
        val lines = text.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return Result(emptyList(), emptyList())
        val sep = if (lines[0].count { it == ';' } > lines[0].count { it == ',' }) ';' else if (lines[0].contains('\t')) '\t' else ','
        val head = splitCsv(lines[0], sep).map { it.lowercase(Locale.US) }
        fun col(vararg keys: String) = head.indexOfFirst { h -> keys.any { h == it || h.startsWith(it) } }
        var iLat = col("lat", "y"); var iLon = col("lon", "lng", "long", "x")
        var iName = col("name", "title", "label"); val iAlt = col("ele", "alt", "height", "z")
        val iNote = col("note", "desc", "comment"); val iCat = col("cat", "type")
        var start = 1
        if (iLat < 0 || iLon < 0) { iName = 0; iLat = 1; iLon = 2; start = if (head.getOrNull(1)?.toDoubleOrNull() == null) 1 else 0 }
        val pts = ArrayList<Pt>()
        for (l in lines.drop(start)) {
            val s = splitCsv(l, sep)
            val la = s.getOrNull(iLat)?.toDoubleOrNull() ?: continue
            val lo = s.getOrNull(iLon)?.toDoubleOrNull() ?: continue
            if (la < -90 || la > 90 || lo < -180 || lo > 180) continue
            pts.add(Pt(0, s.getOrNull(iName)?.ifBlank { null } ?: "Point", if (iNote >= 0) s.getOrNull(iNote) ?: "" else "",
                if (iCat >= 0) Cat.byName(s.getOrNull(iCat) ?: "") else 4,
                la, lo, if (iAlt >= 0) s.getOrNull(iAlt)?.toDoubleOrNull() ?: Double.NaN else Double.NaN, 0))
        }
        return Result(pts, emptyList())
    }
}
