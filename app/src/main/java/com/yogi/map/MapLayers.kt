package com.yogi.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourcePolicy
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import java.util.Locale

/**
 * A tile layer from a URL template: {z} {x} {y}, {-y} (TMS), {q} (quadkey), {s} (sub-domain), {time} (date).
 * Built-in layers are open sources whose terms allow use in apps. Layers the person adds themselves
 * (or imports from QGIS) are used at their own responsibility.
 */
class UrlTiles(
    name: String, minZ: Int, maxZ: Int, ext: String,
    private val template: String, private val subs: List<String>, copyright: String,
    policy: TileSourcePolicy = TileSourcePolicy()
) : OnlineTileSourceBase(name, minZ, maxZ, 256, ext, arrayOf(template), copyright, policy) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val z = MapTileIndex.getZoom(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        val s = if (subs.isEmpty()) "" else subs[((x + y) and 0x7fffffff) % subs.size]
        var u = template.replace("{s}", s).replace("{z}", z.toString()).replace("{x}", x.toString())
            .replace("{-y}", ((1 shl z) - 1 - y).toString()).replace("{y}", y.toString())
        if (u.contains("{q}")) u = u.replace("{q}", quadkey(x, y, z))
        return u
    }

    companion object {
        fun quadkey(x: Int, y: Int, z: Int): String {
            val sb = StringBuilder()
            for (i in z downTo 1) {
                var d = 0
                val m = 1 shl (i - 1)
                if (x and m != 0) d += 1
                if (y and m != 0) d += 2
                sb.append(d)
            }
            return sb.toString()
        }
    }
}

class MapStyle(
    val title: String, val about: String, val group: String, val source: UrlTiles, val credit: String,
    /** Optional label layer drawn on top. */
    val labels: UrlTiles? = null
)

class MapOverlay(val id: String, val title: String, val source: UrlTiles, val credit: String)

/** Map layers the person adds (an XYZ URL, or imported from QGIS "XYZ Tiles" connections). */
object Custom {
    class Layer(val name: String, val url: String, val maxZ: Int, val credit: String = "")

    fun list(): List<Layer> {
        val out = ArrayList<Layer>()
        try {
            val a = org.json.JSONArray(Store.str("customLayers", "[]"))
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); out.add(Layer(o.getString("name"), o.getString("url"), o.optInt("maxz", 19), o.optString("credit"))) }
        } catch (_: Exception) {}
        return out
    }

    fun save(l: List<Layer>) {
        val a = org.json.JSONArray()
        for (x in l) a.put(org.json.JSONObject().put("name", x.name).put("url", x.url).put("maxz", x.maxZ).put("credit", x.credit))
        Store.setStr("customLayers", a.toString())
    }

    fun add(name: String, url: String, maxZ: Int = 19, credit: String = ""): Boolean {
        val u = url.trim()
        if (!(u.startsWith("http://") || u.startsWith("https://")) || !(u.contains("{z}") || u.contains("{q}"))) return false
        val l = list().filter { it.name != name } + Layer(name.ifBlank { "My layer" }, u, maxZ.coerceIn(1, 22), credit)
        save(l); Styles.invalidate(); return true
    }

    fun remove(name: String) { save(list().filter { it.name != name }); Styles.invalidate() }

    /** Reads QGIS "XYZ Tiles" connections (Save Connections… XML) or simple "name,url" lines. Returns how many were added. */
    fun import(text: String): Int {
        var n = 0
        val rx = Regex("<xyztiles\\b([^>]*)>", RegexOption.IGNORE_CASE)
        for (m in rx.findAll(text)) {
            val attrs = m.groupValues[1]
            fun attr(k: String) = Regex("\\b$k=\"([^\"]*)\"").find(attrs)?.groupValues?.get(1)
                ?.replace("&amp;", "&")?.replace("&lt;", "<")?.replace("&gt;", ">")?.replace("&quot;", "\"")
            val url = attr("url") ?: continue
            val name = attr("name") ?: "Layer ${n + 1}"
            val maxz = attr("zmax")?.toIntOrNull() ?: 19
            if (add(name, url, maxz)) n++
        }
        if (n == 0) for (line in text.lines()) {
            val parts = line.split(',', limit = 2)
            if (parts.size == 2 && parts[1].trim().startsWith("http") && add(parts[0].trim(), parts[1].trim())) n++
        }
        return n
    }
}

object Styles {
    private val osmCredit = "© OpenStreetMap contributors"
    /** tile.openstreetmap.org usage policy: at most 2 connections, no bulk or look-ahead downloads, a meaningful app name. */
    private val osmPolicy = TileSourcePolicy(2, TileSourcePolicy.FLAG_NO_BULK or TileSourcePolicy.FLAG_NO_PREVENTIVE or
        TileSourcePolicy.FLAG_USER_AGENT_MEANINGFUL or TileSourcePolicy.FLAG_USER_AGENT_NORMALIZED)
    private val nasa = "Imagery: NASA EOSDIS GIBS"
    fun gibs(layer: String, level: Int, ext: String, time: String = "") =
        "https://gibs.earthdata.nasa.gov/wmts/epsg3857/best/$layer/default/$time/GoogleMapsCompatible_Level$level/{z}/{y}/{x}.$ext"

    private fun s2(year: Int): String = if (year == 2016) "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless_3857/default/g/{z}/{y}/{x}.jpg"
        else "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-${year}_3857/default/g/{z}/{y}/{x}.jpg"
    val s2Years = listOf(2016, 2018, 2019, 2020, 2021, 2022, 2023, 2024)
    fun s2Source(year: Int) = UrlTiles("s2cloudless-$year", 0, 15, ".jpg", s2(year), emptyList(), "EOX")
    fun s2Credit(year: Int) = "Sentinel-2 cloudless – https://s2maps.eu by EOX IT Services GmbH (Contains modified Copernicus Sentinel data $year)"

    private const val ESRI = "Powered by Esri · Esri, Vantor, Earthstar Geographics, and the GIS User Community"
    /** Esri's public tiles, only as they are looked at: no bulk or look-ahead downloads. */
    private fun esri(id: String, layer: String, ext: String) = UrlTiles(id, 0, 19, ext,
        "https://services.arcgisonline.com/ArcGIS/rest/services/$layer/MapServer/tile/{z}/{y}/{x}?blankTile=false", emptyList(), "Esri",
        TileSourcePolicy(4, TileSourcePolicy.FLAG_NO_BULK or TileSourcePolicy.FLAG_NO_PREVENTIVE))

    private val builtins: List<MapStyle> = listOf(
        // ---- open maps
        MapStyle("Standard", "OpenStreetMap", "Maps", UrlTiles("osm", 0, 19, ".png",
            "https://tile.openstreetmap.org/{z}/{x}/{y}.png", emptyList(), osmCredit, osmPolicy), osmCredit),
        MapStyle("Topographic", "OpenTopoMap · contours and heights", "Maps", UrlTiles("opentopo", 0, 17, ".png",
            "https://{s}.tile.opentopomap.org/{z}/{x}/{y}.png", listOf("a", "b", "c"), "OpenTopoMap"),
            "Map data © OpenStreetMap contributors, SRTM · Style © OpenTopoMap (CC-BY-SA)"),
        MapStyle("Cycle", "CyclOSM · cycling and trails", "Maps", UrlTiles("cyclosm", 0, 20, ".png",
            "https://{s}.tile-cyclosm.openstreetmap.fr/cyclosm/{z}/{x}/{y}.png", listOf("a", "b", "c"), "CyclOSM"),
            "© OpenStreetMap contributors · Style: CyclOSM, tiles by OpenStreetMap France"),
        MapStyle("Humanitarian", "HOT style · clear and simple", "Maps", UrlTiles("hot", 0, 19, ".png",
            "https://{s}.tile.openstreetmap.fr/hot/{z}/{x}/{y}.png", listOf("a", "b"), "HOT"),
            "© OpenStreetMap contributors · Style: Humanitarian OSM Team, tiles by OpenStreetMap France"),
        // ---- open imagery
        MapStyle("Sentinel-2 satellite", "Whole world, cloud-free, 10 m (2024)", "Satellite & imagery", s2Source(2024), s2Credit(2024)),
        MapStyle("Esri satellite", "Sharp photos of the whole world", "Satellite & imagery", esri("esri-imagery", "World_Imagery", ".jpg"), ESRI),
        MapStyle("Esri satellite + names", "Sharp photos with places and borders", "Satellite & imagery", esri("esri-imagery", "World_Imagery", ".jpg"), ESRI,
            labels = esri("esri-names", "Reference/World_Boundaries_and_Places", ".png")),
        MapStyle("USGS satellite (USA)", "Sharp aerial photos, United States only", "Satellite & imagery", UrlTiles("usgs-imagery", 0, 16, ".jpg",
            "https://basemap.nationalmap.gov/arcgis/rest/services/USGSImageryOnly/MapServer/tile/{z}/{y}/{x}", emptyList(), "USGS"),
            "USGS The National Map: Orthoimagery (public domain)"),
        MapStyle("USGS topo (USA)", "US topographic maps", "Satellite & imagery", UrlTiles("usgs-topo", 0, 16, ".jpg",
            "https://basemap.nationalmap.gov/arcgis/rest/services/USGSTopo/MapServer/tile/{z}/{y}/{x}", emptyList(), "USGS"),
            "USGS The National Map (public domain)"),
        // ---- NASA
        MapStyle("NASA Blue Marble", "Whole Earth with sea floor relief", "NASA", UrlTiles("nasa-bluemarble", 0, 8, ".jpg",
            gibs("BlueMarble_ShadedRelief_Bathymetry", 8, "jpeg"), emptyList(), nasa), "$nasa · Blue Marble, NASA Earth Observatory"),
        MapStyle("NASA terrain relief", "ASTER GDEM shaded relief, 30 m", "NASA", UrlTiles("nasa-aster", 0, 12, ".jpg",
            gibs("ASTER_GDEM_Greyscale_Shaded_Relief", 12, "jpg"), emptyList(), nasa), "$nasa · ASTER GDEM (NASA/METI)"),
        MapStyle("NASA Earth at night", "City lights (VIIRS 2012)", "NASA", UrlTiles("nasa-lights", 0, 8, ".jpg",
            gibs("VIIRS_CityLights_2012", 8, "jpg"), emptyList(), nasa), "$nasa · VIIRS City Lights 2012"),
        MapStyle("NASA Black Marble", "Night lights 2016", "NASA", UrlTiles("nasa-blackmarble", 0, 8, ".png",
            gibs("VIIRS_Black_Marble", 8, "png", "2016-01-01"), emptyList(), nasa), "$nasa · VIIRS Black Marble 2016")
    )

    private var cache: List<MapStyle>? = null
    fun invalidate() { cache = null }

    /** Built-in styles plus the person's own layers. */
    val all: List<MapStyle> get() {
        cache?.let { return it }
        val l = builtins + Custom.list().mapIndexed { i, c ->
            MapStyle(c.name, c.url.substringAfter("://").substringBefore('/'), "My layers",
                UrlTiles("custom-" + Integer.toHexString(c.url.hashCode()), 0, c.maxZ, ".png", c.url,
                    if (c.url.contains("{s}")) listOf("a", "b", "c") else emptyList(), c.name), if (c.credit.isNotBlank()) c.credit else c.name + " (your layer)")
        }
        cache = l
        return l
    }

    val overlays: List<MapOverlay> = listOf(
        MapOverlay("trails", "🥾 Hiking routes", UrlTiles("wmt-hiking", 0, 18, ".png",
            "https://tile.waymarkedtrails.org/hiking/{z}/{x}/{y}.png", emptyList(), "waymarkedtrails"), "Hiking: waymarkedtrails.org (CC-BY-SA)"),
        MapOverlay("rail", "🚆 Railways", UrlTiles("openrailwaymap", 0, 19, ".png",
            "https://tiles.openrailwaymap.org/standard/{z}/{x}/{y}.png", emptyList(), "OpenRailwayMap"), "Railways: OpenRailwayMap (CC-BY-SA)"),
        MapOverlay("relief", "⛰ Hill shading (NASA)", UrlTiles("nasa-aster-ov", 0, 12, ".jpg",
            gibs("ASTER_GDEM_Greyscale_Shaded_Relief", 12, "jpg"), emptyList(), "NASA"), "Relief: NASA GIBS ASTER GDEM"),
        MapOverlay("water", "💧 Surface water 1984–2021 (JRC)", UrlTiles("jrc-gsw", 0, 13, ".png",
            "https://storage.googleapis.com/global-surface-water/tiles2021/occurrence/{z}/{x}/{y}.png", emptyList(), "JRC"),
            "Water: EC JRC / Google Global Surface Water")
    )
}

/** Blue "you are here" dot with accuracy circle and a heading cone, like Apple Maps. */
class MeOverlay : Overlay() {
    var lat = Double.NaN
    var lon = Double.NaN
    var accuracy = 0f
    var heading = Float.NaN
    private val pt = Point()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cone = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val gp = GeoPoint(0.0, 0.0)
    private val arc = RectF()

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow || lat.isNaN()) return
        val pj = map.projection
        gp.setCoords(lat, lon)
        pj.toPixels(gp, pt)
        val d = map.context.resources.displayMetrics.density
        val accPx = pj.metersToPixels(accuracy)
        if (accPx > 12 * d) {
            fill.color = 0x22007AFF; fill.style = Paint.Style.FILL
            c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), accPx, fill)
            fill.color = 0x55007AFF; fill.style = Paint.Style.STROKE; fill.strokeWidth = d
            c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), accPx, fill)
        }
        if (!heading.isNaN()) {
            val r = 46 * d
            cone.shader = android.graphics.RadialGradient(pt.x.toFloat(), pt.y.toFloat(), r,
                0x99007AFF.toInt(), 0x00007AFF, android.graphics.Shader.TileMode.CLAMP)
            path.reset()
            path.moveTo(pt.x.toFloat(), pt.y.toFloat())
            arc.set(pt.x - r, pt.y - r, pt.x + r, pt.y + r)
            path.arcTo(arc, heading - 90 - 30, 60f)
            path.close()
            c.drawPath(path, cone)
        }
        fill.style = Paint.Style.FILL
        fill.color = 0x40000000
        c.drawCircle(pt.x.toFloat(), pt.y.toFloat() + d, 10 * d, fill)
        fill.color = 0xFFFFFFFF.toInt()
        c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), 10 * d, fill)
        fill.color = C.ACCENT
        c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), 7 * d, fill)
    }
}

object Pins {
    private val cache = HashMap<String, Drawable>()

    /** A map pin in the given colour; small = a dot (for measure points and search results). */
    fun pin(ctx: Context, color: Int, small: Boolean = false, text: String = ""): Drawable {
        val key = "$color/$small/$text"
        cache[key]?.let { return it }
        val d = ctx.resources.displayMetrics.density
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val bmp: Bitmap
        if (small) {
            val s = (18 * d).toInt()
            bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            p.color = 0xFFFFFFFF.toInt(); c.drawCircle(s / 2f, s / 2f, s / 2f, p)
            p.color = color; c.drawCircle(s / 2f, s / 2f, s / 2f - 3 * d, p)
        } else {
            val w = (34 * d).toInt(); val h = (46 * d).toInt()
            bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val r = w / 2f - 2 * d
            val cx = w / 2f; val cy = r + 2 * d
            val path = Path().apply {
                moveTo(cx, h.toFloat() - d)
                lineTo(cx - r * 0.62f, cy + r * 0.78f)
                lineTo(cx + r * 0.62f, cy + r * 0.78f)
                close()
            }
            p.color = 0x33000000
            c.drawCircle(cx, cy + d, r, p)
            p.color = color
            c.drawPath(path, p)
            c.drawCircle(cx, cy, r, p)
            p.color = 0xFFFFFFFF.toInt()
            if (text.isEmpty()) c.drawCircle(cx, cy, r * 0.38f, p)
            else {
                p.textAlign = Paint.Align.CENTER; p.textSize = r * 0.95f; p.isFakeBoldText = true
                c.drawText(text, cx, cy + r * 0.34f, p)
            }
        }
        val dr = BitmapDrawable(ctx.resources, bmp)
        cache[key] = dr
        return dr
    }
}

/** A large compass dial: the card turns so N points north; the top mark is where the phone points. */
class CompassView(ctx: Context) : View(ctx) {
    /** Heading of the phone, degrees (NaN = no sensor). */
    var heading = Float.NaN
    /** Bearing to a target, degrees, or NaN. */
    var target = Float.NaN
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val cx = width / 2f; val cy = height / 2f
        val r = minOf(width, height) / 2f - 8 * d
        p.style = Paint.Style.FILL; p.color = C.CARD
        c.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = C.LINE
        c.drawCircle(cx, cy, r, p)
        val h = if (heading.isNaN()) 0f else heading
        c.save()
        c.rotate(-h, cx, cy)
        for (deg in 0 until 360 step 5) {
            val long = deg % 30 == 0
            val len = if (long) 14 * d else if (deg % 10 == 0) 9 * d else 5 * d
            p.color = if (deg == 0) C.RED else C.TEXT
            p.strokeWidth = if (long) 2.5f * d else 1.2f * d
            c.save(); c.rotate(deg.toFloat(), cx, cy)
            c.drawLine(cx, cy - r + 4 * d, cx, cy - r + 4 * d + len, p)
            if (long) {
                val lab = when (deg) { 0 -> "N"; 90 -> "E"; 180 -> "S"; 270 -> "W"; else -> deg.toString() }
                t.textSize = if (deg % 90 == 0) 22 * d else 13 * d
                t.isFakeBoldText = deg % 90 == 0
                t.color = if (deg == 0) C.RED else if (deg % 90 == 0) C.TEXT else C.SUB
                c.drawText(lab, cx, cy - r + 26 * d + t.textSize * 0.7f, t)
            }
            c.restore()
        }
        // north needle
        p.style = Paint.Style.FILL
        path.reset(); path.moveTo(cx, cy - r * 0.55f); path.lineTo(cx - 10 * d, cy); path.lineTo(cx + 10 * d, cy); path.close()
        p.color = C.RED; c.drawPath(path, p)
        path.reset(); path.moveTo(cx, cy + r * 0.55f); path.lineTo(cx - 10 * d, cy); path.lineTo(cx + 10 * d, cy); path.close()
        p.color = 0xFFC7C7CC.toInt(); c.drawPath(path, p)
        if (!target.isNaN()) {
            c.save(); c.rotate(target, cx, cy)
            path.reset(); path.moveTo(cx, cy - r + 2 * d); path.lineTo(cx - 9 * d, cy - r + 20 * d); path.lineTo(cx + 9 * d, cy - r + 20 * d); path.close()
            p.color = C.GREEN; c.drawPath(path, p)
            c.restore()
        }
        c.restore()
        // lubber line (where the phone points)
        p.color = C.ACCENT
        path.reset(); path.moveTo(cx, cy - r - 6 * d); path.lineTo(cx - 9 * d, cy - r + 10 * d); path.lineTo(cx + 9 * d, cy - r + 10 * d); path.close()
        c.drawPath(path, p)
        p.color = 0xFFFFFFFF.toInt(); c.drawCircle(cx, cy, 7 * d, p)
        p.color = C.TEXT; c.drawCircle(cx, cy, 4 * d, p)
    }
}

/** Crosshair at the centre of the map, for placing survey points exactly. */
class CrosshairView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val cx = width / 2f; val cy = height / 2f
        val r = minOf(width, height) / 2f - 2 * d
        for ((w, col) in listOf(4 * d to 0xCCFFFFFF.toInt(), 1.8f * d to C.RED)) {
            p.strokeWidth = w; p.color = col; p.style = Paint.Style.STROKE
            c.drawLine(cx - r, cy, cx - 5 * d, cy, p); c.drawLine(cx + 5 * d, cy, cx + r, cy, p)
            c.drawLine(cx, cy - r, cx, cy - 5 * d, p); c.drawLine(cx, cy + 5 * d, cx, cy + r, p)
            c.drawCircle(cx, cy, r * 0.55f, p)
        }
        p.style = Paint.Style.FILL; p.color = C.RED
        c.drawCircle(cx, cy, 2 * d, p)
    }
}
