package com.yogi.map

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A feature ready for export, from the survey, places or tracks. */
class XF(val name: String, val code: String, val layer: String, val desc: String, val type: Int,
         val pts: List<SPt>, val time: Long, val color: Int = 0, val photos: List<String> = emptyList())

/** Coordinate system for exports: WGS84 lat/lon, or one UTM zone (metres) for the whole job. */
class Crs(val zone: Int, val south: Boolean, val nepalCm: Int = 0) {
    val nepal get() = nepalCm > 0
    val utm get() = zone > 0 && !nepal
    /** Coordinates are in metres (UTM or MUTM). */
    val metric get() = utm || nepal
    fun xy(p: SPt): DoubleArray = when {
        nepal -> Geo.mutmXY(p.lat, p.lon, nepalCm)
        utm -> Geo.utmXY(p.lat, p.lon, zone, south)
        else -> doubleArrayOf(p.lon, p.lat)
    }
    val label: String get() = when {
        nepal -> "Nepal MUTM, central meridian $nepalCm°E (Everest 1830, Nagarkot datum / Nepal 1981, k=0.9999, FE 500000)"
        utm -> "WGS 84 / UTM zone $zone${if (south) "S" else "N"} (EPSG:${(if (south) 32700 else 32600) + zone})"
        else -> "WGS 84 (EPSG:4326)"
    }
    fun prj(): String = if (nepal)
        "PROJCS[\"Nepal_Nagarkot_TM_$nepalCm\",GEOGCS[\"GCS_Nepal_Nagarkot\",DATUM[\"D_Nepal_Nagarkot\",SPHEROID[\"Everest_1830\",6377276.345,300.8017]," +
        "TOWGS84[293.17,726.18,245.36,0,0,0,0]],PRIMEM[\"Greenwich\",0.0],UNIT[\"Degree\",0.0174532925199433]],PROJECTION[\"Transverse_Mercator\"]," +
        "PARAMETER[\"False_Easting\",500000.0],PARAMETER[\"False_Northing\",0.0],PARAMETER[\"Central_Meridian\",$nepalCm.0]," +
        "PARAMETER[\"Scale_Factor\",0.9999],PARAMETER[\"Latitude_Of_Origin\",0.0],UNIT[\"Meter\",1.0]]"
    else if (!utm)
        "GEOGCS[\"GCS_WGS_1984\",DATUM[\"D_WGS_1984\",SPHEROID[\"WGS_1984\",6378137.0,298.257223563]],PRIMEM[\"Greenwich\",0.0],UNIT[\"Degree\",0.0174532925199433]]"
    else "PROJCS[\"WGS_1984_UTM_Zone_$zone${if (south) "S" else "N"}\",GEOGCS[\"GCS_WGS_1984\",DATUM[\"D_WGS_1984\",SPHEROID[\"WGS_1984\",6378137.0,298.257223563]]," +
        "PRIMEM[\"Greenwich\",0.0],UNIT[\"Degree\",0.0174532925199433]],PROJECTION[\"Transverse_Mercator\"],PARAMETER[\"False_Easting\",500000.0]," +
        "PARAMETER[\"False_Northing\",${if (south) "10000000.0" else "0.0"}],PARAMETER[\"Central_Meridian\",${(zone - 1) * 6 - 180 + 3}.0]," +
        "PARAMETER[\"Scale_Factor\",0.9996],PARAMETER[\"Latitude_Of_Origin\",0.0],UNIT[\"Meter\",1.0]]"
}

object Export {
    private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private fun t(ms: Long) = if (ms <= 0) "" else synchronized(iso) { iso.format(Date(ms)) }
    private fun f6(v: Double) = String.format(Locale.US, "%.7f", v)
    private fun f3(v: Double) = String.format(Locale.US, "%.3f", v)
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun jstr(s: String) = org.json.JSONObject.quote(s)

    fun collect(survey: Boolean, places: Boolean, tracks: Boolean, files: Boolean = false): List<XF> {
        val out = ArrayList<XF>()
        if (files) out.addAll(KmlLayers.features())
        if (survey) for (f in Survey.features) out.add(XF(f.name, f.code, f.layer, f.desc, f.type, f.pts, f.time, Survey.color(f), Photos.names(f.photo)))
        if (places) for (p in Db.points) out.add(XF(p.name, Cat.name(p.cat), "Places", p.note, 0, listOf(SPt(p.lat, p.lon, p.alt, Double.NaN, 0)), p.time, Cat.color(p.cat), Photos.names(p.photo)))
        if (tracks) out.addAll(tracks(Db.tracks))
        return out
    }

    fun tracks(list: List<Trk>): List<XF> = list.mapNotNull { tr ->
        val pts = Db.trackPoints(tr.id).map { SPt(it.lat, it.lon, it.alt, Double.NaN, 1) }
        if (pts.size < 2) null else XF(tr.name, Kind.names[tr.kind.coerceIn(0, Kind.names.size - 1)].substringAfter(' '), "Tracks", "", 1, pts, tr.start, 0xFFFF2D55.toInt())
    }

    /** Middle longitude of the data, to choose the MUTM zone. */
    fun midLon(list: List<XF>): Double { val all = list.flatMap { it.pts }; return if (all.isEmpty()) 84.0 else all.sumOf { it.lon } / all.size }

    /** The UTM zone that fits most of the data. */
    fun bestCrs(list: List<XF>): Crs {
        val all = list.flatMap { it.pts }
        if (all.isEmpty()) return Crs(45, false)
        val lat = all.sumOf { it.lat } / all.size; val lon = all.sumOf { it.lon } / all.size
        return Crs(Geo.utmZone(lat, lon), lat < 0)
    }

    private fun len(f: XF) = Geo.pathLength(f.pts.map { doubleArrayOf(it.lat, it.lon) }.let { if (f.type == 2 && it.size > 2) it + listOf(it[0]) else it })
    private fun area(f: XF) = if (f.type == 2) Geo.area(f.pts.map { doubleArrayOf(it.lat, it.lon) }) else 0.0

    // ---------------------------------------------------------------- GeoJSON (always WGS84, RFC 7946)
    fun geojson(list: List<XF>): String {
        val sb = StringBuilder("{\"type\":\"FeatureCollection\",\"features\":[\n")
        val names = mediaNames(list)
        list.forEachIndexed { i, f ->
            if (i > 0) sb.append(",\n")
            fun c(p: SPt) = "[" + f6(p.lon) + "," + f6(p.lat) + (if (!p.alt.isNaN()) "," + f3(p.alt) else "") + "]"
            val geom = when {
                f.type == 0 || f.pts.size == 1 -> "{\"type\":\"Point\",\"coordinates\":" + c(f.pts[0]) + "}"
                f.type == 1 -> "{\"type\":\"LineString\",\"coordinates\":[" + f.pts.joinToString(",") { c(it) } + "]}"
                else -> "{\"type\":\"Polygon\",\"coordinates\":[[" + (f.pts + f.pts[0]).joinToString(",") { c(it) } + "]]}"
            }
            sb.append("{\"type\":\"Feature\",\"geometry\":").append(geom).append(",\"properties\":{")
            sb.append("\"name\":").append(jstr(f.name)).append(",\"code\":").append(jstr(f.code))
                .append(",\"layer\":").append(jstr(f.layer)).append(",\"desc\":").append(jstr(f.desc))
                .append(",\"time\":").append(jstr(t(f.time)))
            if (f.photos.isNotEmpty()) sb.append(",\"media\":").append(jstr(f.photos.joinToString("; ") { names[it] ?: it }))
            if (f.type == 0) {
                val p = f.pts[0]
                if (!p.acc.isNaN()) sb.append(",\"acc_m\":").append(f3(p.acc))
                sb.append(",\"samples\":").append(p.n)
                if (!p.alt.isNaN()) sb.append(",\"elev_m\":").append(f3(p.alt))
            } else sb.append(",\"length_m\":").append(f3(len(f)))
            if (f.type == 2) sb.append(",\"area_m2\":").append(f3(area(f)))
            sb.append("}}")
        }
        sb.append("\n]}\n")
        return sb.toString()
    }

    // ---------------------------------------------------------------- KML (WGS84)
    private fun kcol(c: Int, alpha: Int) = String.format("%02x%02x%02x%02x", alpha, c and 255, (c shr 8) and 255, (c shr 16) and 255)

    /** File names for photos, videos and voice notes in exports: "P001-1.jpg", "P001-2.mp4"… (original name → export name). */
    fun mediaNames(list: List<XF>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val used = HashSet<String>()
        for (f in list) f.photos.forEachIndexed { i, n ->
            if (n !in out) {
                val base = f.name.replace(Regex("[\\\\/:*?\"<>|#%&'\\x00-\\x1F.]"), "_").trim().ifBlank { "point" }
                val ext = n.substringAfterLast('.', "jpg")
                var nm = "$base-${i + 1}.$ext"; var q = 2
                while (!used.add(nm.lowercase(Locale.US))) nm = "$base-${i + 1}-${q++}.$ext"
                out[n] = nm
            }
        }
        return out
    }

    /** The balloon shown in Google Earth. withFiles: 0 = names only, 1 = photos inside the KMZ, 2 = everything in a media folder beside the KML. */
    private fun balloon(f: XF, names: Map<String, String>, withFiles: Int): String {
        val sb = StringBuilder()
        for (n in f.photos) {
            val m = names[n] ?: n
            if (Photos.isPhoto(n) && withFiles > 0) sb.append("<img src=\"media/").append(esc(m)).append("\" width=\"420\"/><br/>")
            else {
                val what = if (Photos.isVideo(n)) "🎬 Video: " else if (Photos.isVoice(n)) "🎤 Voice note: " else "📷 Photo: "
                if (withFiles == 2) sb.append("<p><a href=\"media/").append(esc(m)).append("\">").append(what).append(esc(m)).append("</a></p>")
                else sb.append("<p>").append(what).append("media/").append(esc(m)).append(" (in the project ZIP)</p>")
            }
        }
        if (f.desc.isNotBlank()) sb.append("<p>").append(esc(f.desc).replace("\n", "<br/>")).append("</p>")
        return sb.append(table(f)).toString().replace("]]>", "]] >")
    }

    private fun table(f: XF): String {
        val sb = StringBuilder("<table>")
        fun row(k: String, v: String) { if (v.isNotBlank()) sb.append("<tr><td><b>").append(k).append("</b></td><td>").append(esc(v)).append("</td></tr>") }
        row("Code", f.code); row("Layer", f.layer)
        if (f.type == 0) {
            val p = f.pts[0]
            row("Lat, Lon", Geo.dec(p.lat, p.lon)); row("UTM", Geo.utm(p.lat, p.lon))
            if (Geo.inNepal(p.lat, p.lon)) row("Nepal MUTM", Geo.mutm(p.lat, p.lon))
            if (!p.alt.isNaN()) row(if (p.src == 1) "Height (terrain model)" else "Height", String.format(Locale.US, "%.2f m", p.alt))
            if (p.n > 0 && !p.acc.isNaN()) row("GPS accuracy", String.format(Locale.US, "±%.1f m (%d readings)", p.acc, p.n))
        } else row("Length", String.format(Locale.US, "%.2f m", len(f)))
        if (f.type == 2) row("Area", String.format(Locale.US, "%.2f m²", area(f)))
        row("Time", t(f.time))
        return sb.append("</table>").toString()
    }

    fun kml(list: List<XF>, title: String = "${Brand.name}", withFiles: Int = 0): String {
        val names = mediaNames(list)
        val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document><name>").append(esc(title)).append("</name>\n")
        for ((layer, fs) in list.groupBy { it.layer }) {
            sb.append("<Folder><name>").append(esc(layer)).append("</name>\n")
            for (f in fs) {
                sb.append("<Placemark><name>").append(esc(f.name)).append("</name><description><![CDATA[").append(balloon(f, names, withFiles)).append("]]></description>")
                val c = if (f.color != 0) f.color else 0xFFFF2D55.toInt()
                sb.append("<Style><IconStyle><color>").append(kcol(c, 255)).append("</color><Icon><href>http://maps.google.com/mapfiles/kml/paddle/wht-blank.png</href></Icon></IconStyle><LineStyle><color>")
                    .append(kcol(c, 255)).append("</color><width>3</width></LineStyle><PolyStyle><color>").append(kcol(c, 80)).append("</color></PolyStyle></Style>")
                fun xyz(p: SPt) = f6(p.lon) + "," + f6(p.lat) + "," + (if (p.alt.isNaN()) "0" else f3(p.alt))
                when {
                    f.type == 0 || f.pts.size == 1 -> sb.append("<Point><coordinates>").append(xyz(f.pts[0])).append("</coordinates></Point>")
                    f.type == 1 -> sb.append("<LineString><tessellate>1</tessellate><coordinates>").append(f.pts.joinToString(" ") { xyz(it) }).append("</coordinates></LineString>")
                    else -> sb.append("<Polygon><outerBoundaryIs><LinearRing><coordinates>").append((f.pts + f.pts[0]).joinToString(" ") { xyz(it) })
                        .append("</coordinates></LinearRing></outerBoundaryIs></Polygon>")
                }
                sb.append("</Placemark>\n")
            }
            sb.append("</Folder>\n")
        }
        sb.append("</Document></kml>\n")
        return sb.toString()
    }

    /** KMZ with the photos inside, so they open in Google Earth on any computer. Google Earth cannot play videos from a KMZ, so those are named. */
    fun kmz(list: List<XF>, title: String, out: java.io.OutputStream) {
        val z = ZipOutputStream(out)
        z.add("doc.kml", kml(list, title, 1).toByteArray())
        for ((n, m) in mediaNames(list)) if (Photos.isPhoto(n)) z.file("media/$m", Db.photoFile(n))
        z.finish(); z.flush()
    }

    private fun ZipOutputStream.file(name: String, f: java.io.File) {
        if (f.length() <= 0) return
        putNextEntry(ZipEntry(name)); f.inputStream().use { it.copyTo(this) }; closeEntry()
    }

    /** One ZIP for the office: a page that plays everything, KML, KMZ, DXF, tables, shapefiles, and the photos, videos and voice notes. */
    fun everything(list: List<XF>, title: String, crs: Crs, textH: Double, tmpDir: java.io.File, out: java.io.OutputStream) {
        val z = ZipOutputStream(out)
        z.add("OPEN-ME.html", report(list, title).toByteArray())
        z.add("project.kml", kml(list, title, 2).toByteArray())
        val tmp = java.io.File.createTempFile("export", ".kmz", tmpDir)
        try { tmp.outputStream().use { kmz(list, title, it) }; z.file("project.kmz", tmp) } finally { tmp.delete() }
        z.add("project.dxf", dxf(list, crs, textH).toByteArray())
        z.add("points-PNEZD.txt", pnezd(list, crs).toByteArray())
        z.add("table.csv", csv(list, crs).toByteArray())
        z.add("project.geojson", geojson(list).toByteArray())
        z.add("shapefiles.zip", shapefileZip(list, crs))
        for ((n, m) in mediaNames(list)) z.file("media/$m", Db.photoFile(n))
        z.finish(); z.flush()
    }

    /** A plain web page (no internet needed): every point with its position, photos, videos and voice notes. */
    fun report(list: List<XF>, title: String): String {
        val names = mediaNames(list)
        val sb = StringBuilder("<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>").append(esc(title)).append("</title><style>")
            .append("body{font:16px/1.45 sans-serif;margin:0;background:#f2f2f7;color:#1c1c1e}main{max-width:820px;margin:auto;padding:16px}article{background:#fff;border-radius:14px;padding:16px;margin:14px 0}")
            .append("h1{margin:8px 0}h2{margin:0 0 6px}img,video{max-width:100%;max-height:70vh;border-radius:10px;display:block;margin:10px 0}audio{width:100%;margin:10px 0}small{color:#6c6c70}</style></head><body><main><h1>")
            .append(esc(title)).append("</h1><small>").append(list.size).append(" items · made with ${Brand.name}. Unzip the whole ZIP first, so that the photos and videos show here.</small>")
        for (f in list.sortedBy { it.type }) {
            sb.append("<article><h2>").append(esc(f.name)).append("</h2>").append(table(f))
            if (f.desc.isNotBlank()) sb.append("<p>").append(esc(f.desc).replace("\n", "<br>")).append("</p>")
            if (f.type == 0) sb.append("<p><a href=\"").append(esc(Geo.osmLink(f.pts[0].lat, f.pts[0].lon))).append("\">Show on a map</a></p>")
            for (n in f.photos) {
                val m = "media/" + esc(names[n] ?: n)
                if (Photos.isVideo(n)) sb.append("<video controls preload=\"metadata\" src=\"").append(m).append("\"></video>")
                else if (Photos.isVoice(n)) sb.append("<audio controls src=\"").append(m).append("\"></audio>")
                else sb.append("<img loading=\"lazy\" src=\"").append(m).append("\">")
                sb.append("<small>").append(esc(names[n] ?: n)).append("</small>")
            }
            sb.append("</article>")
        }
        return sb.append("</main></body></html>").toString()
    }

    /** Point number, northing, easting, height, description: imports straight into Civil 3D and total stations. */
    fun pnezd(list: List<XF>, crs: Crs): String {
        val c = if (crs.metric) crs else bestCrs(list)
        fun safe(s: String) = s.replace(',', ' ').replace('\n', ' ').replace('\r', ' ')
        val sb = StringBuilder()
        for (f in list) if (f.type == 0) {
            val xy = c.xy(f.pts[0]); val z = f.pts[0].alt
            sb.append(safe(f.name)).append(',').append(f3(xy[1])).append(',').append(f3(xy[0])).append(',').append(f3(if (z.isNaN()) 0.0 else z)).append(',')
                .append(safe(listOf(f.code, f.desc, if (z.isNaN()) "NO-HEIGHT" else "").filter { it.isNotBlank() }.joinToString(" "))).append("\r\n")
        }
        return sb.toString()
    }

    fun gpx(list: List<XF>): String = Files.gpx(
        list.filter { it.type == 0 }.map { Pt(0, it.name, listOf(it.code, it.desc).filter { s -> s.isNotBlank() }.joinToString(" · "), 4, it.pts[0].lat, it.pts[0].lon, it.pts[0].alt, it.time) },
        list.filter { it.type > 0 }.map { f -> Trk(0, f.name, 0, f.time, f.time, 0.0, 0.0, 0, f.pts.size, true) to (if (f.type == 2) f.pts + f.pts[0] else f.pts).map { TP(it.lat, it.lon, it.alt, f.time) } })

    // ---------------------------------------------------------------- CSV (every vertex, with UTM)
    private fun q(s: String) = if (s.contains(',') || s.contains('"') || s.contains('\n')) "\"" + s.replace("\"", "\"\"") + "\"" else s

    fun csv(list: List<XF>, crs: Crs): String {
        val sb = StringBuilder("name,code,layer,type,vertex,latitude,longitude,easting,northing,utm_zone,mutm_easting,mutm_northing,mutm_cm,elev_m,acc_m,samples,length_m,area_m2,description,time,media\n")
        val names = mediaNames(list)
        for (f in list) {
            val l = if (f.type > 0) f3(len(f)) else ""
            val a = if (f.type == 2) f3(area(f)) else ""
            f.pts.forEachIndexed { i, p ->
                val xy = Geo.utmXY(p.lat, p.lon, if (crs.utm) crs.zone else Geo.utmZone(p.lat, p.lon), if (crs.utm) crs.south else p.lat < 0)
                val zone = if (crs.utm) crs.zone else Geo.utmZone(p.lat, p.lon)
                sb.append(q(f.name)).append(',').append(q(f.code)).append(',').append(q(f.layer)).append(',').append(Survey.types[f.type]).append(',')
                    .append(i + 1).append(',').append(f6(p.lat)).append(',').append(f6(p.lon)).append(',').append(f3(xy[0])).append(',').append(f3(xy[1])).append(',')
                    .append(zone).append(if (p.lat < 0) "S" else "N").append(',')
                if (Geo.inNepal(p.lat, p.lon) || crs.nepal) {
                    val cm = if (crs.nepal) crs.nepalCm else Geo.mutmCm(p.lon)
                    val m = Geo.mutmXY(p.lat, p.lon, cm)
                    sb.append(f3(m[0])).append(',').append(f3(m[1])).append(',').append(cm).append(',')
                } else sb.append(",,,")
                sb
                    .append(if (p.alt.isNaN()) "" else f3(p.alt)).append(',').append(if (p.acc.isNaN()) "" else f3(p.acc)).append(',').append(p.n).append(',')
                    .append(if (i == 0) l else "").append(',').append(if (i == 0) a else "").append(',').append(q(f.desc)).append(',').append(t(f.time)).append(',').append(if (i == 0) q(f.photos.joinToString("; ") { names[it] ?: it }) else "").append('\n')
            }
        }
        return sb.toString()
    }

    // ---------------------------------------------------------------- DXF (AutoCAD R12, one CAD layer per survey layer)
    private fun cadLayer(s: String) = s.uppercase(Locale.US).replace(Regex("[^A-Z0-9_-]"), "_").ifBlank { "0" }.take(25)

    /** Old DXF is plain ASCII: other letters (Nepali, é…) as \\U+XXXX, which AutoCAD shows correctly. */
    private fun cadText(s: String): String {
        val sb = StringBuilder()
        for (ch in s) if (ch < ' ') sb.append(' ') else if (ch.code > 126) sb.append(String.format("\\U+%04X", ch.code)) else sb.append(ch)
        return sb.toString()
    }

    fun dxf(list: List<XF>, crs: Crs, textH: Double): String {
        val sb = StringBuilder()
        fun g(code: Int, v: Any) { sb.append(code).append('\n').append(v).append('\n') }
        fun num(v: Double) = String.format(Locale.US, "%.4f", v)
        val layers = list.map { cadLayer(it.layer) }.distinct()
        g(0, "SECTION"); g(2, "HEADER"); g(9, "\$ACADVER"); g(1, "AC1009"); g(0, "ENDSEC")
        g(0, "SECTION"); g(2, "TABLES"); g(0, "TABLE"); g(2, "LAYER"); g(70, layers.size * 4 + 1)
        val colors = intArrayOf(1, 5, 3, 2, 6, 4, 30, 8)
        layers.forEachIndexed { i, l ->
            for (name in listOf(l, l + "_TEXT", l + "_ELEV", l + "_MEDIA")) { g(0, "LAYER"); g(2, name); g(70, 0); g(62, if (name == l) colors[i % colors.size] else if (name.endsWith("_ELEV")) 8 else if (name.endsWith("_MEDIA")) 4 else 7); g(6, "CONTINUOUS") }
        }
        g(0, "ENDTAB"); g(0, "ENDSEC")
        g(0, "SECTION"); g(2, "ENTITIES")
        val names = mediaNames(list)
        for (f in list) {
            val l = cadLayer(f.layer)
            val xy = f.pts.map { crs.xy(it) }
            fun z(p: SPt) = if (p.alt.isNaN()) 0.0 else p.alt
            if (f.type == 0 || f.pts.size == 1) {
                g(0, "POINT"); g(8, l); g(10, num(xy[0][0])); g(20, num(xy[0][1])); g(30, num(z(f.pts[0])))
            } else {
                g(0, "POLYLINE"); g(8, l); g(66, 1); g(10, "0.0"); g(20, "0.0"); g(30, "0.0"); g(70, 8 or (if (f.type == 2) 1 else 0))
                f.pts.forEachIndexed { i, p -> g(0, "VERTEX"); g(8, l); g(10, num(xy[i][0])); g(20, num(xy[i][1])); g(30, num(z(p))); g(70, 32) }
                g(0, "SEQEND"); g(8, l)
            }
            if (f.name.isNotBlank()) {
                val cx = xy.sumOf { it[0] } / xy.size; val cy = xy.sumOf { it[1] } / xy.size
                val off = if (crs.metric) textH * 0.6 else textH * 0.6 / 111000
                val h = if (crs.metric) textH else textH / 111000
                g(0, "TEXT"); g(8, l + "_TEXT"); g(10, num(cx + off)); g(20, num(cy + off)); g(30, "0.0"); g(40, num(h))
                g(1, cadText(f.name + if (f.code.isNotBlank()) " " + f.code else ""))
                if (f.type == 0 && !f.pts[0].alt.isNaN()) {
                    g(0, "TEXT"); g(8, l + "_ELEV"); g(10, num(cx + off)); g(20, num(cy - off - h)); g(30, "0.0"); g(40, num(h)); g(1, String.format(Locale.US, "%.2f", f.pts[0].alt))
                }
                // photos, videos and voice notes: the file names, one under the other
                f.photos.forEachIndexed { i, n ->
                    g(0, "TEXT"); g(8, l + "_MEDIA"); g(10, num(cx + off)); g(20, num(cy - off - h * (2.6 + i * 1.2))); g(30, "0.0"); g(40, num(h * 0.7))
                    g(1, cadText((if (Photos.isVideo(n)) "VIDEO " else if (Photos.isVoice(n)) "VOICE " else "PHOTO ") + "media/" + (names[n] ?: n)))
                }
            }
        }
        g(0, "ENDSEC"); g(0, "EOF")
        return sb.toString()
    }

    // ---------------------------------------------------------------- ESRI Shapefile (zip: one set per geometry type)
    private class Shp(val type: Int) {
        val recs = ArrayList<ByteArray>()
        var xmin = Double.MAX_VALUE; var ymin = Double.MAX_VALUE; var xmax = -Double.MAX_VALUE; var ymax = -Double.MAX_VALUE
        fun grow(x: Double, y: Double) { if (x < xmin) xmin = x; if (y < ymin) ymin = y; if (x > xmax) xmax = x; if (y > ymax) ymax = y }
    }

    private fun le(n: Int) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)

    private fun shapeBytes(type: Int, xy: List<DoubleArray>): ByteArray {
        if (type == 1) return le(20).putInt(1).putDouble(xy[0][0]).putDouble(xy[0][1]).array()
        val b = le(4 + 32 + 4 + 4 + 4 + 16 * xy.size)
        b.putInt(type)
        b.putDouble(xy.minOf { it[0] }).putDouble(xy.minOf { it[1] }).putDouble(xy.maxOf { it[0] }).putDouble(xy.maxOf { it[1] })
        b.putInt(1).putInt(xy.size).putInt(0)
        for (p in xy) b.putDouble(p[0]).putDouble(p[1])
        return b.array()
    }

    private fun header(s: Shp, fileWords: Int): ByteArray {
        val b = ByteBuffer.allocate(100)
        b.order(ByteOrder.BIG_ENDIAN).putInt(0, 9994).putInt(24, fileWords)
        b.order(ByteOrder.LITTLE_ENDIAN).putInt(28, 1000).putInt(32, s.type)
        val e = s.recs.isEmpty()
        b.putDouble(36, if (e) 0.0 else s.xmin).putDouble(44, if (e) 0.0 else s.ymin).putDouble(52, if (e) 0.0 else s.xmax).putDouble(60, if (e) 0.0 else s.ymax)
        return b.array()
    }

    private fun utf8Fit(s: String, max: Int): ByteArray {
        var t = s.replace('\n', ' ')
        while (t.toByteArray(Charsets.UTF_8).size > max) t = t.dropLast(1)
        return t.toByteArray(Charsets.UTF_8)
    }

    private fun dbf(list: List<XF>, names: Map<String, String>): ByteArray {
        val fields = listOf("NAME" to 80, "CODE" to 40, "LAYER" to 40, "DESC" to 254, "ELEV_M" to 12, "ACC_M" to 10, "SAMPLES" to 6, "LENGTH_M" to 14, "AREA_M2" to 16, "DATE" to 20, "MEDIA" to 200)
        val numeric = setOf("ELEV_M", "ACC_M", "SAMPLES", "LENGTH_M", "AREA_M2")
        val recLen = 1 + fields.sumOf { it.second }
        val hdrLen = 32 + 32 * fields.size + 1
        val out = ByteArrayOutputStream()
        val h = le(32)
        val now = java.util.Calendar.getInstance()
        h.put(3.toByte()).put((now.get(java.util.Calendar.YEAR) - 1900).toByte()).put((now.get(java.util.Calendar.MONTH) + 1).toByte()).put(now.get(java.util.Calendar.DAY_OF_MONTH).toByte())
        h.putInt(list.size).putShort(hdrLen.toShort()).putShort(recLen.toShort())
        out.write(h.array())
        for ((n, w) in fields) {
            val fd = ByteArray(32)
            val nb = n.toByteArray(Charsets.US_ASCII)
            System.arraycopy(nb, 0, fd, 0, nb.size)
            fd[11] = (if (n in numeric) 'N' else 'C').code.toByte()
            fd[16] = w.toByte()
            fd[17] = (when (n) { "SAMPLES" -> 0; "AREA_M2", "LENGTH_M", "ELEV_M", "ACC_M" -> 3; else -> 0 }).toByte()
            out.write(fd)
        }
        out.write(0x0D)
        for (f in list) {
            out.write(' '.code)
            val p0 = f.pts[0]
            val vals = mapOf(
                "NAME" to f.name, "CODE" to f.code, "LAYER" to f.layer, "DESC" to f.desc,
                "ELEV_M" to (if (f.type == 0 && !p0.alt.isNaN()) f3(p0.alt) else ""),
                "ACC_M" to (if (f.type == 0 && !p0.acc.isNaN()) f3(p0.acc) else ""),
                "SAMPLES" to (if (f.type == 0) p0.n.toString() else ""),
                "LENGTH_M" to (if (f.type > 0) f3(len(f)) else ""),
                "AREA_M2" to (if (f.type == 2) f3(area(f)) else ""),
                "DATE" to t(f.time), "MEDIA" to f.photos.joinToString("; ") { names[it] ?: it })
            for ((n, w) in fields) {
                val v = vals[n] ?: ""
                val cell = ByteArray(w) { ' '.code.toByte() }
                val b = utf8Fit(v, w)
                if (n in numeric) System.arraycopy(b, 0, cell, w - b.size, b.size) else System.arraycopy(b, 0, cell, 0, b.size)
                out.write(cell)
            }
        }
        out.write(0x1A)
        return out.toByteArray()
    }

    fun shapefileZip(list: List<XF>, crs: Crs): ByteArray {
        val names = mediaNames(list)
        val bos = ByteArrayOutputStream()
        val zip = ZipOutputStream(bos)
        fun put(name: String, data: ByteArray) { zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry() }
        val groups = listOf(Triple("points", 1, 0), Triple("lines", 3, 1), Triple("areas", 5, 2))
        for ((base, shpType, ft) in groups) {
            val fs = list.filter { (if (it.pts.size == 1) 0 else it.type) == ft && it.pts.isNotEmpty() }
            if (fs.isEmpty()) continue
            val s = Shp(shpType)
            for (f in fs) {
                var xy = f.pts.map { crs.xy(it) }
                if (ft == 2) {
                    var a = 0.0
                    for (i in xy.indices) { val p = xy[i]; val q2 = xy[(i + 1) % xy.size]; a += p[0] * q2[1] - q2[0] * p[1] }
                    if (a > 0) xy = xy.reversed()          // outer rings must be clockwise
                    xy = xy + listOf(xy[0])
                }
                for (p in xy) s.grow(p[0], p[1])
                s.recs.add(shapeBytes(shpType, xy))
            }
            val shp = ByteArrayOutputStream(); val shx = ByteArrayOutputStream()
            val shpLen = 100 + s.recs.sumOf { 8 + it.size }
            shp.write(header(s, shpLen / 2)); shx.write(header(s, (100 + 8 * s.recs.size) / 2))
            var offset = 100
            s.recs.forEachIndexed { i, r ->
                shp.write(ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putInt(i + 1).putInt(r.size / 2).array()); shp.write(r)
                shx.write(ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putInt(offset / 2).putInt(r.size / 2).array())
                offset += 8 + r.size
            }
            put("$base.shp", shp.toByteArray()); put("$base.shx", shx.toByteArray()); put("$base.dbf", dbf(fs, names))
            put("$base.prj", crs.prj().toByteArray()); put("$base.cpg", "UTF-8".toByteArray())
        }
        put("README.txt", ("Exported by ${Brand.name}\nCoordinate system: ${crs.label}\nHeights in metres. Areas in m², lengths in m (ellipsoidal).\n").toByteArray())
        zip.close()
        return bos.toByteArray()
    }
}

