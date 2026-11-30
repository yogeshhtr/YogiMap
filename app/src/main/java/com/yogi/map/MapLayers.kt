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
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import java.util.Locale

/**
 * A tile layer from a URL template with {z} {x} {y} {s} {key}. Only sources whose terms allow use in apps:
 * open sources directly, and commercial ones (Google, Esri, Tianditu) only through their official APIs
 * with the person's own key.
 */
class UrlTiles(
    name: String, minZ: Int, maxZ: Int, ext: String,
    private val template: String, private val subs: List<String>, copyright: String,
    /** Google Map Tiles API map type, or null. */
    val google: String? = null,
    /** Which personal API key this source needs (see [Keys]), or null. */
    val keyName: String? = null
) : OnlineTileSourceBase(name, minZ, maxZ, 256, ext, arrayOf(template), copyright) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val z = MapTileIndex.getZoom(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        if (google != null) return "https://tile.googleapis.com/v1/2dtiles/$z/$x/$y?session=" + Google.token(google) + "&key=" + Keys.get("google")
        val s = if (subs.isEmpty()) "" else subs[((x + y) and 0x7fffffff) % subs.size]
        var u = template.replace("{s}", s).replace("{z}", z.toString()).replace("{x}", x.toString()).replace("{y}", y.toString())
        if (keyName != null) u = u.replace("{key}", Keys.get(keyName))
        return u
    }
}

class MapStyle(
    val title: String, val about: String, val group: String, val source: UrlTiles, val credit: String,
    /** Optional label layer drawn on top (place names on satellite pictures). */
    val labels: UrlTiles? = null
) {
    val needsKey: String? get() = if (source.google != null) "google" else source.keyName
}

class MapOverlay(val id: String, val title: String, val source: UrlTiles, val credit: String)

/** The person's own API keys for commercial map providers. Kept only on the phone. */
object Keys {
    val providers = listOf("google", "esri", "tianditu")
    fun title(p: String) = when (p) { "google" -> "Google Maps Platform"; "esri" -> "ArcGIS Location Platform (Esri)"; else -> "Tianditu 天地图" }
    fun get(p: String): String = (if (p == "google") Store.str("gkey") else Store.str("key_$p")).trim()
    fun set(p: String, v: String) { if (p == "google") Store.setStr("gkey", v.trim()) else Store.setStr("key_$p", v.trim()) }
    fun has(p: String) = get(p).length >= 16
    fun howTo(p: String): String = when (p) {
        "google" -> "Google only allows its maps in other apps through its official Map Tiles API, with your own key. Google gives a free monthly amount (a Google Cloud account with billing turned on is needed).\n\n" +
            "1. Open console.cloud.google.com and make a project\n2. Turn on \"Map Tiles API\"\n3. Credentials → Create API key\n4. Paste it here"
        "esri" -> "Esri World Imagery (sharp satellite photos, often better than Google in Nepal and India) works with a free ArcGIS Location Platform account. The free tier includes a large monthly number of map tiles.\n\n" +
            "1. Sign up at location.arcgis.com (free)\n2. Create an API key with \"Basemaps\" allowed\n3. Paste it here"
        else -> "Tianditu (天地图) is China's official national map, free with a registered key. It uses CGCS2000, which matches GPS within centimetres (no Chinese offset).\n\n" +
            "1. Register at console.tianditu.gov.cn\n2. Create an application key (浏览器端 / browser type)\n3. Paste it here"
    }
    fun signupUrl(p: String) = when (p) {
        "google" -> "https://console.cloud.google.com/apis/library/tile.googleapis.com"
        "esri" -> "https://location.arcgis.com/sign-up/"
        else -> "https://console.tianditu.gov.cn/"
    }
}

object Styles {
    private val osmCredit = "© OpenStreetMap contributors"
    private val nasa = "Imagery: NASA EOSDIS GIBS"
    private fun gibs(layer: String, level: Int, ext: String, time: String = "") =
        "https://gibs.earthdata.nasa.gov/wmts/epsg3857/best/$layer/default/$time/GoogleMapsCompatible_Level$level/{z}/{y}/{x}.$ext"
    private fun tdt(layer: String) =
        "https://{s}.tianditu.gov.cn/${layer}_w/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=$layer&STYLE=default&TILEMATRIXSET=w&FORMAT=tiles&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}&tk={key}"
    private val tdtSubs = listOf("t0", "t1", "t2", "t3", "t4", "t5", "t6", "t7")

    val all: List<MapStyle> = listOf(
        // ---- open maps
        MapStyle("Standard", "OpenStreetMap", "Maps", UrlTiles("osm", 0, 19, ".png",
            "https://tile.openstreetmap.org/{z}/{x}/{y}.png", emptyList(), osmCredit), osmCredit),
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
        MapStyle("Sentinel-2 satellite", "Whole world, cloud-free, 10 m (2023)", "Satellite & imagery", UrlTiles("s2cloudless2023", 0, 15, ".jpg",
            "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2023_3857/default/g/{z}/{y}/{x}.jpg", emptyList(), "EOX"),
            "Sentinel-2 cloudless – https://s2maps.eu by EOX IT Services GmbH (Contains modified Copernicus Sentinel data 2023)"),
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
            gibs("VIIRS_Black_Marble", 8, "png", "2016-01-01"), emptyList(), nasa), "$nasa · VIIRS Black Marble 2016"),
        // ---- own key
        MapStyle("Google Roadmap", "Google Maps", "With your own key", UrlTiles("google-roadmap", 0, 21, ".png", "google", emptyList(), "Google", "roadmap"), "Google Maps"),
        MapStyle("Google Satellite", "Google satellite photos", "With your own key", UrlTiles("google-satellite", 0, 21, ".jpg", "google", emptyList(), "Google", "satellite"), "Google Maps"),
        MapStyle("Google Hybrid", "Satellite with roads and names", "With your own key", UrlTiles("google-hybrid", 0, 21, ".jpg", "google", emptyList(), "Google", "hybrid"), "Google Maps"),
        MapStyle("Google Terrain", "Hills and contours", "With your own key", UrlTiles("google-terrain", 0, 21, ".png", "google", emptyList(), "Google", "terrain"), "Google Maps"),
        MapStyle("Esri World Imagery", "Sharp satellite photos of the world", "With your own key", UrlTiles("esri-imagery", 0, 19, ".jpg",
            "https://ibasemaps-api.arcgis.com/arcgis/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}?token={key}", emptyList(), "Esri", keyName = "esri"),
            "Powered by Esri · Source: Esri, Maxar, Earthstar Geographics, and the GIS User Community"),
        MapStyle("Tianditu satellite 天地图", "China's national map, satellite + names", "With your own key", UrlTiles("tdt-img", 1, 18, ".jpg",
            tdt("img"), tdtSubs, "Tianditu", keyName = "tianditu"), "© 天地图 Tianditu",
            labels = UrlTiles("tdt-cia", 1, 18, ".png", tdt("cia"), tdtSubs, "Tianditu", keyName = "tianditu")),
        MapStyle("Tianditu map 天地图", "China's national vector map", "With your own key", UrlTiles("tdt-vec", 1, 18, ".png",
            tdt("vec"), tdtSubs, "Tianditu", keyName = "tianditu"), "© 天地图 Tianditu",
            labels = UrlTiles("tdt-cva", 1, 18, ".png", tdt("cva"), tdtSubs, "Tianditu", keyName = "tianditu")),
        MapStyle("Tianditu terrain 天地图", "Shaded terrain", "With your own key", UrlTiles("tdt-ter", 1, 14, ".jpg",
            tdt("ter"), tdtSubs, "Tianditu", keyName = "tianditu"), "© 天地图 Tianditu",
            labels = UrlTiles("tdt-cta", 1, 14, ".png", tdt("cta"), tdtSubs, "Tianditu", keyName = "tianditu"))
    )

    val overlays: List<MapOverlay> = listOf(
        MapOverlay("trails", "🥾 Hiking routes", UrlTiles("wmt-hiking", 0, 18, ".png",
            "https://tile.waymarkedtrails.org/hiking/{z}/{x}/{y}.png", emptyList(), "waymarkedtrails"), "Hiking: waymarkedtrails.org (CC-BY-SA)"),
        MapOverlay("rail", "🚆 Railways", UrlTiles("openrailwaymap", 0, 19, ".png",
            "https://tiles.openrailwaymap.org/standard/{z}/{x}/{y}.png", emptyList(), "OpenRailwayMap"), "Railways: OpenRailwayMap (CC-BY-SA)"),
        MapOverlay("relief", "⛰ Hill shading (NASA)", UrlTiles("nasa-aster-ov", 0, 12, ".jpg",
            gibs("ASTER_GDEM_Greyscale_Shaded_Relief", 12, "jpg"), emptyList(), "NASA"), "Relief: NASA GIBS ASTER GDEM")
    )
}

/**
 * Google Maps layers through Google's official Map Tiles API (2D tiles), with the person's own API key.
 * A session token is made once per map type and reused until it expires (about two weeks).
 */
object Google {
    private val tokens = HashMap<String, String>()

    fun token(type: String): String {
        synchronized(tokens) { tokens[type]?.let { return it } }
        val exp = Store.long("gx_$type", 0)
        val t = Store.str("gs_$type")
        if (t.isNotEmpty() && exp > System.currentTimeMillis() / 1000 + 3600 && Store.str("gk_$type") == Keys.get("google")) {
            synchronized(tokens) { tokens[type] = t }
            return t
        }
        return ""
    }

    /** Makes a session token if needed (network: call off the main thread). Returns an error text, or null when ready. */
    fun ensure(type: String): String? {
        if (!Keys.has("google")) return "No Google API key"
        if (token(type).isNotEmpty()) return null
        val body = org.json.JSONObject()
        body.put("mapType", if (type == "hybrid") "satellite" else type)
        body.put("language", Locale.getDefault().toLanguageTag())
        body.put("region", Locale.getDefault().country.ifBlank { "NP" })
        if (type == "hybrid" || type == "terrain") body.put("layerTypes", org.json.JSONArray().put("layerRoadmap"))
        return try {
            val o = org.json.JSONObject(Net.post("https://tile.googleapis.com/v1/createSession?key=" + Keys.get("google"), body.toString()))
            val s = o.getString("session")
            Store.setStr("gs_$type", s)
            Store.setLong("gx_$type", o.optString("expiry", "0").toLongOrNull() ?: (System.currentTimeMillis() / 1000 + 86400))
            Store.setStr("gk_$type", Keys.get("google"))
            synchronized(tokens) { tokens[type] = s }
            null
        } catch (e: Exception) { e.message ?: "failed" }
    }

    fun forget() { synchronized(tokens) { tokens.clear() } }

    /** Google's required copyright text for the area on screen. */
    fun copyright(type: String, zoom: Int, n: Double, s: Double, e: Double, w: Double): String? = try {
        val o = org.json.JSONObject(Net.get(String.format(Locale.US,
            "https://tile.googleapis.com/tile/v1/viewport?session=%s&key=%s&zoom=%d&north=%.5f&south=%.5f&east=%.5f&west=%.5f",
            token(type), Keys.get("google"), zoom, n, s, e, w)))
        o.optString("copyright").ifBlank { null }
    } catch (_: Exception) { null }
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

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow || lat.isNaN()) return
        val pj = map.projection
        pj.toPixels(GeoPoint(lat, lon), pt)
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
            path.arcTo(RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), heading - 90 - 30, 60f)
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
